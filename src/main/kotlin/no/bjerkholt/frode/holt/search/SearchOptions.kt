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
    /** Turning this off stops the search asking whether a move stands alone, which is how the asking was measured. */
    val singular: Boolean = true,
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
     * so this one is not the only way to the cutoff.
     *
     * On since October 2026, when it won an SPRT match against the search without it, +13.6 Elo with an error of 10.5
     * over 1,662 games. On Win At Chess to depth 10 it takes eight percent off the nodes and finds three answers of
     * three hundred more. The eighteen percent more nodes and three answers fewer measured before then were not of
     * this: the ply taken off was written as the cutoff was, -1, and every move to be searched shallower ended its
     * node instead. See [Search.extensionFor] and [Extension].
     */
    val negativeExtension: Boolean = true,
    /**
     * Turning this off gives up the shallow look at the captures described on [Search.probCut].
     *
     * It was off until November 2026, and not because it did not work but because it did not pay. Tried as a
     * replacement for [multiCut] with the evaluation written by hand, over node budgets, it came to 367 of the 545
     * positions in the three suites where the shortcut it was to replace comes to 382; ProbCut rests on a shallow
     * score predicting a deep one to within a margin, and an evaluation of piece squares and a little mobility
     * predicts poorly. Beside multi-cut with the network it took seven percent off the nodes on Win At Chess to depth
     * 10, but it still worked an evaluation out afresh rather than take the node's own and never wrote what it found
     * into the table. Both were put right when it was turned on, in Stockfish's shape, at [Search.probCutBeta] and to
     * [Search.probCutDepth], though from depth five rather than its three. Win At Chess still finds fewer answers with
     * it, 266 of 300 at 100,000 nodes a position against 275 and 283 against 286 at 400,000; games are to say whether
     * the nodes it saves elsewhere pay for that.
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
    val lateMovePruning: Boolean = true,
    /**
     * Turning this off searches every quiet move, however far short of alpha the evaluation leaves it. See
     * [Search.futilityValue].
     */
    val futilityPruning: Boolean = true,
    /**
     * Turning this off judges a quiet move's futility by the three fixed margins of the plies left and its exchange by
     * the plies left, as it was until November 2026, in place of the depth the move is searched to once its reduction
     * is taken off. See [Search.reducedFutilityFloor].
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
     * quiet move did they are held against. See [Search.rewardCutoff].
     */
    val captureCutoffMalus: Boolean = true,
    /**
     * Turning this off teaches the quiet tables nothing where a node fails low, where otherwise the quiet move that
     * led to it is credited for the side that played it. See [Search.rewardParentOfFailLow].
     */
    val failLowBonus: Boolean = true,
    /**
     * Turning this off teaches the quiet tables nothing where the transposition table cuts a node off, where otherwise
     * a quiet table move is credited and the quiet move that led to the node, if it came early, held against. See
     * [Search.learnFromTableCutoff].
     */
    val tableCutoffLearning: Boolean = true,
    /**
     * Turning this off leaves the quiet tables untaught by how the evaluation moved across the quiet move that led to
     * a node, where otherwise that move is credited or held against for the side that played it by how far the
     * evaluation fell or rose for that side. See [Search.learnFromEvalDifference].
     */
    val evalDifferenceHistory: Boolean = true,
    /** Turning this off searches every move however much its exchange gives away. See [Search.givesTooMuchAway]. */
    val seePruning: Boolean = true,
    /**
     * Turning this off keeps the late move, futility and SEE pruning out of positions where the side to move has
     * nothing but its king and pawns, as it was until November 2026. See [Search.quietPruningAllowed].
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
     * re-search is cut short, as until November 2026. With it, a move that came out ahead of the old best at the
     * greater depth is kept whatever the old score was. See [TimePolicy.worthKeeping] and [RootSearch.aspirate].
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
     * Turning this off has the pruning judge a node by its evaluation alone, where with it the score the table holds
     * for the position stands in for the evaluation wherever its bound says it is the better guess. See
     * [Search.refined].
     */
    val tableScoreEval: Boolean = true,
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
     * by, as they were until November 2026: a capture played there was never written down, so a position two or more
     * captures into the quiescence search was corrected by whatever move some earlier node of the main search had last
     * played at that ply, a move from another line altogether. See [Search.quiescence].
     */
    val quiescenceContext: Boolean = true,
    /**
     * Turning this off generates and scores every move of a node before the first is tried, where with it the table's
     * move goes out first and the list is generated only if a second move is wanted. Nearly the same search: the quiet
     * moves are then scored by the history as it stood before the table's move was searched. See [MovePicker].
     */
    val stagedPicker: Boolean = true,
    /**
     * Turning this off waits for the third occurrence of a position, as the rules do, before a line that repeats is
     * called a draw. See [Chess.repeats].
     */
    val twofoldDraws: Boolean = true,
    /**
     * Turning this off looks for a repetition behind the last null move as well, as until December 2026: a board that
     * comes back only by way of a pass was a draw, which no game can reach. See [Chess.repeats].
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
     * Turning this off ends the iterations on any mate, as until December 2026, the one against the side to move
     * included. With it a mate against is searched on to the limits, since a deeper search may still find the way out
     * the pruning hid from a shallow one. See [RootSearch].
     */
    val searchOnWhenMated: Boolean = true,
    /**
     * Turning this off keeps the root's evaluation on the improving stack as the network gives it, as until December
     * 2026, where every node below keeps its own with the correction added: the nodes two plies down then measured a
     * corrected number against an uncorrected one. See [Search.correctedRootEvaluation].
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
