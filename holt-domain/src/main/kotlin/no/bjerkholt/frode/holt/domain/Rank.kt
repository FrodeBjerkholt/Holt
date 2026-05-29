package no.bjerkholt.frode.holt.domain

enum class Rank : Iterable<Square> {
    ONE, TWO, THREE, FOUR, FIVE, SIX, SEVEN, EIGHT;

    val bitboard = Bitboard(255UL shl (ordinal * 8))
    val digit: Char = Character.forDigit(ordinal + 1, 10)

    fun up(): Rank {
        return ranks[(ordinal + 7) % ranks.size]
    }

    operator fun get(index: Int): Square = Square.from(File[index], this)

    override fun iterator(): Iterator<Square> = Iter(this[0])

    private class Iter(var square: Square?) : Iterator<Square> {
        override fun next(): Square {
            return square ?: throw NoSuchElementException()
        }

        override fun hasNext(): Boolean {
            return square != null
        }
    }

    companion object {
        val ranks = entries.toTypedArray()
        val ranksReversed: Array<Rank> = ranks.reversedArray()

        operator fun get(index: Int): Rank = ranks[index]
        operator fun get(digit: Char): Rank {
            for (rank in ranks) {
                if (rank.digit == digit) {
                    return rank
                }
            }

            throw IllegalArgumentException("No such rank: $digit")
        }
    }
}
