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

import kotlin.math.abs

/**
 * What a move does beyond moving a piece: nothing, promote, take en passant or castle. It is held as the two bits of
 * the move that say so, see [Move].
 */
@JvmInline
value class MoveType(val mask: Int) : Comparable<MoveType> {

    override inline fun compareTo(other: MoveType): Int = mask.compareTo(other.mask)

    companion object {

        val NORMAL = MoveType(0)
        val PROMOTION = MoveType(1 shl Move.TYPE_SHIFT)
        val EN_PASSANT = MoveType(2 shl Move.TYPE_SHIFT)
        val CASTLING = MoveType(3 shl Move.TYPE_SHIFT)

        /** The type of the move whose bits are [mask], with its squares and promotion masked away. */
        inline operator fun get(mask: Int): MoveType = MoveType(mask and Move.TYPE_MASK)
    }
}

/** Based on [Stockfish's Move type](https://github.com/official-stockfish/Stockfish/blob/master/src/types.h) */
@JvmInline
value class Move(val data: UShort) {

    companion object {
        // The sixteen bits are laid out as Stockfish lays them: 0-5 the square moved to, 6-11 the
        // square moved from, 12-13 the piece promoted to counted from the knight, 14-15 the type.
        const val SQUARE_MASK = 0b111111
        const val FROM_SHIFT = 6
        const val PROMOTION_SHIFT = 12
        const val PROMOTION_MASK = 0b11
        const val TYPE_SHIFT = 14
        const val TYPE_MASK = 0b11 shl TYPE_SHIFT

        /**
         * No move at all, a1 to a1. No move goes from a square to itself, so nothing on the board is mistaken for it.
         * It is what a pass is written down as, see Position.makeNull.
         */
        val NONE: Move = Move(0U)

        inline fun enPassant(from: Square, to: Square): Move =
            Move(((from.index shl FROM_SHIFT) + to.index + MoveType.EN_PASSANT.mask).toUShort())

        inline fun castling(from: Square, to: Square): Move =
            Move(((from.index shl FROM_SHIFT) + to.index + MoveType.CASTLING.mask).toUShort())

        /** A move with only the square it goes from, for [withTo] to finish. */
        inline fun from(from: Square): Move = Move((from.index shl FROM_SHIFT).toUShort())

        fun parse(move: String): Move {
            val from = move.substring(0, 2)
            val to = move.substring(2, 4)

            if (move.length == 5) {
                return Move(Square[from], Square[to], PieceType.fromLetter(move[4]))
            }

            return Move(Square[from], Square[to])
        }
    }

    constructor(from: Square, to: Square) : this(((from.index shl FROM_SHIFT) + to.index).toUShort())

    constructor(from: Square, to: Square, promoteTo: PieceType) : this(Move(from, to).promotingTo(promoteTo).data)

    inline val from: Square
        inline get() = Square[(data.toInt() ushr FROM_SHIFT) and SQUARE_MASK]

    inline val to: Square
        inline get() = Square[data.toInt() and SQUARE_MASK]

    inline val promoteTo: PieceType
        inline get() = PieceType[((data.toInt() ushr PROMOTION_SHIFT) and PROMOTION_MASK) + PieceType.KNIGHT.index]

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

    inline fun withTo(to: Square): Move = Move((data.toInt() + to.index).toUShort())

    /**
     * This move made a promotion to [piece], held as how far above the knight the piece is, the knight being the least
     * a pawn may become. The generator makes the four promotions of a pawn from one move this way.
     */
    inline fun promotingTo(piece: PieceType): Move =
        Move(
            (data.toInt() + ((piece.index - PieceType.KNIGHT.index) shl PROMOTION_SHIFT) + MoveType.PROMOTION.mask)
                .toUShort()
        )

    /**
     * The move in the long algebraic notation the UCI protocol speaks: the square moved from, the square moved to, and
     * for a promotion the piece promoted to, in lower case.
     *
     * Castling is held as the king's square and its rook's, which is what Chess960 needs, and written as the two
     * squares the king uses, `e1g1` rather than `0-0`, since that is what the protocol expects of a move that is not
     * playing Chess960. When it is, `Uci` writes the rook's square instead, and [moveFor] reads either.
     *
     * The king's two squares name the castling only where the king goes further than a step, as in every castling of
     * the ordinary game. A Chess960 position set up while the GUI is not playing Chess960 can have the king castle
     * from g1 or c1, where it stays, which would be written `g1g1` and read as no move at all, or from the square
     * beside, where the king's two squares are also its plain step. Those are written as the king onto its rook, the
     * one name left that is the castling's alone.
     */
    override fun toString(): String {
        return when (type) {
            MoveType.PROMOTION -> "${from}${to}${promoteTo.toString().lowercase()}"
            MoveType.CASTLING -> if (kingStepsFurther) "${from}${castlingKingDestination}" else "${from}${to}"
            else -> "${from}${to}"
        }
    }

    /** Whether a castling move takes the king more than a step along its rank. See [toString]. */
    private val kingStepsFurther: Boolean
        get() = abs((from.index and 7) - (castlingKingDestination.index and 7)) > 1
}
