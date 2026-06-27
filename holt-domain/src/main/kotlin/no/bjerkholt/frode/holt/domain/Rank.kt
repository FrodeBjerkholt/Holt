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

enum class Rank : Iterable<Square> {
    ONE,
    TWO,
    THREE,
    FOUR,
    FIVE,
    SIX,
    SEVEN,
    EIGHT;

    val bitboard = Bitboard(255L shl (ordinal * 8))
    val digit: Char = Character.forDigit(ordinal + 1, 10)

    fun up(): Rank {
        return ranks[(ordinal + 7) % ranks.size]
    }

    inline operator fun get(index: Int): Square = Square.from(File[index], this)

    override fun iterator(): Iterator<Square> = Iter(this[0])

    private class Iter(var square: Square?) : Iterator<Square> {
        inline override fun next(): Square {
            val result = square
            square = square?.up()
            return result ?: throw NoSuchElementException()
        }

        inline override fun hasNext(): Boolean {
            return square != null
        }
    }

    companion object {
        val ranks = entries.toTypedArray()
        val ranksReversed: Array<Rank> = ranks.reversedArray()

        inline operator fun get(index: Int): Rank = ranks[index]

        inline operator fun get(digit: Char): Rank {
            for (rank in ranks) {
                if (rank.digit == digit) {
                    return rank
                }
            }

            throw IllegalArgumentException("No such rank: $digit")
        }
    }
}
