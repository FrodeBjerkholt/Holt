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
package no.bjerkholt.frode.holt.search

import kotlin.math.abs
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.Score.Companion.INFINITE

/**
 * How steady the answer of a search has been: how many iterations in a row have ended on the same best move as the one
 * before them, which is [move], and how many on a score within [TimePolicy.SCORE_STABILITY_MARGIN] of the one before,
 * which is [score]. Each starts over at a change. See [TimePolicy.allowance].
 */
internal class Steadiness(move: Int = 0, score: Int = 0) {
    var move = move
        private set

    var score = score
        private set

    /** Counts the iteration that ended on [result] against [best], the answer the search had before it. */
    fun note(result: SearchResult, best: SearchResult) {
        move = if (result.bestMove == best.bestMove) move + 1 else 0
        score = if (abs(result.score - best.score) <= TimePolicy.SCORE_STABILITY_MARGIN) score + 1 else 0
    }
}

/**
 * How much of the time a search was given it spends: when it is allowed to begin another iteration, and whether the
 * answer of one that was cut short is worth keeping.
 *
 * A search on a clock has a mark to aim at, its soft limit, and does not begin an iteration once it is past it. The
 * mark is stretched and shortened by what the search has learnt of the position: a best move that keeps changing is a
 * position not yet understood, and one that has stood for five iterations is unlikely to fall in the sixth; a score
 * that swings is the same; and a best move that took nearly all of the last iteration's work has nothing beside it to
 * find, where one that the work kept being drawn away from is worth more time. Each can be turned off, which is how
 * its worth was measured.
 */
internal class TimePolicy(
    private val scoreStabilityTiming: Boolean,
    private val effortTiming: Boolean,
    private val overtakingKept: Boolean,
) {

    /**
     * How long, in milliseconds, a search aiming at [softMillis] may go on for, given how [steady] its answer has been
     * and that the iteration to [depth] that has just ended spent [share] parts in [RootEffort.EFFORT_SCALE] of its
     * nodes on the best move, or [RootEffort.UNKNOWN_SHARE] where that is not known. It is not known where more than
     * one line was asked for: the shares are of the nodes of every line together, and say nothing of the best move
     * alone.
     */
    fun allowance(softMillis: Long, steady: Steadiness, depth: Depth, share: Int): Long {
        val stability = STABILITY_PERCENT[steady.move.coerceAtMost(STABILITY_PERCENT.size - 1)]
        val scoreStability = if (scoreStabilityTiming) scoreStabilityPercent(steady.score) else 100
        val effort = if (effortTiming && depth >= EFFORT_MIN_DEPTH) effortPercent(share) else 100

        return softMillis * stability / 100 * scoreStability / 100 * effort / 100
    }

    /**
     * Whether what an interrupted iteration found, [result], is a better answer than the iteration before it gave,
     * [best].
     *
     * It is where the iteration scored at least its first move, and the move it then holds best is either the move the
     * search already had, now with a fresher score, or another that came out ahead of it. Every pass over the root
     * tries the old best first, so a move standing best after it has been measured against the old best at the greater
     * depth and beaten it, and is the better bet even where its score is under what the old best was worth the
     * iteration before: the old best has fallen, and is worth less now than the move that passed it. The rest of the
     * moves were never looked at, but each of them had its chance at the depth before and did not take it. Only a
     * score above the floor of the window counts, [SearchResult.aboveFloor]: under it every move fails low alike, and
     * the one left standing has overtaken nothing.
     *
     * With [overtakingKept] off another move is kept only where it scored above the old best's score of the iteration
     * before, as until November 2026. Without either, the whole of the last iteration is thrown away, which on a clock
     * is most of the time the move was given.
     */
    fun worthKeeping(result: SearchResult, best: SearchResult): Boolean =
        result.score != -INFINITE &&
            (result.bestMove == best.bestMove ||
                (if (overtakingKept) result.aboveFloor else result.score > best.score))

    companion object {
        /**
         * How much of its soft limit a search uses, in hundredths, by how many iterations in a row its best move has
         * held: a good deal more straight after a change of mind, and less the longer the move has stood. The usual
         * shape, the first two as the SPSA run of October 2026 tuned them from 250 and 120, the first a point higher
         * since the second run, of November 2026. See [allowance].
         */
        private val STABILITY_PERCENT =
            intArrayOf(
                Tuning.STABILITY_PERCENT_0,
                Tuning.STABILITY_PERCENT_1,
                Tuning.STABILITY_PERCENT_2,
                Tuning.STABILITY_PERCENT_3,
                Tuning.STABILITY_PERCENT_4,
            )

        /**
         * How much of its soft limit a search uses, in hundredths, by how many iterations in a row its score has held
         * within [SCORE_STABILITY_MARGIN] of the one before: more while the score is swinging, since a position whose
         * worth keeps changing is one not yet understood, and less once it has settled. Calvin's figures, not yet
         * tuned here. See [allowance].
         */
        private val SCORE_STABILITY_PERCENT =
            intArrayOf(
                Tuning.SCORE_STABILITY_PERCENT_0,
                Tuning.SCORE_STABILITY_PERCENT_1,
                Tuning.SCORE_STABILITY_PERCENT_2,
                Tuning.SCORE_STABILITY_PERCENT_3,
                Tuning.SCORE_STABILITY_PERCENT_4,
            )

        /** How far a score may move from one iteration to the next and still count as holding. */
        val SCORE_STABILITY_MARGIN = Tuning.SCORE_STABILITY_MARGIN

        internal fun scoreStabilityPercent(scoreSteady: Int): Int =
            SCORE_STABILITY_PERCENT[scoreSteady.coerceAtMost(SCORE_STABILITY_PERCENT.size - 1)]

        /** Below this the iterations are too small for the shares of their nodes to say anything. */
        private val EFFORT_MIN_DEPTH = Tuning.EFFORT_MIN_DEPTH

        private val EFFORT_BASE = Tuning.EFFORT_BASE

        private val EFFORT_SLOPE = Tuning.EFFORT_SLOPE

        /**
         * How much of its soft limit a search uses, in hundredths, when [share] parts in [RootEffort.EFFORT_SCALE] of
         * the last iteration's nodes went into its best move.
         *
         * A search that spent nearly everything on one move found nothing to set beside it, and another iteration is
         * unlikely to: the move can be played early. One that kept spending on the others was being drawn to them,
         * which is what a position looks like shortly before the best move changes, and is worth more time. The line
         * is the usual one, with a slope chosen so that the time comes out as before for the five eighths of an
         * iteration that a best move takes here on average: seven tenths of it for a move that took nine tenths of the
         * nodes, and a quarter more for one that took two fifths. The SPSA run of October 2026 then raised the slope
         * from 115 to 129, which gives a move about an eighth more time at the average share, and the second, of
         * November 2026, to 135, about a twentieth more again, and the third, later that month, to 146, about a
         * twelfth more than that.
         */
        internal fun effortPercent(share: Int): Int =
            if (share == RootEffort.UNKNOWN_SHARE) 100
            else (EFFORT_BASE - share) * EFFORT_SLOPE / RootEffort.EFFORT_SCALE
    }
}
