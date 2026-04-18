package no.bjerkholt.frode.holt.domain

import no.bjerkholt.frode.holt.domain.Square.Companion.squares

enum class Rank {
    ONE, TWO, THREE, FOUR, FIVE, SIX, SEVEN, EIGHT;

    val bitboard = Bitboard(255UL shl (ordinal * 8))
    val digit: Char = Character.forDigit(ordinal + 1, 10)

    fun up(): Rank {
        return ranks[(ordinal + 7) % ranks.size]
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
