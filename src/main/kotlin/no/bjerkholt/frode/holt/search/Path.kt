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

import no.bjerkholt.frode.holt.core.Chess
import no.bjerkholt.frode.holt.core.MAX_PLY
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveArray
import no.bjerkholt.frode.holt.core.Ply
import no.bjerkholt.frode.holt.core.ScoreArray

/**
 * The line a [Search] is on, a slot a ply from the root down to the node being searched: what each ply played and how
 * each node stood. The search writes it, and its history tables and its corrections read it, each to know what led to
 * the node it is asked about.
 */
internal class Path(private val position: Chess, private val continuationHistory: Boolean) {

    /**
     * The move each ply played on the way down to the node being searched, as [ContinuationHistory] knows a move, or
     * [MoveContext.NONE] for a null move.
     */
    val played = MoveContextArray(MAX_PLY + 1)

    /**
     * The move each ply played on the way down where it was quiet, and [Move.NONE] where it was a capture, a promotion
     * or a null move: what a node needs to teach the quiet tables about the move that led to it, which [played] cannot
     * tell, having neither the square it came from nor what it took. See [Histories.rewardParentOfFailLow].
     */
    val quietPlayed = MoveArray(MAX_PLY + 1)

    /**
     * Where among the moves its node searched the move each ply played came, counting from one. Read only beside a
     * quiet move in [quietPlayed]. See [Histories.learnFromTableCutoff].
     */
    val playedNumbers = IntArray(MAX_PLY + 1)

    /**
     * The static evaluation of each node on the way down to the one being searched, from the point of view of the side
     * to move there, or [Search.NO_STATIC_EVAL] for a node in check.
     */
    val staticEvals = ScoreArray(MAX_PLY + 1)

    /**
     * Writes down that [move], [quiet] or not, is about to be played at [ply.index] as the [number]th move its node
     * searched, for the nodes below to know what led to them.
     */
    fun notePlayed(ply: Ply, move: Move, quiet: Boolean, number: Int) {
        played[ply] = contextOf(move)
        quietPlayed[ply] = if (quiet) move else Move.NONE
        playedNumbers[ply.index] = number
    }

    /**
     * Writes down that [move], a capture, is about to be played at [ply.index] outside the moves its node counts, as
     * ProbCut plays them: where it came among them is read only beside a quiet move, so it is left as it was.
     */
    fun noteCapture(ply: Ply, move: Move) {
        played[ply] = contextOf(move)
        quietPlayed[ply] = Move.NONE
    }

    /**
     * Writes down that [move] is about to be played at [ply.index] in quiescence, for the continuation tables of the
     * nodes below. [quietPlayed] and [playedNumbers] are left as they were: only the main search reads them, and none
     * of its nodes lies below one of quiescence.
     */
    fun noteQuiescence(ply: Ply, move: Move) {
        played[ply] = contextOf(move)
    }

    /** Writes down that the ply at [ply.index] passes, which leaves the node below nothing to learn about. */
    fun notePassed(ply: Ply) {
        played[ply] = MoveContext.NONE
        quietPlayed[ply] = Move.NONE
    }

    /** [move] as [ContinuationHistory] knows it, which has to be asked before the move is played. */
    private fun contextOf(move: Move): MoveContext = MoveContext.of(position.getPiece(move.from), move.landing)

    /**
     * The move played [back] plies above the node at [ply.index], or [MoveContext.NONE] where there is none, or where
     * the moves before a node are not to be taken into account at all.
     */
    fun earlier(ply: Ply, back: Int): MoveContext =
        if (!continuationHistory || ply.index < back) MoveContext.NONE else played[ply - back]
}
