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
import kotlin.math.sign
import no.bjerkholt.frode.holt.Score.Companion.DRAW
import no.bjerkholt.frode.holt.Score.Companion.INFINITE
import no.bjerkholt.frode.holt.Score.Companion.LONGEST_TABLEBASE_WIN
import no.bjerkholt.frode.holt.Score.Companion.MATE
import no.bjerkholt.frode.holt.Score.Companion.TABLEBASE_WIN
import no.bjerkholt.frode.holt.Search.Companion.REDUCTIONS
import no.bjerkholt.frode.holt.Search.Companion.REDUCTION_SCALE

/** What a search settled on. */
data class SearchResult(
    val bestMove: Move,
    val score: Score,
    val depth: Depth,
    val nodes: Long,
    /** Positions looked up in the tablebases along the way. */
    val tablebaseHits: Long = 0,
    /**
     * The root moves found to be within [Search.nearBestDelta] of the best, the best among them, for an engine that
     * would rather not play the same game twice. Empty unless the search was asked to find them, and empty too where
     * it could not say for certain, which is what keeps a worse move from ever being chosen. See [Search.searchRoot].
     */
    val nearBest: List<Move> = emptyList(),
    /**
     * The second best root move and the ones after it, each with the score of its own search, where the search was
     * asked for more than one line. The first line is [bestMove] and [score]. See [Search.multiPv].
     */
    val otherLines: List<RootLine> = emptyList(),
)

/** A root move and what a search that left out the better ones scored it. See [SearchResult.otherLines]. */
data class RootLine(val move: Move, val score: Score)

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
 *
 * The depth asked for is not the depth every move gets. A quiet move late in a well ordered list is searched
 * shallower, on the guess that it will not turn out to be best; a move the table says is the only one worth playing is
 * searched a ply deeper, on the grounds that a line with no alternatives is a line worth following to wherever it is
 * going. Both are guesses, and [pruning] turns both off.
 */
class Search(
    private val position: Chess,
    /**
     * How this search's two evaluators are made, one for each colour of [position].
     *
     * An evaluator is built for a board and a side and cannot be lent to another board, so a search is handed the way
     * to make one rather than one already made. That is also what lets a suite measure against the piece square tables
     * alone: it passes [Evaluators.PESTO] and nothing else changes.
     */
    evaluators: Evaluators = Evaluators.DEFAULT,
    private val table: TranspositionTable = TranspositionTable(),
    /**
     * Turning this off leaves a plain alpha beta search that looks at every move to the depth it was asked for and no
     * further: slower, and worse, but it guesses at nothing, which is what makes it useful when a result looks wrong.
     */
    private val pruning: Boolean = true,
    /** Turning this off stops the search asking whether a move stands alone, which is how the asking was measured. */
    private val singular: Boolean = true,
    /**
     * Whether a node may be given up on when the asking search shows a second move already beating what was asked for,
     * rather than only when it shows the first one standing alone.
     *
     * What the suites made of it, each over a node budget: three fewer of Win At Chess's three hundred, and one fewer
     * of the Eigenmann hundred and eleven. On regardless. A few hundred puzzle positions cannot settle a difference
     * that small, the technique is established enough elsewhere to be worth that price, and turning it off again is
     * one word if a match ever says otherwise.
     *
     * The obvious way to make it safer is not available. Requiring the entry to have been searched at least as deep as
     * this node makes the shortcut unreachable: an entry that deep and holding a lower bound would have cut the node
     * off at the top unless its score is under beta, and a target set below that score cannot then reach beta. Tried,
     * and it left the node counts byte for byte identical.
     */
    private val multiCut: Boolean = true,
    /** How far short of the table's score the rest of the moves must fall, per ply of depth. See [SINGULAR_MARGIN]. */
    private val singularMargin: Int = SINGULAR_MARGIN,
    /** What the asking search's depth is divided down by. See [SINGULAR_DEPTH_DIVISOR]. */
    private val singularDepthDivisor: Int = SINGULAR_DEPTH_DIVISOR,
    /**
     * Turning this off extends a move that stands alone by one ply however far alone it stands, where with it one that
     * the rest fall short of by [SINGULAR_DOUBLE_MARGIN] as well is given two: off the principal variation, from
     * [DOUBLE_MIN_DEPTH], and at most [DOUBLE_LIMIT] times on any one line. See [extensionFor].
     */
    private val doubleExtension: Boolean = true,
    /**
     * Turning this on searches the table's move a ply shallower where it turns out not to stand alone at a node
     * expected to be cut off: another move already does as well, so this one is not the only way to the cutoff. Off by
     * default, like razoring: on Win At Chess to depth 10 it adds eighteen percent to the nodes and loses three
     * answers of three hundred. See [extensionFor].
     */
    private val negativeExtension: Boolean = false,
    /**
     * Whether to take the shallow look at the captures described on [probCut].
     *
     * Off, and not because it does not work but because it does not pay here. Tried as a replacement for [multiCut]
     * and measured the same way, over node budgets, it came to 367 of the 545 positions in the three suites where the
     * shortcut it was to replace comes to 382 and neither of them comes to 380. Raising the margin only walks it back
     * towards doing nothing: at 300 it reaches 372, and at 400 it stops firing.
     *
     * The likeliest reason is the evaluation rather than the technique. ProbCut rests on a shallow score predicting a
     * deep one to within a margin, and an evaluation built on piece squares with a little mobility over the top is not
     * a steady enough predictor for that bet. Worth trying again after the tables are tuned jointly.
     */
    private val probCut: Boolean = false,
    /** How far above beta that look has to land. See [PROB_CUT_MARGIN]. */
    private val probCutMargin: Int = PROB_CUT_MARGIN,
    /** Turning this off gives every iteration the widest window there is. See [aspirate]. */
    private val aspiration: Boolean = true,
    /** How far either side of the last iteration's score the window opens. See [ASPIRATION_DELTA]. */
    private val aspirationDelta: Int = ASPIRATION_DELTA,
    /**
     * Whether to find out which root moves are nearly as good as the best one, so that whoever asked can play one of
     * them instead. It may be turned on and off between searches, for an engine that varies its opening and then
     * settles, since the finding costs a twentieth more nodes and is not worth paying for where no move will be drawn.
     * See [SearchResult.nearBest] and [searchRoot].
     */
    var nearBest: Boolean = false,
    /**
     * How many lines to search for, the best move and the best of the rest in turn. One is the search as it has always
     * been. It may be changed between searches. A search for several lines does not look for the near best moves,
     * which the caller leaves off, and has no use for the tablebases' narrowing of the root. See [searchLines].
     */
    var multiPv: Int = 1,
    /** How far below the best a root move may score and still be nearly as good. See [NEAR_BEST_DELTA]. */
    private val nearBestDelta: Int = NEAR_BEST_DELTA,
    /** Turning this off stops a check being searched a ply deeper, which is how the extension is measured. */
    private val checkExtension: Boolean = true,
    /** Turning this off stops a node being given up on from its evaluation alone. See [reverseFutilityCut]. */
    private val reverseFutility: Boolean = true,
    /**
     * Whether to leave out the late quiet moves described on [lateMoveLimit].
     *
     * On, the second time of asking. The first time, on a search that ordered its quiet moves by their history alone,
     * it cost ERET more than it gave anything else: on one thread at thirty million nodes, 15 of 111 went to 11 and
     * the answers came later, while Win At Chess went from 283 to 291 at a million nodes and the Strategic Test Suite
     * gained 335 points, 203 of them still there given the same time rather than the same nodes. It was turned off.
     *
     * The second time the quiet moves were ordered by what had been played before them as well, the reductions took
     * their history into account, and futility pruning was in. On four threads at eighteen million nodes each, ERET
     * came to 20 against 14 for each of two runs without it, and to about 17 given the same time; the Strategic Test
     * Suite gained 174 points at a million nodes and 42 at the same time, and Win At Chess found its answers sooner
     * either way. Each node costs about a fifth more with it on, and a depth is reached in four fifths of the time.
     *
     * The ordering is the likeliest reason for the difference. A quiet move is only safe to leave out for being late
     * where the order is good enough that it is late because it is bad.
     */
    private val lateMovePruning: Boolean = true,
    /**
     * Turning this off searches every quiet move, however far short of alpha the evaluation leaves it. See
     * [futilityValue].
     */
    private val futilityPruning: Boolean = true,
    /**
     * Turning this off orders quiet moves by how they have done anywhere, and not by how they have done after the
     * moves played before them. See [ContinuationHistory].
     */
    private val continuationHistory: Boolean = true,
    /**
     * Turning this off reduces a late quiet move by how deep the node is and how late the move comes, and not also by
     * what the history tables make of it. See [lateMoveReduction].
     */
    private val historyReductions: Boolean = true,
    /**
     * Turning this off moves a history score by the square of the depth a cutoff was found at, as it was moved before,
     * rather than by a fixed amount a ply up to a cap. See [HistoryHeuristic.bonusFor].
     */
    private val linearHistory: Boolean = true,
    /**
     * Turning this off orders the captures by what they take alone, and not also by how they have done in the search,
     * and forgets the captures that did not cut a node off. See [CaptureHistory].
     */
    private val captureHistory: Boolean = true,
    /**
     * Turning this off lets the quiet moves tried before a capture cut the node off go unremarked, where before a
     * quiet move did they are held against. See [rewardCutoff].
     */
    private val captureCutoffMalus: Boolean = true,
    /** Turning this off searches every move however much its exchange gives away. See [givesTooMuchAway]. */
    private val seePruning: Boolean = true,
    /**
     * Turning this off prunes and reduces the same whether or not the side to move is doing better than at its
     * previous move. See [isImproving].
     */
    private val trackImproving: Boolean = true,
    /**
     * Turning this off reduces a quiet move the same whether or not the side to move is improving, while the pruning
     * still asks. See [lateMoveReduction].
     */
    private val improvingReductions: Boolean = true,
    /**
     * Turning this off aims at the same time for a move whether the search put nearly all of its work into it or kept
     * being drawn to the others. See [effortPercent].
     */
    private val effortTiming: Boolean = true,
    /**
     * Turning this off aims at the same time for a move whether its score has been holding still from one iteration to
     * the next or swinging about. See [spent].
     */
    private val scoreStabilityTiming: Boolean = true,
    /** Turning this off throws an interrupted iteration away whole, whatever it had found. See [worthKeeping]. */
    private val partialIterations: Boolean = true,
    /** Turning this off searches a position with one legal move for as long as any other. See [search]. */
    private val oneMoveShortcut: Boolean = true,
    /** Turning this off leaves the transposition table to the main search alone. See [quiescence]. */
    private val quiescenceTable: Boolean = true,
    /**
     * Turning this off takes the evaluation as it comes, without what the search has learnt about the pawn structure
     * added to it. See [CorrectionHistory].
     */
    private val correctionHistory: Boolean = true,
    /**
     * Turning this off has every node work its evaluation out afresh, where with it a node whose position the table
     * holds reads the evaluation written there instead. The search is the same search either way; what it saves is the
     * asking of the network. See [rawEvaluation].
     */
    private val tableEval: Boolean = true,
    /**
     * Turning this off has the pruning judge a node by its evaluation alone, where with it the score the table holds
     * for the position stands in for the evaluation wherever its bound says it is the better guess. See [refined].
     */
    private val tableScoreEval: Boolean = true,
    /**
     * Turning this off files what the search learns about the evaluation under the pawns alone, where with it the
     * pieces each side has besides its pawns get a table each as well. See [CorrectionHistory].
     */
    private val nonPawnCorrection: Boolean = true,
    /**
     * Turning this off leaves out the table that files what the search learns about the evaluation under the move just
     * played. See [CorrectionHistory].
     */
    private val continuationCorrection: Boolean = true,
    /**
     * Turning this off asks a node first whether the game is over and then whether the line repeats, two scans of the
     * key history where one does; the same search either way. See [Chess.ending].
     */
    private val mergedEndings: Boolean = true,
    /**
     * Turning this off generates and scores every move of a node before the first is tried, where with it the table's
     * move goes out first and the list is generated only if a second move is wanted. Nearly the same search: the quiet
     * moves are then scored by the history as it stood before the table's move was searched. See [MovePicker].
     */
    private val stagedPicker: Boolean = true,
    /**
     * Turning this off waits for the third occurrence of a position, as the rules do, before a line that repeats is
     * called a draw. See [Chess.repeats].
     */
    private val twofoldDraws: Boolean = true,
    /**
     * Turning this off reduces a late move by the same amount whatever kind of node it is played from. See
     * [searchChild] and [reductionFor].
     */
    private val nodeKindReductions: Boolean = true,
    /**
     * Turning this off searches every capture to the depth its node was asked for, however late it comes, where with
     * it a late capture is reduced as a late quiet move is, a ply less. See [reductionFor].
     */
    private val captureReductions: Boolean = true,
    /**
     * Turning this off reduces a killer like any other late quiet move, rather than a ply less. See [reductionFor].
     */
    private val killerReductions: Boolean = true,
    /**
     * Turning this off searches a reduced move that beat alpha again at its full depth and no further, where with it
     * one that beat alpha by a clear margin is searched a ply deeper. See [searchChild].
     */
    private val deeperResearch: Boolean = true,
    /** Turning this off searches a node the table has no move for as deep as any other. See [alphaBeta]. */
    private val iterativeReductions: Boolean = true,
    /**
     * Which of a group of threads sharing one table this search is, zero being the one on its own or the one whose
     * answer is reported. See [ParallelSearch].
     *
     * One thing follows from it: the odd numbered ones begin a ply further in, so that the group does not spend its
     * first moments deriving the same shallow iteration several times over. Nothing else here knows what the other
     * threads are doing. What one works out the others read out of the table, and that is the whole of the
     * arrangement.
     */
    private val thread: Int = 0,
    /**
     * How many threads are searching this position together, which only matters for being more than one.
     *
     * A group of threads is one search and has to count as one to the table, or four of them would age it four times
     * over and each throw away what the others had just written. A search that is on its own says so to the table
     * itself; one that is part of a group leaves that to [ParallelSearch], which does it before any of them start.
     * Doing it here instead would leave the mark landing after the other threads had already begun writing.
     */
    private val threads: Int = 1,
    /**
     * Syzygy endgame tables to look positions up in, shared by every search given them, or null to search without. See
     * [rankRoot] for what is done with them at the root, and [alphaBeta] for below it.
     */
    private val tablebases: Tablebases? = null,
) {

    private val whiteEvaluator = evaluators.of(position, position.whiteSide, position.blackSide)
    private val blackEvaluator = evaluators.of(position, position.blackSide, position.whiteSide)

    private val history = HistoryHeuristic(linearHistory)
    private val continuation = ContinuationHistory(linearHistory)
    private val captures = CaptureHistory(linearHistory)
    private val corrections = CorrectionHistory()
    private val whiteNonPawnCorrections = CorrectionHistory()
    private val blackNonPawnCorrections = CorrectionHistory()
    private val continuationCorrections = CorrectionHistory()

    /** The pickers order the captures by their history only where the search keeps one. */
    private val pickerCaptures = if (captureHistory) captures else null

    private val pickers =
        Array(MAX_PLY + 1) { MovePicker(position, history, continuation, pickerCaptures, stagedPicker) }

    // One a colour, as the move picker keeps them, since an exchange is worked out for the side to
    // move.
    private val whiteSee = See(position, position.whiteSide, position.blackSide)
    private val blackSee = See(position, position.blackSide, position.whiteSide)

    /** The depth the current iteration was asked for, which is what bounds how far extensions may carry a line. */
    private var rootDepth = Depth.ZERO

    /**
     * How many moves on the line to the current node were given two plies for standing far alone, so that the second
     * ply is given at most [DOUBLE_LIMIT] times on any one line. See [extensionFor].
     */
    private var doublesOnPath = 0

    /**
     * A second set for the searches that ask whether one move stands alone.
     *
     * Those run at the ply they are asked from rather than below it, so they would otherwise walk over the move list
     * the node asking is halfway through.
     */
    private val verifyingPickers =
        Array(MAX_PLY + 1) { MovePicker(position, history, continuation, pickerCaptures, stagedPicker) }

    /** The move a node is to pretend it does not have, while working out whether it is the only one worth having. */
    private val excluded = UShortArray(MAX_PLY + 1)

    private val quietsTried = Array(MAX_PLY + 1) { UShortArray(MAX_QUIETS) }
    private val quietCounts = IntArray(MAX_PLY + 1)

    private val capturesTried = Array(MAX_PLY + 1) { UShortArray(MAX_QUIETS) }
    private val captureCounts = IntArray(MAX_PLY + 1)

    /**
     * The move each ply played on the way down to the node being searched, as [ContinuationHistory] knows a move, or
     * [ContinuationHistory.NONE] for a null move.
     */
    private val played = IntArray(MAX_PLY + 1)

    /**
     * The static evaluation of each node on the way down to the one being searched, from the point of view of the side
     * to move there, or [NO_STATIC_EVAL] for a node in check. See [isImproving].
     */
    private val staticEvals = ScoreArray(MAX_PLY + 1)

    /** Where [alphaBeta] hands what it has found out about a node to [searchMoves]. See [NodeFacts]. */
    private val handOver = NodeFacts()

    private val prober = tablebases?.let { SyzygyProbe(it, position) }

    /**
     * The most pieces a position may have and still be looked up during the search, or nought for none.
     *
     * Set afresh by every search from the tables it was given, and taken back down to nought where the root is in the
     * tables already. See [rankRoot].
     */
    private var probeLimit = 0

    private var tablebaseHits = 0L

    private val rootMoves = MoveList(MoveList.MAX_MOVES)
    private val rootRanks = IntArray(MoveList.MAX_MOVES)

    /** The root moves the tables leave worth searching, or none at all where the root is not in the tables. */
    private val allowedRootMoves = MoveList(MoveList.MAX_MOVES)
    private var allowedRootMoveCount = 0

    /**
     * The root moves the lines already found by the iteration under way have taken, which the next line leaves out.
     */
    private val excludedRootMoves = MoveList(MoveList.MAX_MOVES)
    private var excludedRootMoveCount = 0

    /** What the tables say the root is worth, reported in place of a score that cannot improve on it. */
    private var rootTablebaseScore: Score = NO_TABLEBASE_SCORE

    /** The root moves the iteration under way has scored exactly, with their scores. See [searchRoot]. */
    private val exactMoves = MoveList(MoveList.MAX_MOVES)
    private val exactScores = ScoreArray(MoveList.MAX_MOVES)
    private var exactCount = 0

    private var nodes = 0L
    private var nodeLimit = Long.MAX_VALUE

    // The moves searched at the root in the iteration under way, what each has taken in nodes, and
    // where the count stood when the iteration began. See [shareOf].
    private val rootSearched = UShortArray(MoveList.MAX_MOVES)
    private val rootSpent = LongArray(MoveList.MAX_MOVES)
    private var rootSearchedCount = 0
    private var iterationNodes = 0L
    // Read on this thread every so often and written by [ponderHit] from another, which is why they
    // are volatile.
    // See [ponderHit].
    @Volatile private var deadline = Long.MAX_VALUE
    @Volatile private var clockStarted = 0L
    @Volatile private var softLimit = Long.MAX_VALUE

    /** The clock a [ponderHit] handed over, kept for a search that has not got as far as reading its own. */
    @Volatile private var handed: HandedClock? = null

    private class HandedClock(val started: Long, val softMillis: Long, val deadline: Long)

    private var stopped = false

    /**
     * How many nodes this search has visited so far, for another thread to add up while it runs.
     *
     * Not synchronised with anything, since a counter written at every node is the last place to put a fence: what a
     * reader gets is a moment of this search's progress that has probably already passed. It is quoted in reports and
     * nothing is decided on it, [nodeLimit] being the search's own business and read on its own thread.
     */
    val visited: Long
        get() = nodes

    /** Positions this search has looked up in the tablebases, read the same way as [visited]. */
    val probed: Long
        get() = tablebaseHits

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
     * Puts the clock on a search that has been running without one, from this moment on: the opponent played the move
     * the search was pondering on, so the time the move is to take starts now and not when the search did.
     *
     * [maxMillis] is the most the move may take from now, as [search] is given it, and [softMillis] the mark to aim
     * at, the iteration a mark falls in being the last one begun. Either may be [Long.MAX_VALUE] for no limit. Meant
     * to be called from another thread while [search] runs, and takes effect at its next check.
     */
    fun ponderHit(maxMillis: Long, softMillis: Long) {
        val now = System.nanoTime()
        val deadline = if (maxMillis == Long.MAX_VALUE) Long.MAX_VALUE else now + maxMillis * 1_000_000
        val clock = HandedClock(now, softMillis, deadline)

        // Kept as well as used: the GUI sends `go ponder` and `ponderhit` close enough together
        // that the one may
        // arrive before the thread the search runs on has begun, and a search that sets its own
        // clock as it begins
        // would then throw this one away and ponder until it was stopped. See [search].
        handed = clock
        use(clock)
    }

    private fun use(clock: HandedClock) {
        clockStarted = clock.started
        softLimit = clock.softMillis
        deadline = clock.deadline
    }

    /**
     * Forgets a clock [ponderHit] handed over, so that the next search does not begin with it. Call it, as
     * [clearStop], before the search is handed to the thread that will run it.
     */
    fun clearPonderHit() {
        handed = null
    }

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
     * iterations, by [STABILITY_PERCENT], since a move that keeps changing is a position not yet understood and one
     * that has stood for five iterations is unlikely to fall in the sixth. And it is stretched or shortened again by
     * how much of the last iteration's work went into the best move. See [effortPercent].
     */
    fun search(
        maxDepth: Depth,
        maxNodes: Long = Long.MAX_VALUE,
        maxMillis: Long = Long.MAX_VALUE,
        softMillis: Long = Long.MAX_VALUE,
        onIteration: (SearchResult) -> Unit = {},
    ): SearchResult {
        val started = System.nanoTime()

        nodes = 0
        nodeLimit = maxNodes
        clockStarted = started
        softLimit = softMillis
        deadline = if (maxMillis == Long.MAX_VALUE) Long.MAX_VALUE else started + maxMillis * 1_000_000

        // Read after the clock above is set, so that a ponderhit that came first is not lost and
        // one that comes
        // later sets it again itself.
        handed?.let { use(it) }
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

        // A position with one legal move, or one move the tables allow, has nothing to choose
        // between, and a search on a clock plays it as soon as it has a score to report with it.
        val onlyMove =
            oneMoveShortcut &&
                softMillis != Long.MAX_VALUE &&
                (allowedRootMoveCount == 1 || (allowedRootMoveCount == 0 && position.legalMoves.size == 1))

        // An odd numbered thread skips the first ply, unless skipping it would leave it nothing to
        // do at all.
        for (iteration in (1 + thread % 2).coerceAtMost(last.plies.coerceAtLeast(1))..last.plies) {
            val depth = Depth(iteration)
            rootSearchedCount = 0
            iterationNodes = nodes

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
            // the honest answer, unless what it did look at is better. See [worthKeeping].
            if (stopped && best.bestMove != Move.NONE) {
                if (partialIterations && worthKeeping(result, best)) {
                    best = result
                    onIteration(reported(best))
                }

                break
            }

            steady = if (result.bestMove == best.bestMove) steady + 1 else 0
            scoreSteady = if (abs(result.score - best.score) <= SCORE_STABILITY_MARGIN) scoreSteady + 1 else 0

            // An iteration cut short before it scored even one move knows nothing about the
            // position, and the empty window it opened with would read as a mate. It keeps the
            // score the search already had.
            best = if (result.score == -INFINITE) result.copy(score = best.score) else result

            onIteration(reported(best))

            // A mate on the first line leaves the other lines unsettled, and they are what was
            // asked for.
            if (stopped || (result.score.isMate && multiPv == 1) || onlyMove) break
            if (spent(clockStarted, softLimit, steady, scoreSteady, depth, best.bestMove)) break
        }

        return reported(best).copy(nodes = nodes)
    }

    /**
     * Whether a search begun at [started] has used what it was meant to, given that its best move has held for
     * [steady] iterations and its score for [scoreSteady], and what the iteration to [depth] that has just ended spent
     * on [bestMove]. See [search].
     */
    private fun spent(
        started: Long,
        softMillis: Long,
        steady: Int,
        scoreSteady: Int,
        depth: Depth,
        bestMove: Move,
    ): Boolean {
        if (softMillis == Long.MAX_VALUE) return false

        val stability = STABILITY_PERCENT[steady.coerceAtMost(STABILITY_PERCENT.size - 1)]
        val scoreStability = if (scoreStabilityTiming) scoreStabilityPercent(scoreSteady) else 100
        // The shares are of the nodes of every line together, so they say nothing of the best move
        // alone.
        val effort =
            if (effortTiming && multiPv == 1 && depth >= EFFORT_MIN_DEPTH) effortPercent(shareOf(bestMove)) else 100

        return (System.nanoTime() - started) / 1_000_000 >=
            softMillis * stability / 100 * scoreStability / 100 * effort / 100
    }

    /**
     * What [move] took of the nodes of the iteration last searched, in parts of [EFFORT_SCALE], with whatever was
     * searched again after a window failed counted in. [UNKNOWN_SHARE] for a move that iteration never reached.
     */
    internal fun shareOf(move: Move): Int {
        val total = nodes - iterationNodes
        if (total <= 0) return UNKNOWN_SHARE

        for (i in 0 ..< rootSearchedCount) {
            if (rootSearched[i] == move.data) return (rootSpent[i] * EFFORT_SCALE / total).toInt()
        }

        return UNKNOWN_SHARE
    }

    /** Puts [spent] nodes down to [move], one of the root's. */
    private fun credit(move: Move, spent: Long) {
        for (i in 0 ..< rootSearchedCount) {
            if (rootSearched[i] == move.data) {
                rootSpent[i] += spent

                return
            }
        }

        if (rootSearchedCount == rootSearched.size) return

        rootSearched[rootSearchedCount] = move.data
        rootSpent[rootSearchedCount] = spent
        rootSearchedCount++
    }

    /**
     * The score from the point of view of whoever is to move.
     *
     * Two evaluators, one a colour, and the one matching the side to move is asked. A negamax search wants the score
     * relative to the mover at every node, and an evaluator built for a colour answers for that colour, so which of
     * them to ask is the whole of the conversion.
     */
    private fun evaluate(): Score =
        if (position.isWhiteToMove()) whiteEvaluator.evaluate() else blackEvaluator.evaluate()

    /**
     * The evaluation of the position as the network gives it, read from [entry] where the table wrote it down on an
     * earlier visit and worked out afresh where not. The same number either way, since the network is the same, which
     * is what lets the table's copy stand in for the asking.
     */
    private fun rawEvaluation(entry: TranspositionEntry): Score =
        if (tableEval && entry.present && entry.staticEval != TranspositionEntry.NO_EVAL) entry.staticEval
        else evaluate()

    /**
     * What the search has learnt the evaluation to be out by in positions like this one, added up over the tables it
     * keeps: by the pawns, by what each side has besides its pawns, and by the move just played at [ply.index]. See
     * [CorrectionHistory].
     */
    private fun correctionAt(ply: Ply): Int {
        if (!correctionHistory) return 0

        val color = position.colorToMove
        var total = corrections.correction(color, position.pawnKey.key)

        if (nonPawnCorrection) {
            total += whiteNonPawnCorrections.correction(color, position.whiteNonPawnKey.key)
            total += blackNonPawnCorrections.correction(color, position.blackNonPawnKey.key)
        }

        if (continuationCorrection) {
            val previous = earlier(ply, 1)
            if (previous != ContinuationHistory.NONE)
                total += continuationCorrections.correction(color, previous.toLong())
        }

        return total
    }

    /** Teaches every correction table kept what the node at [ply.index] found the evaluation to be out by. */
    private fun correct(ply: Ply, depth: Depth, difference: Int) {
        val color = position.colorToMove
        corrections.update(color, position.pawnKey.key, depth, difference)

        if (nonPawnCorrection) {
            whiteNonPawnCorrections.update(color, position.whiteNonPawnKey.key, depth, difference)
            blackNonPawnCorrections.update(color, position.blackNonPawnKey.key, depth, difference)
        }

        if (continuationCorrection) {
            val previous = earlier(ply, 1)
            if (previous != ContinuationHistory.NONE)
                continuationCorrections.update(color, previous.toLong(), depth, difference)
        }
    }

    /**
     * The evaluation the pruning is to judge a node by: the score the table holds for the position, where its bound
     * says that is the better guess, since a score is what a search found and an evaluation only what the network
     * guessed; else [staticEval] as it stands.
     */
    private fun refined(entry: TranspositionEntry, staticEval: Score): Score {
        if (!tableScoreEval || !entry.present || entry.score.isDecisive) return staticEval

        val better =
            when (entry.bound) {
                Bound.EXACT -> true
                Bound.LOWER -> entry.score > staticEval
                else -> entry.score < staticEval
            }

        return if (better) entry.score else staticEval
    }

    private fun terminalOrEvaluated(): Score {
        val state = position.gameState
        return if (state.finished) terminalScore(state, Ply.ROOT) else evaluate()
    }

    /**
     * Asks the tablebases about the root, if it is in them, and narrows the moves the search looks at to the best they
     * allow.
     *
     * Ranked by distance to zeroing where the DTZ files are there, and by win, draw or loss where only the WDL files
     * are. Every move keeping a win the fifty move rule cannot take away ranks the same, so the search chooses among
     * them rather than the shortest count to the next capture choosing for it: the fastest way to zeroing is often not
     * the move a player would call best, and the search is better placed to find that one.
     *
     * With the distances in hand nothing is probed below the root, as in Stockfish. The search already knows which
     * moves keep the result, and a probe inside would give every winning line the same score and leave it nothing to
     * choose with. Ranked by result alone, a winning root still probes below, since those ranks cannot tell a win that
     * makes progress from one going round in circles.
     */
    private fun rankRoot() {
        allowedRootMoveCount = 0
        rootTablebaseScore = NO_TABLEBASE_SCORE
        tablebaseHits = 0
        probeLimit = tablebases?.largest ?: 0

        val probe = prober ?: return
        // Narrowing the root to the best the tables allow would leave nothing to fill the other
        // lines with.
        if (multiPv > 1) return
        if (!position.castlingAbilities.isEmpty() || position.occupied.countOneBits() > probeLimit) return
        if (position.gameState.finished) return

        val moves = position.legalMoves
        val count = moves.size
        for (i in 0 ..< count) rootMoves[i] = moves[i]

        val ranking = probe.rankRootMoves(rootMoves, count, rootRanks)
        if (ranking == SyzygyProbe.NOT_RANKED) return

        var best = Int.MIN_VALUE
        for (i in 0 ..< count) best = maxOf(best, rootRanks[i])
        for (i in 0 ..< count) if (rootRanks[i] == best) allowedRootMoves[allowedRootMoveCount++] = rootMoves[i]

        rootTablebaseScore = rootScore(best, ranking == SyzygyProbe.RANKED_BY_DTZ)

        if (ranking == SyzygyProbe.RANKED_BY_DTZ || rootTablebaseScore <= DRAW) probeLimit = 0
    }

    /**
     * The score to report for a root move of this [rank]: a tablebase win or loss where the result is certain, a draw,
     * and a few centipawns either side for a result the fifty move rule is about to take away.
     */
    private fun rootScore(rank: Int, byDistance: Boolean): Score {
        if (!byDistance) {
            return when (rank) {
                SyzygyProbe.MAX_DTZ -> TABLEBASE_WIN
                -SyzygyProbe.MAX_DTZ -> -TABLEBASE_WIN
                else -> Score(2 * rank.sign)
            }
        }

        return when {
            rank >= SyzygyProbe.MAX_DTZ - 100 -> TABLEBASE_WIN
            rank > 0 -> Score(maxOf(3, rank - (SyzygyProbe.MAX_DTZ - 200)) / 2)
            rank == 0 -> DRAW
            rank > -(SyzygyProbe.MAX_DTZ - 100) -> Score(minOf(-3, rank + (SyzygyProbe.MAX_DTZ - 200)) / 2)
            else -> -TABLEBASE_WIN
        }
    }

    /**
     * [result] as it is reported: with the tablebase hits so far, and with the tables' score where the root is in
     * them.
     */
    private fun reported(result: SearchResult): SearchResult =
        if (rootTablebaseScore != NO_TABLEBASE_SCORE && !result.score.isMate)
            result.copy(score = rootTablebaseScore, tablebaseHits = tablebaseHits)
        else result.copy(tablebaseHits = tablebaseHits)

    private fun allowedAtRoot(move: Move): Boolean {
        for (i in 0 ..< allowedRootMoveCount) if (allowedRootMoves[i] == move) return true
        return false
    }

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
     * the answer then holds nothing worth keeping, as [worthKeeping] reads it, and the iteration before stands. Only a
     * search with nothing yet to fall back on keeps what it has.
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

        return first!!.copy(
            bestMove = lines[0].move,
            score = lines[0].score,
            otherLines = lines.drop(1),
            nodes = nodes,
        )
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
     * where the one before it did. So the window is opened just [ASPIRATION_DELTA] either side of that score, and the
     * whole iteration is run inside it.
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

        // For the nodes two plies down to measure themselves against. See [isImproving].
        if (pruning && trackImproving) {
            staticEvals[0] = if (position.checkers.isNotEmpty()) NO_STATIC_EVAL else evaluate()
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
            if (allowedRootMoveCount > 0 && !allowedAtRoot(move)) continue

            // A move an earlier line of this iteration has already taken. See [searchLines].
            if (excludedRootMoveCount > 0 && excludedAtRoot(move)) continue

            // A move the search never got to score is still better than no move at all, for an
            // iteration cut short before the first one came back.
            if (bestMove == Move.NONE) bestMove = move

            // Where a move is scouted from: at the best so far, or just under it when the moves
            // nearly as good are wanted. Not asked, this is the search it always was.
            val floor = if (nearBest && searched > 0) (alpha - nearBestDelta).coerceAtLeast(-INFINITE) else alpha
            val before = nodes

            played[0] = contextOf(move)
            position.make(move)
            val score = searchChild(depth - 1, Ply(1), floor, beta, searched == 0, reduction = 0, cutNode = false)
            position.unmake()

            credit(move, nodes - before)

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

    /**
     * Searches one child, giving the first move of a node the full window and the rest a null window that only has to
     * show they are no better, re-searching properly on the rare occasion one is.
     *
     * A [reduction] searches the move shallower still. It is a guess that a move this late in a well ordered list will
     * not turn out to be best, and it costs a re-search whenever the guess is wrong.
     */
    private fun searchChild(
        depth: Depth,
        ply: Ply,
        alpha: Score,
        beta: Score,
        first: Boolean,
        reduction: Int,
        cutNode: Boolean,
    ): Score {
        // What kind of node the child is expected to be follows from what its parent is, which is
        // what [cutNode] says of the parent. The first child of a node on the principal variation
        // is on it too. Any other child is what its parent is not: where a node is expected to be
        // cut off, the move that does it has to be answered by moves that all fail, and where all
        // moves are expected to fail, each is refuted by a cutoff.
        val principal = beta - alpha > 1

        if (first) return -alphaBeta(depth, ply, -beta, -alpha, allowNull = true, cutNode = !principal && !cutNode)

        // The depth the move is searched to once the reduced search has been beaten: one more than
        // asked where it was beaten clearly, since a move that does that well shallower is the
        // likeliest to turn out best and the one worth knowing most about.
        var full = depth

        if (reduction > 0) {
            // A reduced search is a bet that the move fails, which is a bet on a cutoff below it.
            val reduced = -alphaBeta(depth - reduction, ply, -alpha - 1, -alpha, allowNull = true, cutNode = true)
            if (reduced <= alpha) return reduced

            if (deeperResearch && reduced > alpha + DEEPER_MARGIN + DEEPER_PER_PLY * depth.plies) full = depth + 1
        }

        val score = -alphaBeta(full, ply, -alpha - 1, -alpha, allowNull = true, cutNode = !cutNode)

        if (!score.isBetween(alpha, beta)) return score

        return -alphaBeta(full, ply, -beta, -alpha, allowNull = true, cutNode = false)
    }

    private fun alphaBeta(
        wanted: Depth,
        ply: Ply,
        originalAlpha: Score,
        beta: Score,
        allowNull: Boolean,
        cutNode: Boolean,
    ): Score {
        if (checkStopped()) return DRAW

        // Whether the game is over here, and whether the line has come back to where it has been,
        // which is called a draw the first time rather than the third. See [Chess.ending] and
        // [Chess.repeats].
        if (mergedEndings) {
            when (position.ending(ply, twofoldDraws)) {
                MATED -> return -MATE + ply
                DRAWN -> return DRAW
            }
        } else {
            val state = position.gameState
            if (state.finished) return terminalScore(state, ply)
            if (twofoldDraws && position.repeats(ply)) return DRAW
        }

        if (wanted <= Depth.ZERO) return quiescence(ply, originalAlpha, beta)
        if (ply.index >= MAX_PLY) return evaluate()

        nodes++

        val key = position.zobristKey
        val entry = table.probe(key)

        // A node working out whether one of its moves stands alone is asking a different question
        // of the same board, so what the table holds is neither an answer to take nor a place to
        // put one.
        val excludedMove = Move(excluded[ply.index])
        val verifying = excludedMove != Move.NONE

        val tableScore = tableCutoff(entry, wanted, ply, originalAlpha, beta, verifying)
        if (tableScore != NO_CUT) return tableScore

        val tablebaseScore = tablebaseCutoff(key, wanted, ply, originalAlpha, beta, verifying)
        if (tablebaseScore != NO_CUT) return tablebaseScore

        val depth = depthAfterIterativeReduction(wanted, entry, verifying)

        val inCheck = position.checkers.isNotEmpty()

        // A node given the full window is one the answer runs through, rather than one being shown
        // not to matter. Every other node here was asked a yes or no question.
        val principal = beta - originalAlpha > 1

        // Worked out once, for the shortcuts below that judge a node by it and for the nodes two
        // plies down that measure themselves against it. Nought where neither needs it. A search
        // asking whether a move stands alone is on the same board as the node that asks it, and
        // leaves what that node wrote down where it is.
        val evaluated = pruning && !inCheck && !verifying && (!principal || trackImproving || correctionHistory)
        val rawEval = if (evaluated) rawEvaluation(entry) else TranspositionEntry.NO_EVAL
        val staticEval = if (evaluated) rawEval + correctionAt(ply) else DRAW

        // What the shortcuts below judge the node by. The improving stack and the correction keep
        // the evaluation itself, since both measure the evaluation and not the table.
        val eval = if (evaluated) refined(entry, staticEval) else DRAW

        if (pruning && trackImproving && !verifying)
            staticEvals[ply.index] = if (inCheck) NO_STATIC_EVAL else staticEval

        // Whether the side to move is doing better than at its previous move. See [isImproving].
        val improving = isImproving(ply, inCheck)

        if (reverseFutilityCut(depth, beta, principal, inCheck, verifying, eval, improving)) return eval

        if (allowNull) {
            val nullScore = nullMoveCutoff(depth, ply, originalAlpha, beta, cutNode, inCheck, eval)
            if (nullScore != NO_CUT) return nullScore
        }

        // Before the move list is built, since it borrows the same picker to run through the
        // captures.
        if (!verifying) {
            val cut = probCut(depth, ply, beta, principal, inCheck, entry, cutNode)

            if (cut != NO_CUT) return cut
        }

        handOver.open(
            ply = ply,
            depth = depth,
            originalAlpha = originalAlpha,
            beta = beta,
            key = key,
            entry = entry,
            excludedMove = excludedMove,
            principal = principal,
            inCheck = inCheck,
            verifying = verifying,
            improving = improving,
            cutNode = cutNode,
            eval = eval,
            staticEval = staticEval,
            rawEval = rawEval,
            evaluated = evaluated,
        )

        return searchMoves()
    }

    /**
     * Tries the moves of the node [alphaBeta] has just handed over in [handOver], and answers what the node came to.
     *
     * Everything is read out of [handOver] before the first move is made and never from it again: the search that asks
     * whether a move stands alone is a node of the same ply, and hands over another one while this node is still at
     * its moves.
     */
    private fun searchMoves(): Score {
        val ply = handOver.ply
        val depth = handOver.depth
        val originalAlpha = handOver.originalAlpha
        val beta = handOver.beta
        val key = handOver.key
        val entry = handOver.entry
        val excludedMove = handOver.excludedMove
        val principal = handOver.principal
        val inCheck = handOver.inCheck
        val verifying = handOver.verifying
        val improving = handOver.improving
        val cutNode = handOver.cutNode
        val eval = handOver.eval
        val staticEval = handOver.staticEval
        val rawEval = handOver.rawEval
        val evaluated = handOver.evaluated

        var alpha = originalAlpha

        val picker = if (verifying) verifyingPickers[ply.index] else pickers[ply.index]
        picker.reset(transpositionMove = entry.move, previous = earlier(ply, 1), beforeThat = earlier(ply, 2))
        if (!verifying) {
            quietCounts[ply.index] = 0
            captureCounts[ply.index] = 0
        }

        var bestScore = -INFINITE
        var bestMove = Move.NONE
        var searched = 0

        // How many moves go by before the quiet ones stop being searched. See [lateMoveLimit].
        val quietLimit = lateMoveLimit(depth, principal, inCheck, verifying, improving)

        // The most a quiet move can be hoped to bring this node. See [futilityValue].
        val futility = futilityValue(depth, alpha, principal, inCheck, verifying, eval)

        // Whether a move giving material away may be passed over here. See [givesTooMuchAway].
        val exchangesPruned = seePruningAllowed(depth, principal, inCheck, verifying)

        while (true) {
            val move = picker.next()
            if (move == Move.NONE) break
            if (move == excludedMove) continue

            val quiet = !position.isTactical(move)
            val checking = position.givesCheck(move)
            val killer = picker.isKiller(move)

            if (mayBePassedOver(checking, killer, bestScore)) {
                // A quiet move is left out past the limit, or where the most it can be hoped to
                // bring does not reach alpha.
                if (quiet) {
                    if (searched >= quietLimit) continue

                    if (futility <= alpha) {
                        // The hope stands in for the move, so that the node does not claim to be
                        // worse than a move it never looked at might have made it.
                        bestScore = bestScore max futility
                        continue
                    }
                }

                // A move whose exchange gives away more than the plies left can hope to win back
                // is left out as well, a capture as much as a quiet move, on the same terms.
                if (exchangesPruned && givesTooMuchAway(move, quiet, depth)) continue
            }

            if (!verifying) rememberTried(ply, move, quiet)

            val singularExtension =
                if (verifying) 0 else extensionFor(move, entry, depth, ply, beta, principal, cutNode)

            // Two moves already beat what this node was asked to beat, so it is a cutoff and
            // which of them hardly matters. Nothing is written down, since the score came from a
            // shallow search and is a claim rather than a finding.
            if (singularExtension == MULTI_CUT) return singularTarget(entry, depth, ply)

            // The larger of the two rather than both: a move that stands alone and gives check is
            // worth one more ply of looking, not two.
            val extension = maxOf(singularExtension, checkExtensionFor(move, checking, ply))

            val reduction =
                reductionFor(
                    move,
                    ply,
                    depth,
                    searched,
                    quiet,
                    killer,
                    inCheck,
                    checking,
                    improving,
                    principal,
                    cutNode,
                )

            played[ply.index] = contextOf(move)
            position.make(move)
            if (extension == DOUBLE) doublesOnPath++
            val score = searchChild(depth - 1 + extension, ply + 1, alpha, beta, searched == 0, reduction, cutNode)
            if (extension == DOUBLE) doublesOnPath--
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
            if (quiet) picker.addKiller(move)
            if (!verifying) rewardCutoff(ply, move, quiet, depth)

            break
        }

        // Nothing left to try once the one move was taken away: it plays that or it is mated, and
        // saying so keeps an invented score out of the answer above.
        if (verifying && searched == 0) return alpha

        val bound = boundOf(bestScore, originalAlpha, beta)

        // What the node came to is set against what it was taken for before a move was looked at,
        // wherever the two can be compared: not where the best move was a capture, since the
        // evaluation never claimed to see those, nor where the score is a bound lying on the side
        // of the evaluation that says nothing about it, nor where it is a mate.
        if (correctionHistory && evaluated && teachesTheEvaluation(bestScore, bestMove, bound, staticEval)) {
            correct(ply, depth, bestScore - staticEval)
        }

        if (!verifying) table.store(key, bestMove, bestScore.toTable(ply), depth, bound, principal, rawEval)

        return bestScore
    }

    /**
     * Whether a move may be left out of the search on the strength of the pruning rules: never one that gives check or
     * has already cut a sibling off, and not while everything searched so far loses outright, since a quiet move may
     * be the one way out. Which also means the first move is always searched.
     */
    private fun mayBePassedOver(checking: Boolean, killer: Boolean, bestScore: Score): Boolean =
        !checking && !killer && bestScore > -LONGEST_TABLEBASE_WIN

    /**
     * The score the table can hand a node outright, or [NO_CUT] where it has none to give.
     *
     * An entry searched at least as deep as this node is asked for answers it where it is exact, and where it is a
     * bound that already settles the window: a lower bound at or above beta, an upper bound at or below alpha. Never
     * while a move's uniqueness is being checked, when what the table holds is an answer to another question.
     */
    private fun tableCutoff(
        entry: TranspositionEntry,
        wanted: Depth,
        ply: Ply,
        alpha: Score,
        beta: Score,
        verifying: Boolean,
    ): Score {
        if (verifying || !entry.present || entry.depth < wanted) return NO_CUT

        val score = entry.score.fromTable(ply)

        return when (entry.bound) {
            Bound.EXACT -> score
            Bound.LOWER -> if (score >= beta) score else NO_CUT
            Bound.UPPER -> if (score <= alpha) score else NO_CUT
            else -> NO_CUT
        }
    }

    /**
     * The score the endgame tables give a node outright, or [NO_CUT] where they give none.
     *
     * Straight after a capture or pawn move, with few enough pieces left, the tablebases know the result outright.
     * Only then, since it is the one moment the fifty move rule cannot have eaten into what they say, and it is also
     * when Stockfish asks. A win is at least what the tables say, since the search could still find a mate, and a loss
     * at most; a draw, cursed or blessed or neither, is simply the answer. What settles the window is written into the
     * table before it is returned.
     */
    private fun tablebaseCutoff(
        key: Polyglot,
        wanted: Depth,
        ply: Ply,
        alpha: Score,
        beta: Score,
        verifying: Boolean,
    ): Score {
        if (
            probeLimit <= 0 ||
                verifying ||
                position.halfMoveClock != 0 ||
                !position.castlingAbilities.isEmpty() ||
                position.occupied.countOneBits() > probeLimit
        ) {
            return NO_CUT
        }

        val probe = prober!!
        val wdl = probe.probeWdl()

        if (!probe.succeeded) return NO_CUT

        tablebaseHits++

        val score =
            when {
                wdl < SyzygyProbe.BLESSED_LOSS -> -TABLEBASE_WIN + ply
                wdl > SyzygyProbe.CURSED_WIN -> TABLEBASE_WIN - ply
                else -> Score(2 * wdl)
            }

        val bound =
            when {
                wdl < SyzygyProbe.BLESSED_LOSS -> Bound.UPPER
                wdl > SyzygyProbe.CURSED_WIN -> Bound.LOWER
                else -> Bound.EXACT
            }

        if (
            bound == Bound.EXACT || (bound == Bound.LOWER && score >= beta) || (bound == Bound.UPPER && score <= alpha)
        ) {
            table.store(key, Move.NONE, score.toTable(ply), (wanted + 6).coerceAtMost(Depth(MAX_PLY - 1)), bound)
            return score
        }

        return NO_CUT
    }

    /**
     * The depth a node is searched to: the one it was asked for, less a ply where the table has no move for it.
     *
     * A node the table has no move for is a node nothing has looked at before, or not deeply enough to be remembered
     * for it. Its moves will come out in a poorer order than most, so it is searched a ply shallower than it was asked
     * for: the ply is not lost, since the shallower search leaves a move in the table for the next visit to begin
     * with. Internal iterative reductions, which took over from searching such a node twice.
     */
    private fun depthAfterIterativeReduction(wanted: Depth, entry: TranspositionEntry, verifying: Boolean): Depth =
        if (
            pruning &&
                iterativeReductions &&
                !verifying &&
                wanted >= ITERATIVE_REDUCTION_MIN_DEPTH &&
                (!entry.present || entry.move == Move.NONE)
        )
            wanted - 1
        else wanted

    /**
     * The score a null move search gives a node outright, or [NO_CUT] where passing is not allowed or does not reach
     * beta. See [nullMoveAllowed].
     *
     * A node stopped while it looked answers a draw, which the caller hands on and the search that stopped it throws
     * away.
     */
    private fun nullMoveCutoff(
        depth: Depth,
        ply: Ply,
        alpha: Score,
        beta: Score,
        cutNode: Boolean,
        inCheck: Boolean,
        eval: Score,
    ): Score {
        if (!nullMoveAllowed(depth, alpha, beta, inCheck, eval)) return NO_CUT

        val reduction = NULL_MOVE_REDUCTION + depth.plies / NULL_MOVE_DEPTH_DIVISOR

        played[ply.index] = ContinuationHistory.NONE
        position.makeNull()
        val score = -alphaBeta(depth - 1 - reduction, ply + 1, -beta, -beta + 1, allowNull = false, cutNode = !cutNode)
        position.unmakeNull()

        if (stopped) return DRAW

        if (score < beta) return NO_CUT

        // A mate or tablebase win that only exists because one side was allowed to pass has not
        // been proved, so report the bound.
        return if (score.isDecisive) beta else score
    }

    /**
     * What a node's best score says of the node: a bound from below at beta, exact above alpha, a bound from above.
     */
    private fun boundOf(bestScore: Score, originalAlpha: Score, beta: Score): Bound =
        when {
            bestScore >= beta -> Bound.LOWER
            bestScore > originalAlpha -> Bound.EXACT
            else -> Bound.UPPER
        }

    /**
     * Whether a node's result is something the evaluation can be taught by: not where the best move was a capture,
     * since the evaluation never claimed to see those, nor where the score is a bound lying on the side of the
     * evaluation that says nothing about it, nor where it is a mate.
     */
    private fun teachesTheEvaluation(bestScore: Score, bestMove: Move, bound: Bound, staticEval: Score): Boolean =
        !bestScore.isDecisive &&
            (bestMove == Move.NONE || !position.isTactical(bestMove)) &&
            !(bound == Bound.LOWER && bestScore <= staticEval) &&
            !(bound == Bound.UPPER && bestScore >= staticEval)

    /**
     * Whether [move] is the only move this position has, and so deserves a ply to itself.
     *
     * The table already believes this move is at least as good as some score. Take it away and ask whether anything
     * else can reach even a little short of that. If nothing can, the move is not one of several answers but the
     * answer, the line runs through it, and whatever it is hiding is worth a ply of looking further to find.
     *
     * It costs a search of its own at every node that tries it, which is why it is only asked where there is depth
     * enough left to pay for it and a table entry solid enough to be worth doubting.
     */
    private fun extensionFor(
        move: Move,
        entry: TranspositionEntry,
        depth: Depth,
        ply: Ply,
        beta: Score,
        principal: Boolean,
        cutNode: Boolean,
    ): Int {
        if (!pruning || !singular || depth < SINGULAR_MIN_DEPTH) return 0
        if (!entry.present || move != entry.move) return 0
        if (!(entry.bound holds Bound.LOWER) || entry.depth < depth - SINGULAR_TABLE_MARGIN) return 0

        // A mate or tablebase score is already as far from the rest as a score can be, so it would
        // call every move singular.
        if (entry.score.fromTable(ply).isDecisive) return 0

        val target = singularTarget(entry, depth, ply)

        excluded[ply.index] = move.data
        val best =
            alphaBeta(
                Depth((depth.plies - 1) / singularDepthDivisor),
                ply,
                target - 1,
                target,
                allowNull = false,
                cutNode = cutNode,
            )
        excluded[ply.index] = Move.NONE.data

        // An answer from a search that gave up says nothing about anything.
        if (stopped) return 0

        // The further short of the target the rest fall, the more alone the move stands, and off
        // the principal variation one that stands far alone is worth two plies: deep in the tree,
        // and once on a line. Given freely, the second ply added half as much again to a search's
        // nodes,
        // since each one lets the next be given too.
        if (best < target) {
            val far =
                doubleExtension &&
                    !principal &&
                    depth >= DOUBLE_MIN_DEPTH &&
                    doublesOnPath < DOUBLE_LIMIT &&
                    best < target - SINGULAR_DOUBLE_MARGIN

            return if (far) DOUBLE else SINGULAR
        }

        // Something else reached the mark, so the move does not stand alone. If the mark is past
        // what this node was asked to beat, two separate moves beat it and the node is a cutoff
        // whichever is played. Only off the principal variation: the mark comes from a shallow
        // search of a shrunken window, and is too rough a thing to end a real line on.
        if (multiCut && !principal && target >= beta) return MULTI_CUT

        // Not alone, then, and not a cutoff either. Where a cutoff is expected all the same, the
        // table's move is not the only way to one and need not be searched in full.
        if (negativeExtension && cutNode) return NEGATIVE_CUT

        return 0
    }

    /**
     * One more ply for a move that gives check without losing material doing it.
     *
     * A check is the move the horizon hides worst. It leaves the other side a handful of replies, so looking one ply
     * further costs little, and the line after it is the kind that decides games: an attack on a king is a run of
     * checks, and a search that stops two plies short of the mate at the end of one reports the position as quiet. The
     * quiescence search is no help, since it plays captures and a mating move is usually not one.
     *
     * Only checks the exchange does not lose, so that a side cannot push the search deeper with checks that give a
     * piece away for nothing, and never past twice the depth of the iteration, so that a line of checks going round in
     * circles still ends.
     */
    private fun checkExtensionFor(move: Move, checking: Boolean, ply: Ply): Int {
        if (!checkExtension || !checking || ply.index >= 2 * rootDepth.plies) return 0

        return if ((if (position.isWhiteToMove()) whiteSee else blackSee).greaterOrEqual(move, 0)) 1 else 0
    }

    /**
     * How well the rest of the moves have to do before the table's move stops looking like the only one.
     *
     * Short of what the table believes by a little more for every ply of depth, since a deeper entry is a firmer claim
     * and the shallow search asking the question is a rougher instrument the further it has to reach.
     */
    private fun singularTarget(entry: TranspositionEntry, depth: Depth, ply: Ply): Score =
        entry.score.fromTable(ply) - singularMargin * depth.plies

    /**
     * Plays out the captures until the position is quiet enough to judge.
     *
     * Standing pat covers the case where doing nothing is already good enough, which is most of the time; it is not
     * allowed while in check, where the check has to be answered first and every move is searched.
     */
    private fun quiescence(ply: Ply, originalAlpha: Score, beta: Score): Score {
        if (checkStopped()) return DRAW

        // Only the first node of a quiescence search, or one answering a check, can be a position
        // seen before, since a capture cannot be taken back. See [Chess.ending].
        if (mergedEndings) {
            when (position.ending(ply, twofoldDraws)) {
                MATED -> return -MATE + ply
                DRAWN -> return DRAW
            }
        } else {
            val state = position.gameState
            if (state.finished) return terminalScore(state, ply)
            if (twofoldDraws && position.repeats(ply)) return DRAW
        }

        if (ply.index >= MAX_PLY) return evaluate()

        nodes++

        var alpha = originalAlpha

        // The same captures are played out again and again from positions the search reaches by
        // different orders of moves, so what one visit found is kept for the next: an answer to
        // take where it settles the question, and otherwise the capture to try first. Whatever is
        // in the table was searched at least as deep as this, which has no depth at all.
        val key = position.zobristKey
        val entry = if (quiescenceTable) table.probe(key) else TranspositionEntry.NONE

        if (entry.present) {
            val score = entry.score.fromTable(ply)

            when (entry.bound) {
                Bound.EXACT -> return score
                Bound.LOWER -> if (score >= beta) return score
                Bound.UPPER -> if (score <= alpha) return score
            }
        }

        val inCheck = position.checkers.isNotEmpty()
        var bestScore = -INFINITE
        var bestMove = Move.NONE
        var rawEval = TranspositionEntry.NO_EVAL

        if (!inCheck) {
            rawEval = rawEvaluation(entry)
            bestScore = rawEval + correctionAt(ply)

            if (bestScore >= beta) {
                if (quiescenceTable) {
                    table.store(key, Move.NONE, bestScore.toTable(ply), Depth.ZERO, Bound.LOWER, staticEval = rawEval)
                }

                return bestScore
            }

            if (bestScore > alpha) alpha = bestScore
        }

        val picker = pickers[ply.index]
        if (inCheck) picker.reset(transpositionMove = entry.move)
        else picker.resetTactical(transpositionMove = entry.move)

        while (true) {
            val move = picker.next()
            if (move == Move.NONE) break

            position.make(move)
            val score = -quiescence(ply + 1, -beta, -alpha)
            position.unmake()

            if (stopped) return DRAW

            if (score <= bestScore) continue

            bestScore = score
            bestMove = move

            if (score <= alpha) continue

            alpha = score

            if (score >= beta) break
        }

        if (quiescenceTable) {
            val bound =
                when {
                    bestScore >= beta -> Bound.LOWER
                    bestScore > originalAlpha -> Bound.EXACT
                    else -> Bound.UPPER
                }

            table.store(key, bestMove, bestScore.toTable(ply), Depth.ZERO, bound, staticEval = rawEval)
        }

        return bestScore
    }

    /**
     * Michael Buro's ProbCut, in the shape modern engines use: whether a shallow look at the captures already says
     * this node fails high by so much that the full search need not be run.
     *
     * A node is asked to beat beta. If some capture, searched a good deal shallower, comes back not merely above beta
     * but a whole margin above it, then the full search would almost certainly have come back above beta too, and the
     * difference between almost certainly and certainly is not worth the rest of the depth.
     *
     * Only captures are tried, and only those whose exchange alone wins enough to bridge the gap, which is what the
     * move picker's threshold is for. Each is looked at twice, cheap before dear: the exchanges are played out first,
     * and only a capture that clears the mark on those terms is worth a search. The result is a handful of moves
     * looked at instead of a subtree.
     *
     * Answers [NO_CUT] where it has nothing to say, which is the usual case.
     */
    private fun probCut(
        depth: Depth,
        ply: Ply,
        beta: Score,
        principal: Boolean,
        inCheck: Boolean,
        entry: TranspositionEntry,
        cutNode: Boolean,
    ): Score {
        if (!pruning || !probCut || principal || inCheck || depth < PROB_CUT_MIN_DEPTH) return NO_CUT

        // A margin added to a mate or tablebase score is not a number worth searching towards.
        if (beta.isDecisive) return NO_CUT

        val target = beta + probCutMargin

        // An entry searched nearly this deep, saying the position falls short of the target, knows
        // better than the shallow search about to be run.
        if (entry.present && entry.depth >= depth - PROB_CUT_REDUCTION && entry.score.fromTable(ply) < target) {
            return NO_CUT
        }

        val picker = pickers[ply.index]
        picker.resetTactical(target - evaluate())

        while (true) {
            val move = picker.next()
            if (move == Move.NONE) break

            played[ply.index] = contextOf(move)
            position.make(move)

            var score = -quiescence(ply + 1, -target, -target + 1)

            if (score >= target) {
                score =
                    -alphaBeta(
                        depth - PROB_CUT_REDUCTION,
                        ply + 1,
                        -target,
                        -target + 1,
                        allowNull = true,
                        cutNode = !cutNode,
                    )
            }

            position.unmake()

            if (stopped) return NO_CUT
            if (score >= target) return score
        }

        return NO_CUT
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
    private fun nullMoveAllowed(
        depth: Depth,
        alpha: Score,
        beta: Score,
        inCheck: Boolean,
        staticEval: Score,
    ): Boolean {
        if (!pruning || inCheck || depth < NULL_MOVE_MIN_DEPTH) return false
        if (beta - alpha > 1) return false
        if (!sideHasPieces()) return false

        return staticEval >= beta
    }

    /**
     * Whether the side to move has a piece besides its king and pawns, which every shortcut that passes over moves
     * asks first: with nothing but pawns, having to move is often the whole problem, and the quiet moves are the whole
     * game.
     */
    private fun sideHasPieces(): Boolean {
        val side = position.ownSide

        return side.knights.isNotEmpty() || side.sliders.isNotEmpty()
    }

    /**
     * Whether the side to move at [ply.index] is improving: whether its static evaluation stands higher than it did at
     * its previous move, two plies up.
     *
     * An evaluation on its way up is likelier to stay up, and a position that is getting no better is less likely to
     * be turned round by a quiet move from late in the list. So an improving side is trusted with a lead on a smaller
     * margin by [reverseFutilityCut], and a side that is not improving stops searching its quiet moves sooner in
     * [lateMoveLimit] and has the ones it does search reduced further by [lateMoveReduction], all as Stockfish has
     * them. See [hasImproved] for what is measured against what.
     *
     * Never improving in check, where the evaluation says little, and never where the search is not keeping track.
     */
    private fun isImproving(ply: Ply, inCheck: Boolean): Boolean {
        if (!pruning || !trackImproving || inCheck) return false

        val before = if (ply.index >= 2) staticEvals[ply.index - 2] else NO_STATIC_EVAL
        val longBefore = if (ply.index >= 4) staticEvals[ply.index - 4] else NO_STATIC_EVAL

        return hasImproved(staticEvals[ply.index], before, longBefore)
    }

    /**
     * Whether this node can be given up on from its evaluation alone: reverse futility pruning, sometimes called a
     * static null move.
     *
     * A node a few plies from the horizon whose side to move is already so far ahead that it would still be above beta
     * after losing a margin for every ply left is not going to fall below beta in those few plies either. Only a bad
     * move could take it there, and the side to move is not obliged to play one. So the evaluation is taken as the
     * answer and the moves are never searched. The margin grows with the plies left, since a deeper search has more
     * room to find what the evaluation cannot see. A side that is [improving][isImproving] is allowed a ply less of
     * margin, since an evaluation on its way up is likelier to stay above beta than one on its way down.
     *
     * Only off the principal variation; never in check, where the evaluation of a position under attack says little;
     * never while a move's uniqueness is being checked; and never against a mate or tablebase score, which no margin
     * of centipawns reaches.
     */
    private fun reverseFutilityCut(
        depth: Depth,
        beta: Score,
        principal: Boolean,
        inCheck: Boolean,
        verifying: Boolean,
        staticEval: Score,
        improving: Boolean,
    ): Boolean {
        if (!pruning || !reverseFutility || principal || inCheck || verifying) return false
        if (depth > REVERSE_FUTILITY_MAX_DEPTH || beta.isDecisive) return false

        val plies = (if (trackImproving && improving) depth - 1 else depth).plies

        return staticEval - REVERSE_FUTILITY_MARGIN * plies >= beta
    }

    /**
     * How many moves a node searches before it stops searching its quiet ones: late move pruning, sometimes called
     * move count pruning.
     *
     * A few plies from the horizon, the move that matters is nearly always among the first a well ordered list hands
     * out: the table's move, the captures that win material, the killers, and the quiet moves the history table rates
     * highest. A quiet move further down than that has too little depth left to show it was better after all, and the
     * reductions would take most of what it had. So once enough moves have been searched, the rest of the quiet ones
     * are left out. How many is enough grows with the square of the plies left, since a deeper node leaves a late move
     * more room to matter. Captures, checks and killers are searched wherever in the list they come. A side that is
     * not [improving][isImproving] stops after half as many, since a position getting no better is less likely to be
     * turned round by a quiet move from late in the list.
     *
     * Only off the principal variation; never in check, where every legal move is an answer to the check; never while
     * a move's uniqueness is being checked; and never for a side with nothing but pawns, where the quiet moves are the
     * whole game. Anywhere it does not apply, the answer is a count no node reaches.
     */
    private fun lateMoveLimit(
        depth: Depth,
        principal: Boolean,
        inCheck: Boolean,
        verifying: Boolean,
        improving: Boolean,
    ): Int {
        if (!pruning || !lateMovePruning || principal || inCheck || verifying) return NO_LATE_MOVE_LIMIT
        if (depth > LATE_MOVE_PRUNING_MAX_DEPTH || !sideHasPieces()) return NO_LATE_MOVE_LIMIT

        val limit = LATE_MOVE_PRUNING_BASE + depth.plies * depth.plies

        return if (trackImproving && !improving) limit / 2 else limit
    }

    /**
     * The most a quiet move can be hoped to bring this node, a few plies from the horizon: futility pruning.
     *
     * One ply from the horizon, a quiet move is followed by nothing but captures, and what a quiet move does to the
     * evaluation is small next to what a capture does. So where the evaluation with a margin added for whatever the
     * move might gain still does not reach alpha, the move is not going to be the one that raises it, and searching it
     * would only show as much. Two and three plies out the other side has a move of its own in between, and so the
     * margin grows. The moves that change material are searched whatever this says, since the margin is no guess at
     * what they gain, and so are checks and killers.
     *
     * Only off the principal variation; never in check, where the evaluation of a position under attack says little;
     * never while a move's uniqueness is being checked; never against a mate or tablebase score, which no margin of
     * centipawns reaches; and never for a side with nothing but pawns. Anywhere it does not apply, the answer is a
     * value no alpha reaches.
     */
    private fun futilityValue(
        depth: Depth,
        alpha: Score,
        principal: Boolean,
        inCheck: Boolean,
        verifying: Boolean,
        staticEval: Score,
    ): Score {
        if (!pruning || !futilityPruning || principal || inCheck || verifying) return NO_FUTILITY_VALUE
        if (depth > FUTILITY_MAX_DEPTH || alpha.isDecisive || !sideHasPieces()) return NO_FUTILITY_VALUE

        return staticEval + FUTILITY_MARGINS[depth.plies]
    }

    /**
     * Whether this node may pass over moves that give material away: SEE pruning, after the static exchange evaluation
     * it rests on.
     *
     * Only off the principal variation; never in check, where the moves are answers to the check rather than offers;
     * never while a move's uniqueness is being checked; never for a side with nothing but pawns; and only within
     * [SEE_PRUNING_MAX_DEPTH] plies of the horizon, where there is too little search left for a sacrifice to be shown
     * to pay.
     */
    private fun seePruningAllowed(depth: Depth, principal: Boolean, inCheck: Boolean, verifying: Boolean): Boolean =
        pruning &&
            seePruning &&
            !principal &&
            !inCheck &&
            !verifying &&
            depth <= SEE_PRUNING_MAX_DEPTH &&
            sideHasPieces()

    /**
     * Whether [move] gives away more material than a node with [depth] plies left can hope to win back.
     *
     * The exchange on the square the move goes to is played out, and a move that comes out of it further behind than
     * the margin is not searched. A quiet move is allowed [SEE_QUIET_MARGIN] for the square of the plies left, and a
     * capture [SEE_CAPTURE_MARGIN] for each: a quiet move standing a piece where it can be taken for nothing is rarely
     * the point of anything, while a capture that loses on the exchange may still be breaking something open, so
     * captures are given more room close to the horizon and quiet moves more further from it. Castling, en passant and
     * promotions count as an even trade to the exchange evaluation, and so are never left out here.
     */
    private fun givesTooMuchAway(move: Move, quiet: Boolean, depth: Depth): Boolean {
        val margin = if (quiet) SEE_QUIET_MARGIN * depth.plies * depth.plies else SEE_CAPTURE_MARGIN * depth.plies

        return !(if (position.isWhiteToMove()) whiteSee else blackSee).greaterOrEqual(move, -margin)
    }

    /**
     * How much to shave off a late quiet move.
     *
     * Moves near the front of a well ordered list are the ones worth searching properly. Anything tactical, anything
     * answering or giving check, and the first few moves are searched in full. See [lateMoveReduction] for the rest.
     */
    private fun reductionFor(
        move: Move,
        ply: Ply,
        depth: Depth,
        searched: Int,
        quiet: Boolean,
        killer: Boolean,
        inCheck: Boolean,
        checking: Boolean,
        improving: Boolean,
        principal: Boolean,
        cutNode: Boolean,
    ): Int {
        if (!pruning || inCheck || checking) return 0
        if (!quiet && !captureReductions) return 0
        if (depth < LATE_MOVE_MIN_DEPTH || searched < LATE_MOVE_MIN_MOVES) return 0

        // A capture has paid for its place by what it takes and a killer by cutting a sibling
        // off, and either is likelier than the quiet moves around it to turn out best, so each is
        // reduced a ply less. A capture is reduced by its own history as a quiet move is by its.
        val kind = if (!quiet) -1 else if (killerReductions && killer) -1 else 0

        return lateMoveReduction(
            depth,
            searched,
            history = if (!historyReductions) 0 else if (quiet) quietHistory(move, ply) else captureHistoryOf(move),
            // Where the search is not to tell the two apart, every side is reduced as one that is
            // improving, which is as it was before anything asked.
            improving = improving || !trackImproving || !improvingReductions,
            // A node expected to be cut off only needs one move to do it, and the late ones are the
            // least likely to be that move, so they lose a ply more. On the principal variation the
            // answer is wanted exactly and a late move is given a ply back.
            plies = kind + (if (!nodeKindReductions) 0 else (if (cutNode) 1 else 0) - (if (principal) 1 else 0)),
        )
    }

    /**
     * What the capture history makes of a capture, which the move picker orders the captures by as well. Nought where
     * the search keeps no such table, since nothing is ever written to it then.
     */
    private fun captureHistoryOf(move: Move): Int =
        captures.score(position.getPiece(move.from), move.to, position.victimOf(move))

    /**
     * What the history tables make of a quiet [move] at [ply.index], added up: how it has done anywhere, and after
     * each of the two moves before it. The same sum the move picker orders the quiet moves by.
     */
    private fun quietHistory(move: Move, ply: Ply): Int {
        val piece = position.getPiece(move.from)

        return history.score(position.colorToMove, move) +
            continuation.score(earlier(ply, 1), piece, move) +
            continuation.score(earlier(ply, 2), piece, move)
    }

    /**
     * Writes down that [move], [quiet] or a capture, is about to be searched at [ply.index], for [rewardCutoff] to
     * find.
     */
    private fun rememberTried(ply: Ply, move: Move, quiet: Boolean) {
        val counts = if (quiet) quietCounts else captureCounts
        val tried = if (quiet) quietsTried[ply.index] else capturesTried[ply.index]
        val count = counts[ply.index]

        if (count < MAX_QUIETS) {
            tried[count] = move.data
            counts[ply.index] = count + 1
        }
    }

    /**
     * Credits the move that cut the search off, and holds the moves tried before it against them.
     *
     * A quiet move is credited anywhere and after each of the two moves before this node, and the quiet moves that did
     * not cut off are held against the same way. A capture is credited in [CaptureHistory] and the captures tried
     * before it held against there; with [captureCutoffMalus], the quiet moves tried before it are held against as
     * they would have been had a quiet move cut off, since they were searched and found wanting either way, and before
     * this was done a quiet move only ever lost history to another quiet move.
     */
    private fun rewardCutoff(ply: Ply, move: Move, quiet: Boolean, depth: Depth) {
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

    /** Credits a quiet [move] anywhere, and after each of the two moves before this node. */
    private fun rewardQuiet(ply: Ply, move: Move, depth: Depth) {
        val piece = position.getPiece(move.from)

        history.reward(position.colorToMove, move, depth)
        continuation.reward(earlier(ply, 1), piece, move, depth)
        continuation.reward(earlier(ply, 2), piece, move, depth)
    }

    /**
     * Holds every quiet move tried at [ply.index] but [move] against: anywhere, and after the two moves before this
     * node.
     */
    private fun penalizeQuiets(ply: Ply, move: Move, depth: Depth) {
        val color = position.colorToMove
        val previous = earlier(ply, 1)
        val beforeThat = earlier(ply, 2)
        val tried = quietsTried[ply.index]

        for (i in 0 ..< quietCounts[ply.index]) {
            val failed = Move(tried[i])
            if (failed == move) continue

            val piece = position.getPiece(failed.from)

            history.penalize(color, failed, depth)
            continuation.penalize(previous, piece, failed, depth)
            continuation.penalize(beforeThat, piece, failed, depth)
        }
    }

    /** Holds every capture tried at [ply.index] but [move] against. */
    private fun penalizeCaptures(ply: Ply, move: Move, depth: Depth) {
        val tried = capturesTried[ply.index]

        for (i in 0 ..< captureCounts[ply.index]) {
            val failed = Move(tried[i])
            if (failed == move) continue

            captures.penalize(position.getPiece(failed.from), failed.to, position.victimOf(failed), depth)
        }
    }

    /** [move] as [ContinuationHistory] knows it, which has to be asked before the move is played. */
    private fun contextOf(move: Move): Int = ContinuationHistory.contextOf(position.getPiece(move.from), move.landing)

    /**
     * The move played [back] plies above the node at [ply.index], or [ContinuationHistory.NONE] where there is none,
     * or where the moves before a node are not to be taken into account at all.
     */
    private fun earlier(ply: Ply, back: Int): Int =
        if (!continuationHistory || ply.index < back) ContinuationHistory.NONE else played[ply.index - back]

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

    private fun terminalScore(state: GameState, ply: Ply): Score =
        if (state.endReason == GameEndReason.CHECKMATE) -MATE + ply else DRAW

    companion object {
        const val MAX_PLY = 128
        val MAX_DEPTH = Depth(MAX_PLY)
        const val MAX_QUIETS = 64

        /** The fewest plies a node must have left to be searched a ply shallower for want of a table move. */
        val ITERATIVE_REDUCTION_MIN_DEPTH = Depth(4)

        val NULL_MOVE_MIN_DEPTH = Depth(3)

        /**
         * Plies a null move is searched shallower by, and one more for every [NULL_MOVE_DEPTH_DIVISOR] plies left. The
         * divisor was six, the usual figure, until the SPSA run of October 2026 halved it: of the constants that run
         * tuned, this is the one that moved furthest, three times as far as noise alone carried any of them.
         */
        const val NULL_MOVE_REDUCTION = 2
        const val NULL_MOVE_DEPTH_DIVISOR = 3

        /**
         * The most plies a node may have left and still be given up on from its evaluation. See [reverseFutilityCut].
         */
        val REVERSE_FUTILITY_MAX_DEPTH = Depth(6)

        /** Centipawns above beta the evaluation must stand for every ply left. See [reverseFutilityCut]. */
        const val REVERSE_FUTILITY_MARGIN = 107

        /** The most plies a node may have left and still stop searching its late quiet moves. See [lateMoveLimit]. */
        val LATE_MOVE_PRUNING_MAX_DEPTH = Depth(5)

        /**
         * A node searches this many moves, and as many again as the square of the plies it has left, before it stops
         * searching its quiet ones. See [lateMoveLimit].
         */
        const val LATE_MOVE_PRUNING_BASE = 3

        /** What [lateMoveLimit] answers where it does not apply: a count of moves no node reaches. */
        private const val NO_LATE_MOVE_LIMIT = Int.MAX_VALUE

        /** The static evaluation of a node in check, which has none worth measuring anything against. */
        val NO_STATIC_EVAL = Score.NONE

        /**
         * Whether a side whose static evaluation is [now] is improving, given what it was at its previous move,
         * [before], and at the move before that, [longBefore]. Either may be [NO_STATIC_EVAL], for a move made in
         * check or one from before the root.
         *
         * Measured against the previous move where there is one to measure against, else against the one before it.
         * Where there is neither, the side is taken to be improving, as Stockfish takes it.
         */
        fun hasImproved(now: Score, before: Score, longBefore: Score): Boolean =
            when {
                before != NO_STATIC_EVAL -> now > before
                longBefore != NO_STATIC_EVAL -> now > longBefore
                else -> true
            }

        /** The most plies a node may have left and still pass over the quiet moves that cannot reach alpha. */
        val FUTILITY_MAX_DEPTH = Depth(3)

        /**
         * Centipawns allowed for what a quiet move might gain, by plies left: the usual 200, 300 and 500 as the SPSA
         * run of October 2026 tuned them. See [futilityValue].
         */
        private val FUTILITY_MARGINS = intArrayOf(0, 189, 311, 512)

        /** What [futilityValue] answers where it does not apply: more than any alpha can be. */
        private val NO_FUTILITY_VALUE = Score(Int.MAX_VALUE)

        /** The most plies a node may have left and still pass over moves that give material away. */
        val SEE_PRUNING_MAX_DEPTH = Depth(6)

        /** Centipawns a capture may lose on its exchange for every ply left and still be searched. */
        const val SEE_CAPTURE_MARGIN = 101

        /** Centipawns a quiet move may lose on its exchange for the square of the plies left and still be searched. */
        const val SEE_QUIET_MARGIN = 19

        val LATE_MOVE_MIN_DEPTH = Depth(3)
        const val LATE_MOVE_MIN_MOVES = 3

        /**
         * How far above alpha a reduced search has to land, over [DEEPER_PER_PLY] for every ply left, before the move
         * is searched a ply deeper than asked. Stockfish's figures, the margin as the SPSA run of October 2026 tuned
         * it from forty. See [searchChild].
         */
        const val DEEPER_MARGIN = 38
        const val DEEPER_PER_PLY = 2

        /** Depth below which asking whether a move stands alone costs more than the answer is worth. */
        val SINGULAR_MIN_DEPTH = Depth(6)

        /** How much shallower than this node the table entry may have been searched and still be worth doubting. */
        const val SINGULAR_TABLE_MARGIN = 3

        /** How far short of what the table believes the rest of the moves must fall, for every ply of depth. */
        const val SINGULAR_MARGIN = 2

        /** The asking search is a rough one: it only has to fail, not to be right about by how much. */
        const val SINGULAR_DEPTH_DIVISOR = 2

        /** The move stands alone and is worth a ply of its own. */
        const val SINGULAR = 1

        /** The move stands far alone and is worth two plies of its own. */
        const val DOUBLE = 2

        /** How far short of the target the rest must fall for the move to be worth two plies rather than one. */
        const val SINGULAR_DOUBLE_MARGIN = 19

        /**
         * The depth from which a move that stands far alone is worth the second ply: six since the SPSA run of October
         * 2026, eight before.
         */
        val DOUBLE_MIN_DEPTH = Depth(6)

        /** How many moves on one line may be given the second ply. */
        const val DOUBLE_LIMIT = 1

        /** Plies taken off the table's move where it does not stand alone at a node expected to be cut off. */
        const val NEGATIVE_CUT = -1

        /** Nothing here is worth finding out: more than one move already beats what was asked for. */
        const val MULTI_CUT = -1

        /** Depth below which a shallow look at the captures is not shallow enough to be worth taking. */
        val PROB_CUT_MIN_DEPTH = Depth(5)

        /** How far above beta the shallow look has to land before its word is taken for the whole node. */
        const val PROB_CUT_MARGIN = 200

        /** How much shallower that look is. */
        const val PROB_CUT_REDUCTION = 4

        /** [probCut] found nothing to say. No real score can be this, so it cannot be mistaken for one. */
        val NO_CUT = Score.NONE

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

        private const val MAX_REDUCTION_INDEX = 63

        /** Parts of a ply the reductions are worked out in, so that the history can move one by less than a ply. */
        private const val REDUCTION_SCALE = 1024

        /**
         * How much history, added up over [HistoryHeuristic] and both [ContinuationHistory] scores, takes a ply off a
         * move's reduction, or puts one on: a little more than one of the tables holds at its limit, where it stood
         * until the SPSA run of October 2026 moved it.
         */
        const val HISTORY_PER_PLY = 17538

        /**
         * Reduction by remaining depth and by how many moves have already been tried, growing with the logarithm of
         * both: there is more to give away when the subtree is large, and less to lose the further down the list a
         * move sits. In [REDUCTION_SCALE] parts of a ply. The base and the divisor were 0.75 and 2.25 until the SPSA
         * run of October 2026 made them 0.76 and 2.58, which reduces a late move by about a seventh less.
         */
        private val REDUCTIONS =
            Array(MAX_REDUCTION_INDEX + 1) { depth ->
                IntArray(MAX_REDUCTION_INDEX + 1) { searched ->
                    if (depth < LATE_MOVE_MIN_DEPTH.plies || searched < LATE_MOVE_MIN_MOVES) 0
                    else ((0.76 + ln(depth.toDouble()) * ln(searched.toDouble()) / 2.58) * REDUCTION_SCALE).toInt()
                }
            }

        /**
         * How many plies to take off a quiet move that comes [searched] moves into a node with [depth] plies left,
         * when the history tables add up to [history] for it and its side is [improving] or not.
         *
         * The reduction [REDUCTIONS] gives for the depth and the place in the list, less a ply for every
         * [HISTORY_PER_PLY] of history: a move that has been cutting off in positions like this one is searched nearer
         * its full depth, and one that has kept failing shallower still. Worked out in parts of a ply and only then
         * rounded down, so that history too slight to be worth a ply can still tip a reduction over the edge of one.
         * With no history at all it is the reduction the table gives.
         *
         * A side that is not improving has a ply more taken off, as in Stockfish and Ethereal, for the reason late
         * move pruning gives it fewer moves: a position getting no better is less likely to be turned round by a quiet
         * move from late in the list. The ply goes in before the rounding, alongside the history.
         *
         * [plies] more are taken off, or put back where it is below nought, for the kind of node the move is played
         * from. See [reductionFor].
         *
         * Never below nothing, and never so deep that the move lands in the quiescence search, which would skip the
         * rest of the depth rather than shorten it.
         */
        fun lateMoveReduction(
            depth: Depth,
            searched: Int,
            history: Int,
            improving: Boolean = true,
            plies: Int = 0,
        ): Int {
            if (depth < LATE_MOVE_MIN_DEPTH || searched < LATE_MOVE_MIN_MOVES) return 0

            val scaled =
                REDUCTIONS[depth.plies.coerceAtMost(MAX_REDUCTION_INDEX)][searched.coerceAtMost(MAX_REDUCTION_INDEX)] -
                    history * REDUCTION_SCALE / HISTORY_PER_PLY +
                    (if (improving) 0 else REDUCTION_SCALE) +
                    plies * REDUCTION_SCALE

            return (scaled / REDUCTION_SCALE).coerceIn(0, depth.plies - 2)
        }

        private const val TIME_CHECK_INTERVAL = 2047L

        /**
         * How much of its soft limit a search uses, in hundredths, by how many iterations in a row its best move has
         * held: a good deal more straight after a change of mind, and less the longer the move has stood. The usual
         * shape, the first two as the SPSA run of October 2026 tuned them from 250 and 120. See [search].
         */
        private val STABILITY_PERCENT = intArrayOf(225, 123, 90, 80, 75)

        /**
         * How much of its soft limit a search uses, in hundredths, by how many iterations in a row its score has held
         * within [SCORE_STABILITY_MARGIN] of the one before: more while the score is swinging, since a position whose
         * worth keeps changing is one not yet understood, and less once it has settled. Calvin's figures, not yet
         * tuned here. See [search].
         */
        private val SCORE_STABILITY_PERCENT = intArrayOf(125, 115, 100, 94, 88)

        /** How far a score may move from one iteration to the next and still count as holding. */
        const val SCORE_STABILITY_MARGIN = 17

        fun scoreStabilityPercent(scoreSteady: Int): Int =
            SCORE_STABILITY_PERCENT[scoreSteady.coerceAtMost(SCORE_STABILITY_PERCENT.size - 1)]

        /**
         * Whether what an interrupted iteration found, [result], is a better answer than the iteration before it gave,
         * [best].
         *
         * It is where the iteration scored at least its first move, and the move it then holds best is either the move
         * the search already had, now with a fresher score, or one it found scoring above what the old best was worth:
         * a move that has beaten the old best's mark at a greater depth is the better bet even though the rest of the
         * moves were never looked at, since each of them had its chance to beat that mark at the depth before and did
         * not. Without this the whole of the last iteration is thrown away, which on a clock is most of the time the
         * move was given.
         */
        fun worthKeeping(result: SearchResult, best: SearchResult): Boolean =
            result.score != -INFINITE && (result.bestMove == best.bestMove || result.score > best.score)

        /** What a share of an iteration's nodes is counted in parts of. */
        const val EFFORT_SCALE = 1000

        /** The share of a move the iteration has no count for. */
        const val UNKNOWN_SHARE = -1

        /** Below this the iterations are too small for the shares of their nodes to say anything. */
        private val EFFORT_MIN_DEPTH = Depth(7)

        private const val EFFORT_BASE = 1500

        private const val EFFORT_SLOPE = 129

        /**
         * How much of its soft limit a search uses, in hundredths, when [share] parts in [EFFORT_SCALE] of the last
         * iteration's nodes went into its best move.
         *
         * A search that spent nearly everything on one move found nothing to set beside it, and another iteration is
         * unlikely to: the move can be played early. One that kept spending on the others was being drawn to them,
         * which is what a position looks like shortly before the best move changes, and is worth more time. The line
         * is the usual one, with a slope chosen so that the time comes out as before for the five eighths of an
         * iteration that a best move takes here on average: seven tenths of it for a move that took nine tenths of the
         * nodes, and a quarter more for one that took two fifths. The SPSA run of October 2026 then raised the slope
         * from 115 to 129, which gives a move about an eighth more time at the average share.
         */
        fun effortPercent(share: Int): Int =
            if (share == UNKNOWN_SHARE) 100 else (EFFORT_BASE - share) * EFFORT_SLOPE / EFFORT_SCALE

        /** No tablebase score for the root, the root not being in the tables. */
        private val NO_TABLEBASE_SCORE = Score.NONE
    }
}

/**
 * What a node has found out about itself by the time its moves are to be tried, on its way from [Search.alphaBeta] to
 * [Search.searchMoves].
 *
 * Sixteen values are too many to pass as arguments and too many to leave in a function that also decides what the node
 * does, so they travel in one object. It is made once for a search and filled again for every node, since a node is
 * searched a million times a second and nothing is to be allocated for it. That is safe because the hand over is the
 * very next thing to happen, before any move is made and so before any other node can be reached.
 */
private class NodeFacts {
    var ply = Ply(0)
    var depth = Depth.ZERO
    var originalAlpha = Score(0)
    var beta = Score(0)
    var key = Polyglot()
    var entry = TranspositionEntry(0L)
    var excludedMove = Move.NONE
    var principal = false
    var inCheck = false
    var verifying = false
    var improving = false
    var cutNode = false
    var eval = Score(0)
    var staticEval = Score(0)
    var rawEval = Score(0)
    var evaluated = false

    fun open(
        ply: Ply,
        depth: Depth,
        originalAlpha: Score,
        beta: Score,
        key: Polyglot,
        entry: TranspositionEntry,
        excludedMove: Move,
        principal: Boolean,
        inCheck: Boolean,
        verifying: Boolean,
        improving: Boolean,
        cutNode: Boolean,
        eval: Score,
        staticEval: Score,
        rawEval: Score,
        evaluated: Boolean,
    ) {
        this.ply = ply
        this.depth = depth
        this.originalAlpha = originalAlpha
        this.beta = beta
        this.key = key
        this.entry = entry
        this.excludedMove = excludedMove
        this.principal = principal
        this.inCheck = inCheck
        this.verifying = verifying
        this.improving = improving
        this.cutNode = cutNode
        this.eval = eval
        this.staticEval = staticEval
        this.rawEval = rawEval
        this.evaluated = evaluated
    }
}
