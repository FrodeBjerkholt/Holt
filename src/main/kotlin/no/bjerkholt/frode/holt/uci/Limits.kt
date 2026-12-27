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
package no.bjerkholt.frode.holt.uci

import no.bjerkholt.frode.holt.core.Color
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.MAX_PLY
import no.bjerkholt.frode.holt.search.Search
import no.bjerkholt.frode.holt.search.TimeLimits
import no.bjerkholt.frode.holt.search.TimePolicy
import no.bjerkholt.frode.holt.search.Tuning

/**
 * What a `go` command asked the engine to do.
 *
 * Everything is optional, and anything left out means the search is not limited that way. A `go` naming none of them
 * runs until the GUI says `stop`.
 */
data class Limits(
    val depth: Depth = Search.MAX_DEPTH,
    val nodes: Long = Long.MAX_VALUE,
    val moveMillis: Long = 0,
    val whiteMillis: Long = 0,
    val blackMillis: Long = 0,
    val whiteIncrement: Long = 0,
    val blackIncrement: Long = 0,
    val movesToGo: Int = 0,
    val infinite: Boolean = false,
    /**
     * Whether the search is to be run on the move the opponent is expected to play, with the clock not running until
     * the GUI says `ponderhit`. See [Uci.ponderHit].
     */
    val ponder: Boolean = false,
    /**
     * Held back from every move for the time it takes to notice the clock and answer the GUI. See [OVERHEAD_MILLIS].
     */
    val overheadMillis: Long = OVERHEAD_MILLIS,
) {

    /** The clock [color], the side to move, plays this move on. See [millisFor] and [softMillisFor]. */
    fun timeFor(color: Color): TimeLimits = TimeLimits(maxMillis = millisFor(color), softMillis = softMillisFor(color))

    /**
     * The most [color], the side to move, may spend, or [Long.MAX_VALUE] when nothing is pressing.
     *
     * A `movetime` is an instruction and is obeyed. A clock is a budget, and a move's share of it is worked out by
     * [shareFor]. What a move is meant to take is a part of that share, see [softMillisFor], and what it may take is
     * [HARD_SHARES] of them: the room a search is given to finish the iteration it is in the middle of, or to settle a
     * best move that keeps changing. It is held to half the clock whatever the share says, so that one bad guess at
     * how long a move would take cannot lose the game on time.
     */
    fun millisFor(color: Color): Long {
        if (infinite) return Long.MAX_VALUE
        if (moveMillis > 0) return (moveMillis - overheadMillis).coerceAtLeast(1)

        val share = shareFor(color)
        if (share == NO_CLOCK) return Long.MAX_VALUE

        val remaining = if (color == Color.WHITE) whiteMillis else blackMillis

        return ((share * HARD_SHARES).coerceAtMost(remaining / 2) - overheadMillis).coerceAtLeast(1)
    }

    /**
     * What [color], the side to move, is meant to spend: once a search has used this much it does not begin another
     * iteration. [Long.MAX_VALUE] where there is no clock to budget, a `movetime` included, which is to be spent and
     * not saved.
     *
     * [SOFT_PERCENT] of the move's share rather than the whole of it, for two reasons. An iteration takes two or three
     * times as long as the one before it, so a search that stops at the first iteration to end past the mark has on
     * average spent a good deal more than the mark. And the search stretches the mark itself where the best move has
     * only just changed, see [TimePolicy], which has to be paid for out of the moves where it has not.
     */
    fun softMillisFor(color: Color): Long {
        if (infinite || moveMillis > 0) return Long.MAX_VALUE

        val share = shareFor(color)
        if (share == NO_CLOCK) return Long.MAX_VALUE

        return (share * SOFT_PERCENT / 100).coerceAtMost(millisFor(color)).coerceAtLeast(1)
    }

    /**
     * The share of its clock [color], the side to move, has for this move, or [NO_CLOCK] where it has none: an even
     * part of what is left over the moves the engine expects to still have to play, plus most of the increment, since
     * the increment comes back after the move.
     *
     * An increment below nought gives nothing back and is counted as none: three quarters of minus two is minus one,
     * which is [NO_CLOCK], and a side with twenty milliseconds left thought until it was told to stop. The clock and
     * the increment are held to [LONGEST_CLOCK], so that what is worked out from the share stays inside a long.
     */
    private fun shareFor(color: Color): Long {
        val remaining = (if (color == Color.WHITE) whiteMillis else blackMillis).coerceAtMost(LONGEST_CLOCK)
        if (remaining <= 0) return NO_CLOCK

        val increment = (if (color == Color.WHITE) whiteIncrement else blackIncrement).coerceIn(0, LONGEST_CLOCK)
        val moves = if (movesToGo > 0) movesToGo else EXPECTED_MOVES

        return remaining / moves + increment * 3 / 4
    }

    companion object {
        /**
         * Held back from every move for the time it takes to notice the clock and answer the GUI, unless the GUI has
         * said otherwise through the `MoveOverhead` option: a slow link or a busy machine wants more.
         */
        const val OVERHEAD_MILLIS = 30L

        /** Moves the game is assumed to have left when the GUI does not say. */
        val EXPECTED_MOVES = Tuning.EXPECTED_MOVES

        /** How much of a move's share of the clock the move is meant to take, in hundredths. See [softMillisFor]. */
        val SOFT_PERCENT = Tuning.SOFT_PERCENT

        /** How many of its shares of the clock a move may take at the most. See [millisFor]. */
        val HARD_SHARES = Tuning.HARD_SHARES

        /** What [shareFor] answers for a side with no clock running. */
        private const val NO_CLOCK = -1L

        /**
         * The longest clock or increment a share is worked out from, some four and a half thousand years. A share of
         * less than twice that stays inside a long through what is worked out from it: times the most [HARD_SHARES] or
         * [SOFT_PERCENT] a run may set, and the mark then through [TimePolicy.allowance], whose products on the way
         * reach some six thousand times it, where `wtime 9223372036854775807 movestogo 1` came round to a move made at
         * once.
         */
        private const val LONGEST_CLOCK = Long.MAX_VALUE / 65536

        /**
         * Reads the arguments of a `go` command.
         *
         * Each keyword takes the token after it, so anything unrecognised, such as the moves after `searchmoves`, is
         * passed over rather than upsetting what follows.
         */
        fun parse(arguments: List<String>, overheadMillis: Long = OVERHEAD_MILLIS): Limits {
            var limits = Limits(overheadMillis = overheadMillis)

            arguments.forEachIndexed { index, token ->
                val value = arguments.getOrNull(index + 1)

                limits =
                    when (token) {
                        "depth" -> limits.copy(depth = Depth(value.asInt(limits.depth.plies).coerceIn(1, MAX_PLY)))
                        "nodes" -> limits.copy(nodes = value.asLong(limits.nodes).coerceAtLeast(1))
                        // A `movetime` of nought, which a scripted driver may send, is a clock that
                        // has run out, as below, and not the lack of one; a word that is no number
                        // leaves it unset.
                        "movetime" ->
                            value?.toLongOrNull()?.let { limits.copy(moveMillis = it.coerceAtLeast(1)) } ?: limits
                        // A clock that has run out, or run past nought as some GUIs let it, is
                        // still a clock. Read as it stands it would look like no clock at all,
                        // and the engine would think until it was told to stop.
                        "wtime" -> limits.copy(whiteMillis = value.asLong(limits.whiteMillis).coerceAtLeast(1))
                        "btime" -> limits.copy(blackMillis = value.asLong(limits.blackMillis).coerceAtLeast(1))
                        "winc" -> limits.copy(whiteIncrement = value.asLong(limits.whiteIncrement))
                        "binc" -> limits.copy(blackIncrement = value.asLong(limits.blackIncrement))
                        "movestogo" -> limits.copy(movesToGo = value.asInt(limits.movesToGo))
                        "infinite" -> limits.copy(infinite = true)
                        "ponder" -> limits.copy(ponder = true)
                        else -> limits
                    }
            }

            return limits
        }

        private fun String?.asInt(fallback: Int): Int = this?.toIntOrNull() ?: fallback

        private fun String?.asLong(fallback: Long): Long = this?.toLongOrNull() ?: fallback
    }
}
