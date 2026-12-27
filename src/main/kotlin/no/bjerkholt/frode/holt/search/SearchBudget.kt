/*
* This file is part of Holt, a UCI chess engine written in Kotlin.
*
* Copyright (c) 2026-2026. Frode Bjerkholt <frode.bjerkholt@gmail.com>.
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
* along with this program. If not, see <https://www.gnu.org/licenses/>.
*/
package no.bjerkholt.frode.holt.search

import no.bjerkholt.frode.holt.core.Depth

/**
 * What a search may spend: the depth it deepens to, the nodes it may visit and the time it may take.
 *
 * Each is a limit on its own and the first one reached ends the search, so a budget naming only a depth is a search to
 * that depth however long it takes, which is what a test wants, and one naming only a count of nodes is the same
 * search on any machine, which is what a suite wants, and a data generator too, with the count as a soft mark (see
 * below). A game is played on the clock, which is two limits, [time].
 *
 * Nodes can be counted the same two ways. [nodes] stops the search wherever it has got to, as [TimeLimits.maxMillis]
 * does, and [softNodes] is a mark that, once passed, lets no further iteration begin: the iteration under way when it
 * is passed is finished whole. A data generator wants the soft mark, since a search stopped part of the way into an
 * iteration has looked at some moves one ply deeper than the others, and the score it gives a position then depends on
 * where in the iteration the count ran out; one that ends on a whole iteration scores every position it keeps to the
 * full depth it reached.
 *
 * A count of nodes left out is [Long.MAX_VALUE], which is no limit, the clock left out is [TimeLimits.NONE], and the
 * depth left out is [Search.MAX_DEPTH].
 */
data class SearchBudget(
    val depth: Depth = Search.MAX_DEPTH,
    val nodes: Long = Long.MAX_VALUE,
    val time: TimeLimits = TimeLimits.NONE,
    val softNodes: Long = Long.MAX_VALUE,
) {

    /** This budget with [millis] already gone from its clock. See [TimeLimits.late]. */
    fun late(millis: Long): SearchBudget = copy(time = time.late(millis))

    /**
     * This budget with no mark to aim at, in time or in nodes, which is what a helper thread is given: it stops when
     * the first one does.
     */
    fun withoutSoftLimit(): SearchBudget = copy(time = time.withoutSoftLimit(), softNodes = Long.MAX_VALUE)
}
