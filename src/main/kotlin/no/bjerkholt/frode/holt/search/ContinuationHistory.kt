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
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.Ply
import no.bjerkholt.frode.holt.core.Square

/**
 * A move as the continuation tables know it: the piece that made it and the square it went to, one of twelve times
 * sixty four, or [NONE] where there is no move to go on.
 *
 * A type of its own rather than a number, since the search hands these about beside other numbers: a move picker was
 * once begun with a threshold for the exchanges and two of these in a row, all three of them Ints, and any two could
 * have been swapped without a word.
 */
@JvmInline
value class MoveContext(val index: Int) {

    /**
     * Whether there is no move here.
     *
     * Not inline, and against a constant rather than [NONE], on purpose. Inline, the test was spelt out with locals
     * and a read of [NONE] at every place it was asked, which took [ContinuationHistory.score] from 22 bytes of
     * bytecode to 42, past what the virtual machine inlines without counting calls, and the search measured a percent
     * slower, if not for certain. As a small method of its own it keeps score at 24, and the search as fast as before.
     */
    val isNone: Boolean
        get() = index == NONE_INDEX

    /** The square the move went to, or [Square.NONE] where there is no move: the square a recapture would land on. */
    val to: Square
        get() = if (isNone) Square.NONE else Square(index and 63)

    /**
     * The piece that made the move, which is [Piece.NONE] where there is no move: what a later node needs to teach the
     * tables about the move that led to it, after the piece has left its square.
     */
    val piece: Piece
        get() = if (isNone) Piece.NONE else Piece(index shr 6)

    override fun toString(): String = if (isNone) "none" else "$index"

    companion object {
        private const val NONE_INDEX = -1

        /** No move to go on: the root has none before it, and a null move is not one. */
        val NONE = MoveContext(NONE_INDEX)

        /** Twelve pieces, each to any of sixty four squares. */
        const val COUNT = 12 * 64

        /** [piece] going to [to], which for castling is where the king lands. */
        fun of(piece: Piece, to: Square): MoveContext = MoveContext(piece.index * 64 + to.index)
    }
}

/**
 * The move played at each ply of a line, as [MoveContext]s, held as numbers so that it is one array and no objects.
 */
@JvmInline
value class MoveContextArray(val storage: IntArray) {

    constructor(size: Int) : this(IntArray(size))

    operator fun get(ply: Ply): MoveContext = MoveContext(storage[ply.index])

    operator fun set(ply: Ply, context: MoveContext) {
        storage[ply.index] = context.index
    }
}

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

    private val entries = ShortArray(MoveContext.COUNT * MoveContext.COUNT)

    /**
     * How well [move], made by [piece], has done after the move [previous] describes. Nought where nothing is known.
     */
    fun score(previous: MoveContext, piece: Piece, move: Move): Int =
        if (previous.isNone) 0 else entries[indexOf(previous, piece, move)].toInt()

    /** Records that [move] caused a cutoff at [depth] after [previous]. */
    fun reward(previous: MoveContext, piece: Piece, move: Move, depth: Depth) =
        update(previous, piece, move, HistoryHeuristic.bonusFor(depth, linear))

    /** Records that [move] was searched at [depth] after [previous] without causing a cutoff. */
    fun penalize(previous: MoveContext, piece: Piece, move: Move, depth: Depth) =
        update(previous, piece, move, -HistoryHeuristic.bonusFor(depth, linear))

    /** Records that [move] did well after [previous] on some lesser occasion than a cutoff, at [weight]. */
    fun reward(previous: MoveContext, piece: Piece, move: Move, depth: Depth, weight: HistoryWeight) =
        update(previous, piece, move, weight.of(HistoryHeuristic.bonusFor(depth, linear)))

    /** Records that [move] did poorly after [previous] on some lesser occasion than a failed search, at [weight]. */
    fun penalize(previous: MoveContext, piece: Piece, move: Move, depth: Depth, weight: HistoryWeight) =
        update(previous, piece, move, -weight.of(HistoryHeuristic.bonusFor(depth, linear)))

    fun clear() = entries.fill(0)

    private fun update(previous: MoveContext, piece: Piece, move: Move, bonus: Int) {
        if (previous.isNone) return

        val index = indexOf(previous, piece, move)
        val entry = entries[index].toInt()

        entries[index] = (entry + bonus - entry * abs(bonus) / MAX_SCORE).toShort()
    }

    private fun indexOf(previous: MoveContext, piece: Piece, move: Move): Int =
        previous.index * MoveContext.COUNT + MoveContext.of(piece, move.landing).index

    companion object {
        /** The same limit as [HistoryHeuristic.MAX_SCORE], which also keeps every score inside a [Short]. */
        const val MAX_SCORE = HistoryHeuristic.MAX_SCORE
    }
}
