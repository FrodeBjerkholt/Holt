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
package no.bjerkholt.frode.holt.domain

enum class MoveType {

    NORMAL,
    PROMOTION,
    EN_PASSANT,
    CASTLING;

    val mask: Int = ordinal shl 14

    companion object {
        val all = Square.entries.toTypedArray()
    }
}

/** Based on [Stockfish's Move type](https://github.com/official-stockfish/Stockfish/blob/master/src/types.h) */
@JvmInline
value class Move(val data: UShort) : Comparable<Move> {

    companion object {
        val NULL: Move = Move(65U)
        val NONE: Move = Move(0U)

        fun enPassant(from: Int, to: Int): Move = Move(((from shl 6) + to + MoveType.EN_PASSANT.mask).toUShort())

        fun enPassant(from: Square, to: Square): Move = enPassant(from.ordinal, to.ordinal)

        fun castling(from: Int, to: Int): Move = Move(((from shl 6) + to + MoveType.CASTLING.mask).toUShort())

        fun castling(from: Square, to: Square): Move = castling(from.ordinal, to.ordinal)
    }

    constructor(from: Int, to: Int) : this(((from shl 6) + to).toUShort())

    constructor(from: Square, to: Square) : this(((from.ordinal shl 6) + to.ordinal).toUShort())

    constructor(
        from: Int,
        to: Int,
        promoteTo: PieceType,
    ) : this(
        ((from shl 6) + to + ((promoteTo.ordinal - PieceType.KNIGHT.ordinal) shl 12) + MoveType.PROMOTION.mask)
            .toUShort()
    )

    constructor(from: Square, to: Square, promoteTo: PieceType) : this(from.ordinal, to.ordinal, promoteTo)

    val from: Square
        get() = Square[(data.toInt() ushr 6) and 63]

    val to: Square
        get() = Square[data.toInt() and 63]

    val promoteTo: PieceType
        get() = PieceType.entries[(((data.toInt() ushr 12) and 3) + PieceType.KNIGHT.ordinal)]

    val type: MoveType
        get() = MoveType.entries[(data.toInt() ushr 14) and 3]

    fun isOk(): Boolean = this != NULL && this != NONE

    override fun toString(): String {
        return when (type) {
            //            MoveType.CASTLING -> if(to.file == File.C) "0-0-0" else "0-0"
            MoveType.PROMOTION -> "${from.fen}${to.fen}${promoteTo.letter}"
            else -> "${from.fen}${to.fen}"
        }
    }

    override fun compareTo(other: Move): Int {
        return toString().compareTo(other.toString())
    }
}
