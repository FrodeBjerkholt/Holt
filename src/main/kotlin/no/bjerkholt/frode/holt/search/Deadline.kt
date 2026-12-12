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
 * A moment after which work that could go on is to be left, held as the reading of [System.nanoTime] at that moment.
 *
 * It is for work done in several parts against one clock, each part asking how much is left when it starts: a part
 * handed its own length of time would have to be told how long the others took.
 */
@JvmInline
value class Deadline private constructor(private val nanos: Long) {

    /** The milliseconds left, none once the moment has gone, and [Long.MAX_VALUE] where there is no moment. */
    fun millisLeft(): Long =
        if (this == NEVER) Long.MAX_VALUE else ((nanos - System.nanoTime()) / NANOS_PER_MILLI).coerceAtLeast(0)

    /** Whether the moment has gone. */
    fun hasPassed(): Boolean = millisLeft() == 0L

    companion object {
        private const val NANOS_PER_MILLI = 1_000_000L

        /** No moment at all: the work takes as long as it takes. */
        val NEVER = Deadline(Long.MAX_VALUE)

        /** The moment [millis] from now, or [NEVER] where that is further off than the clock counts. */
        fun after(millis: Long): Deadline = Deadline(nanosAfter(System.nanoTime(), millis))
    }
}
