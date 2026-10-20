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
value class Rank(val index: Int) {

    inline fun toBitboard() = Bitboard(255L shl (index * 8))

    override inline fun toString(): String {
        return (index + 1).toString()
    }

    companion object {

        val ONE = Rank(0)
        val TWO = Rank(1)
        val THREE = Rank(2)
        val FOUR = Rank(3)
        val FIVE = Rank(4)
        val SIX = Rank(5)
        val SEVEN = Rank(6)
        val EIGHT = Rank(7)
        val NONE = Rank(8)

        inline operator fun get(index: Int) = Rank(index)

        inline operator fun get(digit: Char) = Rank(digit.digitToInt() - 1)
    }
}
