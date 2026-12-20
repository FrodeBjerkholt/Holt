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

/**
 * The search techniques that can each be turned off, and the numbers some of them run on, held together so that they
 * can be handed round as one thing.
 *
 * Every technique has a flag here and a switch word on `RunSuite` that gives the search before it back, which is how a
 * technique is measured against its absence. The list is long, and a runner that only passes it on to the search it
 * builds would otherwise have to write it out in full at each step of the way. The defaults are the engine's: a
 * [SearchOptions] with nothing changed is the search as it plays. A run that wants a technique off says so with
 * [copy]; what each field means is said on it.
 */
data class SearchOptions(
    /**
     * Turning this off leaves a plain alpha beta search that looks at every move to the depth it was asked for and no
     * further: slower, and worse, but it guesses at nothing, which is what makes it useful when a result looks wrong.
     */
    val pruning: Boolean = true,
    /**
     * Turning this off stops the search passing a move to see whether the side to move is so far ahead that even doing
     * nothing holds beta, which ends most nodes that are. See [Search.nullMoveCutoff].
     */
    val nullMove: Boolean = true,
    /**
     * Turning this off searches every late quiet move to its node's full depth, where with it the moves far down a
     * well ordered list are searched shallower, by more the later they come. The pruning that judges a quiet move by
     * the depth it is searched to then judges it by the node's. See [Search.reductionFor].
     */
    val lateMoveReductions: Boolean = true,
    /**
     * Turning this off keeps no killers: the quiet moves that cut off a sibling node are not remembered for the ply,
     * so none is tried before the other quiet moves or spared a ply of reduction. See [MovePicker.addKiller].
     */
    val killers: Boolean = true,
    /** Turning this off stops the search asking whether a move stands alone. */
    val singular: Boolean = true,
    /**
     * Whether a node may be given up on when the asking search shows a second move already beating what was asked for,
     * rather than only when it shows the first one standing alone.
     *
     * The obvious way to make it safer is not available. Requiring the entry to have been searched at least as deep as
     * this node makes the shortcut unreachable: an entry that deep and holding a lower bound would have cut the node
     * off at the top unless its score is under beta, and a target set below that score cannot then reach beta.
     */
    val multiCut: Boolean = true,
    /**
     * How far short of the table's score the rest of the moves must fall, per ply of depth. See
     * [Search.SINGULAR_MARGIN].
     */
    val singularMargin: Int = Search.SINGULAR_MARGIN,
    /** What the asking search's depth is divided down by. See [Search.SINGULAR_DEPTH_DIVISOR]. */
    val singularDepthDivisor: Int = Search.SINGULAR_DEPTH_DIVISOR,
    /**
     * Turning this off extends a move that stands alone by one ply however far alone it stands, where with it one that
     * the rest fall short of by [Search.SINGULAR_DOUBLE_MARGIN] as well is given two: off the principal variation,
     * from [Search.DOUBLE_MIN_DEPTH], and at most [Search.DOUBLE_LIMIT] times on any one line. See
     * [Search.extensionFor].
     */
    val doubleExtension: Boolean = true,
    /**
     * Turning this off searches the table's move to its full depth where it turns out not to stand alone at a node
     * expected to be cut off, where with it the move is searched a ply shallower: another move already does as well,
     * so this one is not the only way to the cutoff. See [Search.extensionFor] and [Extension].
     */
    val negativeExtension: Boolean = true,
    /**
     * Turning this off asks whether a move stands alone however far down a line the node lies, where with it nothing
     * is asked from [Search.EXTENSION_PLY_PERCENT] percent of the iteration's depth. See [Search.extensionFor].
     */
    val extensionLimit: Boolean = true,
    /**
     * Turning this off gives up the shallow look at the captures described on [Search.probCut]: Stockfish's shape, at
     * [Search.probCutBeta] and to [Search.probCutDepth], though from depth five rather than its three.
     */
    val probCut: Boolean = true,
    /** How far above beta that look has to land. See [Search.PROB_CUT_MARGIN]. */
    val probCutMargin: Int = Search.PROB_CUT_MARGIN,
    /** Turning this off gives every iteration the widest window there is. See [RootSearch.aspirate]. */
    val aspiration: Boolean = true,
    /** How far either side of the last iteration's score the window opens. See [RootSearch.ASPIRATION_DELTA]. */
    val aspirationDelta: Int = RootSearch.ASPIRATION_DELTA,
    /**
     * Whether to find out which root moves are nearly as good as the best one, so that whoever asked can play one of
     * them instead. It may be turned on and off between searches, for an engine that varies its opening and then
     * settles, since the finding costs a twentieth more nodes and is not worth paying for where no move will be drawn.
     * See [SearchResult.nearBest] and [RootSearch.searchRoot].
     */
    val nearBest: Boolean = false,
    /**
     * How many lines to search for, the best move and the best of the rest in turn. One is the search as it has always
     * been. It may be changed between searches. A search for several lines does not look for the near best moves,
     * which the caller leaves off, and has no use for the tablebases' narrowing of the root. See
     * [RootSearch.searchLines].
     */
    val multiPv: Int = 1,
    /** How far below the best a root move may score and still be nearly as good. See [RootSearch.NEAR_BEST_DELTA]. */
    val nearBestDelta: Int = RootSearch.NEAR_BEST_DELTA,
    /** Turning this off stops a node being given up on from its evaluation alone. See [Search.reverseFutilityCut]. */
    val reverseFutility: Boolean = true,
    /**
     * Whether to leave out the late quiet moves described on [Search.lateMoveLimit].
     *
     * A quiet move is only safe to leave out for being late where the order is good enough that it is late because it
     * is bad: on a search that ordered its quiet moves by their history alone, leaving them out cost more than it
     * gave.
     */
    val lateMovePruning: Boolean = true,
    /**
     * Turning this off picks every quiet move past the late move limit and passes it over one at a time, where with it
     * they are dropped from the list in one pass. The same moves are left out; only moves that score alike can come in
     * another order. Nothing without [lateGeneration]. See [MovePicker.dropLateQuiets].
     */
    val lateQuietsDropped: Boolean = true,
    /**
     * Turning this off searches every quiet move, however far short of alpha the evaluation leaves it. See
     * [Search.futilityValue].
     */
    val futilityPruning: Boolean = true,
    /**
     * Turning this off judges a quiet move's futility by the three fixed margins of the plies left and its exchange by
     * the plies left, in place of the depth the move is searched to once its reduction is taken off. See
     * [Search.reducedFutilityFloor].
     */
    val reducedDepthPruning: Boolean = true,
    /**
     * Turning this off searches every capture, however far short of alpha the evaluation and what it takes together
     * leave it. See [Search.captureFutilityValue].
     */
    val captureFutility: Boolean = true,
    /**
     * Turning this off orders quiet moves by how they have done anywhere, and not by how they have done after the
     * moves played before them. See [ContinuationHistory]. The two corrections kept by the moves before a node,
     * [continuationCorrection] and [continuation2Correction], find those moves the same way, so they fall silent with
     * it: a match against this off measures all three together.
     */
    val continuationHistory: Boolean = true,
    /**
     * Turning this off reduces a late quiet move by how deep the node is and how late the move comes, and not also by
     * what the history tables make of it. See [Search.lateMoveReduction].
     */
    val historyReductions: Boolean = true,
    /**
     * Turning this off moves a history score by the square of the depth a cutoff was found at, as it was moved before,
     * rather than by a fixed amount a ply up to a cap. See [HistoryHeuristic.bonusFor].
     */
    val linearHistory: Boolean = true,
    /**
     * Turning this off orders the captures by what they take alone, and not also by how they have done in the search,
     * and forgets the captures that did not cut a node off. See [CaptureHistory].
     */
    val captureHistory: Boolean = true,
    /**
     * Turning this off orders and reduces the quiet moves without asking how they have done with the pawns standing as
     * they stand, and teaches that table nothing. See [PawnHistory].
     */
    val pawnHistory: Boolean = true,
    /**
     * Turning this off lets the quiet moves tried before a capture cut the node off go unremarked, where before a
     * quiet move did they are held against. See [Histories.rewardCutoff].
     */
    val captureCutoffMalus: Boolean = true,
    /**
     * Turning this off teaches the quiet tables nothing where a node fails low, where otherwise the quiet move that
     * led to it is credited for the side that played it. See [Histories.rewardParentOfFailLow].
     */
    val failLowBonus: Boolean = true,
    /**
     * Turning this off teaches the quiet tables nothing where the transposition table cuts a node off, where otherwise
     * a quiet table move is credited and the quiet move that led to the node, if it came early, held against. See
     * [Histories.learnFromTableCutoff].
     */
    val tableCutoffLearning: Boolean = true,
    /**
     * Turning this off leaves the quiet tables untaught by how the evaluation moved across the quiet move that led to
     * a node, where otherwise that move is credited or held against for the side that played it by how far the
     * evaluation fell or rose for that side. See [Histories.learnFromEvalDifference].
     */
    val evalDifferenceHistory: Boolean = true,
    /** Turning this off searches every move however much its exchange gives away. See [Search.givesTooMuchAway]. */
    val seePruning: Boolean = true,
    /**
     * Turning this off keeps late move, futility and SEE pruning off the principal variation, where with it they prune
     * on it as well. See [Search.prunesOn].
     */
    val principalPruning: Boolean = true,
    /**
     * Turning this off keeps the late move, futility and SEE pruning out of positions where the side to move has
     * nothing but its king and pawns. See [Search.quietPruningAllowed].
     */
    val pawnEndingPruning: Boolean = true,
    /**
     * Turning this off prunes and reduces the same whether or not the side to move is doing better than at its
     * previous move. See [Search.isImproving].
     */
    val trackImproving: Boolean = true,
    /**
     * Turning this off reduces a quiet move the same whether or not the side to move is improving, while the pruning
     * still asks. See [Search.lateMoveReduction].
     */
    val improvingReductions: Boolean = true,
    /**
     * Turning this off aims at the same time for a move whether the search put nearly all of its work into it or kept
     * being drawn to the others. See [TimePolicy.effortPercent].
     */
    val effortTiming: Boolean = true,
    /**
     * Turning this off aims at the same time for a move whether its score has been holding still from one iteration to
     * the next or swinging about. See [RootSearch.spent].
     */
    val scoreStabilityTiming: Boolean = true,
    /**
     * Turning this off throws an interrupted iteration away whole, whatever it had found. See
     * [TimePolicy.worthKeeping].
     */
    val partialIterations: Boolean = true,
    /**
     * Turning this off keeps an interrupted iteration only where its move is the one the search already had or scored
     * above what that move was worth the iteration before, and forgets the move that broke the window high once its
     * re-search is cut short. With it, a move that came out ahead of the old best at the greater depth is kept
     * whatever the old score was. See [TimePolicy.worthKeeping] and [RootSearch.aspirate].
     */
    val overtakingKept: Boolean = true,
    /**
     * Turning this off searches a position with one legal move for as long as any other. See
     * [RootSearch.hasOnlyMoveToPlay].
     */
    val oneMoveShortcut: Boolean = true,
    /**
     * Turning this off searches every pass of an iteration's aspiration window to the iteration's own depth, where
     * with it each pass that came back above its window has the re-search after it run a ply shallower, until a pass
     * comes back below one. See [RootSearch.aspirate] and [FailsHigh].
     */
    val failHighReduction: Boolean = true,
    /**
     * Turning this off hands the root moves out in the order the move picker gives them, the last best first, where
     * with it the moves after the first are taken in the order of the nodes their searches took in the iteration
     * before, the most first. Only where one line is asked for. See [RootSearch.nextRootMove] and
     * [RootEffort.orderByLastIteration].
     */
    val rootNodeOrdering: Boolean = true,
    /** Turning this off leaves the transposition table to the main search alone. See [Search.quiescence]. */
    val quiescenceTable: Boolean = true,
    /**
     * Turning this off has the quiescence search stand on the evaluation alone, where with it the score the table
     * holds stands in for the evaluation wherever its bound says it is the better guess, as it does for the pruning of
     * the main search. See [Search.quiescence].
     */
    val quiescenceTableScore: Boolean = true,
    /**
     * Turning this off searches every capture the quiescence search generates, however far short of alpha the position
     * stands even with what the capture takes. See [Search.quiescenceFutilityBase].
     */
    val quiescenceFutility: Boolean = true,
    /**
     * Turning this off takes the evaluation as it comes, without what the search has learnt about the pawn structure
     * added to it. See [CorrectionHistory].
     */
    val correctionHistory: Boolean = true,
    /**
     * Turning this off has every node work its evaluation out afresh, where with it a node whose position the table
     * holds reads the evaluation written there instead. The search is the same search either way; what it saves is the
     * asking of the network. See [Search.rawEvaluation].
     */
    val tableEval: Boolean = true,
    /**
     * Turning this off asks the network of every position to be evaluated, where with it each thread keeps the last
     * evaluations it made and reads them back. The search is the same search either way. See [EvaluationCache].
     */
    val evaluationCache: Boolean = true,
    /**
     * Turning this off has the pruning judge a node by its evaluation alone, where with it the score the table holds
     * for the position stands in for the evaluation wherever its bound says it is the better guess. See
     * [Search.refined].
     */
    val tableScoreEval: Boolean = true,
    /**
     * Turning this off lets the table hand a node its score outright however near the fifty move rule the node is,
     * where with it no score is taken from the table from [Tuning.TABLE_CUTOFF_MAX_CLOCK] on. See
     * [Search.nearFiftyMoves].
     */
    val tableCutoffClockGuard: Boolean = true,
    /**
     * Turning this off keeps an entry's move along with the rest of it when a store for its position is refused, where
     * with it a cutoff move found since is written over it. See [TranspositionTable.store].
     */
    val tableFreshMoves: Boolean = true,
    /**
     * Turning this off files what the search learns about the evaluation under the pawns alone, where with it the
     * pieces each side has besides its pawns get a table each as well. See [CorrectionHistory].
     */
    val nonPawnCorrection: Boolean = true,
    /**
     * Turning this off leaves out the table that files what the search learns about the evaluation under the move just
     * played. See [CorrectionHistory].
     */
    val continuationCorrection: Boolean = true,
    /**
     * Turning this off leaves out the table that files what the search learns about the evaluation under the knights,
     * the bishops and the kings of both colours. See [CorrectionHistory] and [no.bjerkholt.frode.holt.core.MinorKey].
     */
    val minorCorrection: Boolean = true,
    /**
     * Turning this off leaves out the table that files what the search learns about the evaluation under the move just
     * played together with the move before it, the side to move's own. See [CorrectionHistory].
     */
    val continuation2Correction: Boolean = true,
    /**
     * Turning this off leaves the moves the quiescence search plays out of what the corrections by the moves played go
     * by: a capture played there is not written down, so a position two or more captures into the quiescence search is
     * corrected by whatever move some earlier node of the main search last played at that ply, a move from another
     * line altogether. See [Search.quiescence].
     */
    val quiescenceContext: Boolean = true,
    /**
     * Turning this off generates and scores every move of a node before the first is tried, where with it the table's
     * move goes out first and the list is generated only if a second move is wanted. Nearly the same search: the quiet
     * moves are then scored by the history as it stood before the table's move was searched. See [MovePicker].
     */
    val stagedPicker: Boolean = true,
    /**
     * Turning this off generates the rest of a node's moves at once, and puts every capture to the exchange, as soon
     * as a second move is wanted. With it the captures are generated alone and each is put to the exchange as it comes
     * up, and the quiet moves are generated only once the captures and the killers are through, and scored by the
     * history as it stands then. Nothing without [stagedPicker]. See [MovePicker].
     */
    val lateGeneration: Boolean = true,
    /**
     * Turning this off orders a promotion to a rook or a bishop with the captures, by what it takes and its exchange,
     * and searches it in the quiescence search like any other. With it, the move goes with the losing captures, and
     * the quiescence search and ProbCut leave it out. See [MovePicker].
     */
    val slightPromotionsLast: Boolean = true,
    /**
     * Turning this off waits for the third occurrence of a position, as the rules do, before a line that repeats is
     * called a draw. See [Chess.repeats].
     */
    val twofoldDraws: Boolean = true,
    /**
     * Turning this off leaves a draw the side to move could bring about by repeating to be found among its moves,
     * where with it a node below a draw is raised to one before it searches. Only with [twofoldDraws]. See
     * [Search.drawInReach].
     */
    val upcomingRepetition: Boolean = true,
    /**
     * Turning this off looks for a repetition behind the last null move as well: a board that comes back only by way
     * of a pass is then a draw, which no game can reach. See [Chess.repeats].
     */
    val repetitionStopsAtNull: Boolean = true,
    /**
     * Turning this off reduces a late move by the same amount whatever kind of node it is played from. See
     * [Search.searchChild] and [Search.reductionFor].
     */
    val nodeKindReductions: Boolean = true,
    /**
     * Turning this off searches every capture to the depth its node was asked for, however late it comes, where with
     * it a late capture is reduced as a late quiet move is, a ply less. See [Search.reductionFor].
     */
    val captureReductions: Boolean = true,
    /**
     * Turning this off reduces a killer like any other late quiet move, rather than a ply less. See
     * [Search.reductionFor].
     */
    val killerReductions: Boolean = true,
    /**
     * Turning this off ends the iterations on any mate, the one against the side to move included. With it a mate
     * against is searched on to the limits, since a deeper search may still find the way out the pruning hid from a
     * shallow one. See [RootSearch].
     */
    val searchOnWhenMated: Boolean = true,
    /**
     * Turning this off keeps the root's evaluation on the improving stack as the network gives it, where every node
     * below keeps its own with the correction added: the nodes two plies down then measure a corrected number against
     * an uncorrected one. See [Search.correctedRootEvaluation].
     */
    val rootEvalCorrected: Boolean = true,
    /**
     * Turning this off searches a reduced move that beat alpha again at its full depth and no further, where with it
     * one that beat alpha by a clear margin is searched a ply deeper. See [Search.searchChild].
     */
    val deeperResearch: Boolean = true,
    /** Turning this off searches a node the table has no move for as deep as any other. See [Search.alphaBeta]. */
    val iterativeReductions: Boolean = true,
)
