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

/**
 * How many plies a search is to look ahead from a node, counted down as it goes: the depth a node was asked for, the
 * depth an entry in the transposition table was searched to, the depth a history table rewards a move at.
 *
 * Kept apart from [Ply], which counts the other way and goes up as the depth goes down. A depth is moved by a number
 * of plies, which is how a reduction or an extension is written, and two of them taken apart give the plies between
 * them. What a depth is multiplied by, divided into or looked up by is its [plies], said so where it is done.
 */
@JvmInline
value class Depth(val plies: Int) : Comparable<Depth> {

    inline operator fun plus(extra: Int): Depth = Depth(plies + extra)

    inline operator fun minus(fewer: Int): Depth = Depth(plies - fewer)

    /** The plies by which this depth is deeper than [other], negative where it is shallower. */
    inline operator fun minus(other: Depth): Int = plies - other.plies

    override inline operator fun compareTo(other: Depth): Int = plies.compareTo(other.plies)

    inline infix fun max(other: Depth): Depth = if (plies >= other.plies) this else other

    inline infix fun min(other: Depth): Depth = if (plies <= other.plies) this else other

    inline fun coerceAtLeast(floor: Depth): Depth = if (plies < floor.plies) floor else this

    inline fun coerceAtMost(ceiling: Depth): Depth = if (plies > ceiling.plies) ceiling else this

    override fun toString(): String = plies.toString()

    companion object {
        /** No plies left, which is where the search stops looking ahead and plays out the captures. */
        val ZERO = Depth(0)
    }
}
