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
@file:Suppress("NOTHING_TO_INLINE")

package no.bjerkholt.frode.holt.core

@OptIn(ExperimentalUnsignedTypes::class)
class MoveList(maxSize: Int = MAX_MOVES, val storage: UShortArray = UShortArray(maxSize)) :
    Collection<Move>, RandomAccess {

    companion object {
        /** No legal chess position has more moves than this. */
        const val MAX_MOVES = 218
    }

    override var size = 0

    // Both of these have to look at the moves actually held rather than at the backing array, which
    // is allocated once at full size and keeps whatever a longer previous generation left in it.
    override fun isEmpty(): Boolean {
        return size == 0
    }

    override fun contains(element: Move): Boolean {
        for (index in 0 ..< size) {
            if (storage[index] == element.data) return true
        }

        return false
    }

    operator fun get(index: Int): Move {
        return Move(storage[index])
    }

    operator fun set(index: Int, move: Move) {
        storage[index] = move.data
    }

    override operator fun iterator(): Iterator<Move> = Iter()

    override fun containsAll(elements: Collection<Move>): Boolean {
        elements.forEach { if (!contains(it)) return false }

        return true
    }

    inline fun add(move: Move) {
        storage[size++] = move.data
    }

    inline fun clear() {
        size = 0
    }

    fun get(san: SAN, board: Board): Move {
        val info = san.toInfo()

        for (move in this) {
            if (move.matches(info, board)) {
                return move
            }
        }

        throw IllegalArgumentException("No legal move found for $san. Legal moves are $this")
    }

    override fun toString(): String {
        return this.joinToString(separator = ", ", prefix = "[", postfix = "]") { it.toString() }
    }

    private inner class Iter : Iterator<Move> {
        private var index = 0

        override fun hasNext() = index < size

        override fun next() = Move(storage[index++])
    }
}

/**
 * Moves held in a plain array, a slot to a ply or to a place in a list, for the search's own bookkeeping: what a node
 * has excluded, what it has tried, what a picker is handing out.
 *
 * As [ScoreArray] is to scores: the numbers are held, and a [Move] goes in and comes out, so that no part of the
 * search has to know what a move is made of to keep one. The members are plain rather than inline, which keeps the
 * code that calls them as small as it was when it read the numbers itself.
 */
@OptIn(ExperimentalUnsignedTypes::class)
@JvmInline
value class MoveArray(val storage: UShortArray) {

    constructor(size: Int) : this(UShortArray(size))

    val size: Int
        get() = storage.size

    operator fun get(index: Int): Move = Move(storage[index])

    operator fun set(index: Int, move: Move) {
        storage[index] = move.data
    }

    operator fun get(ply: Ply): Move = Move(storage[ply.index])

    operator fun set(ply: Ply, move: Move) {
        storage[ply.index] = move.data
    }

    /** Swaps the moves at [i] and [j]. */
    fun swap(i: Int, j: Int) {
        val move = storage[i]
        storage[i] = storage[j]
        storage[j] = move
    }
}
