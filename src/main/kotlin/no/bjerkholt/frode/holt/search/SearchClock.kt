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

/**
 * The clock a search is measured against: when it began, how long it may take at the most, and how long it is meant to
 * take.
 *
 * Read on the thread that searches, every so often, and set again by [ponderHit] from another thread, which is why the
 * three are volatile. A clock is [start]ed by every search; a [ponderHit] that arrives before the search has begun is
 * kept, so that the search reads it as it starts instead of throwing it away.
 */
internal class SearchClock {

    /** When the clock began, by [System.nanoTime], in nanoseconds. */
    @Volatile
    var startedNanos = 0L
        private set

    /** How long the search is meant to take, in milliseconds, or [Long.MAX_VALUE] for no mark to aim at. */
    @Volatile
    var softMillis = Long.MAX_VALUE
        private set

    /**
     * The time, by [System.nanoTime] in nanoseconds, that the search may not go past, or [Long.MAX_VALUE] for none.
     */
    @Volatile
    var deadlineNanos = Long.MAX_VALUE
        private set

    /**
     * Whether the search has the answer it will give and goes on only because nobody has asked for it yet: set by the
     * search of a root with one move to play, once that move has a score and there is no mark to aim at. A mark that a
     * [ponderHit] brings is then passed the moment it comes, see [expired]. Read and written on the thread that
     * searches alone, and cleared by [start].
     */
    var settled = false

    /** The clock a [ponderHit] handed over, kept for a search that has not got as far as reading its own. */
    @Volatile private var handed: HandedClock? = null

    private class HandedClock(val startedNanos: Long, val softMillis: Long, val deadlineNanos: Long)

    /** Starts the clock now: [maxMillis] is the most the search may take, [softMillis] the mark to aim at. */
    fun start(maxMillis: Long, softMillis: Long) {
        val now = System.nanoTime()

        settled = false
        startedNanos = now
        this.softMillis = softMillis
        deadlineNanos = nanosAfter(now, maxMillis)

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
        val clock = HandedClock(now, softMillis, nanosAfter(now, maxMillis))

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

    /**
     * Whether the time the search may take has gone: the deadline is passed, or the search is [settled] and has been
     * given a mark to aim at, which an answer with nothing to choose it from does not wait for.
     */
    fun expired(): Boolean = System.nanoTime() >= deadlineNanos || (settled && softMillis != Long.MAX_VALUE)

    /** The milliseconds since the clock began. */
    fun millisSoFar(): Long = millisSince(startedNanos)

    private fun use(clock: HandedClock) {
        startedNanos = clock.startedNanos
        softMillis = clock.softMillis
        deadlineNanos = clock.deadlineNanos
    }
}

private const val NANOS_PER_MILLI = 1_000_000L

/**
 * The reading of [System.nanoTime] [millis] on from [now], or [Long.MAX_VALUE], no moment at all, where that is
 * further off than a reading holds. Ten thousand million seconds in nanoseconds is past the largest reading, and
 * worked out plainly came round to a moment long gone: `go movetime 10000000000000` answered at once. Less than nought
 * is now.
 */
internal fun nanosAfter(now: Long, millis: Long): Long {
    // Asked first, so that no limit is no moment whatever the clock's readings start from.
    if (millis >= Long.MAX_VALUE / NANOS_PER_MILLI) return Long.MAX_VALUE

    val at = now + millis.coerceAtLeast(0) * NANOS_PER_MILLI

    return if (at < now) Long.MAX_VALUE else at
}

/**
 * The milliseconds gone since [startedNanos], a reading of [System.nanoTime]: how long a search or a command has
 * taken, worked out the one way wherever it is asked.
 */
internal fun millisSince(startedNanos: Long): Long = (System.nanoTime() - startedNanos) / NANOS_PER_MILLI
