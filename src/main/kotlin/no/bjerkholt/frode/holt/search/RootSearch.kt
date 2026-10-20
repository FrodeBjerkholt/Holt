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

package no.bjerkholt.frode.holt.search

import kotlin.math.abs
import no.bjerkholt.frode.holt.core.Chess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.GameState
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveList
import no.bjerkholt.frode.holt.core.Ply
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.core.Score.Companion.INFINITE
import no.bjerkholt.frode.holt.core.ScoreArray
import no.bjerkholt.frode.holt.search.Search.Companion.MAX_DEPTH
import no.bjerkholt.frode.holt.search.Search.Companion.NO_STATIC_EVAL
import no.bjerkholt.frode.holt.syzygy.SyzygyProbe
import no.bjerkholt.frode.holt.syzygy.Tablebases

/**
 * The root of a search: the iterations that deepen it one ply at a time, the window each is searched in, the lines of
 * a search for several, and the root moves one by one.
 *
 * What goes on below the root is [Search]'s, a node at a time and a million of them a second. This is what happens
 * once for an iteration and once for a root move, and it keeps its own state: the moves the tables allow, the lines
 * already found, the nodes each root move took, and the clock's policy. What it needs of the nodes below it is a few
 * counters and flags, and the searching of one child, which are the members of [search] that it reads out below.
 */
internal class RootSearch(
    private val search: Search,
    private val position: Chess,
    private val table: TranspositionTable,
    options: SearchOptions,
    private val thread: Int,
    private val threads: Int,
    tablebases: Tablebases?,
    prober: SyzygyProbe?,
) {
    private val pruning = options.pruning
    private val trackImproving = options.trackImproving
    private val aspiration = options.aspiration
    private val aspirationDelta = options.aspirationDelta
    private val nearBestDelta = options.nearBestDelta
    private val partialIterations = options.partialIterations
    private val oneMoveShortcut = options.oneMoveShortcut

    /** What the endgame tables say of the root: which of its moves are worth searching, and what it is worth. */
    private val rootTablebases = RootTablebases(position, tablebases, prober)

    /** What each root move has taken of the iteration under way, for the clock. See [TimePolicy]. */
    private val effort = RootEffort()

    /** How much of the clock the search spends. */
    private val policy = TimePolicy(options.scoreStabilityTiming, options.effortTiming)

    /**
     * The root moves the lines already found by the iteration under way have taken, which the next line leaves out.
     */
    private val excludedRootMoves = MoveList(MoveList.MAX_MOVES)
    private var excludedRootMoveCount = 0

    /** The root moves the iteration under way has scored exactly, with their scores. See [searchRoot]. */
    private val exactMoves = MoveList(MoveList.MAX_MOVES)
    private val exactScores = ScoreArray(MoveList.MAX_MOVES)
    private var exactCount = 0

    // What the root reads and sets of the search below it, by the names the search has them.
    private var nodes by search::nodes
    private var nodeLimit by search::nodeLimit
    private var stopped by search::stopped
    private val aborted by search::aborted
    private val clock by search::clock
    private var tablebaseHits by search::tablebaseHits
    private var probeLimit by search::probeLimit
    private var rootDepth by search::rootDepth
    private var doublesOnPath by search::doublesOnPath
    private val multiPv by search::multiPv
    private val nearBest by search::nearBest
    private val pickers by search::pickers
    private val played by search::played
    private val staticEvals by search::staticEvals

    private fun evaluate(): Score = search.evaluate()

    private fun terminalScore(state: GameState, ply: Ply): Score = search.terminalScore(state, ply)

    private fun contextOf(move: Move): MoveContext = search.contextOf(move)

    private fun searchChild(
        depth: Depth,
        ply: Ply,
        alpha: Score,
        beta: Score,
        first: Boolean,
        reduction: Int,
        cutNode: Boolean,
    ): Score = search.searchChild(depth, ply, alpha, beta, first, reduction, cutNode)

    /**
     * Searches to [maxDepth], deepening one ply at a time so that each iteration can order its moves by what the last
     * one learned, and so that there is always a usable move if the search is cut short.
     *
     * [onIteration] is handed the result of each iteration as it finishes, from the searching thread and with the
     * position back at the root.
     *
     * [maxMillis] stops the search wherever it has got to, and an iteration it interrupts is thrown away, so it is the
     * limit to be kept from rather than aimed at. [softMillis] is the one to aim at: past it, no further iteration is
     * begun. It is stretched where the best move has just changed and shortened where it has held for several
     * iterations, by [TimePolicy], since a move that keeps changing is a position not yet understood and one that has
     * stood for five iterations is unlikely to fall in the sixth. And it is stretched or shortened again by how much
     * of the last iteration's work went into the best move. See [TimePolicy.allowance].
     */
    fun search(
        maxDepth: Depth,
        maxNodes: Long = Long.MAX_VALUE,
        maxMillis: Long = Long.MAX_VALUE,
        softMillis: Long = Long.MAX_VALUE,
        onIteration: (SearchResult) -> Unit = {},
    ): SearchResult {
        nodes = 0
        nodeLimit = maxNodes
        clock.start(maxMillis = maxMillis, softMillis = softMillis)
        stopped = false

        // Anything but a group, a count below one included, since a group is the only arrangement
        // where somebody else has already done it. See [threads].
        if (threads <= 1) table.newSearch()

        excludedRootMoveCount = 0
        rankRoot()

        var best = SearchResult(Move.NONE, terminalOrEvaluated(), Depth.ZERO, 0)

        val last = maxDepth.coerceAtMost(MAX_DEPTH)

        // How many iterations in a row have ended on the same best move as the one before them,
        // and how many on a score within SCORE_STABILITY_MARGIN of the one before.
        var steady = 0
        var scoreSteady = 0

        val onlyMove = hasOnlyMoveToPlay(softMillis)

        // An odd numbered thread skips the first ply, unless skipping it would leave it nothing to
        // do at all.
        for (iteration in (1 + thread % 2).coerceAtMost(last.plies.coerceAtLeast(1))..last.plies) {
            val depth = Depth(iteration)
            effort.begin(nodes)

            // A stop given between two iterations ends the search here, with the last whole one as
            // the answer, rather than some way into the next: the clock and the flag are polled
            // every so many nodes, and an iteration small enough slips through whole before the
            // poll.
            if (aborted && best.bestMove != Move.NONE) {
                stopped = true
                break
            }

            val result = if (multiPv > 1) searchLines(depth, best) else aspirate(depth, best.bestMove, best.score)

            // An interrupted iteration has only looked at some of the moves, so the previous one is
            // the honest answer, unless what it did look at is better. See
            // [TimePolicy.worthKeeping].
            if (stopped && best.bestMove != Move.NONE) {
                if (partialIterations && TimePolicy.worthKeeping(result, best)) {
                    best = result
                    onIteration(reported(best))
                }

                break
            }

            steady = if (result.bestMove == best.bestMove) steady + 1 else 0
            scoreSteady =
                if (abs(result.score - best.score) <= TimePolicy.SCORE_STABILITY_MARGIN) scoreSteady + 1 else 0

            // An iteration cut short before it scored even one move knows nothing about the
            // position, and the empty window it opened with would read as a mate. It keeps the
            // score the search already had.
            best = if (result.score == -INFINITE) result.copy(score = best.score) else result

            onIteration(reported(best))

            // A mate on the first line leaves the other lines unsettled, and they are what was
            // asked for.
            if (stopped || (result.score.isMate && multiPv == 1) || onlyMove) break
            if (spent(steady, scoreSteady, depth, best.bestMove)) break
        }

        return reported(best).copy(nodes = nodes)
    }

    /**
     * Whether the position has one move to play and the search is on a clock. A position with one legal move, or one
     * move the tables allow, has nothing to choose between, and a search on a clock plays it as soon as it has a score
     * to report with it.
     */
    private fun hasOnlyMoveToPlay(softMillis: Long): Boolean =
        oneMoveShortcut &&
            softMillis != Long.MAX_VALUE &&
            (rootTablebases.allowedCount == 1 || (rootTablebases.allowedCount == 0 && position.legalMoves.size == 1))

    /** What [move] took of the nodes of the iteration last searched, in parts of [RootEffort.EFFORT_SCALE]. */
    internal fun shareOf(move: Move): Int = effort.shareOf(move, nodes)

    /**
     * Whether the search has used what it was meant to, given that its best move has held for [steady] iterations and
     * its score for [scoreSteady], and what the iteration to [depth] that has just ended spent on [bestMove]. See
     * [TimePolicy.allowance].
     */
    private fun spent(steady: Int, scoreSteady: Int, depth: Depth, bestMove: Move): Boolean {
        val softMillis = clock.softMillis
        if (softMillis == Long.MAX_VALUE) return false

        val share = shareOf(bestMove)
        val allowance = policy.allowance(softMillis, steady, scoreSteady, depth, multiPv == 1, share)

        return clock.millisSoFar() >= allowance
    }

    private fun terminalOrEvaluated(): Score {
        val state = position.gameState
        return if (state.finished) terminalScore(state, Ply.ROOT) else evaluate()
    }

    /**
     * Asks the tablebases about the root, if it is in them, and narrows the moves the search looks at to the best they
     * allow. See [RootTablebases.rank].
     */
    private fun rankRoot() {
        tablebaseHits = 0
        probeLimit = rootTablebases.rank(multiPv)
    }

    /**
     * [result] as it is reported: with the tablebase hits so far, and with the tables' score where the root is in
     * them.
     */
    private fun reported(result: SearchResult): SearchResult =
        if (rootTablebases.score != RootTablebases.NONE && !result.score.isMate)
            result.copy(score = rootTablebases.score, tablebaseHits = tablebaseHits)
        else result.copy(tablebaseHits = tablebaseHits)

    private fun excludedAtRoot(move: Move): Boolean {
        for (i in 0 ..< excludedRootMoveCount) if (excludedRootMoves[i] == move) return true
        return false
    }

    /**
     * One iteration of a search for [multiPv] lines: the best move found as it always is, then the best of the moves
     * that are left, and so on down. Each line is its own search of the root with the moves of the lines above it left
     * out, inside a window guessed from what the same line scored the iteration before, as [aspirate] does for one.
     *
     * The lines come out in the order of their scores, the best as the answer and the rest in
     * [SearchResult.otherLines]. See [ordered]. Where the search is stopped part of the way through, the lines that
     * were not finished cannot be trusted and neither can the order they stand in, so the iteration is given up whole:
     * the answer then holds nothing worth keeping, as [TimePolicy.worthKeeping] reads it, and the iteration before
     * stands. Only a search with nothing yet to fall back on keeps what it has.
     */
    private fun searchLines(depth: Depth, previous: SearchResult): SearchResult {
        val wanted = minOf(multiPv, position.legalMoves.size)
        if (wanted < 2) return aspirate(depth, previous.bestMove, previous.score)

        excludedRootMoveCount = 0

        var first: SearchResult? = null
        val others = ArrayList<RootLine>(wanted - 1)

        // Every line in the order it was searched, for [ordered] to put right once all of them are
        // in.
        val found = ArrayList<RootLine>(wanted)

        for (line in 0 ..< wanted) {
            val before =
                if (line == 0) RootLine(previous.bestMove, previous.score) else previous.otherLines.getOrNull(line - 1)

            // A line never searched has no score to centre a window on.
            val result =
                if (before == null || before.move == Move.NONE) searchRoot(depth, Move.NONE, -INFINITE, INFINITE)
                else aspirate(depth, before.move, before.score)

            if (stopped) {
                excludedRootMoveCount = 0

                if (previous.bestMove != Move.NONE) return SearchResult(previous.bestMove, -INFINITE, depth, nodes)

                return (first ?: result).copy(otherLines = others, nodes = nodes)
            }

            if (result.bestMove == Move.NONE) break

            if (first == null) first = result else others.add(RootLine(result.bestMove, result.score))
            found.add(RootLine(result.bestMove, result.score))

            excludedRootMoves[excludedRootMoveCount++] = result.bestMove
        }

        excludedRootMoveCount = 0

        val lines = ordered(found)

        // Never null: lines are searched only where the root has two moves or more, and the first
        // line, asked with nothing left out, always finds one of them.
        return checkNotNull(first) { "a search for several lines found not even the first" }
            .copy(bestMove = lines[0].move, score = lines[0].score, otherLines = lines.drop(1), nodes = nodes)
    }

    /**
     * [lines] with the best score first, lines that scored the same left in the order they were searched.
     *
     * Each line is searched with the better ones left out, so the order they come in is the order they are expected to
     * score in, but not a promise: a line is searched on its own window and to its own luck, and a move taken as the
     * second best may come back scoring a little above the first. Reported in the order found, the line numbered one
     * would then not be the best one, so the lines are put in the order of their scores, and the move found second may
     * become the answer. Its score is the score of a full search of that move, as good a measure as the first's.
     */
    private fun ordered(lines: List<RootLine>): List<RootLine> = lines.sortedByDescending { it.score.cp }

    /**
     * Searches the root inside a window guessed from what the last iteration found, and widens it only where the guess
     * turns out to have been wrong.
     *
     * A search is cheaper the narrower the window it is given, since a narrow one lets a node be dismissed sooner. The
     * root has always been given the widest window there is, on the grounds that nothing is known about the position
     * yet, and that is no longer true after the first iteration: a search one ply deeper nearly always lands close to
     * where the one before it did. So the window is opened just [SearchOptions.aspirationDelta] either side of that
     * score, and the whole iteration is run inside it.
     *
     * The bet is paid for when it is lost. A score landing outside the window has not been found, only bounded, and
     * the iteration has to be run again with the window opened towards wherever it went. Each failure widens by half
     * again, so a score that has really moved is caught in a few tries rather than one at a time, and a guess that has
     * plainly failed gives up and opens the window all the way.
     *
     * Losing it downwards is the expensive direction and the dangerous one. A fail low says only that nothing reached
     * the window, so no move has been shown to be best and there is nothing here worth playing; the re-search is not
     * an optimisation but the only way to get an answer. Losing it upwards costs a re-search too, but whatever caused
     * it is real and the move that did it is already known.
     */
    private fun aspirate(depth: Depth, previousBest: Move, previousScore: Score): SearchResult {
        // Too shallow to be guessing from, and a mate or tablebase score is a number to prove,
        // not to search around.
        if (!aspiration || depth < ASPIRATION_MIN_DEPTH || previousScore.isDecisive) {
            return searchRoot(depth, previousBest, -INFINITE, INFINITE)
        }

        var delta = aspirationDelta
        var alpha = (previousScore - delta).coerceAtLeast(-INFINITE)
        var beta = (previousScore + delta).coerceAtMost(INFINITE)

        while (true) {
            val result = searchRoot(depth, previousBest, alpha, beta)

            // An answer from inside the window is the answer. One from a window that was already
            // as wide as it goes is too, and saying so here is what stops this looping over a
            // position that somehow scores at the very edge of what a score can be.
            if (stopped) return result
            if (alpha == -INFINITE && beta == INFINITE) return result
            if (result.score.isBetween(alpha, beta)) return result

            if (result.score <= alpha) {
                // Down, but not the whole way down: the other side comes in to meet it, so the
                // re-search is still narrow enough to be worth having.
                beta = alpha midway beta
                alpha = result.score - delta
            } else {
                beta = result.score + delta
            }

            delta += delta / 2

            if (delta > ASPIRATION_MAX_DELTA || result.score.isDecisive) {
                alpha = -INFINITE
                beta = INFINITE
            }

            alpha = alpha.coerceAtLeast(-INFINITE)
            beta = beta.coerceAtMost(INFINITE)
        }
    }

    /**
     * Searches every root move inside the window it is given, the first with the whole of it and the rest with a null
     * window at the best so far, as [searchChild] does everywhere.
     *
     * Asked for the moves nearly as good as the best, it scouts every move after the first [nearBestDelta] below the
     * best so far instead of at it. A move within that of the best then fails high on the scout and is searched again
     * to an exact score, where it would otherwise have been dismissed with nothing but a bound, and a bound says
     * nothing about how far below the best a move really is. A move further below fails low on the cheap scout as it
     * always did. The best move, its score and the line are what they would have been either way: a move scoring under
     * the best does not raise the window, whatever its exact score is known to be.
     */
    private fun searchRoot(depth: Depth, previousBest: Move, originalAlpha: Score, beta: Score): SearchResult {
        val state = position.gameState
        if (state.finished) return SearchResult(Move.NONE, terminalScore(state, Ply.ROOT), depth, nodes)

        val picker = pickers[0]
        picker.reset(transpositionMove = previousBest)
        rootDepth = depth
        doublesOnPath = 0

        // For the nodes two plies down to measure themselves against. See [Search.isImproving].
        if (pruning && trackImproving) {
            staticEvals[Ply.ROOT] = if (position.checkers.isNotEmpty()) NO_STATIC_EVAL else evaluate()
        }

        var alpha = originalAlpha
        var bestMove = Move.NONE
        var bestScore = -INFINITE
        var searched = 0
        exactCount = 0

        while (true) {
            val move = picker.next()
            if (move == Move.NONE) break

            // A root in the tables is searched only among the moves they allow. See [rankRoot].
            if (rootTablebases.allowedCount > 0 && !rootTablebases.allows(move)) continue

            // A move an earlier line of this iteration has already taken. See [searchLines].
            if (excludedRootMoveCount > 0 && excludedAtRoot(move)) continue

            // A move the search never got to score is still better than no move at all, for an
            // iteration cut short before the first one came back.
            if (bestMove == Move.NONE) bestMove = move

            // Where a move is scouted from: at the best so far, or just under it when the moves
            // nearly as good are wanted. Not asked, this is the search it always was.
            val floor = if (nearBest && searched > 0) (alpha - nearBestDelta).coerceAtLeast(-INFINITE) else alpha
            val before = nodes

            played[Ply.ROOT] = contextOf(move)
            position.make(move)
            val score = searchChild(depth - 1, Ply(1), floor, beta, searched == 0, reduction = 0, cutNode = false)
            position.unmake()

            effort.credit(move, nodes - before)

            if (stopped) break

            searched++

            // A score from inside the window is the move's own; one from outside only bounds it.
            if (nearBest && score > floor && score < beta) {
                exactMoves[exactCount] = move
                exactScores[exactCount] = score
                exactCount++
            }

            if (score > bestScore) {
                bestScore = score
                bestMove = move
                if (score > alpha) alpha = score
            }

            // There is nothing left to learn from an iteration whose window has already been
            // beaten: the rest of the moves would be measured against a mark that is about to be
            // moved, and [aspirate] is going to run the whole thing again regardless.
            if (bestScore >= beta) break
        }

        return SearchResult(bestMove, bestScore, depth, nodes, nearBest = nearlyAsGood(bestMove, bestScore))
    }

    /**
     * The root moves scored exactly and within [nearBestDelta] of [bestScore], [bestMove] among them, or none: none
     * where they were not asked for, where the iteration was cut short, where the best is a mate or a tablebase result
     * rather than a score to be within a few centipawns of, and where the best move's own score is only a bound, since
     * a list the best move is missing from would be a list of worse moves.
     */
    private fun nearlyAsGood(bestMove: Move, bestScore: Score): List<Move> {
        if (!nearBest || stopped || bestScore.isDecisive) return emptyList()

        val near = ArrayList<Move>(exactCount)
        var bestIncluded = false

        for (i in 0 ..< exactCount) {
            if (exactScores[i] < bestScore - nearBestDelta) continue

            near.add(exactMoves[i])
            if (exactMoves[i] == bestMove) bestIncluded = true
        }

        return if (bestIncluded) near else emptyList()
    }

    companion object {
        /**
         * Depth below which the last iteration's score is not worth searching around.
         *
         * The first iterations are so cheap that a window saves nothing measurable on them, and so unsteady that a
         * window drawn round them would be wrong often enough to cost more in re-searches than it saved.
         */
        val ASPIRATION_MIN_DEPTH = Depth(4)

        /**
         * How far either side of the last iteration's score the window opens.
         *
         * A quarter of a pawn, and the number matters far less than having one at all. A window of any sensible width
         * saves between a seventh and a fifth of the search; between about five and forty the widths cannot be told
         * apart by anything measured here.
         *
         * What can be measured is the window against no window, by fixing the depth rather than the budget. A node
         * budget holds the cost still and lets the depth vary, so it can only say what a technique is worth through
         * the blunt instrument of how many puzzles came out; fixing the depth has every setting arrive at the same
         * place and asks what it cost to get there. Over the three hundred positions of Win At Chess, as a percentage
         * of the nodes the widest window needs:
         * ```
         *              wide     10    25
         *   depth  8   100%   79.3% 82.7%
         *   depth  9   100%   80.2% 81.6%
         *   depth 10   100%   79.5% 81.1%
         *   depth 11   100%   84.9% 85.0%
         *   depth 12   100%   87.6% 87.1%
         * ```
         *
         * So it pays, and it pays less the deeper the search goes, which is what one would expect of a guess drawn
         * round a score that has further to travel each iteration.
         *
         * The interesting column is the gap between the two widths, which narrows with depth and changes sign between
         * eleven and twelve. Ten is three and a half points ahead at eight plies and half a point behind at twelve. A
         * measurement stopped at ten plies says to use ten; the same measurement carried two plies further says the
         * opposite, and twelve is nearer to where the engine really searches: ten and a bit on Win At Chess at a
         * million nodes, fifteen on ERET at ten million.
         *
         * Nothing run under a budget can see the difference either, which is the other half of the same fact. Over the
         * fifteen hundred positions of the Strategic Test Suite, paired position by position, ten scores 84 points
         * fewer than twenty five out of fifteen thousand, against a standard error of 123: t is 0.68 and the sign is
         * not established. The widths in between do not line up at all — fifteen scores 9958, ten 10022, forty 10065,
         * twenty five 10106 — and on Win At Chess at a million nodes the count wanders between 279 and 288 with a
         * window of a hundred beating a window of ten. Those counts are deterministic, so the scatter is not run to
         * run noise; it is the search returning a different move for a different window and the suite scoring the
         * difference, which is a coin toss dressed as a measurement.
         *
         * Twenty five stands, then, for the negative reason that five plies of Win At Chess, fifteen hundred positions
         * of the Strategic Test Suite and a hundred and eleven of ERET could not displace it. Worth asking again if
         * the evaluation moves, and worth asking at the depth the engine plays at rather than the depth that is quick
         * to measure.
         *
         * Games asked it in October 2026: an SPSA run over forty two thousand games moved it to twenty four, inside
         * the noise of that run, and it is kept at that with the run's other values, since they were played together.
         */
        const val ASPIRATION_DELTA = 24

        /**
         * How far below the best a root move may score and still be played in its place, when the engine is asked to
         * vary its play: a tenth of a pawn, which is less than a search's own score moves from one depth to the next.
         */
        const val NEAR_BEST_DELTA = 10

        /** Wider than this and the guess has plainly failed, so the window is opened all the way instead. */
        const val ASPIRATION_MAX_DELTA = 1000
    }
}
