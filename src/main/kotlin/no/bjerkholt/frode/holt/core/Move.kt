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
@file:Suppress("NOTHING_TO_INLINE", "OVERRIDE_BY_INLINE")

package no.bjerkholt.frode.holt.core

@JvmInline
value class MoveType(val mask: Int) : Comparable<MoveType> {

    override inline fun compareTo(other: MoveType): Int = mask.compareTo(other.mask)

    companion object {

        val NORMAL = MoveType(0)
        val PROMOTION = MoveType(1 shl 14)
        val EN_PASSANT = MoveType(2 shl 14)
        val CASTLING = MoveType(3 shl 14)

        inline operator fun get(mask: Int): MoveType = MoveType(mask and 0b111000000_00000000)
    }
}

/** Based on [Stockfish's Move type](https://github.com/official-stockfish/Stockfish/blob/master/src/types.h) */
@JvmInline
value class Move(val data: UShort) : Comparable<Move> {

    companion object {
        val NULL: Move = Move(65U)
        val NONE: Move = Move(0U)

        inline fun enPassant(from: Square, to: Square): Move =
            Move(((from.index shl 6) + to.index + MoveType.EN_PASSANT.mask).toUShort())

        inline fun castling(from: Square, to: Square): Move =
            Move(((from.index shl 6) + to.index + MoveType.CASTLING.mask).toUShort())

        inline fun from(from: Square): Move = Move(((from.index shl 6)).toUShort())

        fun parse(move: String): Move {
            val from = move.substring(0, 2)
            val to = move.substring(2, 4)

            if (move.length == 5) {
                return Move(Square[from], Square[to], PieceType.fromLetter(move[4]))
            }

            return Move(Square[from], Square[to])
        }
    }

    constructor(from: Square, to: Square) : this(((from.index shl 6) + to.index).toUShort())

    constructor(
        from: Square,
        to: Square,
        promoteTo: PieceType,
    ) : this(
        ((from.index shl 6) + to.index + ((promoteTo.index - PieceType.KNIGHT.index) shl 12) + MoveType.PROMOTION.mask)
            .toUShort()
    )

    inline val from: Square
        inline get() = Square[(data.toInt() ushr 6) and 63]

    inline val to: Square
        inline get() = Square[data.toInt() and 63]

    inline val promoteTo: PieceType
        inline get() = PieceType[(((data.toInt() ushr 12) and 3) + PieceType.KNIGHT.index)]

    inline val type: MoveType
        inline get() = MoveType[data.toInt()]

    /**
     * Whether a castling move goes to the king's side. A castling move is held as the king's square and the square of
     * the rook it castles with, so the rook standing to the right of the king, as white sees the board, is what tells
     * the two apart: in Chess960 the king and either rook may start anywhere on the back rank, and nothing else does.
     */
    inline val castlesKingSide: Boolean
        inline get() = to.index > from.index

    /**
     * Where the king lands when this castling move is made: g on its own rank to the king's side, c to the queen's.
     */
    inline val castlingKingDestination: Square
        inline get() = Square((from.index and 56) or (if (castlesKingSide) 6 else 2))

    /**
     * The square the piece that moves ends up on: [to], except for a castling move, whose king ends up on
     * [castlingKingDestination] and not on its rook. It is what the history tables and the check test want of a move,
     * and it keeps them keyed as they were before castling was held by its rook, so that nothing in the search changed
     * with it.
     */
    inline val landing: Square
        inline get() = if (type == MoveType.CASTLING) castlingKingDestination else to

    inline fun isOk(): Boolean = this != NULL && this != NONE

    inline fun withTo(to: Square): Move = Move((data.toInt() + to.index).toUShort())

    inline fun withPromoteToKnight(): Move = Move((data + 0b1000000_00000000U).toUShort())

    inline fun withPromoteToBishop(): Move = Move((data + 0b1010000_00000000U).toUShort())

    inline fun withPromoteToRook(): Move = Move((data + 0b1100000_00000000U).toUShort())

    inline fun withPromoteToQueen(): Move = Move((data + 0b1110000_00000000U).toUShort())

    /**
     * The move in the long algebraic notation the UCI protocol speaks: the square moved from, the square moved to, and
     * for a promotion the piece promoted to, in lower case.
     *
     * Castling is held as the king's square and its rook's, which is what Chess960 needs, and written as the two
     * squares the king uses, `e1g1` rather than `0-0`, since that is what the protocol expects of a move that is not
     * playing Chess960. When it is, `Uci` writes the rook's square instead, and [moveFor] reads either.
     */
    override fun toString(): String {
        return when (type) {
            MoveType.PROMOTION -> "${from}${to}${promoteTo.toString().lowercase()}"
            MoveType.CASTLING -> "${from}${castlingKingDestination}"
            else -> "${from}${to}"
        }
    }

    override fun compareTo(other: Move): Int {
        return toString().compareTo(other.toString())
    }
}
