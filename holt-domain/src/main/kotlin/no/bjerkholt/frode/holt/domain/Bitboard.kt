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
@file:Suppress("NOTHING_TO_INLINE")

package no.bjerkholt.frode.holt.domain

@JvmInline
value class Bitboard(val data: Long) : Comparable<Bitboard>, Iterable<Bit> {

    constructor() : this(0L)
    //  constructor(data: Long) : this(data.toULong())

    companion object {
        val empty: Bitboard = Bitboard()
        val notLeftFile: Bitboard =
            Bitboard(0b11111110_11111110_11111110_11111110_11111110_11111110_11111110_11111110UL.toLong())
        val notRightFile: Bitboard =
            Bitboard(0b01111111_01111111_01111111_01111111_01111111_01111111_01111111_01111111UL.toLong())
    }

    inline fun toInt(): Int = data.toInt()

    inline fun toLong(): Long = data

    inline fun toBit(): Bit = Bit(data)

    inline fun isEmpty(): Boolean = data == 0L

    inline fun isNotEmpty(): Boolean = data != 0L

    inline infix fun and(other: Bitboard): Bitboard = Bitboard(data and other.data)

    inline infix fun and(other: Bit): Bitboard = Bitboard(data and other.data)

    inline infix fun and(other: Long): Bitboard = Bitboard(data and other)

    inline infix fun or(other: Bitboard): Bitboard = Bitboard(data or other.data)

    inline infix fun or(other: Bit): Bitboard = Bitboard(data or other.data)

    inline infix fun or(other: Long): Bitboard = Bitboard(data or other)

    inline infix fun xor(other: Bitboard): Bitboard = Bitboard(data xor other.data)

    inline infix fun xor(other: Bit): Bitboard = Bitboard(data xor other.data)

    inline infix fun contains(other: Bit): Boolean = (data and other.data) != 0L

    inline infix fun contains(other: Square): Boolean = (data and other.bit.data) != 0L

    inline infix operator fun times(other: Bitboard): Bitboard = Bitboard(data * other.data)

    inline infix operator fun times(other: Long): Bitboard = Bitboard(data * other)

    inline infix operator fun plus(other: Long): Bitboard = Bitboard(data + other)

    inline infix operator fun minus(other: Long): Bitboard = Bitboard(data - other)

    inline infix fun shl(shift: Int): Bitboard = Bitboard(data shl shift)

    inline infix fun shr(shift: Int): Bitboard = Bitboard(data ushr shift)

    inline operator fun inv(): Bitboard = Bitboard(data.inv())

    inline fun down(): Bitboard = Bitboard(data ushr 8)

    inline fun up(): Bitboard = Bitboard(data shl 8)

    inline fun pushDown(): Bitboard = Bitboard(data ushr 16)

    inline fun pushUp(): Bitboard = Bitboard(data shl 16)

    inline fun rightUp(): Bitboard = Bitboard(data shl 9)

    inline fun rightDown(): Bitboard = Bitboard(data ushr 7)

    inline fun leftUp(): Bitboard = Bitboard(data shl 7)

    inline fun leftDown(): Bitboard = Bitboard(data ushr 9)

    inline fun countOneBits(): Int = data.countOneBits()

    inline fun countTrailingZeroBits(): Int = data.countTrailingZeroBits()

    override inline fun compareTo(other: Bitboard): Int = data.compareTo(other.data)

    inline operator fun compareTo(other: Long): Int = data.compareTo(other)

    override inline fun iterator(): Iterator<Bit> = Iter(data)

    inline fun forEachBit(action: (Bit) -> Unit) {
        var d = data
        while (d != 0L) {
            val lastReturned = d and -d
            d -= lastReturned
            action.invoke(Bit(lastReturned))
        }
    }

    inline fun merge(action: (Bit) -> Bitboard): Bitboard {
        var result = Bitboard()
        var d = data
        while (d != 0L) {
            val lastReturned = d and -d
            d -= lastReturned
            result = result or action.invoke(Bit(lastReturned))
        }

        return result
    }

    class Iter(var bitboard: Long) : Iterator<Bit> {
        override inline fun next(): Bit {
            val lastReturned = bitboard and -bitboard
            bitboard -= lastReturned
            return Bit(lastReturned)
        }

        override inline fun hasNext(): Boolean {
            return bitboard != 0L
        }
    }
}

@JvmInline
value class BitboardArray(internal val storage: LongArray) : Collection<Bitboard> {

    constructor(size: Int) : this(LongArray(size))

    operator fun get(index: Int): Bitboard = Bitboard(storage[index])

    operator fun set(index: Int, value: Bitboard) {
        storage[index] = value.toLong()
    }

    override val size: Int
        get() = storage.size

    override operator fun iterator(): Iterator<Bitboard> = Iter(storage)

    private class Iter(private val array: LongArray) : Iterator<Bitboard> {
        private var index = 0

        override fun hasNext() = index < array.size

        override fun next() =
            if (index < array.size) Bitboard(array[index++]) else throw NoSuchElementException(index.toString())
    }

    override fun contains(element: Bitboard): Boolean {
        return storage.contains(element.toLong())
    }

    override fun containsAll(elements: Collection<Bitboard>): Boolean {
        return elements.all { storage.contains(it.data) }
    }

    override fun isEmpty(): Boolean = this.storage.size == 0

    fun fill(element: Long) {
        this.storage.fill(element)
    }
}
