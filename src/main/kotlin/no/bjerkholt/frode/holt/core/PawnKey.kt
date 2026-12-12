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

package no.bjerkholt.frode.holt.core

/**
 * A key for the pawns alone, ignoring every other piece on the board.
 *
 * The point of it is that pawns hardly ever move. A search will pass through millions of positions sharing one pawn
 * structure, and anything worked out from the pawns alone is the same in all of them, so it is worth working out once
 * and looking up thereafter: the search's pawn history and its pawn correction table are filed under it.
 *
 * Built from the same random numbers the full position key uses, with every square of every piece that is not a pawn
 * set to nought. That is what lets the board keep this up to date with an exclusive or and no question asked: a knight
 * arriving toggles nothing, because toggling nothing is what its entry says.
 */
@JvmInline
value class PawnKey(val key: Long = 0L) {

    /** This key with [piece] on [square] come or gone, which is the same thing to an exclusive or. */
    fun toggle(piece: Piece, square: Square): PawnKey = PawnKey(key xor RANDOM[piece.index * 64 + square.index])

    companion object {
        private val RANDOM =
            LongArray(768) { index ->
                // Piece indices nought and one are the black and the white pawn. See DefaultBoard.
                if (index / 64 <= 1) Polyglot.RANDOM_PIECE[index] else 0L
            }
    }
}

/**
 * A key for the pieces of one colour that are not pawns, kept the way [PawnKey] is and from the same random numbers,
 * so that what the search learns about an evaluation can be filed under what a side has besides its pawns. See
 * `CorrectionHistory`.
 */
@JvmInline
value class NonPawnKey(val key: Long = 0L) {

    /** This key with [piece] on [square] come or gone, which is the same thing to an exclusive or. */
    fun toggle(piece: Piece, square: Square): NonPawnKey = NonPawnKey(key xor RANDOM[piece.index * 64 + square.index])

    companion object {
        private val RANDOM = LongArray(768) { index -> if (index / 64 >= 2) Polyglot.RANDOM_PIECE[index] else 0L }
    }
}

/**
 * A key for the knights, the bishops and the kings of both colours, kept the way [PawnKey] is and from the same random
 * numbers, so that what the search learns about an evaluation can be filed under where the minor pieces stand and whom
 * they stand around. The kings are in it as they are in Stockfish's minor-piece key: a knight on f5 is a different
 * piece with the enemy king on g8 than with it on c8. See `CorrectionHistory`.
 */
@JvmInline
value class MinorKey(val key: Long = 0L) {

    /** This key with [piece] on [square] come or gone, which is the same thing to an exclusive or. */
    fun toggle(piece: Piece, square: Square): MinorKey = MinorKey(key xor RANDOM[piece.index * 64 + square.index])

    companion object {
        private val RANDOM =
            LongArray(768) { index ->
                val type = PieceType[index / 128]
                if (type == PieceType.KNIGHT || type == PieceType.BISHOP || type == PieceType.KING) {
                    Polyglot.RANDOM_PIECE[index]
                } else 0L
            }
    }
}
