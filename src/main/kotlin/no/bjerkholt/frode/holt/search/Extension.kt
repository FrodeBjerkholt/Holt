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
@file:Suppress("NOTHING_TO_INLINE")

package no.bjerkholt.frode.holt.search

/**
 * What the search makes of a move before playing it: how many plies more or fewer it is worth than the depth it was
 * given, or, as [MULTI_CUT], that the node need not be searched any further at all.
 *
 * A type of its own rather than a number of plies, because one of its answers is not a number of plies. Held as plain
 * numbers, the cutoff and the ply taken off a move that does not stand alone were both written -1, and the search took
 * every move it meant to search a ply shallower for a cutoff instead.
 */
@JvmInline
value class Extension(val plies: Int) {

    /** Whether the node is a cutoff rather than a move to be searched. */
    inline val isMultiCut: Boolean
        get() = plies == MULTI_CUT.plies

    override fun toString(): String = if (isMultiCut) "multi-cut" else plies.toString()

    companion object {
        /** The move is searched to the depth it was given. */
        val NONE = Extension(0)

        /** The move stands alone and is worth a ply of its own. */
        val SINGULAR = Extension(1)

        /** The move gives check without losing material doing it, and is worth a ply of its own. */
        val CHECK = Extension(1)

        /** The move stands far alone and is worth two plies of its own. */
        val DOUBLE = Extension(2)

        /** A ply taken off the table's move where it does not stand alone at a node expected to be cut off. */
        val NEGATIVE = Extension(-1)

        /**
         * Nothing here is worth finding out: more than one move already beats what was asked for. Kept far from any
         * number of plies a move could be given, so that no extension is ever read as one.
         */
        val MULTI_CUT = Extension(Int.MIN_VALUE)
    }
}
