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
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.search.RootLine
import no.bjerkholt.frode.holt.search.SearchResult
import no.bjerkholt.frode.holt.search.TranspositionTable

/**
 * How the engine writes what it has found for a GUI: the moves, the scores and the `info` lines of a search that is
 * under way.
 *
 * It reads [position] and [table] to follow the line a search expects, and changes neither: every move it plays on the
 * board to follow a line is taken back before it answers. It is meant to be called from the thread that searches,
 * between iterations, with the board back at the root.
 */
class UciInfo(private val position: Chess, private val table: TranspositionTable) {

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
     */
    fun lines(result: SearchResult, millis: Long, multiPv: Int, tablebases: Boolean): List<String> {
        val nps = result.nodes * 1000 / millis.coerceAtLeast(1)

        val lines = listOf(RootLine(result.bestMove, result.score)) + result.otherLines

        return lines.mapIndexed { index, line ->
            val info =
                "info depth ${result.depth}" +
                    (if (multiPv > 1) " multipv ${index + 1}" else "") +
                    " score ${score(line.score)} " +
                    "nodes ${result.nodes} nps $nps time $millis" +
                    (if (tablebases) " tbhits ${result.tablebaseHits}" else "")

            val principalVariation = principalVariation(line.move, result.depth)

            if (principalVariation.isEmpty()) info else "$info pv $principalVariation"
        }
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

            move = table.probe(position.zobristKey).move
        }

        repeat(played) { position.unmake() }

        return moves.toString()
    }

    private companion object {
        const val MAX_PRINCIPAL_VARIATION = 32
    }
}
