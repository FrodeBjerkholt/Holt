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

package no.bjerkholt.frode.holt

@JvmInline
value class PieceType(val index: Int) : Comparable<PieceType> {

    inline fun toPiece(color: Color) = Piece[index * 2 + color.index]

    inline fun toWhitePiece(): Piece = Piece[index * 2 + 1]

    inline fun toBlackPiece(): Piece = Piece[index * 2]

    inline infix fun color(color: Color): Piece = Piece[index * 2 + color.index]

    override inline fun compareTo(other: PieceType): Int = index.compareTo(other.index)

    override fun toString(): String {
        return if (index == 0) "" else LETTERS[index].toString()
    }

    companion object {

        val PAWN = PieceType(0)
        val KNIGHT = PieceType(1)
        val BISHOP = PieceType(2)
        val ROOK = PieceType(3)
        val QUEEN = PieceType(4)
        val KING = PieceType(5)
        val NONE = PieceType(6)
        const val LETTERS = " NBRQK"

        inline operator fun get(index: Int): PieceType = PieceType(index)

        fun fromLetter(letter: Char?): PieceType {
            return if (letter == null) PAWN else PieceType(LETTERS.indexOf(letter.uppercaseChar()))
        }
    }
}
