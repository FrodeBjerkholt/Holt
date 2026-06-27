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
import no.bjerkholt.frode.holt.domain.index

object King {
    val moves = BitboardArray(LongArray(64) { index -> createMoveMask(Square[index]).toLong() })
    val moveCounts = IntArray(64) { index -> moves[index].countOneBits() }
    val pinBetween =
        BitboardArray(
            LongArray(64 * 64) { index -> createPinBetween(Square[index / 64], Square[index % 64]).toLong() }
        )
    val checkBetween: BitboardArray =
        BitboardArray(
            LongArray(64 * 64) { index -> createCheckBetween(Square[index / 64], Square[index % 64]).toLong() }
        )

    private fun createMoveMask(square: Square): Bitboard {
        return square.merge(
            Square::left,
            Square::leftUp,
            Square::up,
            Square::rightUp,
            Square::right,
            Square::rightDown,
            Square::down,
            Square::leftDown,
        )
    }

    private fun createPinBetween(king: Square, enemy: Square): Bitboard {
        val moveDirection: (Square) -> Square? = king.getMoveDirection(enemy) ?: return Bitboard.empty
        return king.traceUntilBlockerInclusive(moveDirection, enemy.bitboard)
    }

    private fun createCheckBetween(king: Square, enemy: Square): Bitboard {
        val moveDirection: (Square) -> Square? = enemy.getMoveDirection(king) ?: return Bitboard.empty
        val mask = enemy.traceUntilBlockerInclusive(moveDirection, king.bitboard)
        val behindKing = moveDirection(king)
        return if (behindKing != null) mask xor behindKing.bit else mask
    }
}

inline fun Square.countKingMoves() = King.moveCounts[ordinal]

inline fun Square.kingMoves() = King.moves[ordinal]

/// Path between King and Enemy including the Enemy. Zero if not a slider
inline fun Square.pinBetween(enemy: Square) = King.pinBetween[ordinal * 64 + enemy.ordinal]

/// Path between King and Enemy including the Enemy. Zero if not a slider
inline fun Square.pinBetween(enemy: Bit) = King.pinBetween[ordinal * 64 + enemy.index]

/// Path from Enemy to including King + square behind king + excluding enemy
inline fun Square.checkBetween(enemy: Square) = King.checkBetween[ordinal * 64 + enemy.ordinal]

/// Path from Enemy to including King + square behind king + excluding enemy
inline fun Square.checkBetween(enemy: Bit) = King.checkBetween[ordinal * 64 + enemy.index]
