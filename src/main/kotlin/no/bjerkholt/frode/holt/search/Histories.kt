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
import no.bjerkholt.frode.holt.core.Color
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.MAX_PLY
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveArray
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.core.Ply
import no.bjerkholt.frode.holt.core.Score

/**
 * The history tables of a [Search], which its move pickers order the moves by and its reductions read, and everything
 * it teaches them: the cutoffs, the moves tried before a cutoff, a node that failed low, a cutoff by the table and the
 * move of the evaluation across a quiet move.
 */
internal class Histories(options: SearchOptions, private val position: Chess, private val path: Path) {

    private val captureHistory = options.captureHistory
    private val pawnHistory = options.pawnHistory
    private val captureCutoffMalus = options.captureCutoffMalus

    val history = HistoryHeuristic(options.linearHistory)
    val continuation = ContinuationHistory(options.linearHistory)
    private val captures = CaptureHistory(options.linearHistory)

    /** How the quiet moves have done by pawn structure. Neither read nor taught without [pawnHistory]. */
    val pawnHistoryTable = PawnHistory(options.linearHistory)

    /** The pickers order the captures by their history only where the search keeps one. */
    val pickerCaptures = if (captureHistory) captures else null

    /** And the quiet moves by the pawn structure only where the search keeps that table. */
    val pickerPawns = if (pawnHistory) pawnHistoryTable else null

    private val quietsTried = Array(MAX_PLY + 1) { MoveArray(MAX_TRIED) }
    private val quietCounts = IntArray(MAX_PLY + 1)

    private val capturesTried = Array(MAX_PLY + 1) { MoveArray(MAX_TRIED) }
    private val captureCounts = IntArray(MAX_PLY + 1)

    /** Forgets the moves tried at [ply.index], for a node that is about to search its own. */
    fun startNode(ply: Ply) {
        quietCounts[ply.index] = 0
        captureCounts[ply.index] = 0
    }

    /**
     * What the capture history makes of a capture, which the move picker orders the captures by as well. Nought where
     * the search keeps no such table, since nothing is ever written to it then.
     */
    fun captureHistoryOf(move: Move): Int =
        captures.score(position.getPiece(move.from), move.to, position.victimOf(move))

    /**
     * What the history tables make of a quiet [move] at [ply.index], added up: how it has done anywhere, after each of
     * the two moves before it, and with the pawns as they stand. The same sum the move picker orders the quiet moves
     * by, but for the weight the pawn structure's table is read at, which is a number of its own here, since what
     * orders the moves well need not be what reduces them well.
     */
    fun quietHistory(move: Move, ply: Ply): Int {
        val piece = position.getPiece(move.from)
        val sum =
            history.score(position.colorToMove, move) +
                continuation.score(path.earlier(ply, 1), piece, move) +
                continuation.score(path.earlier(ply, 2), piece, move)

        if (!pawnHistory) return sum

        return sum +
            pawnHistoryTable.score(PawnHistory.bucketOf(position.pawnKey), piece, move) *
                PAWN_HISTORY_REDUCTION_WEIGHT / PawnHistory.UNIT_WEIGHT
    }

    /**
     * Writes down that [move], [quiet] or a capture, is about to be searched at [ply.index], for [rewardCutoff] to
     * find.
     */
    fun rememberTried(ply: Ply, move: Move, quiet: Boolean) {
        val counts = if (quiet) quietCounts else captureCounts
        val tried = if (quiet) quietsTried[ply.index] else capturesTried[ply.index]
        val count = counts[ply.index]

        if (count < MAX_TRIED) {
            tried[count] = move
            counts[ply.index] = count + 1
        }
    }

    /**
     * Credits the move that cut the search off, and holds the moves tried before it against them.
     *
     * A quiet move is credited anywhere, after each of the two moves before this node and under its pawn structure,
     * and the quiet moves that did not cut off are held against the same way. A capture is credited in
     * [CaptureHistory] and the captures tried before it held against there; with [captureCutoffMalus], the quiet moves
     * tried before it are held against as they would have been had a quiet move cut off, since they were searched and
     * found wanting either way, and before this was done a quiet move only ever lost history to another quiet move.
     */
    fun rewardCutoff(ply: Ply, move: Move, quiet: Boolean, depth: Depth) {
        if (quiet) {
            rewardQuiet(ply, move, depth)
            penalizeQuiets(ply, move, depth)
        } else if (captureCutoffMalus) {
            penalizeQuiets(ply, move, depth)
        }

        if (captureHistory) {
            if (!quiet) captures.reward(position.getPiece(move.from), move.to, position.victimOf(move), depth)
            penalizeCaptures(ply, move, depth)
        }
    }

    /** Credits a quiet [move] anywhere, after each of the two moves before this node, and under its pawn structure. */
    private fun rewardQuiet(ply: Ply, move: Move, depth: Depth) {
        val piece = position.getPiece(move.from)

        history.reward(position.colorToMove, move, depth)
        continuation.reward(path.earlier(ply, 1), piece, move, depth)
        continuation.reward(path.earlier(ply, 2), piece, move, depth)

        if (pawnHistory) pawnHistoryTable.reward(PawnHistory.bucketOf(position.pawnKey), piece, move, depth)
    }

    /**
     * Holds every quiet move tried at [ply.index] but [move] against: anywhere, after the two moves before this node,
     * and under its pawn structure.
     */
    private fun penalizeQuiets(ply: Ply, move: Move, depth: Depth) {
        val color = position.colorToMove
        val previous = path.earlier(ply, 1)
        val beforeThat = path.earlier(ply, 2)
        val bucket = PawnHistory.bucketOf(position.pawnKey)
        val tried = quietsTried[ply.index]

        for (i in 0 ..< quietCounts[ply.index]) {
            val failed = tried[i]
            if (failed == move) continue

            val piece = position.getPiece(failed.from)

            history.penalize(color, failed, depth)
            continuation.penalize(previous, piece, failed, depth)
            continuation.penalize(beforeThat, piece, failed, depth)

            if (pawnHistory) pawnHistoryTable.penalize(bucket, piece, failed, depth)
        }
    }

    /** Holds every capture tried at [ply.index] but [move] against. */
    private fun penalizeCaptures(ply: Ply, move: Move, depth: Depth) {
        val tried = capturesTried[ply.index]

        for (i in 0 ..< captureCounts[ply.index]) {
            val failed = tried[i]
            if (failed == move) continue

            captures.penalize(position.getPiece(failed.from), failed.to, position.victimOf(failed), depth)
        }
    }

    /**
     * Credits the quiet move that led to the node at [ply.index], which has just failed low searched to [depth]: none
     * of the answers to it reached alpha, so it was a good move for the side that played it, whatever the node above
     * makes of it in the end. Taught as a cutoff teaches it, at [FAIL_LOW_BONUS_WEIGHT], by the moves before it, two
     * and three plies above this node, and under the pawn structure where the move was not a pawn's, since only then
     * are the pawns here as they stood where it was played: the move is quiet, so it took nothing, and of the quiet
     * moves only a pawn's changes where the pawns stand. Stockfish credits the move that led to a node that failed
     * low; Holt follows the technique without its code.
     *
     * A node the clock stopped never comes here, since it returns as soon as a move it searched comes back stopped, so
     * an upper bound that only says the search was cut short teaches nothing.
     */
    fun rewardParentOfFailLow(ply: Ply, depth: Depth) {
        if (ply.index < 1 || depth < FAIL_LOW_BONUS_MIN_DEPTH) return

        val move = path.quietPlayed[ply - 1]
        if (move == Move.NONE) return

        val piece = path.played[ply - 1].piece

        rewardQuietAt(
            position.colorToMove.opposite,
            piece,
            move,
            path.earlier(ply, 2),
            path.earlier(ply, 3),
            pawnsAsPlayed = piece.type != PieceType.PAWN,
            depth,
            FAIL_LOW_BONUS_WEIGHT,
        )
    }

    /**
     * Learns from the table cutting the node at [ply.index] off at or above beta with [move] as its move, the node
     * having been asked for [depth]. A quiet table move is credited as a cutoff credits it, at
     * [TABLE_CUTOFF_BONUS_WEIGHT], since the node would have been cut off by it had it been searched. And the quiet
     * move that led here is held against after the moves before it, at [TABLE_CUTOFF_MALUS_WEIGHT], where it came
     * before the [TABLE_CUTOFF_MALUS_MOVES]th move its node searched: it was ordered early and refuted at once.
     * Stockfish learns both on a cutoff by its table; Holt follows the technique without its code.
     *
     * The table's move is checked to be a move of the side to move's own piece before it is taught, since a table
     * shared by every key that falls on a slot can hold a move for another position.
     */
    fun learnFromTableCutoff(move: Move, ply: Ply, depth: Depth) {
        val color = position.colorToMove
        val piece = position.getPiece(move.from)

        if (move != Move.NONE && piece != Piece.NONE && piece.color == color && !position.isTactical(move)) {
            rewardQuietAt(
                color,
                piece,
                move,
                path.earlier(ply, 1),
                path.earlier(ply, 2),
                pawnsAsPlayed = true,
                depth,
                TABLE_CUTOFF_BONUS_WEIGHT,
            )
        }

        if (ply.index < 1) return

        val previous = path.quietPlayed[ply - 1]
        if (previous == Move.NONE || path.playedNumbers[ply.index - 1] >= TABLE_CUTOFF_MALUS_MOVES) return

        val previousPiece = path.played[ply - 1].piece

        continuation.penalize(path.earlier(ply, 2), previousPiece, previous, depth, TABLE_CUTOFF_MALUS_WEIGHT)
        continuation.penalize(path.earlier(ply, 3), previousPiece, previous, depth, TABLE_CUTOFF_MALUS_WEIGHT)
    }

    /**
     * Teaches the quiet move that led to the node at [ply.index] by how the static evaluation moved across it, now
     * that the node has its own, [staticEval]: credited for the side that played it as far as its evaluation fell for
     * the side to move here, and held against as far as it rose. One table write a node, against the many a cutoff
     * makes, and it reaches the moves a node searched that never cut anything off, which the other occasions say
     * nothing of.
     *
     * The two evaluations are each from the side to move's point of view, so their sum is what the move did for the
     * side that played it, taken negatively: a move that left the opponent worse off than its player stood before it
     * was a good one, whatever the search makes of it in the end. The sum is held between [EVAL_DIFFERENCE_FLOOR] and
     * [EVAL_DIFFERENCE_CEILING], so that a move into a tactic the evaluation misread teaches no more than a good
     * positional move, and [EVAL_DIFFERENCE_OFFSET] is added, so that a move that kept the evaluation level counts as
     * a little good: the quiet moves a search plays are mostly sound, and an evaluation that never moves is what most
     * of them leave behind. The pawn history is taught too, at [EVAL_DIFFERENCE_PAWN_SCALE], and only where the move
     * was not a pawn's, since only then are the pawns here as they stood where it was played.
     *
     * Nothing is taught where the move was a capture, a promotion or a null move, whose effect on the evaluation is
     * what they took or made rather than how well they were chosen, nor where either node was in check, which has no
     * evaluation worth comparing. Stockfish teaches its main and pawn histories this way, as do Calvin (its "dynamic
     * policy") and others; Holt follows the technique without its code.
     */
    fun learnFromEvalDifference(ply: Ply, staticEval: Score) {
        if (ply.index < 1) return

        val move = path.quietPlayed[ply - 1]
        if (move == Move.NONE) return

        val before = path.staticEvals[ply - 1]
        if (before == Search.NO_STATIC_EVAL) return

        val bonus = evalDifferenceBonus(before, staticEval)
        val piece = path.played[ply - 1].piece

        history.adjust(position.colorToMove.opposite, move, bonus * EVAL_DIFFERENCE_SCALE)

        if (pawnHistory && EVAL_DIFFERENCE_PAWN_SCALE != 0 && piece.type != PieceType.PAWN) {
            pawnHistoryTable.adjust(
                PawnHistory.bucketOf(position.pawnKey),
                piece,
                move,
                bonus * EVAL_DIFFERENCE_PAWN_SCALE,
            )
        }
    }

    /**
     * Credits a quiet [move] by [piece] of [color] on one of the lesser occasions, at [weight]: anywhere, after
     * [previous] and [beforeThat], and under the pawn structure of the node it is asked at where [pawnsAsPlayed].
     */
    private fun rewardQuietAt(
        color: Color,
        piece: Piece,
        move: Move,
        previous: MoveContext,
        beforeThat: MoveContext,
        pawnsAsPlayed: Boolean,
        depth: Depth,
        weight: HistoryWeight,
    ) {
        history.reward(color, move, depth, weight)
        continuation.reward(previous, piece, move, depth, weight)
        continuation.reward(beforeThat, piece, move, depth, weight)

        if (pawnHistory && pawnsAsPlayed) {
            pawnHistoryTable.reward(PawnHistory.bucketOf(position.pawnKey), piece, move, depth, weight)
        }
    }

    companion object {
        /**
         * The most quiet moves, and the most captures, a node remembers having tried; past it the rest go untaught.
         */
        const val MAX_TRIED = 64

        /** What [PawnHistory] is read at in [quietHistory], out of [PawnHistory.UNIT_WEIGHT]. */
        val PAWN_HISTORY_REDUCTION_WEIGHT = Tuning.PAWN_HISTORY_REDUCTION_WEIGHT

        /** What the lesser occasions the quiet tables are taught on count for. See [rewardParentOfFailLow]. */
        val FAIL_LOW_BONUS_WEIGHT = HistoryWeight(Tuning.FAIL_LOW_BONUS_PERCENT)
        val FAIL_LOW_BONUS_MIN_DEPTH = Tuning.FAIL_LOW_BONUS_MIN_DEPTH

        /** See [learnFromTableCutoff]. */
        val TABLE_CUTOFF_BONUS_WEIGHT = HistoryWeight(Tuning.TABLE_CUTOFF_BONUS_PERCENT)
        val TABLE_CUTOFF_MALUS_WEIGHT = HistoryWeight(Tuning.TABLE_CUTOFF_MALUS_PERCENT)
        val TABLE_CUTOFF_MALUS_MOVES = Tuning.TABLE_CUTOFF_MALUS_MOVES

        /** See [learnFromEvalDifference]. */
        val EVAL_DIFFERENCE_FLOOR = Tuning.EVAL_DIFFERENCE_FLOOR
        val EVAL_DIFFERENCE_CEILING = Tuning.EVAL_DIFFERENCE_CEILING
        val EVAL_DIFFERENCE_OFFSET = Tuning.EVAL_DIFFERENCE_OFFSET
        val EVAL_DIFFERENCE_SCALE = Tuning.EVAL_DIFFERENCE_SCALE
        val EVAL_DIFFERENCE_PAWN_SCALE = Tuning.EVAL_DIFFERENCE_PAWN_SCALE

        /**
         * What the quiet move between two nodes evaluated at [before] and [after], each from its own side to move's
         * point of view, is taught for the side that played it, before a table's scale: how far the evaluation fell
         * for the side to move after it, held between [EVAL_DIFFERENCE_FLOOR] and [EVAL_DIFFERENCE_CEILING], with
         * [EVAL_DIFFERENCE_OFFSET] added. See [learnFromEvalDifference].
         */
        fun evalDifferenceBonus(before: Score, after: Score): Int =
            (-(before.cp + after.cp)).coerceIn(EVAL_DIFFERENCE_FLOOR, EVAL_DIFFERENCE_CEILING) + EVAL_DIFFERENCE_OFFSET
    }
}
