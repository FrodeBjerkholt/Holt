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

package no.bjerkholt.frode.holt

@JvmInline
value class Color(val index: Int) : Comparable<Color> {

    constructor(white: Boolean) : this(if (white) 1 else 0)

    inline val fen: Char
        get() = if (index == 1) 'w' else 'b'

    override inline fun compareTo(other: Color): Int = index.compareTo(other.index)

    companion object {

        val BLACK = Color(0)
        val WHITE = Color(1)

        fun fromFen(fen: String): Color {
            require(fen.length == 1) { "Invalid fen" }
            return Color(fen == "w")
        }

        fun fromFen(fen: Char): Color {
            return Color(fen == 'w')
        }
    }
}
