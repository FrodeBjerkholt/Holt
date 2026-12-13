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

import kotlin.math.abs
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.core.Square

/**
 * Remembers which captures have been working, so that one that cut the search off elsewhere is tried before another
 * that takes the same piece.
 *
 * What a capture takes decides most of its order, and that needs no remembering: a queen is worth taking before a pawn
 * wherever it stands. What is left to learn is which of the captures of a kind are the ones that cut off, and the
 * table holds that per piece capturing, square captured on and kind of piece taken, which is the shape Stockfish and
 * Calvin both give it. A promotion that takes nothing is a capture here as everywhere in the search, with
 * [PieceType.NONE] for what it took.
 *
 * Scores settle towards [MAX_SCORE] the way [HistoryHeuristic]'s do, and a cutoff moves them as far, by [linear].
 * Every search thread has a table of its own.
 */
class CaptureHistory(private val linear: Boolean = true) {

    // Shorts, which MAX_SCORE keeps every score inside, take half the cache that ints would.
    private val entries = ShortArray(12 * 64 * KINDS)

    /**
     * How well [piece] taking a [captured] on [to] has done in the search so far, zero where it has not been tried.
     */
    fun score(piece: Piece, to: Square, captured: PieceType): Int = entries[indexOf(piece, to, captured)].toInt()

    /** Records that [piece] taking a [captured] on [to] caused a cutoff at [depth]. */
    fun reward(piece: Piece, to: Square, captured: PieceType, depth: Depth) =
        update(indexOf(piece, to, captured), HistoryHeuristic.bonusFor(depth, linear))

    /** Records that [piece] taking a [captured] on [to] was searched at [depth] without causing a cutoff. */
    fun penalize(piece: Piece, to: Square, captured: PieceType, depth: Depth) =
        update(indexOf(piece, to, captured), -HistoryHeuristic.bonusFor(depth, linear))

    fun clear() = entries.fill(0)

    private fun update(index: Int, bonus: Int) {
        val entry = entries[index].toInt()

        entries[index] = (entry + bonus - entry * abs(bonus) / MAX_SCORE).toShort()
    }

    private fun indexOf(piece: Piece, to: Square, captured: PieceType): Int =
        (piece.index * 64 + to.index) * KINDS + captured.index

    companion object {
        /** The same limit as [HistoryHeuristic.MAX_SCORE], which also keeps every score inside a [Short]. */
        const val MAX_SCORE = HistoryHeuristic.MAX_SCORE

        /** The six kinds of piece and [PieceType.NONE]. */
        private const val KINDS = 7
    }
}
