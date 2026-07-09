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

object King {
    val moves = BitboardArray(LongArray(64) { index -> createMoveMask(Square.Companion[index]).toLong() })
    val moveCounts = IntArray(64) { index -> moves[index].countOneBits() }
    val pinBetween =
        BitboardArray(
            LongArray(64 * 64) { index ->
                createPinBetween(Square.Companion[index / 64], Square.Companion[index % 64]).toLong()
            }
        )
    val checkBetween: BitboardArray =
        BitboardArray(
            LongArray(64 * 64) { index ->
                createCheckBetween(Square.Companion[index / 64], Square.Companion[index % 64]).toLong()
            }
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
        val moveDirection: (Square) -> Square = king.getMoveDirection(enemy)
        if (moveDirection == Square::self) return Bitboard()
        return king.traceUntilBlockerInclusive(moveDirection, enemy.toBitboard())
    }

    private fun createCheckBetween(king: Square, enemy: Square): Bitboard {
        val moveDirection: (Square) -> Square = enemy.getMoveDirection(king)
        if (moveDirection == Square::self) return Bitboard()
        val mask = enemy.traceUntilBlockerInclusive(moveDirection, king.toBitboard())
        val behindKing = moveDirection(king)
        return if (behindKing != Square.NONE) mask xor behindKing.toBitboard() else mask
    }
}

inline fun Square.countKingMoves() = King.moveCounts[index]

inline fun Square.kingMoves() = King.moves[index]

/// Path between King and Enemy including the Enemy. Zero if not a slider
inline fun Square.pinBetween(enemy: Square) = King.pinBetween[index * 64 + enemy.index]

/// Path between King and Enemy including the Enemy. Zero if not a slider
inline fun Square.pinBetween(enemy: Bitboard) = King.pinBetween[index * 64 + enemy.index]

/// Path from Enemy to including King + square behind king + excluding enemy
inline fun Square.checkBetween(enemy: Square) = King.checkBetween[index * 64 + enemy.index]

/// Path from Enemy to including King + square behind king + excluding enemy
inline fun Square.checkBetween(enemy: Bitboard) = King.checkBetween[index * 64 + enemy.index]
