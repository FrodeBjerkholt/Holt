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
@file:OptIn(ExperimentalUnsignedTypes::class)

package no.bjerkholt.frode.holt

@JvmInline
value class HistoryElement(val data: Long) : Comparable<HistoryElement> {

    constructor(
        stateValue: StateValue,
        move: Move,
        capturedPiece: Piece,
    ) : this(
        // Masked because Int.toLong() sign extends, which would otherwise smear a state value with
        // bit 31 set over
        // the move and captured piece packed above it.
        (stateValue.data.toLong() and STATE_VALUE_MASK) or
            ((move.data.toULong() shl MOVE_SHIFT).toLong()) or
            ((capturedPiece.index and CAPTURED_PIECE_MASK).toLong() shl CAPTURED_PIECE_SHIFT)
    )

    override inline fun compareTo(other: HistoryElement): Int = data.compareTo(other.data)

    inline val stateValue: StateValue
        inline get() = StateValue(data.toInt())

    inline val move: Move
        inline get() = Move((data ushr MOVE_SHIFT).toUShort())

    inline val capturedPiece: Piece
        inline get() {
            val index = (data ushr CAPTURED_PIECE_SHIFT).toInt() and CAPTURED_PIECE_MASK
            return Piece[index]
        }

    inline val reversible: Boolean
        inline get() = (data and REVERSIBLE_BIT) != 0L

    inline fun makeReversible() = HistoryElement(data or REVERSIBLE_BIT)

    inline fun toLong() = data

    companion object {
        const val STATE_VALUE_MASK = 0xFFFFFFFFL
        const val MOVE_SHIFT = 32
        const val CAPTURED_PIECE_SHIFT = 48
        const val CAPTURED_PIECE_MASK = 0b1111
        const val REVERSIBLE_BIT = 1L shl 52
    }
}

@JvmInline
value class History(val storage: LongArray) : Collection<HistoryElement>, RandomAccess {

    constructor(size: Int) : this(LongArray(size))

    inline operator fun get(index: Int): HistoryElement = HistoryElement(storage[index])

    inline operator fun set(index: Int, value: HistoryElement) {
        storage[index] = value.toLong()
    }

    override inline val size: Int
        inline get() = storage.size

    override operator fun iterator(): Iterator<HistoryElement> = Iter(storage)

    override inline fun isEmpty(): Boolean = storage.isEmpty()

    private class Iter(private val array: LongArray) : Iterator<HistoryElement> {
        private var index = 0

        override inline fun hasNext() = index < array.size

        override inline fun next() =
            if (index < array.size) HistoryElement(array[index++]) else throw NoSuchElementException(index.toString())
    }

    override inline fun contains(element: HistoryElement): Boolean {
        return storage.contains(element.data)
    }

    override inline fun containsAll(elements: Collection<HistoryElement>): Boolean {
        return elements.all { storage.contains(it.data) }
    }
}
