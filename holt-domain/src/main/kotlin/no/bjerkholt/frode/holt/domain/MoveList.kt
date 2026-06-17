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
        TODO("Not yet implemented")
    }

    private inner class Iter : Iterator<Move> {
        private var index = 0
        override fun hasNext() = index < size
        override fun next() = Move(storage[index++])
    }
}

class MoveListBuilder(val initialCapacity: Int = 100) {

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