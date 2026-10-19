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
package no.bjerkholt.frode.holt

/**
 * The clock a search is measured against: when it began, how long it may take at the most, and how long it is meant to
 * take.
 *
 * Read on the thread that searches, every so often, and set again by [ponderHit] from another thread, which is why the
 * three are volatile. A clock is [start]ed by every search; a [ponderHit] that arrives before the search has begun is
 * kept, so that the search reads it as it starts instead of throwing it away.
 */
internal class SearchClock {

    /** When the clock began, by [System.nanoTime]. */
    @Volatile
    var started = 0L
        private set

    /** How long the search is meant to take, in milliseconds, or [Long.MAX_VALUE] for no mark to aim at. */
    @Volatile
    var softLimit = Long.MAX_VALUE
        private set

    /** The time, by [System.nanoTime], that the search may not go past, or [Long.MAX_VALUE] for none. */
    @Volatile
    var deadline = Long.MAX_VALUE
        private set

    /** The clock a [ponderHit] handed over, kept for a search that has not got as far as reading its own. */
    @Volatile private var handed: HandedClock? = null

    private class HandedClock(val started: Long, val softMillis: Long, val deadline: Long)

    /** Starts the clock now: [maxMillis] is the most the search may take, [softMillis] the mark to aim at. */
    fun start(maxMillis: Long, softMillis: Long) {
        val now = System.nanoTime()

        started = now
        softLimit = softMillis
        deadline = if (maxMillis == Long.MAX_VALUE) Long.MAX_VALUE else now + maxMillis * 1_000_000

        // Read after the clock above is set, so that a ponderhit that came first is not lost and
        // one that comes later sets it again itself.
        handed?.let { use(it) }
    }

    /**
     * Puts the clock on a search that has been running without one, from this moment on: the opponent played the move
     * the search was pondering on, so the time the move is to take starts now and not when the search did.
     *
     * [maxMillis] is the most the move may take from now, as [start] is given it, and [softMillis] the mark to aim at,
     * the iteration a mark falls in being the last one begun. Either may be [Long.MAX_VALUE] for no limit. Meant to be
     * called from another thread while the search runs, and takes effect at its next check.
     */
    fun ponderHit(maxMillis: Long, softMillis: Long) {
        val now = System.nanoTime()
        val deadline = if (maxMillis == Long.MAX_VALUE) Long.MAX_VALUE else now + maxMillis * 1_000_000
        val clock = HandedClock(now, softMillis, deadline)

        // Kept as well as used: the GUI sends `go ponder` and `ponderhit` close enough together
        // that the one may arrive before the thread the search runs on has begun, and a search
        // that sets its own clock as it begins would then throw this one away and ponder until
        // it was stopped. See [start].
        handed = clock
        use(clock)
    }

    /**
     * Forgets a clock [ponderHit] handed over, so that the next search does not begin with it. Called, as the search's
     * `clearStop`, before the search is handed to the thread that will run it.
     */
    fun clearPonderHit() {
        handed = null
    }

    /** Whether the time the search may take has gone. */
    fun expired(): Boolean = System.nanoTime() >= deadline

    private fun use(clock: HandedClock) {
        started = clock.started
        softLimit = clock.softMillis
        deadline = clock.deadline
    }
}
