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

enum class PieceType(val letter: Char?) {
    PAWN(null),
    KNIGHT('N'),
    BISHOP('B'),
    ROOK('R'),
    QUEEN('Q'),
    KING('K');

    inline val white: Piece
        get() = Piece[this.ordinal * 2 + 1]

    inline val black: Piece
        get() = Piece[this.ordinal * 2]

    inline infix fun color(color: Color): Piece = if (color == Color.WHITE) this.white else this.black

    companion object {
        private val values = entries.toTypedArray()
        private val map = values.associateBy(PieceType::letter)

        operator fun get(index: Int): PieceType {
            return values[index]
        }

        fun fromLetter(letter: Char?): PieceType? {
            return if (letter == null) null else map[letter.lowercaseChar()]
        }
    }
}
