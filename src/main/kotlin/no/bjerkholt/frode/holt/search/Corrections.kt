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
        var total = pawnCorrections.correction(color, CorrectionKey.of(position.pawnKey), CORRECTION_PAWN_WEIGHT)

        if (minorCorrection) {
            total += minorCorrections.correction(color, CorrectionKey.of(position.minorKey), CORRECTION_MINOR_WEIGHT)
        }

        if (nonPawnCorrection) {
            total +=
                whiteNonPawnCorrections.correction(
                    color,
                    CorrectionKey.of(position.whiteNonPawnKey),
                    CORRECTION_NON_PAWN_WEIGHT,
                )
            total +=
                blackNonPawnCorrections.correction(
                    color,
                    CorrectionKey.of(position.blackNonPawnKey),
                    CORRECTION_NON_PAWN_WEIGHT,
                )
        }

        if (continuationCorrection) {
            val key = latestMoveKey(ply)
            if (!key.isNone) total += continuationCorrections.correction(color, key, CORRECTION_CONTINUATION_WEIGHT)
        }

        if (continuation2Correction) {
            val key = latestMovesKey(ply)
            if (!key.isNone) total += continuation2Corrections.correction(color, key, CORRECTION_CONTINUATION_2_WEIGHT)
        }

        return total
    }

    /** Teaches every correction table kept what the node at [ply.index] found the evaluation to be out by. */
    fun learn(ply: Ply, depth: Depth, difference: Int) {
        val color = position.colorToMove
        pawnCorrections.update(color, CorrectionKey.of(position.pawnKey), depth, difference)

        if (minorCorrection) minorCorrections.update(color, CorrectionKey.of(position.minorKey), depth, difference)

        if (nonPawnCorrection) {
            whiteNonPawnCorrections.update(color, CorrectionKey.of(position.whiteNonPawnKey), depth, difference)
            blackNonPawnCorrections.update(color, CorrectionKey.of(position.blackNonPawnKey), depth, difference)
        }

        if (continuationCorrection) {
            val key = latestMoveKey(ply)
            if (!key.isNone) continuationCorrections.update(color, key, depth, difference)
        }

        if (continuation2Correction) {
            val key = latestMovesKey(ply)
            if (!key.isNone) continuation2Corrections.update(color, key, depth, difference)
        }
    }

    /** The key of the move just played above the node at [ply.index], or none at the root and below a null move. */
    private fun latestMoveKey(ply: Ply): CorrectionKey = CorrectionKey.of(path.earlier(ply, 1))

    /**
     * The key of the move just played above the node at [ply.index] together with the move before it, or none where
     * either is missing: at the root and the ply below it, and below a null move.
     */
    private fun latestMovesKey(ply: Ply): CorrectionKey = CorrectionKey.of(path.earlier(ply, 1), path.earlier(ply, 2))

    companion object {
        /** What each correction table is read at, out of [CorrectionHistory.UNIT_WEIGHT]. See [at]. */
        val CORRECTION_PAWN_WEIGHT = Tuning.CORRECTION_PAWN_WEIGHT
        val CORRECTION_MINOR_WEIGHT = Tuning.CORRECTION_MINOR_WEIGHT
        val CORRECTION_NON_PAWN_WEIGHT = Tuning.CORRECTION_NON_PAWN_WEIGHT
        val CORRECTION_CONTINUATION_WEIGHT = Tuning.CORRECTION_CONTINUATION_WEIGHT
        val CORRECTION_CONTINUATION_2_WEIGHT = Tuning.CORRECTION_CONTINUATION_2_WEIGHT
    }
}
