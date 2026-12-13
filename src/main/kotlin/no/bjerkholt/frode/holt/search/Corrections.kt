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

import no.bjerkholt.frode.holt.core.Chess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.Ply

/**
 * What a [Search] has learnt its evaluation to be out by, in the tables it keeps by what the positions have in common.
 * See [CorrectionHistory].
 */
internal class Corrections(options: SearchOptions, private val position: Chess, private val path: Path) {

    private val correctionHistory = options.correctionHistory
    private val nonPawnCorrection = options.nonPawnCorrection
    private val continuationCorrection = options.continuationCorrection
    private val minorCorrection = options.minorCorrection
    private val continuation2Correction = options.continuation2Correction

    private val pawnCorrections = CorrectionHistory()
    private val whiteNonPawnCorrections = CorrectionHistory()
    private val blackNonPawnCorrections = CorrectionHistory()
    private val continuationCorrections = CorrectionHistory()
    private val minorCorrections = CorrectionHistory()
    private val continuation2Corrections = CorrectionHistory()

    /**
     * What the search has learnt the evaluation to be out by in positions like this one, added up over the tables it
     * keeps, each at its weight: by the pawns, by the minor pieces and the kings, by what each side has besides its
     * pawns, by the move just played at [ply.index], and by that move together with the one before it.
     *
     * The quiescence search reads this too, so the moves above a node it reaches must be the moves of its own line,
     * which is what [SearchOptions.quiescenceContext] sees to for both continuation tables.
     */
    fun at(ply: Ply): Int {
        if (!correctionHistory) return 0

        val color = position.colorToMove
        var total = pawnCorrections.correction(color, position.pawnKey.key, CORRECTION_PAWN_WEIGHT)

        if (minorCorrection) {
            total += minorCorrections.correction(color, position.minorKey.key, CORRECTION_MINOR_WEIGHT)
        }

        if (nonPawnCorrection) {
            total +=
                whiteNonPawnCorrections.correction(color, position.whiteNonPawnKey.key, CORRECTION_NON_PAWN_WEIGHT)
            total +=
                blackNonPawnCorrections.correction(color, position.blackNonPawnKey.key, CORRECTION_NON_PAWN_WEIGHT)
        }

        if (continuationCorrection) {
            val previous = path.earlier(ply, 1)
            if (!previous.isNone) {
                total +=
                    continuationCorrections.correction(color, previous.index.toLong(), CORRECTION_CONTINUATION_WEIGHT)
            }
        }

        if (continuation2Correction) {
            val pair = continuationPairAt(ply)
            if (pair != NO_PAIR) {
                total += continuation2Corrections.correction(color, pair, CORRECTION_CONTINUATION_2_WEIGHT)
            }
        }

        return total
    }

    /** Teaches every correction table kept what the node at [ply.index] found the evaluation to be out by. */
    fun learn(ply: Ply, depth: Depth, difference: Int) {
        val color = position.colorToMove
        pawnCorrections.update(color, position.pawnKey.key, depth, difference)

        if (minorCorrection) minorCorrections.update(color, position.minorKey.key, depth, difference)

        if (nonPawnCorrection) {
            whiteNonPawnCorrections.update(color, position.whiteNonPawnKey.key, depth, difference)
            blackNonPawnCorrections.update(color, position.blackNonPawnKey.key, depth, difference)
        }

        if (continuationCorrection) {
            val previous = path.earlier(ply, 1)
            if (!previous.isNone) continuationCorrections.update(color, previous.index.toLong(), depth, difference)
        }

        if (continuation2Correction) {
            val pair = continuationPairAt(ply)
            if (pair != NO_PAIR) continuation2Corrections.update(color, pair, depth, difference)
        }
    }

    /**
     * The key of the move just played above the node at [ply.index] together with the move before it, or [NO_PAIR]
     * where either is missing: at the root and the ply below it, and below a null move.
     *
     * There are some six hundred thousand pairs and a table has sixteen thousand slots a side, so the pair is mixed by
     * a multiplication and the high half kept, to spread the pairs a search meets over the slots rather than have the
     * low bits of one move decide where they all go.
     */
    private fun continuationPairAt(ply: Ply): Long {
        val latest = path.earlier(ply, 1)
        val before = path.earlier(ply, 2)
        if (latest.isNone || before.isNone) return NO_PAIR

        return ((before.index * MoveContext.COUNT + latest.index).toLong() * PAIR_MIXER) ushr 32
    }

    companion object {
        /** What each correction table is read at, out of [CorrectionHistory.UNIT_WEIGHT]. See [at]. */
        val CORRECTION_PAWN_WEIGHT = Tuning.CORRECTION_PAWN_WEIGHT
        val CORRECTION_MINOR_WEIGHT = Tuning.CORRECTION_MINOR_WEIGHT
        val CORRECTION_NON_PAWN_WEIGHT = Tuning.CORRECTION_NON_PAWN_WEIGHT
        val CORRECTION_CONTINUATION_WEIGHT = Tuning.CORRECTION_CONTINUATION_WEIGHT
        val CORRECTION_CONTINUATION_2_WEIGHT = Tuning.CORRECTION_CONTINUATION_2_WEIGHT

        /** What [continuationPairAt] answers where there are not two moves above the node. */
        private const val NO_PAIR = -1L

        /** The golden ratio's 64-bit multiplier, which spreads a pair of moves over the bits. */
        private const val PAIR_MIXER = -0x61c8864680b583ebL
    }
}
