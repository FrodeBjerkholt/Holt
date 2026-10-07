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
package no.bjerkholt.frode.holt

/**
 * The search techniques that can each be turned off, and the numbers some of them run on, held together so that they
 * can be handed round as one thing.
 *
 * Every technique has a flag on [Search] and a switch word on `RunSuite` that gives the search before it back, which
 * is how a technique is measured against its absence. The list is long, and a runner that only passes it on to the
 * search it builds would otherwise have to write it out in full at each step of the way. The defaults here are the
 * engine's: a [SearchOptions] with nothing changed is the search as it plays. A run that wants a technique off says so
 * with [copy], and what each field means is said where [Search] takes it.
 */
data class SearchOptions(
    val singular: Boolean = true,
    val multiCut: Boolean = true,
    val singularMargin: Int = Search.SINGULAR_MARGIN,
    val singularDepthDivisor: Int = Search.SINGULAR_DEPTH_DIVISOR,
    val probCut: Boolean = false,
    val probCutMargin: Int = Search.PROB_CUT_MARGIN,
    val aspiration: Boolean = true,
    val aspirationDelta: Int = Search.ASPIRATION_DELTA,
    /** Whether the search is to score the root moves nearly as good as the best exactly. See [Search.nearBest]. */
    val nearBest: Boolean = false,
    val checkExtension: Boolean = true,
    val reverseFutility: Boolean = true,
    val lateMovePruning: Boolean = true,
    val futilityPruning: Boolean = true,
    val continuationHistory: Boolean = true,
    val historyReductions: Boolean = true,
    val linearHistory: Boolean = true,
    val captureHistory: Boolean = true,
    val captureCutoffMalus: Boolean = true,
    val seePruning: Boolean = true,
    val trackImproving: Boolean = true,
    val improvingReductions: Boolean = true,
    val quiescenceTable: Boolean = true,
    val correctionHistory: Boolean = true,
    val tableEval: Boolean = true,
    val tableScoreEval: Boolean = true,
    val nonPawnCorrection: Boolean = true,
    val continuationCorrection: Boolean = true,
    val doubleExtension: Boolean = true,
    val negativeExtension: Boolean = false,
    val mergedEndings: Boolean = true,
    val stagedPicker: Boolean = true,
    val twofoldDraws: Boolean = true,
    val nodeKindReductions: Boolean = true,
    val captureReductions: Boolean = true,
    val killerReductions: Boolean = true,
    val deeperResearch: Boolean = true,
    val iterativeReductions: Boolean = true,
    val effortTiming: Boolean = true,
    val scoreStabilityTiming: Boolean = true,
    val partialIterations: Boolean = true,
    val oneMoveShortcut: Boolean = true,
) {

    /**
     * A search of [board] with these options, run as thread number [thread] of [threads] over the shared [table].
     *
     * Everything else a [Search] is built from is left at what the engine plays with.
     */
    fun searchOn(
        board: Chess,
        evaluators: Evaluators,
        table: TranspositionTable,
        thread: Int,
        threads: Int,
        tablebases: Tablebases?,
    ): Search =
        Search(
            board,
            evaluators,
            table,
            singular = singular,
            multiCut = multiCut,
            singularMargin = singularMargin,
            singularDepthDivisor = singularDepthDivisor,
            probCut = probCut,
            probCutMargin = probCutMargin,
            aspiration = aspiration,
            aspirationDelta = aspirationDelta,
            nearBest = nearBest,
            thread = thread,
            threads = threads,
            tablebases = tablebases,
            checkExtension = checkExtension,
            reverseFutility = reverseFutility,
            lateMovePruning = lateMovePruning,
            futilityPruning = futilityPruning,
            continuationHistory = continuationHistory,
            historyReductions = historyReductions,
            linearHistory = linearHistory,
            captureHistory = captureHistory,
            captureCutoffMalus = captureCutoffMalus,
            seePruning = seePruning,
            trackImproving = trackImproving,
            improvingReductions = improvingReductions,
            quiescenceTable = quiescenceTable,
            correctionHistory = correctionHistory,
            tableEval = tableEval,
            tableScoreEval = tableScoreEval,
            doubleExtension = doubleExtension,
            negativeExtension = negativeExtension,
            nonPawnCorrection = nonPawnCorrection,
            mergedEndings = mergedEndings,
            continuationCorrection = continuationCorrection,
            stagedPicker = stagedPicker,
            twofoldDraws = twofoldDraws,
            nodeKindReductions = nodeKindReductions,
            captureReductions = captureReductions,
            killerReductions = killerReductions,
            deeperResearch = deeperResearch,
            iterativeReductions = iterativeReductions,
            effortTiming = effortTiming,
            scoreStabilityTiming = scoreStabilityTiming,
            partialIterations = partialIterations,
            oneMoveShortcut = oneMoveShortcut,
        )
}
