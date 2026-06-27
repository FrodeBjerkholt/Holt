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
value class Bit(val data: Long) {

    constructor() : this(0L)

    inline fun toInt(): Int = data.toInt()

    inline fun toLong(): Long = data

    inline fun toBoolean(): Boolean = data != 0L

    inline fun toBitboard(): Bitboard = Bitboard(data)

    inline infix fun shl(bitCount: Int): Bit = Bit(data shl bitCount)

    inline infix fun shr(bitCount: Int): Bit = Bit(data ushr bitCount)

    inline infix operator fun plus(other: Bit): Long = data + other.data

    inline infix operator fun times(other: Long): Bit = Bit(data * other)

    inline infix fun and(other: Bit): Bitboard = Bitboard(data and other.data)

    inline infix fun and(other: Bitboard): Bitboard = Bitboard(data and other.data)

    inline infix fun or(other: Bit): Bitboard = Bitboard(data or other.data)

    inline infix fun or(other: Bitboard): Bitboard = Bitboard(data or other.data)

    inline infix fun xor(other: Bit): Bitboard = Bitboard(data xor other.data)

    inline infix fun xor(other: Bitboard): Bitboard = Bitboard(data xor other.data)

    inline operator fun inv(): Bitboard = Bitboard(data.inv())
}
