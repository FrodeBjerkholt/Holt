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

import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.PieceValues

/**
 * A number a tuning run may set: what it is called on the command line, what it is unless set, the range the run may
 * try, and the [value] the engine plays with, which is the default unless the command line set another.
 */
data class Tunable(val name: String, val default: Int, val min: Int, val max: Int, val value: Int = default) {

    /**
     * The line `tune` prints for it: the name, the value the engine plays with, and the range. The value in force and
     * not the default, so that a driver asking an engine started with a value is told what it plays with.
     */
    override fun toString(): String = "$name $value $min $max"
}

/**
 * The numbers the search runs on that a tuning run may set, read once when the engine starts from the system
 * properties `holt.tune.<Name>`, and otherwise the values written here, which are the engine's.
 *
 * Each is a `static final` field of this object, which the virtual machine folds into the compiled code as it folds a
 * constant once the class is loaded, so the search reads them at no cost. A value that could change while the engine
 * runs would have to be read from memory at every node, which is the percent or two CLAUDE.md warns of, and that is
 * why they are set on the command line and not with `setoption`: an SPSA run starts the engines afresh for every game
 * it plays, so a property is all it needs. `tune` on the protocol lists them with their ranges for the driver.
 *
 * The set is the twenty four the SPSA run of October 2026 tuned, with the correction history's curve, the time
 * management's shares and a few depths beside them. The second run, of November 2026, over 20,000 pairs of games at
 * 8+0.08, tuned twenty one of them again together with the margins added since. The third, later in November 2026,
 * over as many pairs, tuned thirty nine together, the history's new occasions to learn, the pawn history and the
 * correction tables' weights among them, and moved thirty two; the values written here are its. Where the search has a
 * flag for a technique and a number for it, the flag stays on [SearchOptions] and the number is here; the options that
 * carry a number of their own, [SearchOptions.singularMargin] among them, take it from here as their default.
 */
object Tuning {

    /** Every number a run may set, in the order they are declared, for `tune` to list. */
    private val registry = mutableListOf<Tunable>()

    val all: List<Tunable>
        get() = registry

    // The null move: its reduction, and how far above beta it is tried from. See
    // Search.nullMoveCutoff.
    val NULL_MOVE_REDUCTION = tunable("NullMoveReduction", 2, 1, 5)
    val NULL_MOVE_DEPTH_DIVISOR = tunable("NullMoveDepthDivisor", 3, 2, 8)
    val NULL_MOVE_MIN_DEPTH = Depth(tunable("NullMoveMinDepth", 3, 1, 5))

    // Reverse futility. See Search.reverseFutilityCut.
    val REVERSE_FUTILITY_MARGIN = tunable("ReverseFutilityMargin", 118, 50, 200)
    val REVERSE_FUTILITY_MAX_DEPTH = Depth(tunable("ReverseFutilityMaxDepth", 6, 3, 12))

    // Late move pruning. See Search.lateMoveLimit.
    val LATE_MOVE_PRUNING_BASE = tunable("LateMovePruningBase", 3, 1, 8)
    val LATE_MOVE_PRUNING_MAX_DEPTH = Depth(tunable("LateMovePruningMaxDepth", 5, 3, 10))

    // Futility, a margin for each ply left, where a quiet move is judged by the plies left. See
    // Search.futilityValue.
    val FUTILITY_MARGIN_1 = tunable("FutilityMargin1", 189, 80, 400)
    val FUTILITY_MARGIN_2 = tunable("FutilityMargin2", 311, 150, 600)
    val FUTILITY_MARGIN_3 = tunable("FutilityMargin3", 512, 250, 900)
    // The most plies left a node may have and still pass quiet moves over for their hopes: at most
    // three, since there is a margin for each ply and no more. See Search.futilityValue.
    val FUTILITY_MAX_DEPTH = Depth(tunable("FutilityMaxDepth", 3, 1, 3))

    // Futility where a quiet move is judged by the depth it is searched to once reduced: a margin,
    // more for every ply of that depth, more again where the evaluation already stands above
    // alpha, and how deep it reaches. See Search.reducedFutilityFloor.
    val REDUCED_FUTILITY_BASE = tunable("ReducedFutilityBase", 105, 0, 400)
    val REDUCED_FUTILITY_PER_PLY = tunable("ReducedFutilityPerPly", 118, 50, 300)
    val REDUCED_FUTILITY_ABOVE_ALPHA = tunable("ReducedFutilityAboveAlpha", 56, 0, 200)
    val REDUCED_FUTILITY_MAX_DEPTH = Depth(tunable("ReducedFutilityMaxDepth", 8, 3, 12))

    // Futility for the captures, with what the capture takes added. See
    // Search.captureFutilityValue.
    val CAPTURE_FUTILITY_BASE = tunable("CaptureFutilityBase", 210, 50, 500)
    val CAPTURE_FUTILITY_PER_PLY = tunable("CaptureFutilityPerPly", 259, 100, 500)
    val CAPTURE_FUTILITY_MAX_DEPTH = Depth(tunable("CaptureFutilityMaxDepth", 6, 2, 10))

    // Futility in the quiescence search, before what a capture takes. See
    // Search.quiescenceFutilityBase.
    val QUIESCENCE_FUTILITY_MARGIN = tunable("QuiescenceFutilityMargin", 335, 100, 700)

    // SEE pruning. See Search.givesTooMuchAway.
    val SEE_CAPTURE_MARGIN = tunable("SeeCaptureMargin", 101, 40, 200)
    val SEE_QUIET_MARGIN = tunable("SeeQuietMargin", 18, 5, 60)
    val SEE_PRUNING_MAX_DEPTH = Depth(tunable("SeePruningMaxDepth", 6, 3, 10))

    // What the pieces are worth where an exchange is weighed and where the captures are ordered,
    // for the exchange evaluator and the move picker alike. Core keeps the same numbers as its
    // defaults and cannot see this class, so Search and MovePicker hand these down to the
    // evaluators they build. See PieceValues.
    val SEE_PAWN = tunable("SeePawn", 100, 50, 200)
    val SEE_KNIGHT = tunable("SeeKnight", 320, 200, 500)
    val SEE_BISHOP = tunable("SeeBishop", 330, 200, 500)
    val SEE_ROOK = tunable("SeeRook", 500, 300, 800)
    val SEE_QUEEN = tunable("SeeQueen", 900, 600, 1400)
    val PIECE_VALUES = PieceValues(SEE_PAWN, SEE_KNIGHT, SEE_BISHOP, SEE_ROOK, SEE_QUEEN)

    // Late move reductions: the table in hundredths, and what the history takes off. See
    // Search.lateMoveReduction.
    val LMR_BASE_HUNDREDTHS = tunable("LmrBaseHundredths", 73, 30, 150)
    val LMR_DIVISOR_HUNDREDTHS = tunable("LmrDivisorHundredths", 281, 150, 400)
    val HISTORY_PER_PLY = tunable("HistoryPerPly", 18285, 6000, 40000)
    val LATE_MOVE_MIN_DEPTH = Depth(tunable("LateMoveMinDepth", 3, 2, 5))
    val LATE_MOVE_MIN_MOVES = tunable("LateMoveMinMoves", 3, 1, 5)
    val DEEPER_MARGIN = tunable("DeeperMargin", 35, 10, 100)
    val DEEPER_PER_PLY = tunable("DeeperPerPly", 2, 0, 6)

    // Singular and double extensions. See Search.extensionFor.
    val SINGULAR_MIN_DEPTH = Depth(tunable("SingularMinDepth", 6, 4, 10))
    val SINGULAR_TABLE_MARGIN = tunable("SingularTableMargin", 3, 1, 6)
    val SINGULAR_MARGIN = tunable("SingularMargin", 2, 1, 6)
    val SINGULAR_DEPTH_DIVISOR = tunable("SingularDepthDivisor", 2, 1, 3)
    val SINGULAR_DOUBLE_MARGIN = tunable("SingularDoubleMargin", 19, 5, 60)
    val DOUBLE_MIN_DEPTH = Depth(tunable("DoubleMinDepth", 6, 4, 12))
    val DOUBLE_LIMIT = tunable("DoubleLimit", 1, 0, 4)

    // Internal iterative reductions and ProbCut. See Search.depthAfterIterativeReduction and
    // Search.probCut.
    val ITERATIVE_REDUCTION_MIN_DEPTH = Depth(tunable("IterativeReductionMinDepth", 4, 2, 8))
    val PROB_CUT_MARGIN = tunable("ProbCutMargin", 241, 80, 400)
    val PROB_CUT_IMPROVING = tunable("ProbCutImproving", 63, 0, 150)
    val PROB_CUT_MIN_DEPTH = Depth(tunable("ProbCutMinDepth", 5, 2, 8))
    val PROB_CUT_REDUCTION = tunable("ProbCutReduction", 3, 2, 6)
    val PROB_CUT_IMPROVING_REDUCTION = tunable("ProbCutImprovingReduction", 2, 0, 3)

    // The history tables. See HistoryHeuristic.bonusFor and MovePicker.
    val HISTORY_BONUS_PER_PLY = tunable("HistoryBonusPerPly", 340, 100, 800)
    val HISTORY_BONUS_CAP = tunable("HistoryBonusCap", 2550, 800, 6000)
    val CAPTURE_HISTORY_DIVISOR = tunable("CaptureHistoryDivisor", 15, 5, 40)

    // The lesser occasions the quiet tables are taught on, each in percent of what a cutoff at the
    // same depth teaches: the move that led to a node that failed low, from the depth given, and
    // the table's move where the table cuts a node off, with a malus to the move before it where
    // that came among the first few its node searched. Each started where a cutoff counts, and the
    // third tuning run left them within a few percent of it. See Search.rewardParentOfFailLow and
    // Search.learnFromTableCutoff.
    val FAIL_LOW_BONUS_PERCENT = tunable("FailLowBonusPercent", 94, 0, 300)
    val FAIL_LOW_BONUS_MIN_DEPTH = Depth(tunable("FailLowBonusMinDepth", 1, 1, 8))
    val TABLE_CUTOFF_BONUS_PERCENT = tunable("TableCutoffBonusPercent", 103, 0, 300)
    val TABLE_CUTOFF_MALUS_PERCENT = tunable("TableCutoffMalusPercent", 101, 0, 300)
    val TABLE_CUTOFF_MALUS_MOVES = tunable("TableCutoffMalusMoves", 5, 1, 20)

    // What the quiet move that led to a node is taught by how the evaluation moved across it, for
    // the side that played it: the fall in its evaluation, held between the floor and the ceiling,
    // with the offset added, times the scale for the history by from and to square and the pawn
    // scale for the pawn history. Stockfish's numbers are -189 to 194, +60, times 11 and 13; its
    // evaluation is in units of about half Holt's centipawn (a pawn's material is 208 of them), so
    // the floor, the ceiling and the offset here are half its own, and its main history holds
    // scores to 7,183 where Holt's go to 16,384, so the scale is set to move the table as far
    // against the bonus a cutoff gives as Stockfish's moves its own: a level evaluation teaches
    // about what a cutoff four plies deep does. The pawn history was left untaught here for a run
    // to set its scale: on Win At Chess to depth 10 the history by square alone took 12.5
    // percent off the nodes and solved 235, and both tables together, at Stockfish's proportion
    // of 51, took 10.3 percent off and solved 225, against 234 without either. The third tuning
    // run gave it a scale of one, next to nothing, and moved the floor and the ceiling out to
    // -82 and 102. See Search.learnFromEvalDifference.
    val EVAL_DIFFERENCE_FLOOR = tunable("EvalDifferenceFloor", -82, -300, -20)
    val EVAL_DIFFERENCE_CEILING = tunable("EvalDifferenceCeiling", 102, 20, 300)
    val EVAL_DIFFERENCE_OFFSET = tunable("EvalDifferenceOffset", 30, 0, 100)
    val EVAL_DIFFERENCE_SCALE = tunable("EvalDifferenceScale", 43, 0, 100)
    val EVAL_DIFFERENCE_PAWN_SCALE = tunable("EvalDifferencePawnScale", 1, 0, 100)

    // The pawn history: how far a cutoff moves it, and what it is read at where the move picker
    // orders the quiet moves and where the reductions ask about one, each out of
    // PawnHistory.UNIT_WEIGHT. It started at the unit everywhere, counting as the history by from
    // and to square does in both sums, and the third tuning run kept the bonus and the ordering
    // within a point of it and raised its say in the reductions by a sixteenth. See PawnHistory,
    // MovePicker and
    // Search.quietHistory.
    val PAWN_HISTORY_BONUS_SCALE = tunable("PawnHistoryBonusScale", 127, 32, 256)
    val PAWN_HISTORY_ORDER_WEIGHT = tunable("PawnHistoryOrderWeight", 129, 0, 256)
    val PAWN_HISTORY_REDUCTION_WEIGHT = tunable("PawnHistoryReductionWeight", 136, 0, 256)

    // The correction history. See CorrectionHistory. The limit's top is what its table of shorts
    // holds at the grain of 256: 127 times 256 is the last that fits, and a larger limit would
    // wrap a saturated average to the other sign.
    val CORRECTION_LIMIT = tunable("CorrectionLimit", 65, 16, 127)
    val CORRECTION_MAX_WEIGHT = tunable("CorrectionMaxWeight", 128, 32, 256)
    val CORRECTION_WEIGHT_SCALE = tunable("CorrectionWeightScale", 16, 4, 64)
    val CORRECTION_MAX_DIFFERENCE = tunable("CorrectionMaxDifference", 1024, 256, 4096)

    // What each correction table is read at, out of CorrectionHistory.UNIT_WEIGHT. The tables the
    // search had before November 2026 were read at the unit, which is what they were; the minor
    // pieces' table and the one by the last two moves started where Stockfish's weights put them
    // beside its pawn table: 9512 and 7885 against 13806. The third tuning run took a little off
    // each, the pawn table's most, a thirteenth.
    val CORRECTION_PAWN_WEIGHT = tunable("CorrectionPawnWeight", 118, 0, 256)
    val CORRECTION_MINOR_WEIGHT = tunable("CorrectionMinorWeight", 85, 0, 256)
    val CORRECTION_NON_PAWN_WEIGHT = tunable("CorrectionNonPawnWeight", 126, 0, 256)
    val CORRECTION_CONTINUATION_WEIGHT = tunable("CorrectionContinuationWeight", 123, 0, 256)
    val CORRECTION_CONTINUATION_2_WEIGHT = tunable("CorrectionContinuation2Weight", 71, 0, 256)

    // The aspiration window: how far either side of the last score it opens, the depth it is
    // first drawn at, and the width past which the guess has failed and it is opened all the way.
    // See RootSearch.aspirate.
    val ASPIRATION_DELTA = tunable("AspirationDelta", 21, 8, 60)
    val ASPIRATION_MIN_DEPTH = Depth(tunable("AspirationMinDepth", 4, 1, 8))
    val ASPIRATION_MAX_DELTA = tunable("AspirationMaxDelta", 1000, 200, 3000)

    // The plies each pass of the window that fails high takes off the re-search after it. See
    // FailsHigh.
    val FAIL_HIGH_REDUCTION = tunable("FailHighReduction", 1, 0, 3)

    // The clock. See TimePolicy and Limits.
    val STABILITY_PERCENT_0 = tunable("StabilityPercent0", 226, 100, 400)
    val STABILITY_PERCENT_1 = tunable("StabilityPercent1", 123, 60, 250)
    val STABILITY_PERCENT_2 = tunable("StabilityPercent2", 90, 40, 200)
    val STABILITY_PERCENT_3 = tunable("StabilityPercent3", 80, 40, 200)
    val STABILITY_PERCENT_4 = tunable("StabilityPercent4", 75, 40, 200)
    val SCORE_STABILITY_PERCENT_0 = tunable("ScoreStabilityPercent0", 125, 60, 250)
    val SCORE_STABILITY_PERCENT_1 = tunable("ScoreStabilityPercent1", 115, 60, 250)
    val SCORE_STABILITY_PERCENT_2 = tunable("ScoreStabilityPercent2", 100, 50, 200)
    val SCORE_STABILITY_PERCENT_3 = tunable("ScoreStabilityPercent3", 94, 50, 200)
    val SCORE_STABILITY_PERCENT_4 = tunable("ScoreStabilityPercent4", 88, 40, 200)
    val SCORE_STABILITY_MARGIN = tunable("ScoreStabilityMargin", 17, 5, 50)
    val EFFORT_BASE = tunable("EffortBase", 1500, 1000, 2500)
    val EFFORT_SLOPE = tunable("EffortSlope", 146, 60, 250)
    // The depth from which the shares of the nodes say anything about the effort.
    val EFFORT_MIN_DEPTH = Depth(tunable("EffortMinDepth", 7, 3, 12))

    // The transposition table: the plies of depth an entry is reckoned to lose for every search it
    // has sat through unused, when a slot is chosen to write over. See TranspositionTable.
    val AGE_PENALTY = tunable("AgePenalty", 8, 0, 32)

    // The endgame tables: how many plies deeper than asked their result is written into the table.
    // See Search.tablebaseCutoff.
    val TABLEBASE_DEPTH_BONUS = tunable("TablebaseDepthBonus", 6, 0, 20)
    val EXPECTED_MOVES = tunable("ExpectedMoves", 29, 15, 60)
    val SOFT_PERCENT = tunable("SoftPercent", 68, 30, 100)
    val HARD_SHARES = tunable("HardShares", 3, 2, 6)

    /** Writes [name] down for `tune` and answers what it is set to. */
    private fun tunable(name: String, default: Int, min: Int, max: Int): Int =
        read(name, default, min, max).also { registry.add(it) }.value

    /** [name] with [default], [min] and [max], and the value it plays with, as [valueOf] reads it. */
    internal fun read(name: String, default: Int, min: Int, max: Int): Tunable =
        Tunable(name, default, min, max, valueOf(name, default, min, max))

    /**
     * What [name] is set to on the command line, or [default] where it is not. A value that does not read as a number
     * from [min] to [max] stops the engine rather than being passed over: a run that went on with the default would
     * measure the engine as it is while seeming to measure it with the value.
     */
    internal fun valueOf(name: String, default: Int, min: Int, max: Int): Int {
        val property = PREFIX + name
        val given = System.getProperty(property) ?: return default
        val value = given.toIntOrNull()

        require(value != null && value in min..max) { "$property must be a number from $min to $max, not $given" }

        return value
    }

    /** What every property is called before the name: `-Dholt.tune.NullMoveReduction=3`. */
    const val PREFIX = "holt.tune."
}
