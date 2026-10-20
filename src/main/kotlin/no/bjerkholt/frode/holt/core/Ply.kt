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
 * The deepest ply a search goes down to. The tables a search keeps by ply hold one more, for the node at this ply that
 * is evaluated rather than searched.
 */
const val MAX_PLY = 128

/**
 * How many plies a node stands from the root of the search it is in, which is also how many moves have been made
 * since.
 *
 * Counted up as the search goes down, where [Depth] is counted down, and the two are kept apart because the search
 * passes both beside each other in the same signatures. A ply is moved by a number of plies and two of them taken
 * apart give the plies between them; it is never added to another ply, and it is not a depth.
 */
@JvmInline
value class Ply(val index: Int) : Comparable<Ply> {

    inline operator fun plus(plies: Int): Ply = Ply(index + plies)

    inline operator fun minus(plies: Int): Ply = Ply(index - plies)

    /** The plies by which this node stands below [other], negative where it stands above. */
    inline operator fun minus(other: Ply): Int = index - other.index

    override inline operator fun compareTo(other: Ply): Int = index.compareTo(other.index)

    override fun toString(): String = index.toString()

    companion object {
        /** The root itself. */
        val ROOT = Ply(0)
    }
}
