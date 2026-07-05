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
@file:Suppress("NOTHING_TO_INLINE")

package no.bjerkholt.frode.holt.piece

import no.bjerkholt.frode.holt.Bitboard
import no.bjerkholt.frode.holt.BitboardArray
import no.bjerkholt.frode.holt.Square
import no.bjerkholt.frode.holt.index

object Knight {
    val moves = BitboardArray(LongArray(64) { index -> createMoveMask(Square.Companion[index]).toLong() })
    val moveCounts = IntArray(64) { index -> moves[index].countOneBits() }

    private fun createMoveMask(square: Square): Bitboard {
        return square.merge(
            { p -> p.move(2, 1) },
            { p -> p.move(2, -1) },
            { p -> p.move(1, -2) },
            { p -> p.move(-1, -2) },
            { p -> p.move(-2, -1) },
            { p -> p.move(-2, 1) },
            { p -> p.move(-1, 2) },
            { p -> p.move(1, 2) },
        )
    }
}

inline fun Square.countKnightMoves() = Knight.moveCounts[ordinal]

inline fun Bitboard.knightMoves() = Knight.moves[index]

inline fun Square.knightMoves() = Knight.moves[ordinal]
