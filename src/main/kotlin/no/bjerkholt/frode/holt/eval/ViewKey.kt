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
package no.bjerkholt.frode.holt.eval

/**
 * What one point of view uses of a [Network]: the set of switches for the bucket its king stands in, and whether it
 * sees the board in a mirror, so that a king on the e to h files reads the board as though it stood on the a to d
 * files. See [Shape.key].
 *
 * Packed into one number, the bucket times two and one more for the mirror, because the accumulator looks it up for
 * every piece it adds or takes away and keeps its cache of sums by it: as a number it is an index, and taking it apart
 * is a shift and a mask. A network of the first format has one bucket and no mirror, so its every point of view has
 * the key [PLAIN].
 */
@JvmInline
value class ViewKey(val packed: Int) {

    constructor(bucket: Int, mirrored: Boolean) : this(bucket * 2 + (if (mirrored) 1 else 0))

    /**
     * The set of switches this point of view uses: its king bucket, counted on from the first of its stage of the
     * game's sets where the network keeps the stages apart. See [Shape.key].
     */
    val bucket: Int
        get() = packed shr 1

    /** Whether this point of view sees the board in a mirror, its files a to h read as h to a. */
    val mirrored: Boolean
        get() = packed and 1 != 0

    /** Whether this is [STALE], a key saying the sum is to be built again before it is read. */
    val isStale: Boolean
        get() = packed == STALE_PACKED

    companion object {
        /** What [STALE] holds, a number no bucket and mirror pack to. */
        const val STALE_PACKED = -1

        /** The first bucket without a mirror, all a network of the first format has. */
        val PLAIN = ViewKey(0)

        /** Says that a point of view's sum is to be built again, from the board, before it is read. */
        val STALE = ViewKey(STALE_PACKED)
    }
}
