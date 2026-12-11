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

import kotlin.math.ln
import no.bjerkholt.frode.holt.core.Chess
import no.bjerkholt.frode.holt.core.Color
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.Ending
import no.bjerkholt.frode.holt.core.GameEndReason
import no.bjerkholt.frode.holt.core.GameState
import no.bjerkholt.frode.holt.core.MAX_PLY
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveArray
import no.bjerkholt.frode.holt.core.MoveType
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.core.Ply
import no.bjerkholt.frode.holt.core.Polyglot
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.core.Score.Companion.DRAW
import no.bjerkholt.frode.holt.core.Score.Companion.INFINITE
import no.bjerkholt.frode.holt.core.Score.Companion.LONGEST_TABLEBASE_WIN
import no.bjerkholt.frode.holt.core.Score.Companion.MATE
import no.bjerkholt.frode.holt.core.Score.Companion.TABLEBASE_WIN
import no.bjerkholt.frode.holt.core.ScoreArray
import no.bjerkholt.frode.holt.core.See
import no.bjerkholt.frode.holt.core.Square
import no.bjerkholt.frode.holt.eval.Evaluators
import no.bjerkholt.frode.holt.syzygy.SyzygyProbe
import no.bjerkholt.frode.holt.syzygy.Tablebases

// The search keeps a slot of several things for every ply of the line it is on, and these let
// each be read by the ply itself rather than by its number. Plain functions rather than inline
// ones, which the virtual machine inlines itself where they are hot without the call sites
// growing; see MoveContext.isNone.
private operator fun <T> Array<T>.get(ply: Ply): T = this[ply.index]

private operator fun IntArray.get(ply: Ply): Int = this[ply.index]

private operator fun IntArray.set(ply: Ply, value: Int) {
    this[ply.index] = value
}

/** What a search settled on. */
data class SearchResult(
    val bestMove: Move,
    val score: Score,
    val depth: Depth,
    val nodes: Long,
    /** Positions looked up in the tablebases along the way. */
    val tablebaseHits: Long = 0,
    /**
     * The root moves found to be within [SearchOptions.nearBestDelta] of the best, the best among them, for an engine
     * that would rather not play the same game twice. Empty unless the search was asked to find them, and empty too
     * where it could not say for certain, which is what keeps a worse move from ever being chosen. See
     * [RootSearch.searchRoot]. Each comes with its own exact score, so that a move played in place of the best can be
     * reported with what it is worth.
     */
    val nearBest: List<RootLine> = emptyList(),
    /**
     * The second best root move and the ones after it, each with the score of its own search, where the search was
     * asked for more than one line. The first line is [bestMove] and [score]. See [Search.multiPv].
     */
    val otherLines: List<RootLine> = emptyList(),
    /**
     * Whether [score] is [bestMove]'s own, found above the floor of the window the root was searched in, rather than a
     * bound from under it. A move that stands best with nothing but a bound has beaten nothing: every move under the
     * floor fails low alike, and the one that comes out ahead of the others has only been looked at first. See
     * [TimePolicy.worthKeeping].
     */
    val aboveFloor: Boolean = true,
    /**
     * Whether the root move the search was told to watch came back with a score before the clock stopped it. Only
     * [RootSearch.aspirate] watches one, the move that broke the window high in the pass before, and false where none
     * was watched. See [RootSearch.stoppedPass].
     */
    val watchedScored: Boolean = false,
    /**
     * The furthest from the root any node of the iteration reached, quiescence included, which the extensions and the
     * captures played out past the horizon take well beyond [depth]. Only reported; see [Search.selectiveDepth].
     */
    val selectiveDepth: Ply = Ply.ROOT,
    /**
     * What [score] is: [Bound.EXACT] for an iteration's answer, or [Bound.LOWER] and [Bound.UPPER] for the passing
     * word that a pass of the aspiration window has failed high or low and is to be searched again. See
     * [RootSearch.aspirate]. An answer is [Bound.LOWER] too where the clock stopped the re-search after a fail high
     * and the pass that failed is kept; see [RootSearch.stoppedPass].
     */
    val bound: Bound = Bound.EXACT,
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
     * to make one rather than one already made. That is also what lets a suite search with another network: it passes
     * the evaluators of that network and nothing else changes.
     */
    evaluators: Evaluators = Evaluators.DEFAULT,
    private val table: TranspositionTable = TranspositionTable(),
    /**
     * The search techniques in use, and the numbers some of them run on. Each is copied into a field of its own below,
     * which is where the search reads it from. See [SearchOptions].
     */
    options: SearchOptions = SearchOptions(),
    /**
     * Which of a group of threads sharing one table this search is, zero being the one on its own or the one whose
     * answer is reported. See [ParallelSearch].
     *
     * One thing follows from it: the odd numbered ones begin a ply further in, so that the group does not spend its
     * first moments deriving the same shallow iteration several times over. Nothing else here knows what the other
     * threads are doing. What one works out the others read out of the table, and that is the whole of the
     * arrangement.
     */
    thread: Int = 0,
    /**
     * How many threads are searching this position together, which only matters for being more than one.
     *
     * A group of threads is one search and has to count as one to the table, or four of them would age it four times
     * over and each throw away what the others had just written. A search that is on its own says so to the table
     * itself; one that is part of a group leaves that to [ParallelSearch], which does it before any of them start.
     * Doing it here instead would leave the mark landing after the other threads had already begun writing.
     */
    threads: Int = 1,
    /**
     * Syzygy endgame tables to look positions up in, shared by every search given them, or null to search without. See
     * [RootSearch.rankRoot] for what is done with them at the root, and [alphaBeta] for below it.
     */
    tablebases: Tablebases? = null,
) {

    private val pruning = options.pruning
    private val singular = options.singular
    private val multiCut = options.multiCut
    private val singularMargin = options.singularMargin
    private val singularDepthDivisor = options.singularDepthDivisor
    private val doubleExtension = options.doubleExtension
    private val negativeExtension = options.negativeExtension
    private val probCut = options.probCut
    private val probCutMargin = options.probCutMargin
    /**
     * Whether the search scores the root moves nearly as good as the best exactly, which a group of threads changes
     * between searches. See [SearchOptions.nearBest].
     */
    internal var nearBest = options.nearBest

    /**
     * How many lines the search is asked for, which a group of threads changes between searches. See
     * [SearchOptions.multiPv].
     */
    internal var multiPv = options.multiPv

    /**
     * How long the search runs before a failed aspiration pass is told, [RootSearch.BOUND_REPORT_MILLIS] but for a
     * test, which sets it to nought to see the bounds of a search that takes a fraction of a second.
     */
    internal var boundReportMillis = RootSearch.BOUND_REPORT_MILLIS

    // The null move and the reductions go with the pruning as a whole as well as each on its own,
    // so each is one flag here where the search asks.
    private val nullMove = options.pruning && options.nullMove
    private val lateMoveReductions = options.pruning && options.lateMoveReductions
    private val killers = options.killers
    private val reverseFutility = options.reverseFutility
    private val lateMovePruning = options.lateMovePruning
    private val futilityPruning = options.futilityPruning
    private val reducedDepthPruning = options.reducedDepthPruning
    private val captureFutility = options.captureFutility
    private val continuationHistory = options.continuationHistory
    private val historyReductions = options.historyReductions
    private val linearHistory = options.linearHistory
    private val captureHistory = options.captureHistory
    private val pawnHistory = options.pawnHistory
    private val captureCutoffMalus = options.captureCutoffMalus
    private val failLowBonus = options.failLowBonus
    private val tableCutoffLearning = options.tableCutoffLearning
    private val evalDifferenceHistory = options.evalDifferenceHistory
    private val seePruning = options.seePruning
    private val pawnEndingPruning = options.pawnEndingPruning
    private val trackImproving = options.trackImproving
    private val improvingReductions = options.improvingReductions
    private val quiescenceTable = options.quiescenceTable
    private val quiescenceTableScore = options.quiescenceTableScore
    private val quiescenceFutility = options.quiescenceFutility
    private val correctionHistory = options.correctionHistory
    private val tableEval = options.tableEval
    private val tableScoreEval = options.tableScoreEval
    private val nonPawnCorrection = options.nonPawnCorrection
    private val continuationCorrection = options.continuationCorrection
    private val minorCorrection = options.minorCorrection
    private val continuation2Correction = options.continuation2Correction
    private val quiescenceContext = options.quiescenceContext
    private val stagedPicker = options.stagedPicker
    private val twofoldDraws = options.twofoldDraws
    private val repetitionThroughNull = !options.repetitionStopsAtNull
    private val nodeKindReductions = options.nodeKindReductions
    private val captureReductions = options.captureReductions
    private val killerReductions = options.killerReductions
    private val deeperResearch = options.deeperResearch
    private val iterativeReductions = options.iterativeReductions

    private val whiteEvaluator = evaluators.of(position, position.whiteSide, position.blackSide)
    private val blackEvaluator = evaluators.of(position, position.blackSide, position.whiteSide)

    internal val history = HistoryHeuristic(linearHistory)
    internal val continuation = ContinuationHistory(linearHistory)
    private val captures = CaptureHistory(linearHistory)

    /** How the quiet moves have done by pawn structure. Neither read nor taught without [pawnHistory]. */
    internal val pawnHistoryTable = PawnHistory(linearHistory)
    private val corrections = CorrectionHistory()
    private val whiteNonPawnCorrections = CorrectionHistory()
    private val blackNonPawnCorrections = CorrectionHistory()
    private val continuationCorrections = CorrectionHistory()
    private val minorCorrections = CorrectionHistory()
    private val continuation2Corrections = CorrectionHistory()

    /** The pickers order the captures by their history only where the search keeps one. */
    private val pickerCaptures = if (captureHistory) captures else null

    /** And the quiet moves by the pawn structure only where the search keeps that table. */
    private val pickerPawns = if (pawnHistory) pawnHistoryTable else null

    internal val pickers =
        Array(MAX_PLY + 1) { MovePicker(position, history, continuation, pickerCaptures, pickerPawns, stagedPicker) }

    // One a colour, as the move picker keeps them, since an exchange is worked out for the side to
    // move.
    private val whiteSee = See(position, position.whiteSide, position.blackSide, PIECE_VALUES)
    private val blackSee = See(position, position.blackSide, position.whiteSide, PIECE_VALUES)

    /**
     * How many moves on the line to the current node were given two plies for standing far alone, so that the second
     * ply is given at most [DOUBLE_LIMIT] times on any one line. See [extensionFor].
     */
    internal var doublesOnPath = 0

    /**
     * A second set for the searches that ask whether one move stands alone.
     *
     * Those run at the ply they are asked from rather than below it, so they would otherwise walk over the move list
     * the node asking is halfway through.
     */
    private val verifyingPickers =
        Array(MAX_PLY + 1) { MovePicker(position, history, continuation, pickerCaptures, pickerPawns, stagedPicker) }

    /** The move a node is to pretend it does not have, while working out whether it is the only one worth having. */
    private val excluded = MoveArray(MAX_PLY + 1)

    private val quietsTried = Array(MAX_PLY + 1) { MoveArray(MAX_QUIETS) }
    private val quietCounts = IntArray(MAX_PLY + 1)

    private val capturesTried = Array(MAX_PLY + 1) { MoveArray(MAX_QUIETS) }
    private val captureCounts = IntArray(MAX_PLY + 1)

    /**
     * The move each ply played on the way down to the node being searched, as [ContinuationHistory] knows a move, or
     * [MoveContext.NONE] for a null move.
     */
    internal val played = MoveContextArray(MAX_PLY + 1)

    /**
     * The move each ply played on the way down where it was quiet, and [Move.NONE] where it was a capture, a promotion
     * or a null move: what a node needs to teach the quiet tables about the move that led to it, which [played] cannot
     * tell, having neither the square it came from nor what it took. See [rewardParentOfFailLow].
     */
    private val quietPlayed = MoveArray(MAX_PLY + 1)

    /**
     * Where among the moves its node searched the move each ply played came, counting from one. Read only beside a
     * quiet move in [quietPlayed]. See [learnFromTableCutoff].
     */
    private val playedNumbers = IntArray(MAX_PLY + 1)

    /**
     * The static evaluation of each node on the way down to the one being searched, from the point of view of the side
     * to move there, or [NO_STATIC_EVAL] for a node in check. See [isImproving].
     */
    internal val staticEvals = ScoreArray(MAX_PLY + 1)

    /** Where [alphaBeta] hands what it has found out about a node to [searchMoves]. See [NodeFacts]. */
    private val handOver = NodeFacts()

    private val prober = tablebases?.let { SyzygyProbe(it, position) }

    /**
     * The most pieces a position may have and still be looked up during the search, or nought for none.
     *
     * Set afresh by every search from the tables it was given, and taken back down to nought where the root is in the
     * tables already. See [RootSearch.rankRoot].
     */
    internal var probeLimit = 0

    internal var tablebaseHits = 0L

    /** The root of the search, which deepens it one iteration at a time. See [RootSearch]. */
    private val root = RootSearch(this, position, table, options, thread, threads, tablebases, prober)

    /** The clock the search is measured against. */
    internal val clock = SearchClock()

    // The counters and the flag the root reads and sets from outside the nodes.
    internal var nodes = 0L
    internal var nodeLimit = Long.MAX_VALUE
    internal var stopped = false

    /**
     * The furthest ply from the root that a node of the iteration under way has reached, the main search's and the
     * quiescence search's alike, which the root sets back to nought as each iteration begins. Only reported, as the
     * `seldepth` of an info line: it says how far past the iteration's depth the extensions and the captures took the
     * search. Kept beside [nodes], which every node writes already, so that keeping it costs a compare and now and
     * then a store into the same line.
     */
    internal var selectiveDepth = 0

    /**
     * What the last [TranspositionTable.touch] read, kept only so that the read is not thrown away as unused. Each
     * thread has its own search, so writing it costs a store into a line that thread owns.
     */
    private var touched = 0L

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

    /** How far from the root this search has reached in its iteration under way, read the same way as [visited]. */
    val reached: Ply
        get() = Ply(selectiveDepth)

    /** Written by whoever wants the search to give up, read by the thread running it. */
    @Volatile internal var aborted = false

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
    fun ponderHit(maxMillis: Long, softMillis: Long) = clock.ponderHit(maxMillis, softMillis)

    /**
     * Forgets a clock [ponderHit] handed over, so that the next search does not begin with it. Call it, as
     * [clearStop], before the search is handed to the thread that will run it.
     */
    fun clearPonderHit() = clock.clearPonderHit()

    /**
     * Searches within [budget], deepening one ply at a time so that each iteration can order its moves by what the
     * last one learned, and so that there is always a usable move if the search is cut short.
     *
     * [onIteration] is handed the result of each iteration as it finishes, from the searching thread and with the
     * position back at the root. [onBound] is handed a pass of the aspiration window that failed, with its score
     * marked as the bound it is, once the search has run long enough for that to be worth telling. See
     * [RootSearch.aspirate].
     */
    fun search(
        budget: SearchBudget,
        onBound: (SearchResult) -> Unit = {},
        onIteration: (SearchResult) -> Unit = {},
    ): SearchResult = root.search(budget, onBound, onIteration)

    /** Searches to [depth], however long it takes. See [search]. */
    fun search(depth: Depth, onIteration: (SearchResult) -> Unit = {}): SearchResult =
        search(SearchBudget(depth), onIteration = onIteration)

    /** What [move] took of the nodes of the iteration last searched, in parts of [RootEffort.EFFORT_SCALE]. */
    internal fun shareOf(move: Move): Int = root.shareOf(move)

    /**
     * The score from the point of view of whoever is to move.
     *
     * Two evaluators, one a colour, and the one matching the side to move is asked. A negamax search wants the score
     * relative to the mover at every node, and an evaluator built for a colour answers for that colour, so which of
     * them to ask is the whole of the conversion.
     */
    internal fun evaluate(): Score =
        if (position.isWhiteToMove()) whiteEvaluator.evaluate() else blackEvaluator.evaluate()

    /**
     * The evaluation of the root with what the correction tables have learnt added, the number every node below it
     * keeps for itself, so that the nodes two plies down compare like with like. No move leads to the root, so only
     * the tables of the position itself count. See [correctionAt].
     */
    internal fun correctedRootEvaluation(): Score = evaluate() + correctionAt(Ply.ROOT)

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
     * keeps, each at its weight: by the pawns, by the minor pieces and the kings, by what each side has besides its
     * pawns, by the move just played at [ply.index], and by that move together with the one before it. See
     * [CorrectionHistory].
     *
     * The quiescence search reads this too, so the moves above a node it reaches must be the moves of its own line,
     * which is what [SearchOptions.quiescenceContext] sees to for both continuation tables.
     */
    private fun correctionAt(ply: Ply): Int {
        if (!correctionHistory) return 0

        val color = position.colorToMove
        var total = corrections.correction(color, position.pawnKey.key, CORRECTION_PAWN_WEIGHT)

        if (minorCorrection) {
            total += minorCorrections.correction(color, position.minorKey.key, CORRECTION_MINOR_WEIGHT)
        }

        if (nonPawnCorrection) {
            total +=
                whiteNonPawnCorrections.correction(color, position.whiteNonPawnKey.key, CORRECTION_NON_PAWN_WEIGHT)
            total +=
                blackNonPawnCorrections.correction(color, position.blackNonPawnKey.key, CORRECTION_NON_PAWN_WEIGHT)
        }

        if (continuationCorrection) {
            val previous = earlier(ply, 1)
            if (!previous.isNone) {
                total +=
                    continuationCorrections.correction(color, previous.index.toLong(), CORRECTION_CONTINUATION_WEIGHT)
            }
        }

        if (continuation2Correction) {
            val pair = continuationPairAt(ply)
            if (pair != NO_PAIR) {
                total += continuation2Corrections.correction(color, pair, CORRECTION_CONTINUATION_2_WEIGHT)
            }
        }

        return total
    }

    /** Teaches every correction table kept what the node at [ply.index] found the evaluation to be out by. */
    private fun correct(ply: Ply, depth: Depth, difference: Int) {
        val color = position.colorToMove
        corrections.update(color, position.pawnKey.key, depth, difference)

        if (minorCorrection) minorCorrections.update(color, position.minorKey.key, depth, difference)

        if (nonPawnCorrection) {
            whiteNonPawnCorrections.update(color, position.whiteNonPawnKey.key, depth, difference)
            blackNonPawnCorrections.update(color, position.blackNonPawnKey.key, depth, difference)
        }

        if (continuationCorrection) {
            val previous = earlier(ply, 1)
            if (!previous.isNone) continuationCorrections.update(color, previous.index.toLong(), depth, difference)
        }

        if (continuation2Correction) {
            val pair = continuationPairAt(ply)
            if (pair != NO_PAIR) continuation2Corrections.update(color, pair, depth, difference)
        }
    }

    /**
     * The key of the move just played above the node at [ply.index] together with the move before it, or [NO_PAIR]
     * where either is missing: at the root and the ply below it, and below a null move.
     *
     * There are some six hundred thousand pairs and a table has sixteen thousand slots a side, so the pair is mixed by
     * a multiplication and the high half kept, to spread the pairs a search meets over the slots rather than have the
     * low bits of one move decide where they all go.
     */
    private fun continuationPairAt(ply: Ply): Long {
        val latest = earlier(ply, 1)
        val before = earlier(ply, 2)
        if (latest.isNone || before.isNone) return NO_PAIR

        return ((before.index * MoveContext.COUNT + latest.index).toLong() * PAIR_MIXER) ushr 32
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

    /**
     * Searches one child, giving the first move of a node the full window and the rest a null window that only has to
     * show they are no better, re-searching properly on the rare occasion one is.
     *
     * A [reduction] searches the move shallower still. It is a guess that a move this late in a well ordered list will
     * not turn out to be best, and it costs a re-search whenever the guess is wrong.
     */
    internal fun searchChild(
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
        when (position.ending(ply, twofoldDraws, repetitionThroughNull)) {
            Ending.MATED -> return -MATE + ply
            Ending.DRAWN -> return DRAW
        }

        if (wanted <= Depth.ZERO) return quiescenceOngoing(ply, originalAlpha, beta)
        if (ply.index >= MAX_PLY) return evaluate()

        nodes++
        if (ply.index > selectiveDepth) selectiveDepth = ply.index

        val key = position.zobristKey
        val entry = table.probe(key)

        // A node working out whether one of its moves stands alone is asking a different question
        // of the same board, so what the table holds is neither an answer to take nor a place to
        // put one.
        val excludedMove = excluded[ply]
        val verifying = excludedMove != Move.NONE

        val tableScore = tableCutoff(entry, wanted, ply, originalAlpha, beta, verifying)
        if (tableScore != NO_CUT) {
            if (tableCutoffLearning && tableScore >= beta) learnFromTableCutoff(entry.move, ply, wanted)

            return tableScore
        }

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

        if (pruning && trackImproving && !verifying) staticEvals[ply] = if (inCheck) NO_STATIC_EVAL else staticEval

        // The evaluation of the node above is read from the stack the line above keeps, so only
        // where it is kept. See [learnFromEvalDifference].
        if (evalDifferenceHistory && trackImproving && evaluated) learnFromEvalDifference(ply, staticEval)

        // Whether the side to move is doing better than at its previous move. See [isImproving].
        val improving = isImproving(ply, inCheck)

        // The five facts the shortcuts below ask about, as one word. See [NodeKind].
        val kind = NodeKind.of(principal, inCheck, verifying, improving, cutNode)

        if (reverseFutilityCut(depth, beta, kind, eval)) return eval

        if (allowNull) {
            val nullScore = nullMoveCutoff(depth, ply, beta, kind, eval)
            if (nullScore != NO_CUT) return nullScore
        }

        // Before the move list is built, since it borrows the same picker to run through the
        // captures.
        if (!verifying) {
            val cut = probCut(depth, ply, beta, kind, entry, eval, rawEval)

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
            kind = kind,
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
        val kind = handOver.kind
        val eval = handOver.eval
        val staticEval = handOver.staticEval
        val rawEval = handOver.rawEval
        val evaluated = handOver.evaluated

        var alpha = originalAlpha

        // Asked six times below, so read once.
        val verifying = kind.verifying

        val picker = if (verifying) verifyingPickers[ply] else pickers[ply]
        picker.reset(transpositionMove = entry.move, previous = earlier(ply, 1), beforeThat = earlier(ply, 2))
        if (!verifying) {
            quietCounts[ply] = 0
            captureCounts[ply] = 0
        }

        var bestScore = -INFINITE
        var bestMove = Move.NONE
        var searched = 0

        // How many moves go by before the quiet ones stop being searched. See [lateMoveLimit].
        val quietLimit = lateMoveLimit(depth, kind)

        // The most a quiet move can be hoped to bring this node, by the plies left, or the part of
        // that hope the depth it is searched to adds to. See [futilityValue] and
        // [reducedFutilityFloor].
        val futility = if (reducedDepthPruning) NO_FUTILITY_VALUE else futilityValue(depth, alpha, kind, eval)
        val futilityFloor = if (reducedDepthPruning) reducedFutilityFloor(alpha, kind, eval) else NO_FUTILITY_VALUE

        // The most a capture can be hoped to bring this node, before what it takes. See
        // [captureFutilityValue].
        val captureFutility = captureFutilityValue(depth, alpha, kind, eval)

        // Whether a move giving material away may be passed over here. See [givesTooMuchAway].
        val exchangesPruned = seePruningAllowed(depth, kind)

        while (true) {
            val move = picker.next()
            if (move == Move.NONE) break
            if (move == excludedMove) continue

            val quiet = !position.isTactical(move)
            val checking = position.givesCheck(move)
            val killer = picker.isKiller(move)
            val passable = mayBePassedOver(checking, killer, bestScore)

            // A quiet move is left out past the limit, before anything else is worked out for it.
            if (passable && quiet && searched >= quietLimit) continue

            // Worked out before the pruning asks, since a quiet move is judged by the depth it
            // would be searched to, which is this much less than the node's.
            val reduction = reductionFor(move, ply, depth, searched, quiet, killer, checking, kind)
            val searchedDepth = if (reducedDepthPruning && quiet) depth - reduction else depth

            if (passable) {
                // A quiet move is left out where the most it can be hoped to bring does not reach
                // alpha.
                if (quiet) {
                    val hope =
                        if (reducedDepthPruning) reducedFutilityValue(futilityFloor, searchedDepth) else futility

                    if (hope <= alpha) {
                        // The hope stands in for the move, so that the node does not claim to be
                        // worse than a move it never looked at might have made it.
                        bestScore = bestScore max hope
                        continue
                    }
                }

                // A capture that cannot reach alpha even with what it takes is left out as well.
                // A promotion is not a capture of anything and is never left out here.
                if (
                    !quiet &&
                        captureFutility != NO_FUTILITY_VALUE &&
                        move.type != MoveType.PROMOTION &&
                        captureFutility + PIECE_VALUES[position.victimOf(move)] <= alpha
                ) {
                    continue
                }

                // A move whose exchange gives away more than the plies left can hope to win back
                // is left out as well, a capture as much as a quiet move, on the same terms, the
                // quiet move by the depth it would be searched to.
                if (exchangesPruned && givesTooMuchAway(move, quiet, searchedDepth)) continue
            }

            if (!verifying) rememberTried(ply, move, quiet)

            val extension = if (verifying) Extension.NONE else extensionFor(move, entry, depth, ply, beta, kind)

            // Two moves already beat what this node was asked to beat, so it is a cutoff and
            // which of them hardly matters. Nothing is written down, since the score came from a
            // shallow search and is a claim rather than a finding.
            if (extension.isMultiCut) return singularTarget(entry, depth, ply)

            notePlayed(ply, move, quiet, searched + 1)
            play(move)
            if (extension == Extension.DOUBLE) doublesOnPath++
            val score =
                searchChild(
                    depth - 1 + extension.plies,
                    ply + 1,
                    alpha,
                    beta,
                    first = searched == 0,
                    reduction = reduction,
                    cutNode = kind.cutNode,
                )
            if (extension == Extension.DOUBLE) doublesOnPath--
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
            if (quiet && killers) picker.addKiller(move)
            if (!verifying) rewardCutoff(ply, move, quiet, depth)

            break
        }

        // Nothing left to try once the one move was taken away: it plays that or it is mated, and
        // saying so keeps an invented score out of the answer above.
        if (verifying && searched == 0) return alpha

        val bound = boundOf(bestScore, originalAlpha, beta)

        if (failLowBonus && bound == Bound.UPPER && !verifying) rewardParentOfFailLow(ply, depth)

        // What the node came to is set against what it was taken for before a move was looked at,
        // wherever the two can be compared: not where the best move was a capture, since the
        // evaluation never claimed to see those, nor where the score is a bound lying on the side
        // of the evaluation that says nothing about it, nor where it is a mate.
        if (correctionHistory && evaluated && teachesTheEvaluation(bestScore, bestMove, bound, staticEval)) {
            correct(ply, depth, bestScore - staticEval)
        }

        if (!verifying) {
            table.store(
                key,
                bestMove,
                bestScore.toTable(ply),
                depth,
                bound,
                principal = kind.principal,
                staticEval = rawEval,
            )
        }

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

        return if (entry.bound.settles(score, alpha, beta)) score else NO_CUT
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

        if (bound.settles(score, alpha, beta)) {
            table.store(
                key,
                Move.NONE,
                score.toTable(ply),
                (wanted + TABLEBASE_DEPTH_BONUS).coerceAtMost(Depth(MAX_PLY - 1)),
                bound,
            )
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
     * Plays [move] on the board and starts the read of the table the node below will probe first, so that the line is
     * on its way while that node works out whether the game is over. See [TranspositionTable.touch].
     */
    private fun play(move: Move) {
        position.make(move)
        touched = table.touch(position.zobristKey)
    }

    /**
     * The score a null move search gives a node outright, or [NO_CUT] where passing is not allowed or does not reach
     * beta. See [nullMoveAllowed].
     *
     * A node stopped while it looked answers a draw, which the caller hands on and the search that stopped it throws
     * away.
     */
    private fun nullMoveCutoff(depth: Depth, ply: Ply, beta: Score, kind: NodeKind, eval: Score): Score {
        if (!nullMoveAllowed(depth, beta, kind, eval)) return NO_CUT

        val reduction = NULL_MOVE_REDUCTION + depth.plies / NULL_MOVE_DEPTH_DIVISOR

        played[ply] = MoveContext.NONE
        quietPlayed[ply] = Move.NONE
        position.makeNull()
        touched = table.touch(position.zobristKey)
        val score =
            -alphaBeta(depth - 1 - reduction, ply + 1, -beta, -beta + 1, allowNull = false, cutNode = !kind.cutNode)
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
     *
     * The answer is a ply or two for a move that stands alone, a ply taken off one that does not where the node is
     * expected to be cut off anyway, or [Extension.MULTI_CUT] where the asking found the node a cutoff.
     */
    private fun extensionFor(
        move: Move,
        entry: TranspositionEntry,
        depth: Depth,
        ply: Ply,
        beta: Score,
        kind: NodeKind,
    ): Extension {
        if (!pruning || !singular || depth < SINGULAR_MIN_DEPTH) return Extension.NONE
        if (!entry.present || move != entry.move) return Extension.NONE
        if (!(entry.bound holds Bound.LOWER) || entry.depth < depth - SINGULAR_TABLE_MARGIN) return Extension.NONE

        // A mate or tablebase score is already as far from the rest as a score can be, so it would
        // call every move singular.
        if (entry.score.fromTable(ply).isDecisive) return Extension.NONE

        val target = singularTarget(entry, depth, ply)

        excluded[ply] = move
        val best =
            alphaBeta(
                Depth((depth.plies - 1) / singularDepthDivisor),
                ply,
                target - 1,
                target,
                allowNull = false,
                cutNode = kind.cutNode,
            )
        excluded[ply] = Move.NONE

        // An answer from a search that gave up says nothing about anything.
        if (stopped) return Extension.NONE

        // The further short of the target the rest fall, the more alone the move stands, and off
        // the principal variation one that stands far alone is worth two plies: deep in the tree,
        // and once on a line. Given freely, the second ply added half as much again to a search's
        // nodes, since each one lets the next be given too.
        if (best < target) {
            val far =
                doubleExtension &&
                    !kind.principal &&
                    depth >= DOUBLE_MIN_DEPTH &&
                    doublesOnPath < DOUBLE_LIMIT &&
                    best < target - SINGULAR_DOUBLE_MARGIN

            return if (far) Extension.DOUBLE else Extension.SINGULAR
        }

        // Something else reached the mark, so the move does not stand alone. If the mark is past
        // what this node was asked to beat, two separate moves beat it and the node is a cutoff
        // whichever is played. Only off the principal variation: the mark comes from a shallow
        // search of a shrunken window, and is too rough a thing to end a real line on.
        if (multiCut && !kind.principal && target >= beta) return Extension.MULTI_CUT

        // Not alone, then, and not a cutoff either. Where a cutoff is expected all the same, the
        // table's move is not the only way to one and need not be searched in full.
        if (negativeExtension && kind.cutNode) return Extension.NEGATIVE

        return Extension.NONE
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
     *
     * Each move is written down in [played] before it is made, as the main search writes its own, since the node below
     * corrects its evaluation by the move just played and would otherwise go by whatever some earlier node of the main
     * search last played at this ply. See [SearchOptions.quiescenceContext].
     */
    private fun quiescence(ply: Ply, originalAlpha: Score, beta: Score): Score {
        if (checkStopped()) return DRAW

        // Only the first node of a quiescence search, or one answering a check, can be a position
        // seen before, since a capture cannot be taken back. See [Chess.ending].
        when (position.ending(ply, twofoldDraws, repetitionThroughNull)) {
            Ending.MATED -> return -MATE + ply
            Ending.DRAWN -> return DRAW
        }

        return quiescenceOngoing(ply, originalAlpha, beta)
    }

    /**
     * [quiescence] at a node already known to be still in play, which is where [alphaBeta] hands over at the horizon:
     * it has asked [Chess.ending] of the same position at the same ply a moment before, and the answer cannot have
     * changed, nor the clock, since no node has been counted in between.
     */
    private fun quiescenceOngoing(ply: Ply, originalAlpha: Score, beta: Score): Score {
        if (ply.index >= MAX_PLY) return evaluate()

        nodes++
        if (ply.index > selectiveDepth) selectiveDepth = ply.index

        var alpha = originalAlpha

        // The same captures are played out again and again from positions the search reaches by
        // different orders of moves, so what one visit found is kept for the next: an answer to
        // take where it settles the question, and otherwise the capture to try first. Whatever is
        // in the table was searched at least as deep as this, which has no depth at all.
        val key = position.zobristKey
        val entry = if (quiescenceTable) table.probe(key) else TranspositionEntry.NONE

        if (entry.present) {
            val score = entry.score.fromTable(ply)

            if (entry.bound.settles(score, alpha, beta)) return score
        }

        val inCheck = position.checkers.isNotEmpty()
        var bestScore = -INFINITE
        var bestMove = Move.NONE
        var rawEval = TranspositionEntry.NO_EVAL

        if (!inCheck) {
            rawEval = rawEvaluation(entry)
            bestScore = rawEval + correctionAt(ply)

            // The table's score stands in for the evaluation where its bound says it is the better
            // guess, as it does for the pruning of the main search. See [refined].
            if (quiescenceTableScore) bestScore = refined(entry, bestScore)

            if (bestScore >= beta) {
                if (quiescenceTable) {
                    table.store(key, Move.NONE, bestScore.toTable(ply), Depth.ZERO, Bound.LOWER, staticEval = rawEval)
                }

                return bestScore
            }

            if (bestScore > alpha) alpha = bestScore
        }

        val picker = pickers[ply]
        if (inCheck) picker.reset(transpositionMove = entry.move)
        else picker.resetTactical(transpositionMove = entry.move)

        // The most a capture can be hoped to bring before what it takes, or no such hope, and the
        // square a recapture lands on. See [quiescenceFutilityBase].
        val futilityBase = quiescenceFutilityBase(inCheck, bestScore, alpha)
        val recaptureSquare = if (ply.index >= 1) played[ply - 1].to else Square.NONE

        while (true) {
            val move = picker.next()
            if (move == Move.NONE) break

            // A capture that cannot reach alpha even with what it takes is left out, unless it
            // takes back on the square just taken on or promotes. The hope stands in for the move.
            if (futilityBase != NO_FUTILITY_VALUE && move.type != MoveType.PROMOTION && move.to != recaptureSquare) {
                val worth = futilityBase + PIECE_VALUES[position.victimOf(move)]

                if (worth <= alpha) {
                    bestScore = bestScore max worth
                    continue
                }
            }

            if (quiescenceContext) played[ply] = contextOf(move)
            play(move)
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
            val bound = boundOf(bestScore, originalAlpha, beta)

            table.store(key, bestMove, bestScore.toTable(ply), Depth.ZERO, bound, staticEval = rawEval)
        }

        return bestScore
    }

    /**
     * The most a capture in the quiescence search can be hoped to bring before what it takes is added: where the
     * position stands, [standPat], and a margin, [QUIESCENCE_FUTILITY_MARGIN], for whatever else the capture might do.
     * Where that and the piece taken together still fall short of alpha, the capture is not the move that raises it
     * and is not searched, as Stockfish and Calvin have it; one that takes back on the square just taken on is
     * searched whatever this says, since an exchange half played is no position to judge. Never in check, where the
     * moves are answers rather than offers, and never against a decisive alpha, which no margin reaches. Anywhere it
     * does not apply, the answer is a value no alpha reaches, which the caller asks about before adding anything to
     * it.
     */
    private fun quiescenceFutilityBase(inCheck: Boolean, standPat: Score, alpha: Score): Score =
        if (!pruning || !quiescenceFutility || inCheck || alpha.isDecisive) NO_FUTILITY_VALUE
        else standPat + QUIESCENCE_FUTILITY_MARGIN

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
     * The exchange is judged against the node's own evaluation, [eval], corrected and refined by the table as the
     * other shortcuts judge by it; the look used to work one out afresh, which cost an evaluation and judged by the
     * bare one. What it finds is written into the table as a lower bound, a ply deeper than the look was searched,
     * with the capture as the table's move, as Stockfish writes it. A visit to the position with no more depth left
     * than that takes the cutoff from the table; one with more, the next iteration's among them, still looks, but
     * tries that capture first, and its subtree is in the table from the last time.
     *
     * A look the clock stopped answers [NO_CUT] and writes nothing, since the score it came back with is not one.
     *
     * Never on the principal variation, in check, while a move's uniqueness is being checked (the caller keeps it out
     * of those), against a decisive beta, nor where an entry searched as deep as the look would be already says the
     * position falls short of the mark. Answers [NO_CUT] where it has nothing to say, which is the usual case.
     */
    private fun probCut(
        depth: Depth,
        ply: Ply,
        beta: Score,
        kind: NodeKind,
        entry: TranspositionEntry,
        eval: Score,
        rawEval: Score,
    ): Score {
        if (!pruning || !probCut || kind.principal || kind.inCheck || depth < PROB_CUT_MIN_DEPTH) return NO_CUT

        // A margin added to a mate or tablebase score is not a number worth searching towards.
        if (beta.isDecisive) return NO_CUT

        val improving = trackImproving && kind.improving
        val target = probCutBeta(beta, improving, probCutMargin)
        val searchDepth = probCutDepth(depth, improving)

        // An entry searched as deep as the look would write itself, saying the position falls short
        // of the target, knows better than the shallow search about to be run.
        if (entry.present && entry.depth > searchDepth && entry.score.fromTable(ply) < target) return NO_CUT

        val picker = pickers[ply]
        picker.resetTactical(target - eval, entry.move)

        while (true) {
            val move = picker.next()
            if (move == Move.NONE) break

            // Only captures are looked at here, so the node below has no quiet move to teach about.
            played[ply] = contextOf(move)
            quietPlayed[ply] = Move.NONE
            play(move)

            var score = -quiescence(ply + 1, -target, -target + 1)

            if (score >= target && searchDepth > Depth.ZERO) {
                score =
                    -alphaBeta(searchDepth, ply + 1, -target, -target + 1, allowNull = true, cutNode = !kind.cutNode)
            }

            position.unmake()

            if (stopped) return NO_CUT

            if (score >= target) {
                table.store(
                    position.zobristKey,
                    move,
                    score.toTable(ply),
                    (searchDepth + 1).coerceAtLeast(Depth(1)),
                    Bound.LOWER,
                    staticEval = rawEval,
                )

                return score
            }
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
    private fun nullMoveAllowed(depth: Depth, beta: Score, kind: NodeKind, eval: Score): Boolean {
        if (!nullMove || kind.inCheck || kind.principal || depth < NULL_MOVE_MIN_DEPTH) return false
        if (!sideHasPieces()) return false

        return eval >= beta
    }

    /**
     * Whether the side to move has a piece besides its king and pawns, which the null move asks first: with nothing
     * but pawns, having to move is often the whole problem. The shortcuts that pass over moves asked it too, through
     * [quietPruningAllowed], until they were let into the pawn endings.
     */
    private fun sideHasPieces(): Boolean {
        val side = position.ownSide

        return side.knights.isNotEmpty() || side.sliders.isNotEmpty()
    }

    /**
     * Whether the late move, futility and SEE pruning may pass over moves in this position: anywhere, or only where
     * the side to move has a piece besides its king and pawns. The gate kept them out of the pawn endings, where the
     * quiet moves are the whole game, the thought was, and a shortcut that passes over them passes over the game;
     * Stockfish gates only its null move on the pieces, and prunes its pawn endings as it prunes the rest. See
     * [SearchOptions.pawnEndingPruning].
     */
    private fun quietPruningAllowed(): Boolean = pawnEndingPruning || sideHasPieces()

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

        val before = if (ply.index >= 2) staticEvals[ply - 2] else NO_STATIC_EVAL
        val longBefore = if (ply.index >= 4) staticEvals[ply - 4] else NO_STATIC_EVAL

        return hasImproved(staticEvals[ply], before, longBefore)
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
     * of centipawns reaches. [eval] is the evaluation as [refined] hands it on, the table's score where that is the
     * better guess, as it is for every shortcut here that judges a node by its evaluation.
     */
    private fun reverseFutilityCut(depth: Depth, beta: Score, kind: NodeKind, eval: Score): Boolean {
        if (!pruning || !reverseFutility || kind.principal || kind.inCheck || kind.verifying) return false
        if (depth > REVERSE_FUTILITY_MAX_DEPTH || beta.isDecisive) return false

        val plies = (if (trackImproving && kind.improving) depth - 1 else depth).plies

        return eval - REVERSE_FUTILITY_MARGIN * plies >= beta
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
     * a move's uniqueness is being checked; and, unless the search is told to prune there too, never for a side with
     * nothing but pawns, where the quiet moves are the whole game. Anywhere it does not apply, the answer is a count
     * no node reaches.
     */
    private fun lateMoveLimit(depth: Depth, kind: NodeKind): Int {
        if (!pruning || !lateMovePruning || kind.principal || kind.inCheck || kind.verifying) return NO_LATE_MOVE_LIMIT
        if (depth > LATE_MOVE_PRUNING_MAX_DEPTH || !quietPruningAllowed()) return NO_LATE_MOVE_LIMIT

        val limit = LATE_MOVE_PRUNING_BASE + depth.plies * depth.plies

        return if (trackImproving && !kind.improving) limit / 2 else limit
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
     * centipawns reaches; and, unless the search is told to prune there too, never for a side with nothing but pawns.
     * Anywhere it does not apply, the answer is a value no alpha reaches.
     */
    private fun futilityValue(depth: Depth, alpha: Score, kind: NodeKind, eval: Score): Score {
        if (!pruning || !futilityPruning || kind.principal || kind.inCheck || kind.verifying) return NO_FUTILITY_VALUE
        if (depth > FUTILITY_MAX_DEPTH || alpha.isDecisive || !quietPruningAllowed()) return NO_FUTILITY_VALUE

        return eval + FUTILITY_MARGINS[depth.plies]
    }

    /**
     * The part of what a quiet move can be hoped to bring this node that does not depend on the move: futility pruning
     * judged by the depth the move is searched to, once its reduction is taken off, in place of the plies the node has
     * left.
     *
     * A late quiet move with a poor history is searched several plies shallower than the node's depth says, and what
     * such a search can find is what a search of that depth can find, so that is the depth to judge the move's hopes
     * by: the margin a move is allowed grows with the depth it is actually searched to, and a move reduced to two
     * plies at a node eight from the horizon is judged as a move two plies from it. Stockfish, Calvin and Triumviratus
     * all prune this way, and it reaches far deeper into the tree than margins for the plies left can, since the plies
     * left there are many and the depth a late move is searched to is not. The margin is [REDUCED_FUTILITY_BASE] and
     * [REDUCED_FUTILITY_PER_PLY] for each ply of that depth, and [REDUCED_FUTILITY_ABOVE_ALPHA] more where the
     * evaluation already stands above alpha, since a node already doing well has less need of a quiet move to do it
     * for it, as Stockfish has it. The part added here is the node's; [reducedFutilityValue] adds the move's.
     *
     * Only where [futilityValue] would apply, for the same reasons, and so under the same flag; the reach is
     * [REDUCED_FUTILITY_MAX_DEPTH] plies of searched depth, asked by [reducedFutilityValue]. Anywhere it does not
     * apply, the answer is a value no alpha reaches, which the caller hands on unchanged.
     */
    private fun reducedFutilityFloor(alpha: Score, kind: NodeKind, eval: Score): Score {
        if (!pruning || !futilityPruning || kind.principal || kind.inCheck || kind.verifying) return NO_FUTILITY_VALUE
        if (alpha.isDecisive || !quietPruningAllowed()) return NO_FUTILITY_VALUE

        return eval + REDUCED_FUTILITY_BASE + (if (eval > alpha) REDUCED_FUTILITY_ABOVE_ALPHA else 0)
    }

    /**
     * The most a quiet move searched to [searchedDepth] can be hoped to bring a node whose [reducedFutilityFloor] is
     * [floor]: the floor and a ply's worth of margin for every ply of that depth, or a value no alpha reaches where
     * the floor is one or the depth is beyond the pruning's reach.
     */
    private fun reducedFutilityValue(floor: Score, searchedDepth: Depth): Score {
        if (floor == NO_FUTILITY_VALUE || searchedDepth > REDUCED_FUTILITY_MAX_DEPTH) return NO_FUTILITY_VALUE

        return floor + REDUCED_FUTILITY_PER_PLY * searchedDepth.plies
    }

    /**
     * The most a capture can be hoped to bring this node before what it takes is added, a few plies from the horizon:
     * futility pruning of the captures.
     *
     * A capture is judged as a quiet move is by [futilityValue], with what it takes counted in its favour: where the
     * evaluation, a margin for the plies left and the piece taken together still do not reach alpha, the capture is
     * not the move that raises it. The margin grows with the plies left as the quiet one does, and is a larger one,
     * since a capture changes more than a quiet move. Stockfish and Calvin both prune their captures this way.
     *
     * Only off the principal variation; never in check; never while a move's uniqueness is being checked; never
     * against a mate or tablebase score; never for a side with nothing but pawns; and only within
     * [CAPTURE_FUTILITY_MAX_DEPTH] plies of the horizon. Anywhere it does not apply, the answer is a value no alpha
     * reaches, which the caller asks about before adding anything to it.
     */
    private fun captureFutilityValue(depth: Depth, alpha: Score, kind: NodeKind, eval: Score): Score {
        if (!pruning || !captureFutility || kind.principal || kind.inCheck || kind.verifying) return NO_FUTILITY_VALUE
        if (depth > CAPTURE_FUTILITY_MAX_DEPTH || alpha.isDecisive || !sideHasPieces()) return NO_FUTILITY_VALUE

        return eval + CAPTURE_FUTILITY_BASE + CAPTURE_FUTILITY_PER_PLY * depth.plies
    }

    /**
     * Whether this node may pass over moves that give material away: SEE pruning, after the static exchange evaluation
     * it rests on.
     *
     * Only off the principal variation; never in check, where the moves are answers to the check rather than offers;
     * never while a move's uniqueness is being checked; unless the search is told to prune there too, never for a side
     * with nothing but pawns; and only within [SEE_PRUNING_MAX_DEPTH] plies of the horizon, where there is too little
     * search left for a sacrifice to be shown to pay.
     */
    private fun seePruningAllowed(depth: Depth, kind: NodeKind): Boolean =
        pruning &&
            seePruning &&
            !kind.principal &&
            !kind.inCheck &&
            !kind.verifying &&
            depth <= SEE_PRUNING_MAX_DEPTH &&
            quietPruningAllowed()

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
     * How much to shave off a late move.
     *
     * Moves near the front of a well ordered list are the ones worth searching properly. Anything answering or giving
     * check, and the first few moves, are searched in full. A late capture is reduced a ply less than a quiet move
     * would be, and by its own history, and a killer a ply less as well; with [captureReductions] off a capture is
     * searched in full as it was before. See [lateMoveReduction] for the rest.
     */
    private fun reductionFor(
        move: Move,
        ply: Ply,
        depth: Depth,
        searched: Int,
        quiet: Boolean,
        killer: Boolean,
        checking: Boolean,
        kind: NodeKind,
    ): Int {
        if (!lateMoveReductions || kind.inCheck || checking) return 0
        if (!quiet && !captureReductions) return 0
        if (depth < LATE_MOVE_MIN_DEPTH || searched < LATE_MOVE_MIN_MOVES) return 0

        // A capture has paid for its place by what it takes and a killer by cutting a sibling
        // off, and either is likelier than the quiet moves around it to turn out best, so each is
        // reduced a ply less. A capture is reduced by its own history as a quiet move is by its.
        val earned = if (!quiet) -1 else if (killerReductions && killer) -1 else 0

        return lateMoveReduction(
            depth,
            searched,
            history = if (!historyReductions) 0 else if (quiet) quietHistory(move, ply) else captureHistoryOf(move),
            // Where the search is not to tell the two apart, every side is reduced as one that is
            // improving, which is as it was before anything asked.
            improving = kind.improving || !trackImproving || !improvingReductions,
            // A node expected to be cut off only needs one move to do it, and the late ones are the
            // least likely to be that move, so they lose a ply more. On the principal variation the
            // answer is wanted exactly and a late move is given a ply back.
            plies =
                earned +
                    (if (!nodeKindReductions) 0 else (if (kind.cutNode) 1 else 0) - (if (kind.principal) 1 else 0)),
        )
    }

    /**
     * What the capture history makes of a capture, which the move picker orders the captures by as well. Nought where
     * the search keeps no such table, since nothing is ever written to it then.
     */
    private fun captureHistoryOf(move: Move): Int =
        captures.score(position.getPiece(move.from), move.to, position.victimOf(move))

    /**
     * What the history tables make of a quiet [move] at [ply.index], added up: how it has done anywhere, after each of
     * the two moves before it, and with the pawns as they stand. The same sum the move picker orders the quiet moves
     * by, but for the weight the pawn structure's table is read at, which is a number of its own here, since what
     * orders the moves well need not be what reduces them well.
     */
    private fun quietHistory(move: Move, ply: Ply): Int {
        val piece = position.getPiece(move.from)
        val sum =
            history.score(position.colorToMove, move) +
                continuation.score(earlier(ply, 1), piece, move) +
                continuation.score(earlier(ply, 2), piece, move)

        if (!pawnHistory) return sum

        return sum +
            pawnHistoryTable.score(PawnHistory.bucketOf(position.pawnKey), piece, move) *
                PAWN_HISTORY_REDUCTION_WEIGHT / PawnHistory.UNIT_WEIGHT
    }

    /**
     * Writes down that [move], [quiet] or a capture, is about to be searched at [ply.index], for [rewardCutoff] to
     * find.
     */
    private fun rememberTried(ply: Ply, move: Move, quiet: Boolean) {
        val counts = if (quiet) quietCounts else captureCounts
        val tried = if (quiet) quietsTried[ply] else capturesTried[ply]
        val count = counts[ply]

        if (count < MAX_QUIETS) {
            tried[count] = move
            counts[ply] = count + 1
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

    /** Credits a quiet [move] anywhere, after each of the two moves before this node, and under its pawn structure. */
    private fun rewardQuiet(ply: Ply, move: Move, depth: Depth) {
        val piece = position.getPiece(move.from)

        history.reward(position.colorToMove, move, depth)
        continuation.reward(earlier(ply, 1), piece, move, depth)
        continuation.reward(earlier(ply, 2), piece, move, depth)

        if (pawnHistory) pawnHistoryTable.reward(PawnHistory.bucketOf(position.pawnKey), piece, move, depth)
    }

    /**
     * Holds every quiet move tried at [ply.index] but [move] against: anywhere, after the two moves before this node,
     * and under its pawn structure.
     */
    private fun penalizeQuiets(ply: Ply, move: Move, depth: Depth) {
        val color = position.colorToMove
        val previous = earlier(ply, 1)
        val beforeThat = earlier(ply, 2)
        val bucket = PawnHistory.bucketOf(position.pawnKey)
        val tried = quietsTried[ply]

        for (i in 0 ..< quietCounts[ply]) {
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
        val tried = capturesTried[ply]

        for (i in 0 ..< captureCounts[ply]) {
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
    internal fun rewardParentOfFailLow(ply: Ply, depth: Depth) {
        if (ply.index < 1 || depth < FAIL_LOW_BONUS_MIN_DEPTH) return

        val move = quietPlayed[ply - 1]
        if (move == Move.NONE) return

        val piece = played[ply - 1].piece

        rewardQuietAt(
            Color(position.colorToMove.index xor 1),
            piece,
            move,
            earlier(ply, 2),
            earlier(ply, 3),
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
    internal fun learnFromTableCutoff(move: Move, ply: Ply, depth: Depth) {
        val color = position.colorToMove
        val piece = position.getPiece(move.from)

        if (move != Move.NONE && piece != Piece.NONE && piece.color == color && !position.isTactical(move)) {
            rewardQuietAt(
                color,
                piece,
                move,
                earlier(ply, 1),
                earlier(ply, 2),
                pawnsAsPlayed = true,
                depth,
                TABLE_CUTOFF_BONUS_WEIGHT,
            )
        }

        if (ply.index < 1) return

        val previous = quietPlayed[ply - 1]
        if (previous == Move.NONE || playedNumbers[ply.index - 1] >= TABLE_CUTOFF_MALUS_MOVES) return

        val previousPiece = played[ply - 1].piece

        continuation.penalize(earlier(ply, 2), previousPiece, previous, depth, TABLE_CUTOFF_MALUS_WEIGHT)
        continuation.penalize(earlier(ply, 3), previousPiece, previous, depth, TABLE_CUTOFF_MALUS_WEIGHT)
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
     * of them leave behind. The pawn history is taught too, at [EVAL_DIFFERENCE_PAWN_SCALE], which is nought until a
     * run says otherwise, and only where the move was not a pawn's, since only then are the pawns here as they stood
     * where it was played.
     *
     * Nothing is taught where the move was a capture, a promotion or a null move, whose effect on the evaluation is
     * what they took or made rather than how well they were chosen, nor where either node was in check, which has no
     * evaluation worth comparing. Stockfish teaches its main and pawn histories this way, as do Calvin (its "dynamic
     * policy") and others; Holt follows the technique without its code.
     */
    internal fun learnFromEvalDifference(ply: Ply, staticEval: Score) {
        if (ply.index < 1) return

        val move = quietPlayed[ply - 1]
        if (move == Move.NONE) return

        val before = staticEvals[ply - 1]
        if (before == NO_STATIC_EVAL) return

        val bonus = evalDifferenceBonus(before, staticEval)
        val piece = played[ply - 1].piece

        history.adjust(Color(position.colorToMove.index xor 1), move, bonus * EVAL_DIFFERENCE_SCALE)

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

    /**
     * Writes down that [move], [quiet] or not, is about to be played at [ply.index] as the [number]th move its node
     * searched, for the nodes below to know what led to them.
     */
    internal fun notePlayed(ply: Ply, move: Move, quiet: Boolean, number: Int) {
        played[ply] = contextOf(move)
        quietPlayed[ply.index] = if (quiet) move else Move.NONE
        playedNumbers[ply.index] = number
    }

    /** [move] as [ContinuationHistory] knows it, which has to be asked before the move is played. */
    internal fun contextOf(move: Move): MoveContext = MoveContext.of(position.getPiece(move.from), move.landing)

    /**
     * The move played [back] plies above the node at [ply.index], or [MoveContext.NONE] where there is none, or where
     * the moves before a node are not to be taken into account at all.
     */
    private fun earlier(ply: Ply, back: Int): MoveContext =
        if (!continuationHistory || ply.index < back) MoveContext.NONE else played[ply - back]

    private fun checkStopped(): Boolean {
        if (stopped) return true

        // The clock and the abort flag are only looked at every so often, since both cost more to
        // read than the node count does, and neither has to be answered to the node.
        if (nodes >= nodeLimit) {
            stopped = true
        } else if ((nodes and TIME_CHECK_INTERVAL) == 0L && (aborted || clock.expired())) {
            stopped = true
        }

        return stopped
    }

    internal fun terminalScore(state: GameState, ply: Ply): Score =
        if (state.endReason == GameEndReason.CHECKMATE) -MATE + ply else DRAW

    companion object {
        val MAX_DEPTH = Depth(MAX_PLY)
        const val MAX_QUIETS = 64

        /** The fewest plies a node must have left to be searched a ply shallower for want of a table move. */
        val ITERATIVE_REDUCTION_MIN_DEPTH = Tuning.ITERATIVE_REDUCTION_MIN_DEPTH

        val NULL_MOVE_MIN_DEPTH = Tuning.NULL_MOVE_MIN_DEPTH
        val PIECE_VALUES = Tuning.PIECE_VALUES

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

        /** What each correction table is read at, out of [CorrectionHistory.UNIT_WEIGHT]. See [correctionAt]. */
        val CORRECTION_PAWN_WEIGHT = Tuning.CORRECTION_PAWN_WEIGHT
        val CORRECTION_MINOR_WEIGHT = Tuning.CORRECTION_MINOR_WEIGHT
        val CORRECTION_NON_PAWN_WEIGHT = Tuning.CORRECTION_NON_PAWN_WEIGHT
        val CORRECTION_CONTINUATION_WEIGHT = Tuning.CORRECTION_CONTINUATION_WEIGHT
        val CORRECTION_CONTINUATION_2_WEIGHT = Tuning.CORRECTION_CONTINUATION_2_WEIGHT

        /** What [continuationPairAt] answers where there are not two moves above the node. */
        private const val NO_PAIR = -1L

        /** The golden ratio's 64-bit multiplier, which spreads a pair of moves over the bits. */
        private const val PAIR_MIXER = -0x61c8864680b583ebL

        /**
         * Plies a null move is searched shallower by, and one more for every [NULL_MOVE_DEPTH_DIVISOR] plies left. The
         * divisor was six, the usual figure, until the SPSA run of October 2026 halved it: of the constants that run
         * tuned, this is the one that moved furthest, three times as far as noise alone carried any of them.
         */
        val NULL_MOVE_REDUCTION = Tuning.NULL_MOVE_REDUCTION
        val NULL_MOVE_DEPTH_DIVISOR = Tuning.NULL_MOVE_DEPTH_DIVISOR

        /**
         * The most plies a node may have left and still be given up on from its evaluation. See [reverseFutilityCut].
         */
        val REVERSE_FUTILITY_MAX_DEPTH = Tuning.REVERSE_FUTILITY_MAX_DEPTH

        /** Centipawns above beta the evaluation must stand for every ply left. See [reverseFutilityCut]. */
        val REVERSE_FUTILITY_MARGIN = Tuning.REVERSE_FUTILITY_MARGIN

        /** The most plies a node may have left and still stop searching its late quiet moves. See [lateMoveLimit]. */
        val LATE_MOVE_PRUNING_MAX_DEPTH = Tuning.LATE_MOVE_PRUNING_MAX_DEPTH

        /**
         * A node searches this many moves, and as many again as the square of the plies it has left, before it stops
         * searching its quiet ones. See [lateMoveLimit].
         */
        val LATE_MOVE_PRUNING_BASE = Tuning.LATE_MOVE_PRUNING_BASE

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
        val FUTILITY_MAX_DEPTH = Tuning.FUTILITY_MAX_DEPTH

        /**
         * Centipawns allowed for what a quiet move might gain, by plies left: the usual 200, 300 and 500 as the SPSA
         * run of October 2026 tuned them. See [futilityValue].
         */
        private val FUTILITY_MARGINS =
            intArrayOf(0, Tuning.FUTILITY_MARGIN_1, Tuning.FUTILITY_MARGIN_2, Tuning.FUTILITY_MARGIN_3)

        /** What [futilityValue] answers where it does not apply: more than any alpha can be. */
        private val NO_FUTILITY_VALUE = Score(Int.MAX_VALUE)

        /**
         * Centipawns allowed a quiet move judged by the depth it is searched to: a margin, so much more for every ply
         * of that depth, and so much more again where the evaluation already stands above alpha. See
         * [reducedFutilityFloor].
         */
        val REDUCED_FUTILITY_BASE = Tuning.REDUCED_FUTILITY_BASE
        val REDUCED_FUTILITY_PER_PLY = Tuning.REDUCED_FUTILITY_PER_PLY
        val REDUCED_FUTILITY_ABOVE_ALPHA = Tuning.REDUCED_FUTILITY_ABOVE_ALPHA

        /**
         * The deepest a quiet move may be searched to and still be passed over for its hopes. See
         * [reducedFutilityValue].
         */
        val REDUCED_FUTILITY_MAX_DEPTH = Tuning.REDUCED_FUTILITY_MAX_DEPTH

        /** The most plies a node may have left and still pass over the captures that cannot reach alpha. */
        val CAPTURE_FUTILITY_MAX_DEPTH = Tuning.CAPTURE_FUTILITY_MAX_DEPTH

        /**
         * Centipawns allowed a capture beyond what it takes, and more for every ply left. See [captureFutilityValue].
         */
        val CAPTURE_FUTILITY_BASE = Tuning.CAPTURE_FUTILITY_BASE
        val CAPTURE_FUTILITY_PER_PLY = Tuning.CAPTURE_FUTILITY_PER_PLY

        /**
         * Centipawns a capture in the quiescence search may be short of alpha before what it takes, and be searched.
         */
        val QUIESCENCE_FUTILITY_MARGIN = Tuning.QUIESCENCE_FUTILITY_MARGIN

        /** The most plies a node may have left and still pass over moves that give material away. */
        val SEE_PRUNING_MAX_DEPTH = Tuning.SEE_PRUNING_MAX_DEPTH

        /** Centipawns a capture may lose on its exchange for every ply left and still be searched. */
        val SEE_CAPTURE_MARGIN = Tuning.SEE_CAPTURE_MARGIN

        /** Centipawns a quiet move may lose on its exchange for the square of the plies left and still be searched. */
        val SEE_QUIET_MARGIN = Tuning.SEE_QUIET_MARGIN

        val LATE_MOVE_MIN_DEPTH = Tuning.LATE_MOVE_MIN_DEPTH
        val LATE_MOVE_MIN_MOVES = Tuning.LATE_MOVE_MIN_MOVES

        /**
         * How far above alpha a reduced search has to land, over [DEEPER_PER_PLY] for every ply left, before the move
         * is searched a ply deeper than asked. Stockfish's figures, the margin as the second SPSA run, of November
         * 2026, tuned it from the first run's thirty eight, which had it from forty. See [searchChild].
         */
        val DEEPER_MARGIN = Tuning.DEEPER_MARGIN
        val DEEPER_PER_PLY = Tuning.DEEPER_PER_PLY

        /** Depth below which asking whether a move stands alone costs more than the answer is worth. */
        val SINGULAR_MIN_DEPTH = Tuning.SINGULAR_MIN_DEPTH

        /** How much shallower than this node the table entry may have been searched and still be worth doubting. */
        val SINGULAR_TABLE_MARGIN = Tuning.SINGULAR_TABLE_MARGIN

        /** How far short of what the table believes the rest of the moves must fall, for every ply of depth. */
        val SINGULAR_MARGIN = Tuning.SINGULAR_MARGIN

        /** The asking search is a rough one: it only has to fail, not to be right about by how much. */
        val SINGULAR_DEPTH_DIVISOR = Tuning.SINGULAR_DEPTH_DIVISOR

        /** How far short of the target the rest must fall for the move to be worth two plies rather than one. */
        val SINGULAR_DOUBLE_MARGIN = Tuning.SINGULAR_DOUBLE_MARGIN

        /**
         * The depth from which a move that stands far alone is worth the second ply: six since the SPSA run of October
         * 2026, eight before.
         */
        val DOUBLE_MIN_DEPTH = Tuning.DOUBLE_MIN_DEPTH

        /** How many moves on one line may be given the second ply: one, and none at all at nought. */
        val DOUBLE_LIMIT = Tuning.DOUBLE_LIMIT

        /**
         * Depth below which a shallow look at the captures is not shallow enough to be worth taking: five, as it was
         * while ProbCut was off. Stockfish's three cost Win At Chess at 100,000 nodes a position 13 of the 266 answers
         * five finds, and 7 of 283 at 400,000.
         */
        val PROB_CUT_MIN_DEPTH = Tuning.PROB_CUT_MIN_DEPTH

        /**
         * How far above beta the shallow look has to land before its word is taken for the whole node, and how much
         * less that is for a side that is improving. Stockfish's 241 and 64 to begin with, the second 63 since the
         * third tuning run, of November 2026. See [probCutBeta].
         */
        val PROB_CUT_MARGIN = Tuning.PROB_CUT_MARGIN
        val PROB_CUT_IMPROVING = Tuning.PROB_CUT_IMPROVING

        /**
         * How much shallower that look is, and how much shallower again for a side that is improving. See
         * [probCutDepth].
         */
        val PROB_CUT_REDUCTION = Tuning.PROB_CUT_REDUCTION
        val PROB_CUT_IMPROVING_REDUCTION = Tuning.PROB_CUT_IMPROVING_REDUCTION

        /**
         * The score a capture has to reach for ProbCut to end a node asked to beat [beta]: a [margin] above it, less
         * [PROB_CUT_IMPROVING] where the side to move is [improving], since a position getting better is the likelier
         * to hold its lead the rest of the way down.
         */
        fun probCutBeta(beta: Score, improving: Boolean, margin: Int = PROB_CUT_MARGIN): Score =
            beta + margin - (if (improving) PROB_CUT_IMPROVING else 0)

        /**
         * The depth ProbCut searches a capture to at a node with [depth] plies left: [PROB_CUT_REDUCTION] plies
         * shallower, and [PROB_CUT_IMPROVING_REDUCTION] more where the side to move is [improving]. Nought or less
         * means the quiescence search that comes first is all there is to it.
         */
        fun probCutDepth(depth: Depth, improving: Boolean): Depth =
            depth - PROB_CUT_REDUCTION - (if (improving) PROB_CUT_IMPROVING_REDUCTION else 0)

        /**
         * No cutoff: what [probCut], [tableCutoff], [tablebaseCutoff] and [nullMoveCutoff] answer where they found
         * nothing to end the node on. No real score can be this, so it cannot be mistaken for one.
         */
        val NO_CUT = Score.NONE

        /**
         * How many plies deeper than asked a score from the endgame tables is written into the table: it is the result
         * itself, as good as a search of any depth, so a search of the same position a little deeper than this one is
         * still to take it rather than search again. Six, as Stockfish writes it.
         */
        val TABLEBASE_DEPTH_BONUS = Tuning.TABLEBASE_DEPTH_BONUS

        private const val MAX_REDUCTION_INDEX = 63

        /** Parts of a ply the reductions are worked out in, so that the history can move one by less than a ply. */
        private const val REDUCTION_SCALE = 1024

        /**
         * How much history, added up over [HistoryHeuristic] and both [ContinuationHistory] scores, takes a ply off a
         * move's reduction, or puts one on: a little more than one of the tables holds at its limit, where it stood
         * until the SPSA run of October 2026 moved it, and a little more since the second run, of November 2026. That
         * was before [PawnHistory] joined the sum, which a fourth table makes larger by about a third; the third run,
         * later that month, set the two together and raised this by about a thirtieth.
         */
        val HISTORY_PER_PLY = Tuning.HISTORY_PER_PLY

        /**
         * Reduction by remaining depth and by how many moves have already been tried, growing with the logarithm of
         * both: there is more to give away when the subtree is large, and less to lose the further down the list a
         * move sits. In [REDUCTION_SCALE] parts of a ply. The base and the divisor were 0.75 and 2.25 until the SPSA
         * run of October 2026 made them 0.76 and 2.58, which reduces a late move by about a seventh less, and the
         * second run, of November 2026, 0.74 and 2.64, a little less again. The third, later that month, made them
         * 0.73 and 2.81, which takes about a twentieth more off a late move's reduction.
         */
        /** The base and the divisor of [REDUCTIONS], kept on [Tuning] in hundredths since a run sets whole numbers. */
        private val LMR_BASE = Tuning.LMR_BASE_HUNDREDTHS / 100.0
        private val LMR_DIVISOR = Tuning.LMR_DIVISOR_HUNDREDTHS / 100.0

        private val REDUCTIONS =
            Array(MAX_REDUCTION_INDEX + 1) { depth ->
                IntArray(MAX_REDUCTION_INDEX + 1) { searched ->
                    if (depth < LATE_MOVE_MIN_DEPTH.plies || searched < LATE_MOVE_MIN_MOVES) 0
                    else
                        ((LMR_BASE + ln(depth.toDouble()) * ln(searched.toDouble()) / LMR_DIVISOR) * REDUCTION_SCALE)
                            .toInt()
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
    }
}

/**
 * What a node has found out about itself by the time its moves are to be tried, on its way from [Search.alphaBeta] to
 * [Search.searchMoves].
 *
 * Twelve values are too many to pass as arguments and too many to leave in a function that also decides what the node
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
    var kind = NodeKind.NONE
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
        kind: NodeKind,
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
        this.kind = kind
        this.eval = eval
        this.staticEval = staticEval
        this.rawEval = rawEval
        this.evaluated = evaluated
    }
}
