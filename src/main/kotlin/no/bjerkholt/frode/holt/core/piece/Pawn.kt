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

package no.bjerkholt.frode.holt.core.piece

import no.bjerkholt.frode.holt.core.Bitboard
import no.bjerkholt.frode.holt.core.BitboardArray
import no.bjerkholt.frode.holt.core.Square

object Pawn {
    val whiteAttacks = BitboardArray(LongArray(64) { index -> createWhiteAttacks(Square[index]).toLong() })
    val blackAttacks = BitboardArray(LongArray(64) { index -> createBlackAttacks(Square[index]).toLong() })

    private fun createWhiteAttacks(square: Square): Bitboard {
        return square.merge(Square::leftUp, Square::rightUp)
    }

    private fun createBlackAttacks(square: Square): Bitboard {
        return square.merge(Square::leftDown, Square::rightDown)
    }
}

inline fun Square.whitePawnAttacks() = Pawn.whiteAttacks[index]

inline fun Square.blackPawnAttacks() = Pawn.blackAttacks[index]
