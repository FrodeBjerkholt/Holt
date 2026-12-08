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

package no.bjerkholt.frode.holt.core

@JvmInline
value class CastlingAbilities(val data: Int) : Set<CastlingAbility> {

    override val size: Int
        inline get() = data.countOneBits()

    override fun isEmpty(): Boolean = data == 0

    override fun contains(element: CastlingAbility): Boolean = (data and element.mask) != 0

    override fun containsAll(elements: Collection<CastlingAbility>): Boolean {
        // Folded from nothing, so that every set contains all of an empty collection, as a set
        // does.
        val mask = elements.fold(0) { acc, ability -> acc or ability.mask }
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

        inline fun difference(a: CastlingAbilities, b: CastlingAbilities): CastlingAbilities =
            CastlingAbilities(a.data xor b.data)
    }
}

@JvmInline
value class CastlingAbility(val index: Int) : Comparable<CastlingAbility> {

    inline val mask: Int
        inline get() = 1 shl index

    override inline fun compareTo(other: CastlingAbility): Int = index.compareTo(other.index)

    companion object {
        val WHITE_KING_SIDE = CastlingAbility(0)
        val WHITE_QUEEN_SIDE = CastlingAbility(1)
        val BLACK_KING_SIDE = CastlingAbility(2)
        val BLACK_QUEEN_SIDE = CastlingAbility(3)

        infix operator fun get(index: Int): CastlingAbility = CastlingAbility(index)
    }
}
