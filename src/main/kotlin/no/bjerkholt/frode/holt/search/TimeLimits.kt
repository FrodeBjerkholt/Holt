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

/**
 * The clock a move is played on, which is two limits, in milliseconds.
 *
 * [maxMillis] stops the search wherever it has got to, and an iteration it interrupts is thrown away, so it is the
 * limit to be kept from rather than aimed at. [softMillis] is the one to aim at: past it, no further iteration is
 * begun. It is stretched where the best move has just changed and shortened where it has held for several iterations,
 * by [TimePolicy], since a move that keeps changing is a position not yet understood and one that has stood for five
 * iterations is unlikely to fall in the sixth. And it is stretched or shortened again by how much of the last
 * iteration's work went into the best move. See [TimePolicy.allowance].
 *
 * Handed about as one, since two numbers of milliseconds side by side can be swapped without a word. A limit left out
 * is [Long.MAX_VALUE], which is no limit.
 */
data class TimeLimits(val maxMillis: Long = Long.MAX_VALUE, val softMillis: Long = Long.MAX_VALUE) {

    /**
     * These limits with [millis] already gone from both, for a search that is starting late against a clock that began
     * before it did. A limit that is none stays none, and one that has run out leaves a millisecond, so that the
     * search still answers.
     */
    fun late(millis: Long): TimeLimits = TimeLimits(less(maxMillis, millis), less(softMillis, millis))

    /** These limits with no mark to aim at. */
    fun withoutSoftLimit(): TimeLimits = copy(softMillis = Long.MAX_VALUE)

    companion object {
        /** No clock at all. */
        val NONE = TimeLimits()

        private fun less(limit: Long, gone: Long): Long =
            if (limit == Long.MAX_VALUE) limit else (limit - gone).coerceAtLeast(1)
    }
}
