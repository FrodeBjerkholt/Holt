/*
* This file is part of Holt, an UCI chess engine written in Kotlin.
*
* Copyright (c) 2026-2026. Frode Bjerkholt &lt;frode.bjerkholt@gmail.com&gt;.
*
* This program is free software: you can redistribute it and/or modify
* it under the terms of the GNU General Public License as published by
* the Free Software Foundation, either version 3 of the License, or
* (at your option) any later version.
*
* This program is distributed in the hope that it will be useful,
* but WITHOUT ANY WARRANTY; without even the implied warranty of
* MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
* GNU General Public License for more details.
*
* You should have received a copy of the GNU General Public License
* along with this program. If not, see &lt;https://www.gnu.org/licenses/&gt;.
*/
package no.bjerkholt.frode.holt.uci

import no.bjerkholt.frode.holt.core.Chess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.Ending
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.Ply
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.search.Bound
import no.bjerkholt.frode.holt.search.RootLine
import no.bjerkholt.frode.holt.search.SearchOptions
import no.bjerkholt.frode.holt.search.SearchResult
import no.bjerkholt.frode.holt.search.TranspositionTable

/**
 * How the engine writes what it has found for a GUI: the moves, the scores and the `info` lines of a search that is
 * under way.
 *
 * It reads [position] and [table] to follow the line a search expects, and changes neither: every move it plays on the
 * board to follow a line is taken back before it answers. It is meant to be called from the thread that searches,
 * between iterations, with the board back at the root.
 *
 * [twofoldDraws] is what the search was run with, see [SearchOptions.twofoldDraws], so that a line is followed exactly
 * as far as the search scored it. The engine runs its searches with the options as they come, and so does this.
 */
class UciInfo(
    private val position: Chess,
    private val table: TranspositionTable,
    private val twofoldDraws: Boolean = SearchOptions().twofoldDraws,
) {

    /**
     * Whether the GUI is playing Chess960, which changes one thing on the wire: castling is written as the king onto
     * its own rook, `e1h1`, since with the king and rooks anywhere on the back rank the king's two squares can name a
     * plain step as well. Moves are read either way whatever this says; see [UciMove].
     */
    var chess960 = false

    /** [move] as the GUI wants it written: castling as the king onto its rook when it is playing Chess960. */
    fun notation(move: Move): String = UciMove.of(move, chess960).text

    /**
     * The `info` lines that report [result], reached after [millis] of searching: one, or one for each of the
     * [multiPv] lines the search was asked for, each written under its number where there is more than one, the first
     * of them too. `tbhits` is told only where [tablebases] says there are tables to have hit.
     *
     * The fields come in the order Stockfish writes them, which is what a GUI written against it is most likely to
     * read without trouble: the depth and how far past it the search reached, the line's number, the score and whether
     * it is only a bound, the nodes, the speed, how full the table is, the tablebase hits, the time and the line
     * itself. A bound is told on the first line alone, the one a pass of the aspiration window is about; see
     * [SearchResult.bound].
     */
    fun lines(result: SearchResult, millis: Long, multiPv: Int, tablebases: Boolean): List<String> {
        val nps = result.nodes * 1000 / millis.coerceAtLeast(1)

        // Read once for all the lines, and only here, where a line is being written: never by the
        // search. See [TranspositionTable.hashfull].
        val hashfull = table.hashfull()

        val lines = listOf(RootLine(result.bestMove, result.score)) + result.otherLines

        return lines.mapIndexed { index, line ->
            val info =
                "info depth ${result.depth} seldepth ${result.selectiveDepth}" +
                    (if (multiPv > 1) " multipv ${index + 1}" else "") +
                    " score ${score(line.score)}" +
                    (if (index == 0) bound(result.bound) else "") +
                    " nodes ${result.nodes} nps $nps hashfull $hashfull" +
                    (if (tablebases) " tbhits ${result.tablebaseHits}" else "") +
                    " time $millis"

            val principalVariation = principalVariation(line.move, result.depth)

            if (principalVariation.isEmpty()) info else "$info pv $principalVariation"
        }
    }

    /** What follows the score of a line whose score is only a bound: the word for it, or nothing for an exact one. */
    private fun bound(bound: Bound): String =
        when (bound) {
            Bound.LOWER -> " lowerbound"
            Bound.UPPER -> " upperbound"
            else -> ""
        }

    /** A mate is reported in moves rather than plies, and negative when the engine is the side being mated. */
    private fun score(score: Score): String {
        if (!score.isMate) return "cp $score"

        val plies = score.matePlies

        return "mate ${if (plies > 0) (plies + 1) / 2 else -((1 - plies) / 2)}"
    }

    /**
     * The line the search expects to be played.
     *
     * Only the first move is the search's actual answer. The rest are read back out of the transposition table, which
     * is not asked to keep them and may have given the slots away, so the walk stops at the first position the table
     * has nothing for or that it answers with a move this position cannot play.
     *
     * It stops too where the search stopped scoring: at a mate or a stalemate, and at a draw by the fifty move rule,
     * by bare kings or by the line coming back to a position the game or the line has been in, which [Chess.ending]
     * judges by the rule the search was given. The table may well hold a move for such a position, found by reaching
     * it another way, but the score was given at the draw and says nothing of the moves after it, and a GUI following
     * the line would see it go on past the end of the game.
     *
     * It is cut off at [depth], since the table still holds what a deeper search of the same position found earlier,
     * and a line longer than the iteration reporting it belongs to a score that iteration never saw.
     */
    private fun principalVariation(best: Move, depth: Depth): String {
        val moves = StringBuilder()
        val longest = depth.plies.coerceAtMost(MAX_PRINCIPAL_VARIATION)
        var move = best
        var played = 0

        while (move != Move.NONE && played < longest && position.legalMoves.contains(move)) {
            if (played > 0) moves.append(' ')
            moves.append(notation(move))

            position.make(move)
            played++

            move =
                if (position.ending(Ply(played), twofoldDraws) == Ending.ONGOING) table.probe(position.zobristKey).move
                else Move.NONE
        }

        repeat(played) { position.unmake() }

        return moves.toString()
    }

    private companion object {
        const val MAX_PRINCIPAL_VARIATION = 32
    }
}
