/*
                                * This file is part of Holt, an UCI chess engine written in Kotlin.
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
                                * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
                                * GNU General Public License for more details.
                                *
                                * You should have received a copy of the GNU General Public License
                                * along with this program.  If not, see <https://www.gnu.org/licenses/>.
                                */
@file:Suppress("NOTHING_TO_INLINE")

package no.bjerkholt.frode.holt.domain.piece

import no.bjerkholt.frode.holt.domain.Bit
import no.bjerkholt.frode.holt.domain.Bitboard
import no.bjerkholt.frode.holt.domain.BitboardArray
import no.bjerkholt.frode.holt.domain.Square

object Queen {
    val moves = BitboardArray(LongArray(64) { index -> createMoveMask(Square[index]).toLong() })
    val moveCounts = IntArray(64) { index -> moves[index].countOneBits() }

    private fun createMoveMask(square: Square): Bitboard {
        return (square.trace(Square::up) or
            square.trace(Square::rightUp) or
            square.trace(Square::right) or
            square.trace(Square::rightDown) or
            square.trace(Square::down) or
            square.trace(Square::leftDown) or
            square.trace(Square::left) or
            square.trace(Square::leftUp))
    }
}

inline fun Square.countQueenMoves(): Int = Queen.moveCounts[ordinal]

inline fun Square.queenMoves(): Bitboard = Queen.moves[ordinal]

inline fun Bit.queenAttacks(blockers: Bitboard): Bitboard = rookAttacks(blockers) or bishopAttacks(blockers)

inline fun Square.queenAttacks(blockers: Bitboard): Bitboard = rookAttacks(blockers) or bishopAttacks(blockers)
