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

import kotlin.math.absoluteValue

@JvmInline
value class Square(val index: Int) : Comparable<Square> {

    inline fun toBitboard() = Bitboard(1L shl index)

    inline val file: File
        inline get() = File[index % 8]

    inline val rank: Rank
        inline get() = Rank[index / 8]

    inline val blackPawnForward: Square
        inline get() = Square(index - 8)

    inline val whitePawnForward: Square
        inline get() = Square(index + 8)

    inline val blackPawnCapturesLeft: Square
        inline get() = Square(index - 9)

    inline val blackPawnCapturesRight: Square
        inline get() = Square(index - 7)

    inline val whitePawnCapturesLeft: Square
        inline get() = Square(index + 7)

    inline val whitePawnCapturesRight: Square
        inline get() = Square(index + 9)

    inline val blackPawnPush: Square
        inline get() = Square(index - 16)

    inline val whitePawnPush: Square
        inline get() = Square(index + 16)

    inline operator fun plus(delta: Int) = Square(index + delta)

    fun self(): Square = this

    fun down(): Square = if (rank == Rank.ONE) NONE else Square(index - 8)

    fun up(): Square = if (rank == Rank.EIGHT) NONE else Square(index + 8)

    fun left(): Square = if (file == File.A) NONE else Square(index - 1)

    fun right(): Square = if (file == File.H) NONE else Square(index + 1)

    fun leftDown(): Square = if (file == File.A || rank == Rank.ONE) NONE else Square(index - 9)

    fun leftUp(): Square = if (file == File.A || rank == Rank.EIGHT) NONE else Square(index + 7)

    fun rightDown(): Square = if (file == File.H || rank == Rank.ONE) NONE else Square(index - 7)

    fun rightUp(): Square = if (file == File.H || rank == Rank.EIGHT) NONE else Square(index + 9)

    fun moveRight(deltaFile: Int): Square {
        val f: Int = file.index + deltaFile
        return if (f !in 0..7) NONE else Square(index + deltaFile)
    }

    fun moveUp(deltaRank: Int): Square {
        val r: Int = rank.index + deltaRank
        return if (r !in 0..7) NONE else Square(index + 8 * deltaRank)
    }

    fun moveDown(deltaRank: Int): Square {
        val r: Int = rank.index - deltaRank
        return if (r !in 0..7) NONE else Square(index - 8 * deltaRank)
    }

    fun move(deltaFile: Int, deltaRank: Int): Square {
        val f: Int = file.index + deltaFile
        val r: Int = rank.index + deltaRank
        return if (f !in 0..7 || r < 0 || r > 7) NONE else from(f, r)
    }

    fun trace(operator: (Square) -> Square): Bitboard {
        var mask = Bitboard()
        var square: Square = operator(this)
        while (square != NONE) {
            mask = mask or square.toBitboard()
            square = operator(square)
        }

        return mask
    }

    fun traceUntilBlockerInclusive(operator: (Square) -> Square, blockers: Bitboard): Bitboard {
        var mask = Bitboard()
        var square: Square = operator(this)

        while (square != NONE) {
            mask = mask or square.toBitboard()
            if (blockers contains square) {
                break
            }
            square = operator(square)
        }

        return mask
    }

    fun traceUntilSecondBlockerInclusive(operator: (Square) -> Square, blockers: Bitboard): Bitboard {
        var mask = Bitboard()
        var firstBlockerEncountered = false
        var square: Square = operator(this)

        while (square != NONE) {
            mask = mask or square.toBitboard()
            if (blockers contains square) {
                if (firstBlockerEncountered) {
                    break
                }
                firstBlockerEncountered = true
            }
            square = operator(square)
        }

        return mask
    }

    fun traceUntilBlockerExclusive(operator: (Square) -> Square, blockers: Bitboard): Bitboard {
        var mask = Bitboard()
        var square: Square = operator(this)
        while (square != NONE) {
            if (blockers contains square) {
                break
            }
            mask = mask or square.toBitboard()
            square = operator(square)
        }

        return mask
    }

    fun merge(vararg operators: (Square) -> Square): Bitboard {
        var mask = Bitboard()

        for (operator in operators) {
            val after = operator(this)
            if (after != NONE) {
                mask = mask or after.toBitboard()
            }
        }

        return mask
    }

    fun getMoveDirection(other: Square): (Square) -> Square {
        val df: Int = other.file.index - file.index
        val dr: Int = other.rank.index - rank.index

        if (df == 0) {
            if (dr == 0) {
                return Square::self
            }

            return if (dr > 0) Square::up else Square::down
        }

        if (dr == 0) {
            return if (df > 0) Square::right else Square::left
        }

        if (dr.absoluteValue != df.absoluteValue) {
            return Square::self
        }

        if (df > 0) {
            return if (dr > 0) Square::rightUp else Square::rightDown
        }

        return if (dr > 0) Square::leftUp else Square::leftDown
    }

    override inline fun compareTo(other: Square): Int = index.compareTo(other.index)

    override fun toString(): String = if (this != NONE) file.toString() + rank.toString() else "-"

    companion object {

        val a1 = Square(0)
        val b1 = Square(1)
        val c1 = Square(2)
        val d1 = Square(3)
        val e1 = Square(4)
        val f1 = Square(5)
        val g1 = Square(6)
        val h1 = Square(7)
        val a2 = Square(8)
        val b2 = Square(9)
        val c2 = Square(10)
        val d2 = Square(11)
        val e2 = Square(12)
        val f2 = Square(13)
        val g2 = Square(14)
        val h2 = Square(15)
        val a3 = Square(16)
        val b3 = Square(17)
        val c3 = Square(18)
        val d3 = Square(19)
        val e3 = Square(20)
        val f3 = Square(21)
        val g3 = Square(22)
        val h3 = Square(23)
        val a4 = Square(24)
        val b4 = Square(25)
        val c4 = Square(26)
        val d4 = Square(27)
        val e4 = Square(28)
        val f4 = Square(29)
        val g4 = Square(30)
        val h4 = Square(31)
        val a5 = Square(32)
        val b5 = Square(33)
        val c5 = Square(34)
        val d5 = Square(35)
        val e5 = Square(36)
        val f5 = Square(37)
        val g5 = Square(38)
        val h5 = Square(39)
        val a6 = Square(40)
        val b6 = Square(41)
        val c6 = Square(42)
        val d6 = Square(43)
        val e6 = Square(44)
        val f6 = Square(45)
        val g6 = Square(46)
        val h6 = Square(47)
        val a7 = Square(48)
        val b7 = Square(49)
        val c7 = Square(50)
        val d7 = Square(51)
        val e7 = Square(52)
        val f7 = Square(53)
        val g7 = Square(54)
        val h7 = Square(55)
        val a8 = Square(56)
        val b8 = Square(57)
        val c8 = Square(58)
        val d8 = Square(59)
        val e8 = Square(60)
        val f8 = Square(61)
        val g8 = Square(62)
        val h8 = Square(63)
        val NONE = Square(64)

        inline operator fun get(index: Int): Square {
            return Square(index)
        }

        inline operator fun get(name: String): Square {
            val file = File[name[0]]
            val rank = Rank[name[1]]
            return from(file, rank)
        }

        inline fun from(file: File, rank: Rank): Square {
            return Square(rank.index * 8 + file.index)
        }

        inline fun from(file: Int, rank: Int): Square {
            return Square(rank * 8 + file)
        }
    }
}

@JvmInline
value class SquareArray(val storage: IntArray) : Collection<Square> {

    constructor(size: Int) : this(IntArray(size))

    constructor(size: Int, init: (Int) -> Square) : this(IntArray(size) { init(it).index })

    operator fun get(index: Int): Square = Square(storage[index])

    operator fun set(index: Int, value: Square) {
        storage[index] = value.index
    }

    override val size: Int
        inline get() = storage.size

    override operator fun iterator(): Iterator<Square> = Iter(storage)

    private class Iter(private val array: IntArray) : Iterator<Square> {
        private var index = 0

        override fun hasNext() = index < array.size

        override fun next() =
            if (index < array.size) Square(array[index++]) else throw NoSuchElementException(index.toString())
    }

    override fun contains(element: Square): Boolean {
        return storage.contains(element.index)
    }

    override fun containsAll(elements: Collection<Square>): Boolean {
        return elements.all { storage.contains(it.index) }
    }

    override fun isEmpty(): Boolean = this.storage.size == 0
}
