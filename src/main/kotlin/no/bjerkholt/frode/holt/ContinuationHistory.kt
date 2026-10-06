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

import kotlin.math.abs

/**
 * Remembers which quiet moves have worked as answers to which moves, so that a move that answered a knight landing on
 * f5 somewhere in the search is tried early the next time a knight lands on f5.
 *
 * [HistoryHeuristic] knows that a move has been good; this knows that it has been good after a particular move, which
 * says a great deal more, since what a quiet move is worth depends above all on what was just played. A move is known
 * here by the piece that made it and the square it went to, and an entry pairs a move played earlier with the move
 * being scored. The search asks about two earlier moves: the one the other side has just played, and the side to
 * move's own move before that.
 *
 * Scores settle towards [MAX_SCORE] the way [HistoryHeuristic]'s do, and a cutoff moves them as far, by [linear]. The
 * table is a little over a megabyte, and every search thread has one of its own.
 */
class ContinuationHistory(private val linear: Boolean = true) {

    private val entries = ShortArray(CONTEXTS * CONTEXTS)

    /**
     * How well [move], made by [piece], has done after the move [previous] describes. Nought where nothing is known.
     */
    fun score(previous: Int, piece: Piece, move: Move): Int =
        if (previous == NONE) 0 else entries[indexOf(previous, piece, move)].toInt()

    /** Records that [move] caused a cutoff at [depth] after [previous]. */
    fun reward(previous: Int, piece: Piece, move: Move, depth: Depth) =
        update(previous, piece, move, HistoryHeuristic.bonusFor(depth, linear))

    /** Records that [move] was searched at [depth] after [previous] without causing a cutoff. */
    fun penalize(previous: Int, piece: Piece, move: Move, depth: Depth) =
        update(previous, piece, move, -HistoryHeuristic.bonusFor(depth, linear))

    fun clear() = entries.fill(0)

    private fun update(previous: Int, piece: Piece, move: Move, bonus: Int) {
        if (previous == NONE) return

        val index = indexOf(previous, piece, move)
        val entry = entries[index].toInt()

        entries[index] = (entry + bonus - entry * abs(bonus) / MAX_SCORE).toShort()
    }

    private fun indexOf(previous: Int, piece: Piece, move: Move): Int =
        previous * CONTEXTS + contextOf(piece, move.landing)

    companion object {
        /** A move as this table knows it: the piece that made it and the square it went to. */
        fun contextOf(piece: Piece, to: Square): Int = piece.index * 64 + to.index

        /** No move to go on: the root has none before it, and a null move is not one. */
        const val NONE = -1

        /** The same limit as [HistoryHeuristic.MAX_SCORE], which also keeps every score inside a [Short]. */
        const val MAX_SCORE = HistoryHeuristic.MAX_SCORE

        /** Twelve pieces, each to any of sixty four squares. */
        private const val CONTEXTS = 12 * 64
    }
}
