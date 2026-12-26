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

import no.bjerkholt.frode.holt.core.MinorKey
import no.bjerkholt.frode.holt.core.NonPawnKey
import no.bjerkholt.frode.holt.core.PawnKey

/**
 * What a [CorrectionHistory] files a position under: something it has in common with others whose evaluation is out
 * the same way, a key for some of its pieces or the moves that led to it.
 */
@JvmInline
internal value class CorrectionKey private constructor(private val key: Long) {

    /** Whether there is nothing to file the position under: [NONE]. */
    val isNone: Boolean
        get() = key == NO_KEY

    /** The slot this key is filed in, out of [slots], a power of two. */
    fun slot(slots: Int): Int = key.toInt() and (slots - 1)

    companion object {
        private const val NO_KEY = -1L

        /** The golden ratio's 64-bit multiplier, which spreads a pair of moves over the bits. */
        private const val PAIR_MIXER = -0x61c8864680b583ebL

        /** No key: the position has not the moves above it that it would be filed under. */
        val NONE: CorrectionKey
            get() = CorrectionKey(NO_KEY)

        fun of(pawns: PawnKey): CorrectionKey = CorrectionKey(pawns.key)

        fun of(minors: MinorKey): CorrectionKey = CorrectionKey(minors.key)

        fun of(nonPawns: NonPawnKey): CorrectionKey = CorrectionKey(nonPawns.key)

        /** The key of the move that led to a position, or [NONE] where [latest] is missing. */
        fun of(latest: MoveContext): CorrectionKey = if (latest.isNone) NONE else CorrectionKey(latest.index.toLong())

        /**
         * The key of the move that led to a position together with the one [before] it, or [NONE] where either is
         * missing.
         *
         * There are some six hundred thousand pairs and a table has sixteen thousand slots a side, so the pair is
         * mixed by a multiplication and the high half kept, to spread the pairs a search meets over the slots rather
         * than have the low bits of one move decide where they all go.
         */
        fun of(latest: MoveContext, before: MoveContext): CorrectionKey {
            if (latest.isNone || before.isNone) return NONE

            return CorrectionKey(((before.index * MoveContext.COUNT + latest.index).toLong() * PAIR_MIXER) ushr 32)
        }
    }
}
