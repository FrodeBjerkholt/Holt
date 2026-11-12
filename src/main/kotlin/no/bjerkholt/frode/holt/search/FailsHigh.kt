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
package no.bjerkholt.frode.holt.search

import no.bjerkholt.frode.holt.core.Depth

/**
 * How many passes of an iteration's aspiration window have come back above it since the iteration began or a pass last
 * came back below one, and what that takes off the depth of the next pass. See [RootSearch.aspirate].
 *
 * A pass that fails high has found a move worth more than the window allowed, and the re-search is there to find out
 * how much more. That is a cheaper question than the one the iteration began with: the move is already known, and the
 * score is all that is missing, so the re-search is run [Tuning.FAIL_HIGH_REDUCTION] plies shallower for every fail
 * high in a row, never below one ply. A fail low is the opposite case, where no move has yet been shown worth playing,
 * and it gives the full depth back. Whatever depth a pass is run to, the iteration is still the iteration to its own
 * depth: the next one begins a ply deeper than that, as Stockfish's does.
 */
@JvmInline
internal value class FailsHigh(val count: Int) {

    /** One more pass come back above its window. */
    fun more(): FailsHigh = FailsHigh(count + 1)

    /** The depth the next pass of the iteration to [depth] is searched to, [plies] fewer for each fail high. */
    fun depthFor(depth: Depth, plies: Int = Tuning.FAIL_HIGH_REDUCTION): Depth =
        (depth - count * plies).coerceAtLeast(SHALLOWEST)

    companion object {
        /** None yet, which is how every iteration begins and where a fail low sets the count back to. */
        val NONE = FailsHigh(0)

        /** The least a pass is searched to, however many times the window has failed high. */
        val SHALLOWEST = Depth(1)
    }
}
