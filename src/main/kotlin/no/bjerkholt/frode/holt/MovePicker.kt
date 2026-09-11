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
 * Hands out the legal moves of a position in the order a search wants to try them: captures that win material, then
 * quiet moves, then captures that lose it.
 *
 * Captures are ranked most valuable victim first and, among equal victims, least valuable attacker first. Whether a
 * capture counts as winning is decided by [seeGreaterOrEqual] against a threshold, so a queen grab that loses the
 * queen to a recapture is searched after the quiet moves rather than before them.
 *
 * Moves are handed out by scanning for the best remaining score on each call rather than by sorting up front. A search
 * usually stops after the first few moves, and this way the rest is never ordered. The scan works over a plain
 * [IntArray] of scores: sorting [Move] through a [Comparator] would box every value class it touches, and
 * [Move.compareTo] compares the moves by their text.
 *
 * A single instance is meant to be reused across the nodes of one ply, via [reset].
 */
class MovePicker(private val position: Position) {

    private val moves = UShortArray(MoveList.MAX_MOVES)
    private val scores = IntArray(MoveList.MAX_MOVES)

    private var count = 0
    private var index = 0

    /** Moves still to be handed out. */
    val remaining: Int
        get() = count - index

    /** Takes the legal moves of the current position and scores them, classifying captures against [threshold]. */
    fun reset(threshold: Int = 0) {
        val legalMoves = position.legalMoves

        count = legalMoves.size
        index = 0

        for (i in 0 ..< count) {
            val move = legalMoves[i]
            moves[i] = move.data
            scores[i] = score(move, threshold)
        }
    }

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

    private fun score(move: Move, threshold: Int): Int {
        val moveType = move.type
        val enPassant = moveType == MoveType.EN_PASSANT
        val promotion = moveType == MoveType.PROMOTION
        val captured = position.getPiece(move.to)

        if (captured == Piece.NONE && !enPassant && !promotion) return QUIET

        val victim = if (enPassant) PieceValues[PieceType.PAWN] else PieceValues[captured.type]
        val attacker = PieceValues[position.getPiece(move.from).type]

        var value = victim * VICTIM_WEIGHT - attacker
        if (promotion) value += PieceValues[move.promoteTo] - PieceValues[PieceType.PAWN]

        return if (position.seeGreaterOrEqual(move, threshold)) WINNING + value else LOSING + value
    }

    private companion object {
        /** Weighted so the victim decides the order and the attacker only breaks ties. */
        const val VICTIM_WEIGHT = 16

        const val WINNING = 1 shl 20
        const val QUIET = 0
        const val LOSING = -(1 shl 20)
    }
}
