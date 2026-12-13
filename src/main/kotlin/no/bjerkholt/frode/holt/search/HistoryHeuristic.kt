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
import no.bjerkholt.frode.holt.core.Color
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.Move

/**
 * How much an occasion that is not a cutoff teaches a history table, in percent of what a cutoff at the same depth
 * teaches it.
 *
 * The search teaches its quiet tables at a cutoff, and on a few lesser occasions besides: a node that failed low says
 * the move that led to it was a good one, and a cutoff taken from the transposition table says its move still is. Each
 * of those counts at a weight of its own, which a tuning run may set. A type of its own rather than a number, so that
 * a weight cannot be handed to a table where a depth or a bonus was meant.
 */
@JvmInline
value class HistoryWeight(val percent: Int) {

    /**
     * [bonus] at this weight, and never past [HistoryHeuristic.MAX_SCORE]. A weight over a hundred percent, as a run
     * may set, carries a bonus already at the limit past it: an update would then move a score away from the limit
     * rather than towards it, and in a table of shorts carry it round to the other side of nought.
     */
    fun of(bonus: Int): Int = (bonus * percent / FULL_PERCENT).coerceAtMost(HistoryHeuristic.MAX_SCORE)

    companion object {
        /** What a weight is out of: at a hundred percent an occasion teaches what a cutoff does. */
        const val FULL_PERCENT = 100
    }
}

/**
 * Remembers which quiet moves have been working, so that a move that cut the search off elsewhere is tried early here
 * too. Unlike killers, which belong to one ply, this is worth sharing across the whole search.
 *
 * Entries are held per side and per from and to square. Scores settle towards [MAX_SCORE] rather than growing without
 * bound: each update moves an entry a fraction of the way towards the limit, so an entry that is already trusted gains
 * little from being right again, while one that has been wrong recovers quickly.
 *
 * [linear] says how far one cutoff moves a score. See [bonusFor].
 */
class HistoryHeuristic(private val linear: Boolean = true) {

    // Shorts, which MAX_SCORE keeps every score inside, take half the cache that ints would.
    private val entries = ShortArray(2 * 64 * 64)

    /** How much this move has been worth in the search so far, zero for a move that has not been tried. */
    fun score(color: Color, move: Move): Int = entries[indexOf(color, move)].toInt()

    /** Records that [move] caused a cutoff at [depth]. Deeper cutoffs say more, so they count for more. */
    fun reward(color: Color, move: Move, depth: Depth) = update(color, move, bonusFor(depth, linear))

    /** Records that [move] did well at [depth] on some lesser occasion than a cutoff, which counts at [weight]. */
    fun reward(color: Color, move: Move, depth: Depth, weight: HistoryWeight) =
        update(color, move, weight.of(bonusFor(depth, linear)))

    /**
     * Records that [move] was searched at [depth] without causing a cutoff.
     *
     * Without this the table saturates: every quiet move drifts upwards and the ordering stops saying anything.
     */
    fun penalize(color: Color, move: Move, depth: Depth) = update(color, move, -bonusFor(depth, linear))

    /**
     * Moves the score of [move] by [bonus] as a cutoff moves it by its own, for an occasion whose bonus is not worked
     * out from a depth. A bonus is kept within [MAX_SCORE] either way, past which an update would carry the score away
     * from the limit rather than towards it.
     */
    fun adjust(color: Color, move: Move, bonus: Int) = update(color, move, bonus.coerceIn(-MAX_SCORE, MAX_SCORE))

    fun clear() = entries.fill(0)

    private fun update(color: Color, move: Move, bonus: Int) {
        val index = indexOf(color, move)
        settle(entries, index, bonus)
    }

    private fun indexOf(color: Color, move: Move): Int =
        (color.index shl 12) or (move.from.index shl 6) or move.landing.index

    companion object {
        /**
         * Chosen so that scores stay well inside the band the move picker reserves for quiet moves, and inside the
         * [Short] every history table holds them in, as long as no bonus is larger: [bonusFor], [HistoryWeight.of] and
         * [adjust] each see to that, and a tunable bonus cap must stay below it.
         */
        const val MAX_SCORE = 1 shl 14

        /** How far a cutoff moves a score for every ply of depth it was found at. */
        val BONUS_PER_PLY = Tuning.HISTORY_BONUS_PER_PLY

        /** The most one cutoff moves a score, however deep. */
        val BONUS_CAP = Tuning.HISTORY_BONUS_CAP

        /**
         * How far a cutoff at [depth] moves a score. Deeper cutoffs say more, so they count for more.
         *
         * [BONUS_PER_PLY] for every ply up to [BONUS_CAP], or the square of the depth as it was before. The square
         * hardly moved a table at all: a cutoff at depth four was worth 16 of the 16,384 a score can reach, so a move
         * had to cut off hundreds of times before its score said anything, and the reductions, which take a ply off
         * for a whole table's worth of history, never heard from it. Calvin and Stockfish both move a score by a fixed
         * amount a ply, capped, and so lets a table fill in a few dozen cutoffs.
         */
        fun bonusFor(depth: Depth, linear: Boolean = true): Int =
            if (linear) (depth.plies * BONUS_PER_PLY).coerceIn(0, BONUS_CAP)
            else (depth.plies * depth.plies).coerceIn(0, MAX_SCORE)

        /**
         * Moves the score at [index] of [entries] by [bonus], less as much of the score as [bonus] is of [MAX_SCORE],
         * which every history table does alike: a score settles towards the limit rather than passing it, and so stays
         * inside its [Short] while no bonus is larger.
         */
        @Suppress("NOTHING_TO_INLINE")
        inline fun settle(entries: ShortArray, index: Int, bonus: Int) {
            val entry = entries[index].toInt()

            entries[index] = (entry + bonus - entry * abs(bonus) / MAX_SCORE).toShort()
        }
    }
}
