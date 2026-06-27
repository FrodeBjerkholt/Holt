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
package no.bjerkholt.frode.holt.domain

class MoveList(override val size: Int, val storage: ShortArray) : Collection<Move>, RandomAccess {

    override fun isEmpty(): Boolean {
        return storage.isEmpty()
    }

    override fun contains(element: Move): Boolean {
        return storage.contains(element.data)
    }

    operator fun get(index: Int): Move {
        return Move(storage[index])
    }

    override operator fun iterator(): Iterator<Move> = Iter()

    override fun containsAll(elements: Collection<Move>): Boolean {
        elements.forEach { if (!contains(it)) return false }

        return true
    }

    private inner class Iter : Iterator<Move> {
        private var index = 0

        override fun hasNext() = index < size

        override fun next() = Move(storage[index++])
    }
}

class MoveListBuilder(val initialCapacity: Int = 50) {

    var size = 0
    var storage: ShortArray = ShortArray(initialCapacity)

    inline operator fun get(index: Int): Move {
        return Move(storage[index])
    }

    operator fun set(index: Int, move: Move) {
        storage[index] = move.data
    }

    fun add(move: Move) {
        if (size == storage.size) {
            grow()
        }
        storage[size] = move.data
        ++size
    }

    private fun grow() {
        val oldCapacity: Int = storage.size
        val newCapacity = oldCapacity + initialCapacity
        storage = storage.copyOf(newCapacity)
    }

    fun build(): MoveList {
        return MoveList(size, storage)
    }
}
