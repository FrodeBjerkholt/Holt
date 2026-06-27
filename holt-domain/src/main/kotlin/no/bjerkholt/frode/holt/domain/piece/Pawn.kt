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
package no.bjerkholt.frode.holt.domain.piece

import no.bjerkholt.frode.holt.domain.*

object Pawn {
    val whiteMoves = BitboardArray(LongArray(64) { index -> createWhiteMoves(Square[index]).toLong() })
    val blackMoves = BitboardArray(LongArray(64) { index -> createBlackMoves(Square[index]).toLong() })
    val whiteAttacks = BitboardArray(LongArray(64) { index -> createWhiteAttacks(Square[index]).toLong() })
    val blackAttacks = BitboardArray(LongArray(64) { index -> createBlackAttacks(Square[index]).toLong() })
    val whiteMoveCounts = IntArray(64) { index -> whiteMoves[index].countOneBits() }
    val blackMoveCounts = IntArray(64) { index -> blackMoves[index].countOneBits() }

    private fun createWhiteMoves(square: Square): Bitboard {
        return if (square.rank == Rank.TWO)
            square.merge(Square::leftUp, Square::up, Square::rightUp, { sq: Square -> sq.moveUp(2) })
        else square.merge(Square::leftUp, Square::up, Square::rightUp)
    }

    private fun createBlackMoves(square: Square): Bitboard {
        return if (square.rank == Rank.SEVEN)
            square.merge(Square::leftDown, Square::down, Square::rightDown, { sq: Square -> sq.moveDown(2) })
        else square.merge(Square::leftDown, Square::down, Square::rightDown)
    }

    private fun createWhiteAttacks(square: Square): Bitboard {
        return square.merge(Square::leftUp, Square::rightUp)
    }

    private fun createBlackAttacks(square: Square): Bitboard {
        return square.merge(Square::leftDown, Square::rightDown)
    }
}

inline fun Square.countPawns(colorToMove: Color) =
    if (colorToMove == Color.WHITE) countWhitePawnMoves() else countBlackPawnMoves()

inline fun Square.countWhitePawnMoves() = Pawn.whiteMoveCounts[ordinal]

inline fun Square.countBlackPawnMoves() = Pawn.blackMoveCounts[ordinal]

inline fun Square.pawnMoves(colorToMove: Color) =
    if (colorToMove == Color.WHITE) whitePawnMoves() else blackPawnMoves()

inline fun Square.whitePawnMoves() = Pawn.whiteMoves[ordinal]

inline fun Square.blackPawnMoves() = Pawn.blackMoves[ordinal]

inline fun Square.pawnAttacks(colorToMove: Color) =
    if (colorToMove == Color.WHITE) whitePawnAttacks() else blackPawnAttacks()

inline fun Square.whitePawnAttacks() = Pawn.whiteAttacks[ordinal]

inline fun Square.blackPawnAttacks() = Pawn.blackAttacks[ordinal]
