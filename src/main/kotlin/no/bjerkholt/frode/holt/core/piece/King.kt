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

object King {
    val moves = BitboardArray(LongArray(64) { index -> createMoveMask(Square.Companion[index]).toLong() })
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

inline fun Square.kingMoves() = King.moves[index]

/**
 * The squares a pin runs along from this square, the king's, to [enemy]: everything between the two and the enemy's
 * own square, the king's left out. Empty where the two share no line, since nothing but a slider pins.
 */
inline fun Square.pinBetween(enemy: Square) = King.pinBetween[index * 64 + enemy.index]

/** The same for [enemy] given as the bitboard of its square. */
inline fun Square.pinBetween(enemy: Bitboard) = King.pinBetween[index * 64 + enemy.index]

/**
 * The squares a check runs along from [enemy] to this square, the king's: everything between the two, the king's own
 * square and the one behind it, which the king cannot step back to, and not the enemy's. Empty where the two share no
 * line.
 */
inline fun Square.checkBetween(enemy: Square) = King.checkBetween[index * 64 + enemy.index]

/** The same for [enemy] given as the bitboard of its square. */
inline fun Square.checkBetween(enemy: Bitboard) = King.checkBetween[index * 64 + enemy.index]
