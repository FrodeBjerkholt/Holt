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
        stateValue.data.toLong() or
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

    inline val reversable: Boolean
        inline get() = (data and REVERSIBLE_BIT) != 0L

    inline fun makeReverable() = HistoryElement(data or REVERSIBLE_BIT)

    companion object {
        const val MOVE_SHIFT = 32
        const val CAPTURED_PIECE_SHIFT = 48
        const val CAPTURED_PIECE_MASK = 0b1111
        const val REVERSIBLE_BIT = 1L shl 52
    }
}

class History(val initialCapacity: Int = 50) : Collection<HistoryElement>, RandomAccess {
    override var size = 0
    var storage: LongArray = LongArray(initialCapacity)

    inline operator fun get(index: Int): Bitboard = Bitboard(storage[index])

    inline operator fun set(index: Int, value: Bitboard) {
        storage[index] = value.toLong()
    }

    inline fun add(element: HistoryElement) {
        if (size == storage.size) {
            grow()
        }
        storage[size] = element.data
        ++size
    }

    fun grow() {
        val oldCapacity: Int = storage.size
        val newCapacity = oldCapacity + initialCapacity
        storage = storage.copyOf(newCapacity)
    }

    fun removeLast(): HistoryElement {
        return HistoryElement(storage[--size])
    }

    override inline operator fun iterator(): Iterator<HistoryElement> = Iter()

    inner class Iter : Iterator<HistoryElement> {
        var index = 0

        override inline fun hasNext() = index < size

        override inline fun next() = HistoryElement(storage[index++])
    }

    override inline fun contains(element: HistoryElement): Boolean {
        return storage.contains(element.data)
    }

    override inline fun containsAll(elements: Collection<HistoryElement>): Boolean {
        return elements.all { storage.contains(it.data) }
    }

    override inline fun isEmpty(): Boolean = this.size == 0

    fun moveList() : MoveList {
        val moveList = MoveList()
        this.forEach { moveList.add(it.move) }
        return moveList
    }
}
