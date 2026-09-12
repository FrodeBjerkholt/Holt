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

import kotlin.math.abs
import kotlin.math.ln

/** What a search settled on. */
data class SearchResult(val bestMove: Move, val score: Int, val depth: Int, val nodes: Long)

/**
 * Principal variation search, an alpha beta search that bets on the move ordering being right.
 *
 * The first move of a node is searched with the full window. Every move after it is expected to be worse, so it is
 * first tried with a null window, which is cheap to refute. Only when one of them looks better than the best so far is
 * it searched again properly. That bet pays off exactly as often as the move ordering is good, which is what the
 * transposition move, the captures, the killers and the history table are all for.
 *
 * Leaf positions are handed to [quiescence] rather than evaluated where they stand, so that a position is only scored
 * once the captures have run out. Without that, a search stopping in the middle of an exchange believes whatever the
 * last capture left on the board.
 */
class Search(
    private val position: Chess,
    private val evaluator: StaticEvaluator = DefaultEvaluator(),
    private val table: TranspositionTable = TranspositionTable(),
    /** Turning this off searches every move to full depth, which is slower but useful when a result looks wrong. */
    private val pruning: Boolean = true,
) {

    private val history = HistoryHeuristic()
    private val pickers = Array(MAX_PLY + 1) { MovePicker(position, history) }

    private val quietsTried = Array(MAX_PLY + 1) { UShortArray(MAX_QUIETS) }
    private val quietCounts = IntArray(MAX_PLY + 1)

    private var nodes = 0L
    private var nodeLimit = Long.MAX_VALUE
    private var deadline = Long.MAX_VALUE
    private var stopped = false

    /** Written by whoever wants the search to give up, read by the thread running it. */
    @Volatile private var aborted = false

    /**
     * Asks a running search to give up. Meant to be called from another thread, and takes effect at the search's next
     * check rather than at once, so the caller should wait for [search] to return.
     */
    fun stop() {
        aborted = true
    }

    /**
     * Clears a previous [stop], readying this search for another one.
     *
     * Call it before handing the search to the thread that will run it, so that a stop arriving straight afterwards
     * cannot be cleared by the very search it was meant to stop.
     */
    fun clearStop() {
        aborted = false
    }

    /**
     * Searches to [maxDepth], deepening one ply at a time so that each iteration can order its moves by what the last
     * one learned, and so that there is always a usable move if the search is cut short.
     *
     * [onIteration] is handed the result of each iteration as it finishes, from the searching thread and with the
     * position back at the root.
     */
    fun search(
        maxDepth: Int,
        maxNodes: Long = Long.MAX_VALUE,
        maxMillis: Long = Long.MAX_VALUE,
        onIteration: (SearchResult) -> Unit = {},
    ): SearchResult {
        nodes = 0
        nodeLimit = maxNodes
        deadline = if (maxMillis == Long.MAX_VALUE) Long.MAX_VALUE else System.nanoTime() + maxMillis * 1_000_000
        stopped = false

        table.newSearch()

        var best = SearchResult(Move.NONE, terminalOrEvaluated(), 0, 0)

        for (depth in 1..maxDepth.coerceAtMost(MAX_PLY)) {
            val result = searchRoot(depth, best.bestMove)

            // An interrupted iteration has only looked at some of the moves, so the previous one is
            // the honest answer.
            if (stopped && best.bestMove != Move.NONE) break

            // An iteration cut short before it scored even one move knows nothing about the
            // position, and the empty window it opened with would read as a mate. It keeps the
            // score the search already had.
            best = if (result.score == -INFINITE) result.copy(score = best.score) else result

            onIteration(best)

            if (stopped || isMate(result.score)) break
        }

        return best.copy(nodes = nodes)
    }

    private fun terminalOrEvaluated(): Int {
        val state = position.gameState
        return if (state.finished) terminalScore(state, 0) else evaluator.evaluate(position)
    }

    private fun searchRoot(depth: Int, previousBest: Move): SearchResult {
        val state = position.gameState
        if (state.finished) return SearchResult(Move.NONE, terminalScore(state, 0), depth, nodes)

        val picker = pickers[0]
        picker.reset(transpositionMove = previousBest)

        var alpha = -INFINITE
        var bestMove = Move.NONE
        var bestScore = -INFINITE
        var searched = 0

        while (true) {
            val move = picker.next()
            if (move == Move.NONE) break

            // A move the search never got to score is still better than no move at all, for an
            // iteration cut short before the first one came back.
            if (bestMove == Move.NONE) bestMove = move

            position.make(move)
            val score = searchChild(depth - 1, 1, alpha, INFINITE, searched == 0, reduction = 0)
            position.unmake()

            if (stopped) break

            searched++

            if (score > bestScore) {
                bestScore = score
                bestMove = move
                if (score > alpha) alpha = score
            }
        }

        return SearchResult(bestMove, bestScore, depth, nodes)
    }

    /**
     * Searches one child, giving the first move of a node the full window and the rest a null window that only has to
     * show they are no better, re-searching properly on the rare occasion one is.
     *
     * A [reduction] searches the move shallower still. It is a guess that a move this late in a well ordered list will
     * not turn out to be best, and it costs a re-search whenever the guess is wrong.
     */
    private fun searchChild(depth: Int, ply: Int, alpha: Int, beta: Int, first: Boolean, reduction: Int): Int {
        if (first) return -alphaBeta(depth, ply, -beta, -alpha, allowNull = true)

        if (reduction > 0) {
            val reduced = -alphaBeta(depth - reduction, ply, -alpha - 1, -alpha, allowNull = true)
            if (reduced <= alpha) return reduced
        }

        val score = -alphaBeta(depth, ply, -alpha - 1, -alpha, allowNull = true)

        return if (score > alpha && score < beta) -alphaBeta(depth, ply, -beta, -alpha, allowNull = true) else score
    }

    private fun alphaBeta(depth: Int, ply: Int, originalAlpha: Int, beta: Int, allowNull: Boolean): Int {
        if (checkStopped()) return DRAW

        val state = position.gameState
        if (state.finished) return terminalScore(state, ply)

        if (depth <= 0) return quiescence(ply, originalAlpha, beta)
        if (ply >= MAX_PLY) return evaluator.evaluate(position)

        nodes++

        var alpha = originalAlpha
        val key = position.zobristKey
        val entry = table.probe(key)

        if (entry.present && entry.depth >= depth) {
            val score = scoreFromTable(entry.score, ply)

            when (entry.bound) {
                Bound.EXACT -> return score
                Bound.LOWER -> if (score >= beta) return score
                Bound.UPPER -> if (score <= alpha) return score
            }
        }

        val inCheck = position.checkers.isNotEmpty()

        if (allowNull && nullMoveAllowed(depth, alpha, beta, inCheck)) {
            val reduction = NULL_MOVE_REDUCTION + depth / 6

            position.makeNull()
            val score = -alphaBeta(depth - 1 - reduction, ply + 1, -beta, -beta + 1, allowNull = false)
            position.unmakeNull()

            if (stopped) return DRAW

            // A mate that only exists because one side was allowed to pass has not been proved, so
            // report the bound.
            if (score >= beta) return if (isMate(score)) beta else score
        }

        val picker = pickers[ply]
        picker.reset(transpositionMove = entry.move)
        quietCounts[ply] = 0

        var bestScore = -INFINITE
        var bestMove = Move.NONE
        var searched = 0

        while (true) {
            val move = picker.next()
            if (move == Move.NONE) break

            val quiet = !position.isTactical(move)
            if (quiet) rememberQuiet(ply, move)

            val reduction = reductionFor(depth, searched, quiet, inCheck, move)

            position.make(move)
            val score = searchChild(depth - 1, ply + 1, alpha, beta, searched == 0, reduction)
            position.unmake()

            if (stopped) return DRAW

            searched++

            if (score <= bestScore) continue

            bestScore = score
            bestMove = move

            if (score <= alpha) continue

            alpha = score

            if (score < beta) continue

            // A cutoff: this move was good enough that the rest need not be looked at, so remember
            // it for its siblings.
            if (quiet) {
                picker.addKiller(move)
                rewardQuiet(ply, move, depth)
            }

            break
        }

        val bound =
            when {
                bestScore >= beta -> Bound.LOWER
                bestScore > originalAlpha -> Bound.EXACT
                else -> Bound.UPPER
            }

        // A node given the full window is one the answer runs through, not one being shown not to
        // matter, so it is the table's business to hold on to. Every other node here was asked a
        // yes or no question.
        val principal = beta - originalAlpha > 1

        table.store(key, bestMove, scoreToTable(bestScore, ply), depth, bound, principal)

        return bestScore
    }

    /**
     * Plays out the captures until the position is quiet enough to judge.
     *
     * Standing pat covers the case where doing nothing is already good enough, which is most of the time; it is not
     * allowed while in check, where the check has to be answered first and every move is searched.
     */
    private fun quiescence(ply: Int, originalAlpha: Int, beta: Int): Int {
        if (checkStopped()) return DRAW

        val state = position.gameState
        if (state.finished) return terminalScore(state, ply)

        if (ply >= MAX_PLY) return evaluator.evaluate(position)

        nodes++

        var alpha = originalAlpha
        val inCheck = position.checkers.isNotEmpty()
        var bestScore = -INFINITE

        if (!inCheck) {
            bestScore = evaluator.evaluate(position)
            if (bestScore >= beta) return bestScore
            if (bestScore > alpha) alpha = bestScore
        }

        val picker = pickers[ply]
        if (inCheck) picker.reset() else picker.resetTactical()

        while (true) {
            val move = picker.next()
            if (move == Move.NONE) break

            position.make(move)
            val score = -quiescence(ply + 1, -beta, -alpha)
            position.unmake()

            if (stopped) return DRAW

            if (score <= bestScore) continue

            bestScore = score

            if (score <= alpha) continue

            alpha = score

            if (score >= beta) break
        }

        return bestScore
    }

    /**
     * Whether this node may ask what would happen if the side to move did nothing.
     *
     * If passing still leaves the opponent unable to reach beta, then actually moving would only be better, and the
     * node can be given up on early. That reasoning fails in two places. In check a pass is not even a position, and
     * in an endgame of kings and pawns having to move is often the whole problem, so a side with nothing but pawns
     * might genuinely be better off passing. Only non-principal-variation nodes take the shortcut, since the principal
     * variation is the line the result actually rests on.
     */
    private fun nullMoveAllowed(depth: Int, alpha: Int, beta: Int, inCheck: Boolean): Boolean {
        if (!pruning || inCheck || depth < NULL_MOVE_MIN_DEPTH) return false
        if (beta - alpha > 1) return false

        val side = position.ownSide
        if (side.knights.isEmpty() && side.sliders.isEmpty()) return false

        return evaluator.evaluate(position) >= beta
    }

    /**
     * How much to shave off a late quiet move.
     *
     * Moves near the front of a well ordered list are the ones worth searching properly. Anything tactical, anything
     * answering or giving check, and the first few moves are searched in full.
     */
    private fun reductionFor(depth: Int, searched: Int, quiet: Boolean, inCheck: Boolean, move: Move): Int {
        if (!pruning || !quiet || inCheck) return 0
        if (depth < LATE_MOVE_MIN_DEPTH || searched < LATE_MOVE_MIN_MOVES) return 0
        if (position.givesCheck(move)) return 0

        val reduction = REDUCTIONS[depth.coerceAtMost(MAX_REDUCTION_INDEX)][searched.coerceAtMost(MAX_REDUCTION_INDEX)]

        // Never reduce into the quiescence search: that would skip the rest of the depth rather
        // than shorten it.
        return reduction.coerceAtMost(depth - 2)
    }

    private fun rememberQuiet(ply: Int, move: Move) {
        val count = quietCounts[ply]
        if (count < MAX_QUIETS) {
            quietsTried[ply][count] = move.data
            quietCounts[ply] = count + 1
        }
    }

    /** Credits the move that cut the search off, and holds the quiet moves that did not against them. */
    private fun rewardQuiet(ply: Int, move: Move, depth: Int) {
        val color = position.colorToMove

        history.reward(color, move, depth)

        val tried = quietsTried[ply]

        for (i in 0 ..< quietCounts[ply]) {
            val failed = Move(tried[i])
            if (failed != move) history.penalize(color, failed, depth)
        }
    }

    private fun checkStopped(): Boolean {
        if (stopped) return true

        // The clock and the abort flag are only looked at every so often, since both cost more to
        // read than the node count does, and neither has to be answered to the node.
        if (nodes >= nodeLimit) {
            stopped = true
        } else if ((nodes and TIME_CHECK_INTERVAL) == 0L && (aborted || System.nanoTime() >= deadline)) {
            stopped = true
        }

        return stopped
    }

    private fun terminalScore(state: GameState, ply: Int): Int =
        if (state.endReason == GameEndReason.CHECKMATE) -MATE + ply else DRAW

    companion object {
        const val DRAW = 0
        const val MATE = 32000
        const val INFINITE = 32001

        const val MAX_PLY = 128
        const val MAX_QUIETS = 64

        const val NULL_MOVE_MIN_DEPTH = 3
        const val NULL_MOVE_REDUCTION = 2

        const val LATE_MOVE_MIN_DEPTH = 3
        const val LATE_MOVE_MIN_MOVES = 3

        private const val MAX_REDUCTION_INDEX = 63

        /**
         * Reduction by remaining depth and by how many moves have already been tried, growing with the logarithm of
         * both: there is more to give away when the subtree is large, and less to lose the further down the list a
         * move sits.
         */
        private val REDUCTIONS =
            Array(MAX_REDUCTION_INDEX + 1) { depth ->
                IntArray(MAX_REDUCTION_INDEX + 1) { searched ->
                    if (depth < LATE_MOVE_MIN_DEPTH || searched < LATE_MOVE_MIN_MOVES) 0
                    else (0.75 + ln(depth.toDouble()) * ln(searched.toDouble()) / 2.25).toInt()
                }
            }

        /** Any score this large can only have come from a forced mate. */
        const val LONGEST_MATE = MATE - MAX_PLY

        private const val TIME_CHECK_INTERVAL = 2047L

        fun isMate(score: Int): Boolean = abs(score) >= LONGEST_MATE

        /** Plies to mate, for a score that [isMate]. Positive when the side to move gives mate. */
        fun matePlies(score: Int): Int = if (score > 0) MATE - score else -MATE - score

        /**
         * A mate score counts plies from the position it was found in, but the table is shared by every path that
         * reaches that position, so it has to be stored as a distance from the position rather than from the root.
         */
        fun scoreToTable(score: Int, ply: Int): Int =
            when {
                score >= LONGEST_MATE -> score + ply
                score <= -LONGEST_MATE -> score - ply
                else -> score
            }

        fun scoreFromTable(score: Int, ply: Int): Int =
            when {
                score >= LONGEST_MATE -> score - ply
                score <= -LONGEST_MATE -> score + ply
                else -> score
            }
    }
}
