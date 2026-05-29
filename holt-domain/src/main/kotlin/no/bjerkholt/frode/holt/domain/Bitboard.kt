@file:Suppress("NOTHING_TO_INLINE")

package no.bjerkholt.frode.holt.domain

@JvmInline
value class Bitboard(val data: ULong) : Comparable<Bitboard>, Iterable<Bit> {

    constructor() : this(0UL)
    //  constructor(data: Long) : this(data.toULong())

    companion object {
        val empty: Bitboard = Bitboard(0UL)
        val leftFile: Bitboard = Bitboard(0b00000001_00000001_00000001_00000001_00000001_00000001_00000001_00000001UL)
        val rightFile: Bitboard = Bitboard(0b10000000_10000000_10000000_10000000_10000000_10000000_10000000_10000000UL)
        val notRightFile: Bitboard =
            Bitboard(0b01111111_01111111_01111111_01111111_01111111_01111111_01111111_01111111UL)
        val whiteCastlingRank: Bitboard =
            Bitboard(0b00000000_00000000_00000000_00000000_00000000_00000000_00000000_11111111UL)
        val blackCastlingRank: Bitboard =
            Bitboard(0b11111111_00000000_00000000_00000000_00000000_00000000_00000000_00000000UL)
        val whitePawnsFirstRank: Bitboard =
            Bitboard(0b00000000_00000000_00000000_00000000_00000000_00000000_11111111_00000000UL)
        val blackPawnsFirstRank: Bitboard =
            Bitboard(0b00000000_11111111_00000000_00000000_00000000_00000000_00000000_00000000UL)
        val whitePawnsLastRank: Bitboard =
            Bitboard(0b11111111_00000000_00000000_00000000_00000000_00000000_00000000_00000000UL)
        val blackPawnsLastRank: Bitboard =
            Bitboard(0b00000000_00000000_00000000_00000000_00000000_00000000_00000000_11111111UL)
        val whiteEnPassantRank: Bitboard =
            Bitboard(0b00000000_00000000_00000000_11111111_00000000_00000000_00000000_00000000UL)
        val blackEnPassantRank: Bitboard =
            Bitboard(0b00000000_00000000_00000000_00000000_11111111_00000000_00000000_00000000UL)
        val lightSquares: Bitboard =
            Bitboard(0b01010101_01010101_01010101_01010101_01010101_01010101_01010101_01010101UL)
        val darkSquares: Bitboard =
            Bitboard(0b10101010_10101010_10101010_10101010_10101010_10101010_10101010_10101010UL)
    }

    inline fun toInt(): Int = data.toInt()
    inline fun toLong(): Long = data.toLong()

    inline fun isEmpty(): Boolean = data == 0UL;
    inline fun isNotEmpty(): Boolean = data != 0UL;

    inline infix fun and(other: Bitboard): Bitboard = Bitboard(data and other.data)
    inline infix fun and(other: Bit): Bitboard = Bitboard(data and other.data)
    inline infix fun contains(other: Bit): Boolean = (data and other.data) != 0UL
    inline infix fun contains(other: Square): Boolean = (data and other.bit.data) != 0UL
    inline infix fun and(other: Long): Bitboard = Bitboard(data and other.toULong())
    inline infix fun or(other: Bitboard): Bitboard = Bitboard(data or other.data)
    inline infix fun or(other: Bit): Bitboard = Bitboard(data or other.data)
    inline infix fun or(other: Long): Bitboard = Bitboard(data or other.toULong())
    inline infix fun xor(other: Bitboard): Bitboard = Bitboard(data xor other.data)
    inline infix fun xor(other: Bit): Bitboard = Bitboard(data xor other.data)

    inline infix operator fun times(other: Bitboard): Bitboard = Bitboard(data * other.data)
    inline infix operator fun plus(other: Long): Bitboard = Bitboard(data + other.toULong())
    inline infix operator fun minus(other: Long): Bitboard = Bitboard(data - other.toULong())

    inline infix fun shl(shift: Int): Bitboard = Bitboard(data shl shift)
    inline infix fun shr(shift: Int): Bitboard = Bitboard(data shr shift)
    inline operator fun inv(): Bitboard = Bitboard(data.inv())

    inline fun down(): Bitboard = Bitboard(data shr 8)
    inline fun up(): Bitboard = Bitboard(data shl 8)
    inline fun pushDown(): Bitboard = Bitboard(data shr 16)
    inline fun pushUp(): Bitboard = Bitboard(data shl 16)
    inline fun rightUp(): Bitboard = Bitboard(data shl 9)
    inline fun rightDown(): Bitboard = Bitboard(data shr 7)
    inline fun leftUp(): Bitboard = Bitboard(data shl 7)
    inline fun leftDown(): Bitboard = Bitboard(data shr 9)

    inline fun countOneBits(): Int = data.countOneBits()
    inline fun countTrailingZeroBits(): Int = data.countTrailingZeroBits()

    override fun compareTo(other: Bitboard): Int = data.compareTo(other.data)
    inline operator fun compareTo(other: ULong): Int = data.compareTo(other)

    override fun iterator(): Iterator<Bit> = Iter(data.toLong())

    private class Iter(var bitboard: Long) : Iterator<Bit> {
        override fun next(): Bit {
            val lastReturned = bitboard and -bitboard
            bitboard -= lastReturned
            return Bit(lastReturned.toULong())
        }

        override fun hasNext(): Boolean {
            return bitboard != 0L
        }
    }
}

@JvmInline
value class BitboardArray(internal val storage: LongArray) : Collection<Bitboard> {

    constructor(size: Int) : this(LongArray(size))

    operator fun get(index: Int): Bitboard = Bitboard(storage[index].toULong())

    operator fun set(index: Int, value: Bitboard) {
        storage[index] = value.toLong()
    }

    override val size: Int get() = storage.size

    override operator fun iterator(): kotlin.collections.Iterator<Bitboard> = Iterator(storage)

    private class Iterator(private val array: LongArray) : kotlin.collections.Iterator<Bitboard> {
        private var index = 0
        override fun hasNext() = index < array.size
        override fun next() =
            if (index < array.size) Bitboard(array[index++].toULong()) else throw NoSuchElementException(index.toString())
    }

    override fun contains(element: Bitboard): Boolean {
        return storage.contains(element.toLong())
    }

    override fun containsAll(elements: Collection<Bitboard>): Boolean {
        return (elements as Collection<*>).all { it is Bitboard && storage.contains(it.toLong()) }
    }

    override fun isEmpty(): Boolean = this.storage.size == 0

    fun fill(element: Long) {
        this.storage.fill(element)
    }
}