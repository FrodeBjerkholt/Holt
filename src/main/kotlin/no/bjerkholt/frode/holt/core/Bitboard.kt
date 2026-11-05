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
value class Bitboard(val data: Long) : Comparable<Bitboard>, Iterable<Bitboard> {

    constructor() : this(0L)

    companion object {
        val empty: Bitboard = Bitboard()
        val full: Bitboard = Bitboard(0xFFFFFFFFFFFFFFFFUL.toLong())
        val notLeftFile: Bitboard =
            Bitboard(0b11111110_11111110_11111110_11111110_11111110_11111110_11111110_11111110UL.toLong())
        val notRightFile: Bitboard =
            Bitboard(0b01111111_01111111_01111111_01111111_01111111_01111111_01111111_01111111UL.toLong())

        // a1 is dark, so the colours alternate along ranks as well as files. Written rank 8 first.
        val lightSquares: Bitboard =
            Bitboard(0b01010101_10101010_01010101_10101010_01010101_10101010_01010101_10101010UL.toLong())
        val darkSquares: Bitboard =
            Bitboard(0b10101010_01010101_10101010_01010101_10101010_01010101_10101010_01010101UL.toLong())
    }

    inline val index: Int
        inline get() = data.countTrailingZeroBits()

    inline val square: Square
        inline get() = Square(data.countTrailingZeroBits())

    inline fun toInt(): Int = data.toInt()

    inline fun toLong(): Long = data

    inline fun toULong(): ULong = data.toULong()

    inline fun isEmpty(): Boolean = data == 0L

    inline fun isNotEmpty(): Boolean = data != 0L

    inline infix fun and(other: Bitboard): Bitboard = Bitboard(data and other.data)

    inline infix fun and(other: Long): Bitboard = Bitboard(data and other)

    inline infix fun or(other: Bitboard): Bitboard = Bitboard(data or other.data)

    inline infix fun or(other: Long): Bitboard = Bitboard(data or other)

    inline infix fun xor(other: Bitboard): Bitboard = Bitboard(data xor other.data)

    inline infix fun contains(other: Bitboard): Boolean = (data and other.data) != 0L

    inline infix fun contains(other: Square): Boolean = (data and other.toBitboard().data) != 0L

    inline infix operator fun times(other: Bitboard): Bitboard = Bitboard(data * other.data)

    inline infix operator fun times(other: Long): Bitboard = Bitboard(data * other)

    inline infix operator fun plus(other: Long): Bitboard = Bitboard(data + other)

    inline infix operator fun minus(other: Long): Bitboard = Bitboard(data - other)

    inline infix fun shl(shift: Int): Bitboard = Bitboard(data shl shift)

    inline infix fun ushr(shift: Int): Bitboard = Bitboard(data ushr shift)

    inline operator fun inv(): Bitboard = Bitboard(data.inv())

    // The eight steps, as white sees the board: up is toward the eighth rank and right toward the
    // h-file, so both go up the index. A step off the a- or h-file wraps onto the rank below or
    // above, which a caller that minds it masks off with notLeftFile or notRightFile first.
    inline fun down(): Bitboard = Bitboard(data ushr 8)

    inline fun up(): Bitboard = Bitboard(data shl 8)

    inline fun pushDown(): Bitboard = Bitboard(data ushr 16)

    inline fun pushUp(): Bitboard = Bitboard(data shl 16)

    inline fun right(): Bitboard = Bitboard(data shl 1)

    inline fun rightUp(): Bitboard = Bitboard(data shl 9)

    inline fun rightDown(): Bitboard = Bitboard(data ushr 7)

    inline fun left(): Bitboard = Bitboard(data ushr 1)

    inline fun leftUp(): Bitboard = Bitboard(data shl 7)

    inline fun leftDown(): Bitboard = Bitboard(data ushr 9)

    inline fun isMultipleOneBits(): Boolean {
        return (data and (data - 1)) != 0L
    }

    inline fun countOneBits(): Int = data.countOneBits()

    inline fun countTrailingZeroBits(): Int = data.countTrailingZeroBits()

    override inline fun compareTo(other: Bitboard): Int = data.compareTo(other.data)

    inline operator fun compareTo(other: Long): Int = data.compareTo(other)

    override inline fun iterator(): Iterator<Bitboard> = Iter(data)

    inline fun first(): Bitboard = Bitboard(data and -data)

    inline fun forEachBit(action: (Bitboard) -> Unit) {
        var d = data
        while (d != 0L) {
            val lastReturned = d and -d
            d -= lastReturned
            action.invoke(Bitboard(lastReturned))
        }
    }

    inline fun forEachSquare(action: (Square) -> Unit) {
        var d = data
        while (d != 0L) {
            val lastReturned = d and -d
            d -= lastReturned
            action.invoke(Bitboard(lastReturned).square)
        }
    }

    /**
     * Whether any square set here satisfies [predicate], stopping at the first that does.
     *
     * The stopping is the point of it. Asking whether a side has a move at all is a question the first piece looked at
     * nearly always answers, and there is no reason to look at the rest.
     */
    inline fun any(predicate: (Square) -> Boolean): Boolean {
        var d = data
        while (d != 0L) {
            val lastReturned = d and -d
            d -= lastReturned
            if (predicate(Bitboard(lastReturned).square)) return true
        }

        return false
    }

    inline fun merge(action: (Bitboard) -> Bitboard): Bitboard {
        var result = Bitboard()
        var d = data
        while (d != 0L) {
            val lastReturned = d and -d
            d -= lastReturned
            result = result or action.invoke(Bitboard(lastReturned))
        }

        return result
    }

    class Iter(var bitboard: Long) : Iterator<Bitboard> {
        override inline fun next(): Bitboard {
            val lastReturned = bitboard and -bitboard
            bitboard -= lastReturned
            return Bitboard(lastReturned)
        }

        override inline fun hasNext(): Boolean {
            return bitboard != 0L
        }
    }
}

@JvmInline
value class BitboardArray(val storage: LongArray) : Collection<Bitboard> {

    constructor(size: Int) : this(LongArray(size))

    inline operator fun get(index: Int): Bitboard = Bitboard(storage[index])

    inline operator fun get(square: Square): Bitboard = Bitboard(storage[square.index])

    inline operator fun set(index: Int, value: Bitboard) {
        storage[index] = value.toLong()
    }

    inline operator fun set(square: Square, value: Bitboard) {
        storage[square.index] = value.toLong()
    }

    override inline val size: Int
        inline get() = storage.size

    override operator fun iterator(): Iterator<Bitboard> = Iter(storage)

    private class Iter(private val array: LongArray) : Iterator<Bitboard> {
        private var index = 0

        override inline fun hasNext() = index < array.size

        override inline fun next() =
            if (index < array.size) Bitboard(array[index++]) else throw NoSuchElementException(index.toString())
    }

    override inline fun contains(element: Bitboard): Boolean {
        return storage.contains(element.toLong())
    }

    override inline fun containsAll(elements: Collection<Bitboard>): Boolean {
        return elements.all { storage.contains(it.data) }
    }

    override inline fun isEmpty(): Boolean = this.storage.size == 0

    inline fun fill(element: Long) = this.storage.fill(element)
}
