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
value class Piece(val index: Int) : Comparable<Piece> {

    inline val color: Color
        inline get() = Color(index % 2)

    inline val isWhite: Boolean
        inline get() = index % 2 == 1

    inline val type: PieceType
        inline get() = PieceType[index shr 1]

    override inline fun compareTo(other: Piece): Int = index.compareTo(other.index)

    override inline fun toString(): String = if (this == NONE) "-" else LETTERS[index].toString()

    companion object {

        val BLACK_PAWN = Piece(0)
        val WHITE_PAWN = Piece(1)
        val BLACK_KNIGHT = Piece(2)
        val WHITE_KNIGHT = Piece(3)
        val BLACK_BISHOP = Piece(4)
        val WHITE_BISHOP = Piece(5)
        val BLACK_ROOK = Piece(6)
        val WHITE_ROOK = Piece(7)
        val BLACK_QUEEN = Piece(8)
        val WHITE_QUEEN = Piece(9)
        val BLACK_KING = Piece(10)
        val WHITE_KING = Piece(11)
        val NONE = Piece(12)

        const val LETTERS = "pPnNbBrRqQkK"

        operator fun get(index: Int): Piece {
            return Piece(index)
        }

        fun fromLetter(c: Char): Piece {
            val index = LETTERS.indexOf(c)
            require(index >= 0) { "Invalid piece letter: $c" }
            return Piece(index)
        }
    }
}

@JvmInline
value class PieceArray(val storage: IntArray) : Collection<Piece> {

    constructor(size: Int) : this(IntArray(size))

    constructor(size: Int, init: (Int) -> Piece) : this(IntArray(size) { init(it).index })

    operator fun get(index: Int): Piece = Piece(storage[index])

    operator fun set(index: Int, value: Piece) {
        storage[index] = value.index
    }

    override val size: Int
        inline get() = storage.size

    override operator fun iterator(): Iterator<Piece> = Iter(storage)

    private class Iter(private val array: IntArray) : Iterator<Piece> {
        private var index = 0

        override fun hasNext() = index < array.size

        override fun next() =
            if (index < array.size) Piece(array[index++]) else throw NoSuchElementException(index.toString())
    }

    override fun contains(element: Piece): Boolean {
        return storage.contains(element.index)
    }

    override fun containsAll(elements: Collection<Piece>): Boolean {
        return elements.all { storage.contains(it.index) }
    }

    override fun isEmpty(): Boolean = this.storage.size == 0
}
