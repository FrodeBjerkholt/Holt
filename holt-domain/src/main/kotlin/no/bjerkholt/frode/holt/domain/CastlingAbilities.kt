package no.bjerkholt.frode.holt.domain

@JvmInline
value class CastlingAbilities(val data: Int) : Set<CastlingAbility> {

    override val size: Int
        get() = data.countOneBits()

    override fun isEmpty(): Boolean = data == 0

    override fun contains(element: CastlingAbility): Boolean = (data and element.mask) != 0

    override fun containsAll(elements: Collection<CastlingAbility>): Boolean {
        val mask = elements.map { it.mask }.reduce { acc, i -> acc or i }
        return (data and mask) == mask
    }

    override fun iterator(): Iterator<CastlingAbility> = Iter(data)

    inline infix operator fun minus(castlingAbility: CastlingAbility): CastlingAbilities {
        return CastlingAbilities(data and castlingAbility.mask.inv())
    }

    inline infix operator fun minus(other: CastlingAbilities): CastlingAbilities {
        return CastlingAbilities(data and other.data.inv())
    }

    inline infix operator fun plus(castlingAbility: CastlingAbility): CastlingAbilities {
        return CastlingAbilities(data or castlingAbility.mask)
    }

    private class Iter(var d: Int) : Iterator<CastlingAbility> {
        override fun next(): CastlingAbility {
            val lastReturned = d and -d
            d -= lastReturned
            return CastlingAbility[lastReturned.countTrailingZeroBits()]
        }

        override fun hasNext(): Boolean {
            return d != 0
        }
    }

    companion object {
        val NONE = CastlingAbilities (0)
        val ALL = CastlingAbilities(0b1111)
        val WHITE = CastlingAbilities(0b0011)
        val BLACK = CastlingAbilities(0b1100)
    }
}

enum class CastlingAbility {
    WHITE_KING_SIDE,
    WHITE_QUEEN_SIDE,
    BLACK_KING_SIDE,
    BLACK_QUEEN_SIDE;

    val mask: Int = 1 shl this.ordinal

    companion object {
        infix operator fun get(index: Int): CastlingAbility = entries[index]
    }
}