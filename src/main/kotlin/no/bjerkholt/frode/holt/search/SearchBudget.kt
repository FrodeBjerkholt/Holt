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
 * What a search may spend: the depth it deepens to, the nodes it may visit and the time it may take.
 *
 * Each is a limit on its own and the first one reached ends the search, so a budget naming only a depth is a search to
 * that depth however long it takes, which is what a test wants, and one naming only a count of nodes is the same
 * search on any machine, which is what a suite wants, and a data generator too, with the count as a soft mark (see
 * below). A game is played on the clock, and the clock is two limits. [maxMillis] stops the search wherever it has got
 * to, and an iteration it interrupts is thrown away, so it is the limit to be kept from rather than aimed at.
 * [softMillis] is the one to aim at: past it, no further iteration is begun. It is stretched where the best move has
 * just changed and shortened where it has held for several iterations, by [TimePolicy], since a move that keeps
 * changing is a position not yet understood and one that has stood for five iterations is unlikely to fall in the
 * sixth. And it is stretched or shortened again by how much of the last iteration's work went into the best move. See
 * [TimePolicy.allowance].
 *
 * Nodes can be counted the same two ways. [nodes] stops the search wherever it has got to, as [maxMillis] does, and
 * [softNodes] is a mark that, once passed, lets no further iteration begin: the iteration under way when it is passed
 * is finished whole. A data generator wants the soft mark, since a search stopped part of the way into an iteration
 * has looked at some moves one ply deeper than the others, and the score it gives a position then depends on where in
 * the iteration the count ran out; one that ends on a whole iteration scores every position it keeps to the full depth
 * it reached.
 *
 * A limit left out is [Long.MAX_VALUE], which is no limit, and the depth left out is [Search.MAX_DEPTH].
 */
data class SearchBudget(
    val depth: Depth = Search.MAX_DEPTH,
    val nodes: Long = Long.MAX_VALUE,
    val maxMillis: Long = Long.MAX_VALUE,
    val softMillis: Long = Long.MAX_VALUE,
    val softNodes: Long = Long.MAX_VALUE,
) {

    /**
     * This budget with [millis] already gone from both clocks, for a search that is starting late against a clock that
     * began before it did. A clock that is no limit stays one, and a clock that has run out leaves a millisecond, so
     * that the search still answers.
     */
    fun late(millis: Long): SearchBudget =
        copy(maxMillis = less(maxMillis, millis), softMillis = less(softMillis, millis))

    /**
     * This budget with no mark to aim at, in time or in nodes, which is what a helper thread is given: it stops when
     * the first one does.
     */
    fun withoutSoftLimit(): SearchBudget = copy(softMillis = Long.MAX_VALUE, softNodes = Long.MAX_VALUE)

    companion object {
        private fun less(limit: Long, gone: Long): Long =
            if (limit == Long.MAX_VALUE) limit else (limit - gone).coerceAtLeast(1)
    }
}
