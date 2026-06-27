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
        val NONE = CastlingAbilities(0)
        val ALL = CastlingAbilities(0b1111)
        val WHITE = CastlingAbilities(0b0011)
        val BLACK = CastlingAbilities(0b1100)

        inline fun difference(a: CastlingAbilities, b: CastlingAbilities): CastlingAbilities = CastlingAbilities(a.data xor b.data)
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
