@file:Suppress("NOTHING_TO_INLINE")

package no.bjerkholt.frode.holt.domain

@JvmInline
value class Bit(val data: ULong) {
    inline fun toInt(): Int = data.toInt()
    inline fun toLong(): Long = data.toLong()
    inline fun toBoolean(): Boolean = data != 0UL
    inline fun toBitboard(): Bitboard = Bitboard(data)

    inline infix fun shl(bitCount: Int): Bit = Bit(data shl bitCount)
    inline infix fun shr(bitCount: Int): Bit = Bit(data shr bitCount)

    inline infix operator fun plus(other: Bit): ULong = data + other.data
    inline infix operator fun times(other: ULong): Bit = Bit(data * other)
    inline infix operator fun times(other: Long): Bit = Bit(data * other.toULong())

    inline infix fun and(other: Bit): Bitboard = Bitboard(data and other.data)
    inline infix fun and(other: Bitboard): Bitboard = Bitboard(data and other.data)
    inline infix fun or(other: Bit): Bitboard = Bitboard(data or other.data)
    inline infix fun or(other: Bitboard): Bitboard = Bitboard(data or other.data)
    inline infix fun xor(other: Bit): Bitboard = Bitboard(data xor other.data)
    inline infix fun xor(other: Bitboard): Bitboard = Bitboard(data xor other.data)

    inline operator fun inv() : Bitboard = Bitboard(data.inv())
}