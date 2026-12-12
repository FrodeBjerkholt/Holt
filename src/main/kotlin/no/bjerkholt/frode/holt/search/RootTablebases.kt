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
@file:OptIn(ExperimentalUnsignedTypes::class)

package no.bjerkholt.frode.holt.search

import kotlin.math.sign
import no.bjerkholt.frode.holt.core.Chess
import no.bjerkholt.frode.holt.core.FIFTY_MOVE_PLIES
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveList
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.core.Score.Companion.DRAW
import no.bjerkholt.frode.holt.core.Score.Companion.TABLEBASE_WIN
import no.bjerkholt.frode.holt.syzygy.SyzygyProbe
import no.bjerkholt.frode.holt.syzygy.TableRanking
import no.bjerkholt.frode.holt.syzygy.Tablebases

/**
 * What the endgame tables say of the root: whether it is in them, which of its moves are worth searching, and what the
 * position is worth.
 *
 * A root in the tables has its moves ranked, and the search is narrowed to the best the tables allow. The ranking is
 * asked once, when the search begins, and the answers are read for as long as it runs.
 */
internal class RootTablebases(
    private val position: Chess,
    private val tablebases: Tablebases?,
    private val prober: SyzygyProbe?,
) {
    private val moves = MoveList(MoveList.MAX_MOVES)
    private val ranks = IntArray(MoveList.MAX_MOVES)

    /** The root moves the tables leave worth searching, or none at all where the root is not in the tables. */
    private val allowed = MoveList(MoveList.MAX_MOVES)

    /** How many moves [allowed] holds; nought where the root is not in the tables. */
    var allowedCount = 0
        private set

    /** What the tables say the root is worth, reported in place of a score that cannot improve on it. */
    var score: Score = NONE
        private set

    /**
     * Whether the tables leave [move] worth searching at the root. Only to be asked where [allowedCount] is above
     * nought.
     */
    fun allows(move: Move): Boolean {
        for (i in 0 ..< allowedCount) if (allowed[i] == move) return true
        return false
    }

    /**
     * Asks the tablebases about the root, if it is in them, and narrows the moves the search looks at to the best they
     * allow. Answers the most pieces a position may have and still be looked up during the search: all the tables
     * hold, or nought where the root is in the tables already and the ranking has done what a probe below it would.
     *
     * Ranked by distance to zeroing where the DTZ files are there, and by win, draw or loss where only the WDL files
     * are. Every move keeping a win the fifty move rule cannot take away ranks the same, so the search chooses among
     * them rather than the shortest count to the next capture choosing for it: the fastest way to zeroing is often not
     * the move a player would call best, and the search is better placed to find that one. Once a position has come up
     * twice the wins rank apart, by distance, and the search is narrowed to the nearest: see
     * [SyzygyProbe.rankRootMoves].
     *
     * With the distances in hand nothing is probed below the root, as in Stockfish. The search already knows which
     * moves keep the result, and a probe inside would give every winning line the same score and leave it nothing to
     * choose with. Ranked by result alone, a winning root still probes below, since those ranks cannot tell a win that
     * makes progress from one going round in circles.
     *
     * Narrowing the root to the best the tables allow would leave nothing to fill the other lines with, so a search
     * for more than one line, [multiPv], leaves the root as it is.
     */
    fun rank(multiPv: Int): Int {
        allowedCount = 0
        score = NONE

        val limit = tablebases?.largest ?: 0
        val probe = prober ?: return limit

        if (multiPv > 1) return limit
        if (!position.castlingAbilities.isEmpty() || position.occupied.countOneBits() > limit) return limit
        if (position.gameState.finished) return limit

        val legal = position.legalMoves
        val count = legal.size
        for (i in 0 ..< count) moves[i] = legal[i]

        val ranking = probe.rankRootMoves(moves, count, ranks)
        if (ranking == TableRanking.NONE) return limit

        var best = Int.MIN_VALUE
        for (i in 0 ..< count) best = maxOf(best, ranks[i])
        for (i in 0 ..< count) if (ranks[i] == best) allowed[allowedCount++] = moves[i]

        score = scoreOf(best, ranking == TableRanking.BY_DTZ)

        return if (ranking == TableRanking.BY_DTZ || score <= DRAW) 0 else limit
    }

    /**
     * The score to report for a root move of this [rank]: a tablebase win or loss where the result is certain, a draw,
     * and for a win the fifty move rule is about to take away half of what its rank stands above [CURSED_FLOOR], a
     * centipawn at the least so that it still beats a draw; a loss the same way below.
     */
    private fun scoreOf(rank: Int, byDistance: Boolean): Score {
        if (!byDistance) {
            return when (rank) {
                SyzygyProbe.MAX_DTZ -> TABLEBASE_WIN
                -SyzygyProbe.MAX_DTZ -> -TABLEBASE_WIN
                else -> Score(2 * rank.sign)
            }
        }

        return when {
            rank >= SURE_WIN -> TABLEBASE_WIN
            rank > 0 -> Score(maxOf(3, rank - CURSED_FLOOR) / 2)
            rank == 0 -> DRAW
            rank > -SURE_WIN -> Score(minOf(-3, rank + CURSED_FLOOR) / 2)
            else -> -TABLEBASE_WIN
        }
    }

    companion object {
        /** No tablebase score for the root, the root not being in the tables. */
        val NONE = Score.NONE

        /**
         * The lowest rank of a win the fifty move rule leaves alone, as [SyzygyProbe.rankRootMoves] counts them: the
         * top rank less the rule's plies.
         */
        private const val SURE_WIN = SyzygyProbe.MAX_DTZ - FIFTY_MOVE_PLIES

        /**
         * Where a win the rule is taking away begins to be worth centipawns, twice the rule's plies under the top: the
         * ranks from here up to [SURE_WIN] are worth up to half a pawn.
         */
        private const val CURSED_FLOOR = SyzygyProbe.MAX_DTZ - 2 * FIFTY_MOVE_PLIES
    }
}
