/*
* This file is part of Holt, a UCI chess engine written in Kotlin.
*
* Copyright (c) 2026-2026. Frode Bjerkholt <frode.bjerkholt@gmail.com>.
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
* along with this program. If not, see <https://www.gnu.org/licenses/>.
*/
package no.bjerkholt.frode.holt.search

import no.bjerkholt.frode.holt.core.Color
import no.bjerkholt.frode.holt.core.Depth

/**
 * What the search has learnt about how far out the evaluation is, filed under a key the caller chooses: [Search] keeps
 * one of these by pawn structure, one by the minor pieces and the kings, one by what each side has besides its pawns,
 * one by the move just played, and one by that move together with the move before it.
 *
 * The evaluation judges a position without looking ahead, and the search then looks ahead and finds what it came to.
 * Where the two disagree the same way time after time in positions that share a key, that is something the evaluation
 * misjudges, and the difference is worth remembering: added to the evaluation the next time, it gives every shortcut
 * that takes the evaluation's word something nearer the truth to go on.
 *
 * Kept for each side to move as a running average of the difference, in [GRAIN]ths of a centipawn, in which a deeper
 * search counts for more. Two keys may share a slot and nothing checks, since the worst a stranger's average does is
 * move an evaluation by [LIMIT] centipawns. Every search thread has a table of its own.
 *
 * Each table is read at a weight of its own, out of [UNIT_WEIGHT], since some keys say more about the evaluation than
 * others; Stockfish weighs its tables so. Every table learns the whole difference, and the weight is applied as the
 * average is read, so that a table read at the unit weight gives exactly what it gave before tables had weights.
 */
internal class CorrectionHistory {

    private val entries = ShortArray(2 * SIZE)

    /**
     * What to add to the evaluation of a position filed under [key] with [color] to move, in centipawns, with the
     * average taken at [weight] out of [UNIT_WEIGHT].
     *
     * One division by the grain and the unit together, not two, so that at the unit weight this is the average divided
     * by the grain and rounded the same way, to the bit.
     */
    fun correction(color: Color, key: CorrectionKey, weight: Int): Int =
        entries[indexOf(color, key)] * weight / (GRAIN * UNIT_WEIGHT)

    /**
     * Takes note that a search to [depth] found a position filed under [key] with [color] to move to be worth
     * [difference] centipawns more than it had been taken for.
     */
    fun update(color: Color, key: CorrectionKey, depth: Depth, difference: Int) {
        val index = indexOf(color, key)
        val weight = weightOf(depth)
        val target = difference.coerceIn(-MAX_DIFFERENCE, MAX_DIFFERENCE) * GRAIN
        val average = (entries[index] * (WEIGHT_SCALE - weight) + target * weight) / WEIGHT_SCALE

        entries[index] = average.coerceIn(-LIMIT * GRAIN, LIMIT * GRAIN).toShort()
    }

    fun clear() = entries.fill(0)

    private fun indexOf(color: Color, key: CorrectionKey): Int = color.index * SIZE + key.slot(SIZE)

    companion object {
        /** The most the evaluation is ever moved, in centipawns either way. */
        val LIMIT = Tuning.CORRECTION_LIMIT

        /** Parts of a centipawn the average is kept in, so that small differences are not rounded away. */
        const val GRAIN = 256

        /** The weight a table is read at to take its average as it stands. See [correction]. */
        const val UNIT_WEIGHT = 128

        /** Keys told apart for each side to move, a power of two. */
        private const val SIZE = 1 shl 14

        private const val WEIGHT_SCALE = 256

        private val MAX_WEIGHT = Tuning.CORRECTION_MAX_WEIGHT

        /** Past this a difference says the position was tactical rather than that it was misjudged. */
        private val MAX_DIFFERENCE = Tuning.CORRECTION_MAX_DIFFERENCE

        /**
         * What the square of the depth is scaled by, in sixteenths, so that a run can flatten or steepen the curve.
         */
        private val WEIGHT_CURVE = Tuning.CORRECTION_WEIGHT_SCALE

        /**
         * How much of the average a search to [depth] replaces, out of [WEIGHT_SCALE]: the square of the depth,
         * scaled.
         */
        fun weightOf(depth: Depth): Int =
            ((depth.plies + 1) * (depth.plies + 1) * WEIGHT_CURVE / 16).coerceAtMost(MAX_WEIGHT)
    }
}
