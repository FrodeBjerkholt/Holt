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

package no.bjerkholt.frode.holt.syzygy

import kotlin.math.sign

/**
 * Win, draw or loss for the side to move, as the tables have it: [LOSS], [BLESSED_LOSS], [DRAW], [CURSED_WIN] or
 * [WIN], each better than the one before.
 *
 * A cursed win is a win that the fifty move rule turns into a draw, and a blessed loss is the same from the other
 * side.
 */
@JvmInline
value class Wdl(val value: Int) : Comparable<Wdl> {

    /** The same result, seen by the other side. */
    inline operator fun unaryMinus() = Wdl(-value)

    override inline fun compareTo(other: Wdl): Int = value.compareTo(other.value)

    /** Plus one for a win of either kind, minus one for a loss of either kind, and nought for a draw. */
    inline val sign: Int
        get() = value.sign

    companion object {
        val LOSS = Wdl(-2)
        val BLESSED_LOSS = Wdl(-1)
        val DRAW = Wdl(0)
        val CURSED_WIN = Wdl(1)
        val WIN = Wdl(2)
    }
}
