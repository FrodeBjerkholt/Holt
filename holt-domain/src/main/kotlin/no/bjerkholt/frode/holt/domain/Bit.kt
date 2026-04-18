@file:Suppress("NOTHING_TO_INLINE")

package no.bjerkholt.frode.holt.domain

@JvmInline
value class Bit(val data: ULong) {
    inline fun toInt(): Int = data.toInt()
    inline fun toLong(): Long = data.toLong()

    inline infix fun shl(bitCount: Int): Bit = Bit(data shl bitCount)
    inline infix fun shr(bitCount: Int): Bit = Bit(data shr bitCount)

    inline infix operator fun plus(other: Bit): ULong = data + other.data
    inline infix operator fun times(other: Long): Bit = Bit(data * other.toULong())
}