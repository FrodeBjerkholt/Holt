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
@file:OptIn(ExperimentalUnsignedTypes::class)

package no.bjerkholt.frode.holt

/**
 * Whether [move] changes the material on the board, which is what a quiescence search follows. Castling is held as the
 * king onto its own rook, which is no capture.
 */
fun Position.isTactical(move: Move): Boolean =
    move.type != MoveType.CASTLING &&
        (getPiece(move.to) != Piece.NONE || move.type == MoveType.EN_PASSANT || move.type == MoveType.PROMOTION)

/**
 * The kind of piece [move] takes: a pawn for a capture en passant, whose victim is not on the square moved to, and
 * [PieceType.NONE] for a promotion that takes nothing.
 */
fun Position.victimOf(move: Move): PieceType =
    if (move.type == MoveType.EN_PASSANT) PieceType.PAWN else getPiece(move.to).type

/**
 * Hands out the legal moves of a position in the order a search wants to try them: the transposition table's move,
 * then captures that win material, then the killers of this ply, then the remaining quiet moves ordered by how well
 * they have done elsewhere in the search and after the moves that led here, and last the captures that lose material.
 *
 * Captures are ranked most valuable victim first and, among equal victims, least valuable attacker first, with how the
 * capture has done in the search so far added where there is a [CaptureHistory] to ask. Whether a capture counts as
 * winning is decided by [See] against a threshold, so a queen grab that loses the queen to a recapture is searched
 * after the quiet moves rather than before them.
 *
 * Moves are handed out by scanning for the best remaining score on each call rather than by sorting up front. A search
 * usually stops after the first few moves, and this way the rest is never ordered. The scan works over a plain
 * [IntArray] of scores: sorting [Move] through a [Comparator] would box every value class it touches, and
 * [Move.compareTo] compares the moves by their text.
 *
 * A single instance is meant to be reused across the nodes of one ply, via [reset].
 */
class MovePicker(
    private val position: Position,
    /** Share one instance across every ply: the point of the table is what it learns from the whole search. */
    private val history: HistoryHeuristic = HistoryHeuristic(),
    /** Shared the same way, or none at all to order the quiet moves by [history] alone. */
    private val continuation: ContinuationHistory? = null,
    /** Shared the same way, or none at all to order the captures by what they take alone. */
    private val captures: CaptureHistory? = null,
) {

    private val moves = UShortArray(MoveList.MAX_MOVES)
    private val scores = IntArray(MoveList.MAX_MOVES)

    /**
     * One exchange evaluator a colour, since each is built knowing which side of the board is its own.
     *
     * Both are kept rather than the one for this ply's colour, because a ply does not have a colour: a null move hands
     * the turn over without going anywhere, so the same picker can be asked about either side.
     */
    private val whiteSee = See(position, position.whiteSide, position.blackSide)
    private val blackSee = See(position, position.blackSide, position.whiteSide)

    private var count = 0
    private var index = 0

    private var firstKiller = Move.NONE
    private var secondKiller = Move.NONE

    // The moves played one and two plies before this position, as ContinuationHistory knows them.
    private var previous = ContinuationHistory.NONE
    private var beforeThat = ContinuationHistory.NONE

    /** Moves still to be handed out. */
    val remaining: Int
        get() = count - index

    /**
     * Takes the legal moves of the current position and scores them, classifying captures against [threshold].
     *
     * [transpositionMove] is tried first whatever it is, since a move that was best in an earlier search of this
     * position is the likeliest to cut off again. A move that is not legal here, as happens when a transposition table
     * entry belongs to a different position, simply never matches and is ignored.
     *
     * Killers are deliberately left alone: they belong to the ply rather than to one node, and are what makes them
     * useful for the siblings searched after this one.
     *
     * [previous] and [beforeThat] are the moves played one and two plies before this position, as
     * [ContinuationHistory] knows them, and the quiet moves are scored by how well they have done after those as well
     * as anywhere.
     */
    fun reset(
        threshold: Int = 0,
        transpositionMove: Move = Move.NONE,
        previous: Int = ContinuationHistory.NONE,
        beforeThat: Int = ContinuationHistory.NONE,
    ) {
        val legalMoves = position.legalMoves

        count = legalMoves.size
        index = 0

        this.previous = previous
        this.beforeThat = beforeThat

        val color = position.colorToMove

        for (i in 0 ..< count) {
            val move = legalMoves[i]
            moves[i] = move.data
            scores[i] = score(move, threshold, transpositionMove, color)
        }
    }

    /**
     * Remembers a quiet move that caused a beta cutoff at this ply, so its siblings try it early.
     *
     * The two most recent are kept. A capture passed here would never match, since captures are ordered on the
     * material they win before killers are consulted.
     */
    fun addKiller(move: Move) {
        if (move == firstKiller) return

        secondKiller = firstKiller
        firstKiller = move
    }

    /** Whether [move] is one of the quiet moves that cut off a sibling at this ply. See [addKiller]. */
    fun isKiller(move: Move): Boolean = move == firstKiller || move == secondKiller

    /** The next best move, or [Move.NONE] once every move has been handed out. */
    fun next(): Move {
        if (index >= count) return Move.NONE

        var best = index

        for (i in index + 1 ..< count) {
            if (scores[i] > scores[best]) best = i
        }

        if (best != index) {
            val move = moves[best]
            moves[best] = moves[index]
            moves[index] = move

            val score = scores[best]
            scores[best] = scores[index]
            scores[index] = score
        }

        return Move(moves[index++])
    }

    /**
     * Loads only the moves that change material and are not an outright loss by [threshold], which is what a
     * quiescence search wants: it follows the exchanges to a quiet position rather than searching everything.
     */
    fun resetTactical(threshold: Int = 0, transpositionMove: Move = Move.NONE) {
        val legalMoves = position.legalMoves

        count = 0
        index = 0

        for (i in 0 ..< legalMoves.size) {
            val move = legalMoves[i]

            if (!position.isTactical(move)) continue
            if (!see(move, threshold)) continue

            moves[count] = move.data
            scores[count] = if (move == transpositionMove) TRANSPOSITION else materialSwing(move)
            count++
        }
    }

    private fun score(move: Move, threshold: Int, transpositionMove: Move, color: Color): Int {
        if (move == transpositionMove) return TRANSPOSITION

        if (!position.isTactical(move)) {
            return when (move) {
                firstKiller -> KILLER + 1
                secondKiller -> KILLER
                else -> history.score(color, move) + continuationScore(move)
            }
        }

        val value = materialSwing(move) + captureScore(move)

        return if (see(move, threshold)) WINNING + value else LOSING + value
    }

    /** How well a quiet [move] has done after the two moves before it, nought with no table to ask. */
    private fun continuationScore(move: Move): Int {
        val table = continuation ?: return 0
        val piece = position.getPiece(move.from)

        return table.score(previous, piece, move) + table.score(beforeThat, piece, move)
    }

    /**
     * How well a capture has done in the search so far, scaled down to sit between what it takes and what takes it:
     * nought with no table to ask.
     */
    private fun captureScore(move: Move): Int {
        val table = captures ?: return 0

        return table.score(position.getPiece(move.from), move.to, position.victimOf(move)) / CAPTURE_HISTORY_DIVISOR
    }

    /** Whether the exchange on this move clears [threshold], asked of whichever side is to move. */
    private fun see(move: Move, threshold: Int): Boolean =
        (if (position.isWhiteToMove()) whiteSee else blackSee).greaterOrEqual(move, threshold)

    /** Most valuable victim first, and among equal victims the least valuable attacker. */
    private fun materialSwing(move: Move): Int {
        val victim = PieceValues[position.victimOf(move)]
        val attacker = PieceValues[position.getPiece(move.from).type]

        var value = victim * VICTIM_WEIGHT - attacker
        if (move.type == MoveType.PROMOTION) value += PieceValues[move.promoteTo] - PieceValues[PieceType.PAWN]

        return value
    }

    private companion object {
        /**
         * Weighted so the victim decides the order and the attacker only breaks ties, the one exception being the two
         * minor pieces, which are near enough in value for a capture's history to put a bishop before a knight.
         */
        const val VICTIM_WEIGHT = 16

        /**
         * What a capture's history is divided by before it is added to its material: at most a thousand or so either
         * way, which is more than the attacker's value and so decides among captures of one kind of piece, and less
         * than the sixteen hundred that part a pawn from the next piece up.
         */
        const val CAPTURE_HISTORY_DIVISOR = 16

        // Far enough apart that neither a victim and attacker combination nor the history scores
        // added together can carry a move out of the band it belongs to.
        const val TRANSPOSITION = 1 shl 24
        const val WINNING = 1 shl 20
        const val KILLER = 1 shl 16
        const val LOSING = -(1 shl 20)
    }
}
