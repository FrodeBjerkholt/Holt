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

import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.core.Score.Companion.INFINITE

/**
 * The window a pass of the root is searched in: the scores strictly between [alpha] and [beta]. See
 * [RootSearch.aspirate].
 *
 * The two bounds are one thing at the root. They are drawn together round a score, they are judged together when a
 * pass comes back, and a pass that fails moves them by a rule that reads both, so they are kept together, where two
 * scores side by side could be handed over in the wrong order or have one moved and the other forgotten. Neither bound
 * ever leaves what a score can be: every window made here is held to [WHOLE].
 *
 * Only the root has it. Below the root a node raises its alpha move by move and reads its beta alone in most of what
 * it does, a few times a microsecond, and the two are passed as the numbers they are.
 *
 * Both scores are kept in the one [Long], [alpha] in its upper half and [beta] in its lower, so that a window is a
 * number as a score is and never an object.
 */
@JvmInline
internal value class RootWindow private constructor(private val bounds: Long) {

    /** The score a move has to beat to be the best of the pass. */
    val alpha: Score
        get() = Score((bounds shr Int.SIZE_BITS).toInt())

    /** The score at which a pass has found more than was guessed, and stops. */
    val beta: Score
        get() = Score(bounds.toInt())

    /** Whether this is as wide as a window goes, so that whatever comes back from it is the answer. */
    val isWhole: Boolean
        get() = this == WHOLE

    /** Whether [score] came from inside, and so is a score found, not one only bounded. */
    fun holds(score: Score): Boolean = score.isBetween(alpha, beta)

    /** Whether a pass that came back with [score] failed low: nothing reached the window. */
    fun failedLowAt(score: Score): Boolean = score <= alpha

    /**
     * The window for the pass after one that failed low at [score]: opened [delta] below that score, and its upper
     * bound brought in halfway to meet it, so that the re-search is still narrow enough to be worth having.
     */
    fun loweredTo(score: Score, delta: Int): RootWindow = between(score - delta, alpha midway beta)

    /**
     * The window for the pass after one that failed high at [score]: opened [delta] above that score, and its lower
     * bound left where it was, since the move that broke the window is known and only its score is missing.
     */
    fun raisedTo(score: Score, delta: Int): RootWindow = between(alpha, score + delta)

    override fun toString(): String = "($alpha, $beta)"

    companion object {
        /** Every score there is, for a root nothing is known of and for a guess that has plainly failed. */
        val WHOLE = between(-INFINITE, INFINITE)

        /** The window opened [delta] either side of [score], the guess an iteration begins with. */
        fun around(score: Score, delta: Int): RootWindow = between(score - delta, score + delta)

        /** The window from [alpha] to [beta], each held to what a score can be. */
        fun between(alpha: Score, beta: Score): RootWindow {
            val low = alpha.coerceAtLeast(-INFINITE)
            val high = beta.coerceAtMost(INFINITE)

            return RootWindow((low.cp.toLong() shl Int.SIZE_BITS) or (high.cp.toLong() and LOWER_HALF))
        }

        private const val LOWER_HALF = 0xFFFF_FFFFL
    }
}
