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
package no.bjerkholt.frode.holt

import kotlin.math.abs

/**
 * Remembers which quiet moves have been working, so that a move that cut the search off elsewhere is tried early here
 * too. Unlike killers, which belong to one ply, this is worth sharing across the whole search.
 *
 * Entries are held per side and per from and to square. Scores settle towards [MAX_SCORE] rather than growing without
 * bound: each update moves an entry a fraction of the way towards the limit, so an entry that is already trusted gains
 * little from being right again, while one that has been wrong recovers quickly.
 */
class HistoryHeuristic {

    private val entries = IntArray(2 * 64 * 64)

    /** How much this move has been worth in the search so far, zero for a move that has not been tried. */
    fun score(color: Color, move: Move): Int = entries[indexOf(color, move)]

    /** Records that [move] caused a cutoff at [depth]. Deeper cutoffs say more, so they count for more. */
    fun reward(color: Color, move: Move, depth: Int) = update(color, move, bonusFor(depth))

    /**
     * Records that [move] was searched at [depth] without causing a cutoff.
     *
     * Without this the table saturates: every quiet move drifts upwards and the ordering stops saying anything.
     */
    fun penalize(color: Color, move: Move, depth: Int) = update(color, move, -bonusFor(depth))

    fun clear() = entries.fill(0)

    private fun update(color: Color, move: Move, bonus: Int) {
        val index = indexOf(color, move)
        entries[index] += bonus - entries[index] * abs(bonus) / MAX_SCORE
    }

    private fun indexOf(color: Color, move: Move): Int =
        (color.index shl 12) or (move.from.index shl 6) or move.landing.index

    companion object {
        /** Chosen so that scores stay well inside the band the move picker reserves for quiet moves. */
        const val MAX_SCORE = 1 shl 14

        /** How far a cutoff at [depth] moves a score. Deeper cutoffs say more, so they count for more. */
        fun bonusFor(depth: Int): Int = (depth * depth).coerceIn(0, MAX_SCORE)
    }
}
