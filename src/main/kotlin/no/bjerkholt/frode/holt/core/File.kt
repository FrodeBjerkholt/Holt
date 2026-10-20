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
value class File(val index: Int) : Comparable<File> {

    inline fun toBitboard() = Bitboard(72340172838076673L shl index)

    override inline fun toString(): String = ('a' + index).toString()

    inline operator fun plus(delta: Int): File {
        return File(index + delta)
    }

    override fun compareTo(other: File): Int = index.compareTo(other.index)

    companion object {

        val A = File(0)
        val B = File(1)
        val C = File(2)
        val D = File(3)
        val E = File(4)
        val F = File(5)
        val G = File(6)
        val H = File(7)
        val NONE = File(8)

        inline operator fun get(index: Int): File = File(index)

        inline operator fun get(char: Char): File {
            return File(char.lowercaseChar() - 'a')
        }

        operator fun get(letter: String?): File? {
            if (letter == null) {
                return null
            }

            return File[letter[0]]
        }
    }
}
