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
@file:JvmName("RunSuite")

package no.bjerkholt.frode.holt

import java.io.File
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

/** How one record went: what it asked for, what the search answered, and what the answer cost. */
data class SuiteEntry(
    val id: String,
    val wanted: String,
    val played: Move,
    val solved: Boolean,
    val depth: Depth,
    val nodes: Long,
    val millis: Long,
    /** What the move played was worth, on a record that scores its moves rather than counting them. */
    val points: Int = 0,
    /** The most the record had to give, or zero on a record that does not score its moves at all. */
    val available: Int = 0,
    /** Positions looked up in the tablebases on the way to the move. */
    val tablebaseHits: Long = 0,
    /**
     * Nodes the search had visited when its best move became one that solves the record and stayed one through every
     * iteration after, or nought where that never happened. See [SuiteResult.solutionNodes].
     */
    val solvedAtNodes: Long = 0,
) {

    /** Whether this record scores what was played rather than only saying whether it was right. */
    val scored: Boolean
        get() = available > 0

    /**
     * What the record calls the theme it belongs to.
     *
     * Two ways of writing it are understood. The Strategic Test Suite and Win At Chess put a number after a full stop,
     * `STS(v1.0) Undermine.001`, and the theme is what comes before it. ERET puts the number first and the theme after
     * a dash, `ERET 004 - Endspiel`, and one of its themes has a full stop of its own, `Pos. Opfer`, which is why the
     * dash is looked for first.
     *
     * A suite that groups its positions this way is saying something a single rate cannot: not how strong the engine
     * is but what it is weak at. A suite that does neither simply ends up with one theme to a position.
     */
    val theme: String
        get() = (if (" - " in id) id.substringAfter(" - ") else id.substringBeforeLast('.', id)).ifEmpty { id }

    override fun toString(): String =
        "${if (solved) "ok" else "--"}  ${id.padEnd(ID_WIDTH)} ${wanted.padEnd(WANTED_WIDTH)} " +
            "played ${played.toString().padEnd(6)} ${if (scored) "$points/$available".padStart(6) else "".padStart(6)} " +
            "found ${(if (solvedAtNodes > 0) solvedAtNodes.toString() else "-").padStart(11)} " +
            "depth ${depth.toString().padStart(3)} " +
            "${nodes.toString().padStart(11)} nodes ${millis.toString().padStart(6)} ms"

    companion object {
        private const val ID_WIDTH = 34
        private const val WANTED_WIDTH = 20
    }
}

/** How the positions of one theme went, for a suite that groups them. */
data class ThemeResult(val theme: String, val points: Int, val available: Int, val solved: Int, val total: Int) {

    /**
     * Points won out of points offered where the records score their moves, and solved out of asked where they do not,
     * which is what the themes are worth ranking by.
     */
    val rate: Double
        get() =
            when {
                available > 0 -> 100.0 * points / available
                total > 0 -> 100.0 * solved / total
                else -> 0.0
            }

    override fun toString(): String =
        if (available > 0) {
            "    ${theme.padEnd(THEME_WIDTH)} ${"%5.1f".format(Locale.ROOT, rate)}%  " +
                "${points.toString().padStart(5)} of ${available.toString().padStart(5)}  " +
                "best move in ${solved.toString().padStart(4)} of ${total.toString().padStart(4)}"
        } else {
            "    ${theme.padEnd(THEME_WIDTH)} ${"%5.1f".format(Locale.ROOT, rate)}%  " +
                "solved ${solved.toString().padStart(4)} of ${total.toString().padStart(4)}"
        }

    private companion object {
        /**
         * Wide enough for the longest theme the Strategic Test Suite names, which runs to four words and two slashes.
         */
        const val THEME_WIDTH = 54
    }
}

/** How a whole suite went at the resources it was given. */
data class SuiteResult(
    val entries: List<SuiteEntry>,
    val skipped: Int,
    val millisPerPosition: Long,
    val nodesPerPosition: Long = Long.MAX_VALUE,
    val threads: Int = 1,
) {

    val solved: Int
        get() = entries.count { it.solved }

    val total: Int
        get() = entries.size

    /** Solved out of asked, as a percentage, which is the number a suite exists to produce. */
    val rate: Double
        get() = if (total == 0) 0.0 else 100.0 * solved / total

    val nodes: Long
        get() = entries.sumOf { it.nodes }

    val millis: Long
        get() = entries.sumOf { it.millis }

    /** Whether the records scored what was played rather than only counting what was right. */
    val scored: Boolean
        get() = entries.any { it.scored }

    /**
     * How long the answers took, as the geometric mean of the nodes each position needed: the nodes at which its
     * answer was found and kept, or everything it was given where it never was.
     *
     * A count of positions solved moves in whole positions, and only at the edge of the budget, so a change that finds
     * twenty answers twice as fast and loses none does not show in it at all. This moves with every one of them. It is
     * how ERET is meant to be scored, by how long each answer took rather than whether it came in time, with nodes
     * standing in for seconds so that a run means the same on any machine. Lower is better.
     */
    val solutionNodes: Double
        get() =
            if (entries.isEmpty()) 0.0
            else {
                10.0.pow(
                    entries
                        .map {
                            log10(
                                (if (it.solvedAtNodes > 0) it.solvedAtNodes else it.nodes).coerceAtLeast(1).toDouble()
                            )
                        }
                        .average()
                )
            }

    /** What the answers were worth in all, on a suite that scores them. */
    val points: Int
        get() = entries.sumOf { it.points }

    /** The most those records had to give. */
    val available: Int
        get() = entries.sumOf { it.available }

    /** Points won out of points offered, which is the number a scored suite exists to produce. */
    val score: Double
        get() = if (available == 0) 0.0 else 100.0 * points / available

    /**
     * What the STS-Rating project's regression makes of this score, in Elo.
     *
     * Their tool fits a straight line through the scores of engines whose ratings are already known and reads new
     * engines off it. The line is `44.523 * percent - 242.85`, taken from `sts_rating.py` at
     * github.com/fsmosca/STS-Rating.
     *
     * Read it knowing what it is. A regression is only as good as the conditions it was fitted under, and theirs is a
     * clock: every engine in the fit was given the same time a position, on one machine. A run budgeted in nodes is
     * not on that line at all, and a generous budget will read high by however much the budget was generous by.
     * Neither is the line meaningful far outside the range of engines it was fitted to. It is offered because it is
     * what the suite is known for, and because a number nobody can reproduce the conditions of is better written down
     * with its conditions than quietly left out.
     */
    fun rating(): Double = RATING_SLOPE * score + RATING_INTERCEPT

    /**
     * How each theme went, worst first.
     *
     * The order is the point of it. A scored suite is grouped by the idea each position is testing, so what it has to
     * say is not a single number but which ideas the engine does not have, and reading that off a list sorted by name
     * means reading all of it.
     */
    fun themes(): List<ThemeResult> =
        entries
            .groupBy { it.theme }
            .map { (theme, of) ->
                ThemeResult(theme, of.sumOf { it.points }, of.sumOf { it.available }, of.count { it.solved }, of.size)
            }
            .sortedBy { it.rate }

    /**
     * What each position was given, which is the half of a rate that makes it mean anything.
     *
     * A count of nodes is the one worth quoting: it is the same amount of work wherever it is run, so two machines
     * asking the same question of the same engine get the same answer back. A clock is not, and a rate bought with one
     * says as much about the machine as about the engine.
     *
     * More than one thread costs the run its reproducibility whichever way the budget is written, since what the
     * threads find depends on the order they reach the table in. It is named here so that a rate nobody can reproduce
     * exactly is not mistaken for one they can.
     */
    fun budget(): String =
        listOfNotNull(
                if (nodesPerPosition < Long.MAX_VALUE) "$nodesPerPosition nodes" else null,
                if (millisPerPosition < Long.MAX_VALUE) "$millisPerPosition ms" else null,
            )
            .joinToString(" and ")
            .ifEmpty { "no limit" }
            .let { if (threads == 1) "$it a position" else "$it a position on each of $threads threads" }

    /** The one line worth reading: how many were answered, at what cost. */
    fun summary(): String {
        val skippedNote = if (skipped == 0) "" else ", $skipped record(s) asked for nothing and were left out"

        // A scored suite leads with its score, since that is what it was written to measure, and
        // then says how many positions were answered outright anyway. The two say different
        // things: a run that scores well while finding few best moves is playing reasonable second
        // choices rather than good moves, which is worth knowing and is the whole reason a suite
        // scores its moves instead of counting them.
        val found =
            if (!scored) "solved "
            else "scored $points of $available (${"%.1f".format(Locale.ROOT, score)}%), best move in "

        // Written one fixed way rather than the machine's, so two runs can be read side by side.
        return "${found}$solved of $total (${"%.1f".format(Locale.ROOT, rate)}%) at ${budget()}, " +
            "${"%.1f".format(Locale.ROOT, millis / 1000.0)} s and $nodes nodes in all, answers found at a geometric " +
            "mean of ${"%.0f".format(Locale.ROOT, solutionNodes)} nodes$skippedNote"
    }

    companion object {
        /** The slope of the STS-Rating regression. See [rating]. */
        const val RATING_SLOPE = 44.523

        /** Where that regression crosses zero. See [rating]. */
        const val RATING_INTERCEPT = -242.85
    }

    /** Every record, then how each theme went where there is more than one of them, and then the summary. */
    fun report(): String {
        val themes = themes()
        val breakdown =
            if (themes.size < 2 || themes.size == total) listOf() else listOf("") + themes.map { it.toString() }

        return (entries.map { it.toString() } + breakdown + listOf("", summary())).joinToString(System.lineSeparator())
    }
}

/**
 * A suite of EPD records to search, one position at a time, counting how many the engine answers the way the record
 * says it should.
 *
 * A record names its answer with `bm`, the move to find, or with `am`, the move to keep away from. Either may name
 * more than one, written apart or with commas between them, and a record naming neither is not a test and is left out
 * of the count.
 *
 * What the rate means depends entirely on what the search was given, so [SuiteResult] carries the budget alongside the
 * score. A percentage quoted without one says nothing.
 *
 * Give that budget in nodes rather than milliseconds wherever the number is going to be compared with another. A node
 * is the same amount of work on any machine and at any load, so a node limited run of a suite is a fact about the
 * engine; a time limited one is a fact about the afternoon it was run on, and will not reproduce.
 */
class Suite(val records: List<EPD>) {

    /**
     * Searches every record and reports how it went, handing each [SuiteEntry] to [onEntry] as it finishes, since a
     * suite takes long enough that a caller will want to watch.
     *
     * Each position is given its own search and an emptied table. Sharing either would let one position be answered
     * partly out of what the one before it left behind, which is not what the record is asking.
     */
    fun run(
        millisPerPosition: Long = DEFAULT_MILLIS,
        depth: Depth = Search.MAX_DEPTH,
        nodes: Long = Long.MAX_VALUE,
        table: TranspositionTable = TranspositionTable(),
        evaluators: Evaluators = Evaluators.DEFAULT,
        singular: Boolean = true,
        multiCut: Boolean = true,
        singularMargin: Int = Search.SINGULAR_MARGIN,
        singularDepthDivisor: Int = Search.SINGULAR_DEPTH_DIVISOR,
        probCut: Boolean = false,
        probCutMargin: Int = Search.PROB_CUT_MARGIN,
        aspiration: Boolean = true,
        aspirationDelta: Int = Search.ASPIRATION_DELTA,
        /** Whether the search is to score the root moves nearly as good as the best exactly. See [Search.nearBest]. */
        nearBest: Boolean = false,
        threads: Int = 1,
        tablebases: Tablebases? = null,
        checkExtension: Boolean = true,
        reverseFutility: Boolean = true,
        lateMovePruning: Boolean = true,
        futilityPruning: Boolean = true,
        continuationHistory: Boolean = true,
        historyReductions: Boolean = true,
        linearHistory: Boolean = true,
        captureHistory: Boolean = true,
        captureCutoffMalus: Boolean = true,
        seePruning: Boolean = true,
        trackImproving: Boolean = true,
        improvingReductions: Boolean = true,
        quiescenceTable: Boolean = true,
        correctionHistory: Boolean = true,
        tableEval: Boolean = true,
        tableScoreEval: Boolean = true,
        nonPawnCorrection: Boolean = true,
        continuationCorrection: Boolean = true,
        doubleExtension: Boolean = true,
        negativeExtension: Boolean = false,
        mergedEndings: Boolean = true,
        stagedPicker: Boolean = true,
        twofoldDraws: Boolean = true,
        nodeKindReductions: Boolean = true,
        captureReductions: Boolean = true,
        killerReductions: Boolean = true,
        deeperResearch: Boolean = true,
        iterativeReductions: Boolean = true,
        effortTiming: Boolean = true,
        scoreStabilityTiming: Boolean = true,
        partialIterations: Boolean = true,
        oneMoveShortcut: Boolean = true,
        onEntry: (SuiteEntry) -> Unit = {},
    ): SuiteResult {
        val entries = mutableListOf<SuiteEntry>()
        var skipped = 0

        for (record in records) {
            val position = DefaultChess()
            position.load(record)

            val wanted = movesFor(record, EPD.BEST_MOVE, position)
            val avoided = movesFor(record, EPD.AVOID_MOVE, position)
            val scores = scoresFor(record, position)

            if (wanted.isEmpty() && avoided.isEmpty() && scores.isEmpty()) {
                skipped++
                continue
            }

            table.clear()

            val available = scores.values.maxOrNull() ?: 0

            // Where the moves are scored, having answered the position means having found a move
            // worth as much as any of them, which is not always the one written as the best: two
            // of the Strategic Test Suite's positions name a pair of moves worth ten apiece.
            fun solves(move: Move): Boolean =
                when {
                    scores.isNotEmpty() -> (scores[move] ?: 0) == available
                    wanted.isEmpty() -> move !in avoided
                    else -> move in wanted
                }

            // When the answer arrived and was never let go of again, in nodes. An iteration playing
            // anything else starts the count over.
            var solvedSince = 0L

            val started = System.nanoTime()
            val result =
                ParallelSearch(position, evaluators, table, threads, tablebases) { board, index ->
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
                            thread = index,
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
                    .search(depth, nodes, millisPerPosition) { iteration ->
                        if (!solves(iteration.bestMove)) solvedSince = 0L
                        else if (solvedSince == 0L) solvedSince = iteration.nodes.coerceAtLeast(1)
                    }
            val elapsed = (System.nanoTime() - started) / 1_000_000

            val points = scores[result.bestMove] ?: 0
            val solved = solves(result.bestMove)

            // A group of threads can answer with a move its own first thread never reported, which
            // was then found by the end at the latest.
            val solvedAtNodes =
                if (!solved) 0L else if (solvedSince > 0) solvedSince else result.nodes.coerceAtLeast(1)

            val entry =
                SuiteEntry(
                    id = record.operand(EPD.ID) ?: "",
                    wanted = written(record),
                    played = result.bestMove,
                    solved = solved,
                    depth = result.depth,
                    nodes = result.nodes,
                    millis = elapsed,
                    points = points,
                    available = available,
                    tablebaseHits = result.tablebaseHits,
                    solvedAtNodes = solvedAtNodes,
                )

            entries.add(entry)
            onEntry(entry)
        }

        return SuiteResult(entries, skipped, millisPerPosition, nodes, threads)
    }

    companion object {
        const val DEFAULT_MILLIS = 1000L

        /**
         * Nodes each thread gets a position when a run is not told otherwise, which is set for ERET: a hundred and
         * eleven positions meant to be given ten to fifteen seconds each, searched on [DEFAULT_THREADS] threads.
         *
         * Set again after every change to the search, from how long the last run took, since a change that leaves
         * nodes out also changes how long each node takes. Late move pruning took about a quarter off the speed the
         * first time it was tried and a sixth the second, timed with each build pinned to the same cores in turn.
         *
         * Twelve million, from the run that measured the king's shelter read file by file: four threads at ten million
         * took 10.4 seconds a position, which is 12.5 at twelve. Four threads each given the count take as long as the
         * first of them takes to reach it, and on this laptop each of four runs a good deal slower than one thread
         * alone. Four words bear on the clock alone and so change nothing in a run to a depth or a node count:
         * `noeffort` aims at the same time whatever share of the work the best move took, `noscorestab` whatever the
         * score has been doing, `nopartial` throws an interrupted iteration away whole, and `noonemove` searches a
         * position with one legal move for as long as any other. `notteval` works the evaluation out afresh at every
         * node rather than reading the table's copy, `nottscore` has the pruning judge by the evaluation alone rather
         * than the table's score, and `nonpcorr` and `nocontcorr` leave out the correction tables filed by the pieces
         * besides the pawns and by the move just played. `nostaged` generates every move of a node before the first is
         * tried, and so scores the quiet moves before the table's move has been searched. `nomerged` asks a node
         * whether the game is over and whether the line repeats as two questions rather than one, which is the same
         * search and only slower. `nodoubleext` extends a move that stands alone one ply at most, and `negext`
         * searches the table's move a ply shallower at a node expected to be cut off where it does not stand alone,
         * which is off by default.
         *
         * How long a run takes depends on the machine's state as much as on the count, by as much as two and a half
         * times. Ten million has taken 13 seconds a position on a cool machine and 24 once hours of full load had the
         * processor running at little more than half its speed, and five million 4 to 5 seconds on a cool one.
         *
         * A count rather than a clock because a count is the same amount of work on any machine and on any day. Four
         * threads still cost the run its reproducibility, since what they find depends on the order they reach the
         * table in.
         */
        const val DEFAULT_NODES = 12_000_000L

        /** Threads a run searches on when not told otherwise, which is how ERET is run. See [DEFAULT_NODES]. */
        const val DEFAULT_THREADS = 4

        /** A table big enough that a run of this length is not measuring how often it had to throw something away. */
        const val DEFAULT_HASH_MEGABYTES = 1024

        /**
         * Reads a suite, one record to a line.
         *
         * Blank lines are passed over, and so are lines commented out with a hash, which is not part of the format but
         * is how published files carry their headings.
         */
        fun of(text: String): Suite =
            Suite(
                text
                    .lineSequence()
                    // Published files carry the odd control character, one in circulation ending
                    // every line with a nul. None of them mean anything in a record, and a tab
                    // does, so the ones that are blanks stay where they are.
                    .map { line -> line.filterNot { it.isISOControl() && !it.isWhitespace() }.trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") }
                    .map { EPD(it) }
                    .toList()
            )

        /** What the record asked for, as it wrote it, for a report to show beside what the search answered. */
        private fun written(record: EPD): String {
            val opcode = if (EPD.BEST_MOVE in record) EPD.BEST_MOVE else EPD.AVOID_MOVE

            return "$opcode ${record.operands(opcode).joinToString(" ")}"
        }

        /**
         * What each move named by [EPD.SCORED_MOVES] is worth, resolved against the position it is named for.
         *
         * Written as `move=points` with commas between, the move in standard algebraic notation: `f5=10, Be5+=2`. The
         * move is taken from before the last equals sign rather than the first, since a promotion is itself written
         * with one and `e8=Q=10` would otherwise read as a move called `e8`.
         *
         * A record with no such operation answers empty, which is what leaves the suites that count their answers
         * rather than scoring them working exactly as they did.
         */
        private fun scoresFor(record: EPD, position: Position): Map<Move, Int> =
            record
                .operands(EPD.SCORED_MOVES)
                .flatMap { it.split(',') }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapNotNull { entry ->
                    val at = entry.lastIndexOf('=')
                    if (at <= 0) return@mapNotNull null

                    val points = entry.substring(at + 1).trim().toIntOrNull() ?: return@mapNotNull null
                    val move = entry.substring(0, at).trim()

                    try {
                        position.legalMoves.get(SAN(move), position) to points
                    } catch (e: IllegalArgumentException) {
                        throw IllegalArgumentException("${record.operand(EPD.ID)} scores $move: ${e.message}")
                    }
                }
                // A record naming the same move twice keeps the better of the two, which is the
                // reading that cannot quietly lose a position points it was offered.
                .groupBy({ it.first }, { it.second })
                .mapValues { (_, points) -> points.max() }

        /**
         * The moves [opcode] names, resolved against the position they are named for.
         *
         * Several moves may be written apart or with commas between them, which published suites do both of.
         */
        private fun movesFor(record: EPD, opcode: String, position: Position): List<Move> =
            record
                .operands(opcode)
                .flatMap { it.split(',') }
                .map { it.trim() }
                // A check or mate marker standing on its own, as two published records write
                // "Re8 +" with the space left in. It describes the move before it, and is not one.
                .filter { it.isNotEmpty() && !it.all { mark -> mark == '+' || mark == '#' } }
                .map {
                    try {
                        position.legalMoves.get(SAN(it), position)
                    } catch (e: IllegalArgumentException) {
                        throw IllegalArgumentException("${record.operand(EPD.ID)} names $opcode $it: ${e.message}")
                    }
                }
    }
}

/**
 * Runs a suite from the command line, giving every position the same number of nodes so that the answer is the
 * engine's and not the machine's.
 *
 * The first argument is the file to read, the second how many nodes each position may have, the third how many
 * megabytes of table to give it and the fourth how many threads to search on. Left out, they run ERET the way it is
 * measured: [Suite.DEFAULT_NODES] on each of [Suite.DEFAULT_THREADS] threads. Three words may appear anywhere among
 * them: `pesto` searches with material and piece squares alone, which is what the added terms are worth measuring
 * against, `written` judges positions with the evaluation that was written down by hand rather than with the network
 * in the jar, and `wide` gives every iteration the widest window there is, which is what the aspiration window is
 * worth measuring against. `nearbest` scouts every root move after the first a tenth of a pawn below the best, so that
 * the moves nearly as good as it are scored exactly, as the engine does when it is asked to vary its play; the suite
 * still answers with the best move, so the word measures only what the finding costs.
 *
 * `net=FILE` judges positions with the network in that file instead of the one carried in the jar. `syzygy=PATH`
 * probes the Syzygy tables found in that directory, or in several, separated as the platform separates paths.
 * `nocheckext` searches checks no deeper than any other move, `norfp` turns reverse futility pruning off, `nolmp`
 * turns late move pruning off, `nofp` turns futility pruning off, `nocont` orders quiet moves without asking what was
 * played before them, `nohistred` reduces them without asking their history, `nosee` searches moves however much they
 * give away, `noimp` prunes and reduces the same whether or not a side is improving, `noimpred` only reduces the same,
 * `noiir` searches a node the table has no move for as deep as any other, `notwofold` calls a line that repeats a
 * position a draw the third time rather than the first, `nocorr` takes the evaluation as it comes, without what the
 * search has learnt about the pawn structure added, and `noqtt` leaves the transposition table to the main search
 * alone, and `nokindred` reduces a late move the same whether the node it is played from is expected to be cut off, is
 * on the principal variation, or is neither, `nocapred` never reduces a capture, `nokillred` reduces a killer like any
 * other quiet move, and `nodeeper` never searches a reduced move that beat alpha deeper than asked.
 *
 * The node count is what each thread is given rather than what they share, so that a run on four threads is the same
 * search four times over with a table between them and can be read against a run on one. Only a run on one thread is
 * reproducible.
 */
fun main(args: Array<String>) {
    Network.requireVectorApi()

    val words =
        setOf(
            PESTO,
            WRITTEN,
            WIDE,
            NEAR_BEST,
            NO_CHECK_EXTENSION,
            NO_REVERSE_FUTILITY,
            NO_LATE_MOVE_PRUNING,
            NO_FUTILITY_PRUNING,
            NO_CONTINUATION,
            NO_HISTORY_REDUCTIONS,
            NO_LINEAR_HISTORY,
            NO_CAPTURE_HISTORY,
            NO_CAPTURE_CUTOFF_MALUS,
            NO_SEE_PRUNING,
            NO_IMPROVING,
            NO_DOUBLE_EXTENSION,
            NEGATIVE_EXTENSION,
            NO_IMPROVING_REDUCTIONS,
            NO_QUIESCENCE_TABLE,
            NO_CORRECTION_HISTORY,
            NO_TABLE_EVAL,
            NO_MERGED_ENDINGS,
            NO_TABLE_SCORE_EVAL,
            NO_NON_PAWN_CORRECTION,
            NO_CONTINUATION_CORRECTION,
            NO_STAGED_PICKER,
            NO_TWOFOLD_DRAWS,
            NO_NODE_KIND_REDUCTIONS,
            NO_CAPTURE_REDUCTIONS,
            NO_KILLER_REDUCTIONS,
            NO_DEEPER_RESEARCH,
            NO_ITERATIVE_REDUCTIONS,
            NO_EFFORT_TIMING,
            NO_SCORE_STABILITY,
            NO_PARTIAL_ITERATIONS,
            NO_ONE_MOVE_SHORTCUT,
            NO_REFRESH_CACHE,
        )
    val positional = args.filter { word -> word !in words && PREFIXES.none { word.startsWith(it) } }

    val path = positional.getOrNull(0) ?: "src/test/resources/eret.epd"
    val nodes = positional.getOrNull(1)?.toLongOrNull() ?: Suite.DEFAULT_NODES
    val hash = positional.getOrNull(2)?.toIntOrNull() ?: Suite.DEFAULT_HASH_MEGABYTES
    val threads = positional.getOrNull(3)?.toIntOrNull() ?: Suite.DEFAULT_THREADS
    // A network named after the flag judges the positions in place of the evaluation that was
    // written down.
    val network = args.firstOrNull { it.startsWith(NETWORK) }?.removePrefix(NETWORK)?.let { Network.read(File(it)) }

    // The refresh cache changes how fast the sums are built again, never what they come to, so
    // turning it off must
    // leave every node count as it was.
    val refreshCache = !args.contains(NO_REFRESH_CACHE)
    val evaluators =
        when {
            network != null -> Evaluators.of(network, refreshCache)
            args.contains(PESTO) -> Evaluators.PESTO
            args.contains(WRITTEN) -> Evaluators.WRITTEN
            !refreshCache -> Evaluators.of(Network.EMBEDDED, refreshCache = false)
            else -> Evaluators.DEFAULT
        }

    val judge =
        when {
            network != null -> "a ${network.shape} network"
            args.contains(PESTO) -> "PestoEvaluator"
            args.contains(WRITTEN) -> "DefaultEvaluator"
            else -> "the ${Network.EMBEDDED.shape} network in the jar"
        }
    val aspiration = !args.contains(WIDE)
    val nearBest = args.contains(NEAR_BEST)
    val delta =
        args.firstOrNull { it.startsWith(DELTA) }?.removePrefix(DELTA)?.toIntOrNull() ?: Search.ASPIRATION_DELTA

    // A depth given instead of a node count turns the run round: every position is searched to
    // the same depth and what is measured is what that cost. It is the one way to ask what a
    // search technique is worth, since a budget in nodes fixes the cost and lets the depth vary.
    val depth =
        args.firstOrNull { it.startsWith(DEPTH) }?.removePrefix(DEPTH)?.toIntOrNull()?.let { Depth(it) }
            ?: Search.MAX_DEPTH

    // Tables to probe, found in the directories named after the flag. See Tablebases.open.
    val tablebases = args.firstOrNull { it.startsWith(SYZYGY) }?.removePrefix(SYZYGY)?.let { Tablebases.open(it) }

    val suite = Suite.of(File(path).readText())
    val table = TranspositionTable(hash)

    println(
        "$path, ${suite.records.size} records, $nodes nodes a position a thread, " +
            "${if (depth < Search.MAX_DEPTH) "depth $depth, " else ""}$threads thread(s), $hash MB of table, $judge, " +
            "${if (aspiration) "aspiration window of $delta" else "widest window"}"
    )
    tablebases?.let { println("probing $it") }
    if (args.contains(NEAR_BEST)) println("root moves nearly as good as the best scored exactly")
    if (args.contains(NO_CHECK_EXTENSION)) println("checks not extended")
    if (args.contains(NO_REVERSE_FUTILITY)) println("no reverse futility pruning")
    if (args.contains(NO_LATE_MOVE_PRUNING)) println("no late move pruning")
    if (args.contains(NO_FUTILITY_PRUNING)) println("no futility pruning")
    if (args.contains(NO_CONTINUATION)) println("no continuation history")
    if (args.contains(NO_HISTORY_REDUCTIONS)) println("reductions without history")
    if (args.contains(NO_LINEAR_HISTORY)) println("history moved by the square of the depth")
    if (args.contains(NO_CAPTURE_HISTORY)) println("captures ordered by what they take alone")
    if (args.contains(NO_CAPTURE_CUTOFF_MALUS)) println("quiet moves not held against after a capture cuts off")
    if (args.contains(NO_DOUBLE_EXTENSION)) println("a move standing alone extended one ply at most")
    if (args.contains(NEGATIVE_EXTENSION)) println("the table's move searched shallower where it does not stand alone")
    if (args.contains(NO_SEE_PRUNING)) println("no SEE pruning")
    if (args.contains(NO_IMPROVING)) println("pruning and reductions blind to improving")
    if (args.contains(NO_IMPROVING_REDUCTIONS)) println("reductions blind to improving")
    if (args.contains(NO_QUIESCENCE_TABLE)) println("no table in the quiescence search")
    if (args.contains(NO_CORRECTION_HISTORY)) println("the evaluation taken as it comes")
    if (args.contains(NO_MERGED_ENDINGS)) println("the game's end and the repetition asked apart")
    if (args.contains(NO_TABLE_EVAL)) println("the evaluation worked out afresh at every node")
    if (!refreshCache) println("a king's new bucket summed from nothing")
    if (args.contains(NO_TABLE_SCORE_EVAL)) println("the pruning judging by the evaluation alone")
    if (args.contains(NO_NON_PAWN_CORRECTION)) println("no correction by the pieces besides the pawns")
    if (args.contains(NO_CONTINUATION_CORRECTION)) println("no correction by the move just played")
    if (args.contains(NO_STAGED_PICKER)) println("every move generated before the first is tried")
    if (args.contains(NO_TWOFOLD_DRAWS)) println("a repetition is a draw only the third time")
    if (args.contains(NO_NODE_KIND_REDUCTIONS)) println("reductions blind to the kind of node")
    if (args.contains(NO_CAPTURE_REDUCTIONS)) println("captures never reduced")
    if (args.contains(NO_KILLER_REDUCTIONS)) println("killers reduced like any quiet move")
    if (args.contains(NO_DEEPER_RESEARCH)) println("no deeper re-search")
    if (args.contains(NO_ITERATIVE_REDUCTIONS)) println("no internal iterative reductions")
    if (args.contains(NO_EFFORT_TIMING)) println("the clock blind to the best move's share of the work")
    if (args.contains(NO_SCORE_STABILITY)) println("the clock blind to the score holding still")
    if (args.contains(NO_PARTIAL_ITERATIONS)) println("an interrupted iteration thrown away whole")
    if (args.contains(NO_ONE_MOVE_SHORTCUT)) println("one legal move searched like any position")
    println()

    // No clock at all, so that a run on one thread gives the same answer back wherever it is run.
    val result =
        suite.run(
            millisPerPosition = Long.MAX_VALUE,
            depth = depth,
            nodes = nodes,
            table = table,
            evaluators = evaluators,
            aspiration = aspiration,
            aspirationDelta = delta,
            nearBest = nearBest,
            threads = threads,
            tablebases = tablebases,
            checkExtension = !args.contains(NO_CHECK_EXTENSION),
            reverseFutility = !args.contains(NO_REVERSE_FUTILITY),
            lateMovePruning = !args.contains(NO_LATE_MOVE_PRUNING),
            futilityPruning = !args.contains(NO_FUTILITY_PRUNING),
            continuationHistory = !args.contains(NO_CONTINUATION),
            historyReductions = !args.contains(NO_HISTORY_REDUCTIONS),
            linearHistory = !args.contains(NO_LINEAR_HISTORY),
            doubleExtension = !args.contains(NO_DOUBLE_EXTENSION),
            negativeExtension = args.contains(NEGATIVE_EXTENSION),
            captureHistory = !args.contains(NO_CAPTURE_HISTORY),
            captureCutoffMalus = !args.contains(NO_CAPTURE_CUTOFF_MALUS),
            seePruning = !args.contains(NO_SEE_PRUNING),
            trackImproving = !args.contains(NO_IMPROVING),
            improvingReductions = !args.contains(NO_IMPROVING_REDUCTIONS),
            quiescenceTable = !args.contains(NO_QUIESCENCE_TABLE),
            mergedEndings = !args.contains(NO_MERGED_ENDINGS),
            correctionHistory = !args.contains(NO_CORRECTION_HISTORY),
            tableEval = !args.contains(NO_TABLE_EVAL),
            tableScoreEval = !args.contains(NO_TABLE_SCORE_EVAL),
            nonPawnCorrection = !args.contains(NO_NON_PAWN_CORRECTION),
            continuationCorrection = !args.contains(NO_CONTINUATION_CORRECTION),
            stagedPicker = !args.contains(NO_STAGED_PICKER),
            twofoldDraws = !args.contains(NO_TWOFOLD_DRAWS),
            nodeKindReductions = !args.contains(NO_NODE_KIND_REDUCTIONS),
            captureReductions = !args.contains(NO_CAPTURE_REDUCTIONS),
            killerReductions = !args.contains(NO_KILLER_REDUCTIONS),
            deeperResearch = !args.contains(NO_DEEPER_RESEARCH),
            iterativeReductions = !args.contains(NO_ITERATIVE_REDUCTIONS),
            effortTiming = !args.contains(NO_EFFORT_TIMING),
            scoreStabilityTiming = !args.contains(NO_SCORE_STABILITY),
            partialIterations = !args.contains(NO_PARTIAL_ITERATIONS),
            oneMoveShortcut = !args.contains(NO_ONE_MOVE_SHORTCUT),
        ) {
            println(it)
        }

    // Where the records are grouped by the idea they test, how each group went is the half of the
    // answer a single rate cannot give.
    val themes = result.themes()

    if (themes.size > 1 && themes.size < result.total) {
        println()
        themes.forEach { println(it) }
    }

    println()
    println(result.summary())

    if (tablebases != null) {
        println("${result.entries.sumOf { it.tablebaseHits }} positions looked up in $tablebases")
        tablebases.close()
    }

    // Said plainly and once, with what it rests on, rather than printed as though it were a
    // measurement of anything. See SuiteResult.rating.
    if (result.scored) {
        println(
            "the STS-Rating regression reads that as ${"%.0f".format(Locale.ROOT, result.rating())} Elo, " +
                "though it was fitted against a clock rather than a node budget and does not transfer to one"
        )
    }
}

private const val PESTO = "pesto"

private const val WRITTEN = "written"

private const val WIDE = "wide"

private const val NEAR_BEST = "nearbest"

private const val DELTA = "delta="

private const val DEPTH = "depth="

private const val SYZYGY = "syzygy="

private const val NETWORK = "net="

/** The words that carry a value after them, which are no part of the positional arguments. */
private val PREFIXES = listOf(DELTA, DEPTH, SYZYGY, NETWORK)

private const val NO_CHECK_EXTENSION = "nocheckext"

private const val NO_REVERSE_FUTILITY = "norfp"

private const val NO_LATE_MOVE_PRUNING = "nolmp"

private const val NO_FUTILITY_PRUNING = "nofp"

private const val NO_CONTINUATION = "nocont"

private const val NO_HISTORY_REDUCTIONS = "nohistred"

private const val NO_LINEAR_HISTORY = "nolinhist"

private const val NO_CAPTURE_HISTORY = "nocapthist"

private const val NO_CAPTURE_CUTOFF_MALUS = "nocutmalus"

private const val NO_SEE_PRUNING = "nosee"

private const val NO_IMPROVING = "noimp"

private const val NO_IMPROVING_REDUCTIONS = "noimpred"

private const val NO_QUIESCENCE_TABLE = "noqtt"

private const val NO_CORRECTION_HISTORY = "nocorr"

private const val NO_TABLE_EVAL = "notteval"

private const val NO_REFRESH_CACHE = "nofinny"

private const val NO_TABLE_SCORE_EVAL = "nottscore"

private const val NO_NON_PAWN_CORRECTION = "nonpcorr"

private const val NO_CONTINUATION_CORRECTION = "nocontcorr"

private const val NO_STAGED_PICKER = "nostaged"

private const val NO_MERGED_ENDINGS = "nomerged"

private const val NO_DOUBLE_EXTENSION = "nodoubleext"

private const val NEGATIVE_EXTENSION = "negext"

private const val NO_TWOFOLD_DRAWS = "notwofold"

private const val NO_NODE_KIND_REDUCTIONS = "nokindred"

private const val NO_CAPTURE_REDUCTIONS = "nocapred"

private const val NO_KILLER_REDUCTIONS = "nokillred"

private const val NO_DEEPER_RESEARCH = "nodeeper"

private const val NO_ITERATIVE_REDUCTIONS = "noiir"

private const val NO_EFFORT_TIMING = "noeffort"

private const val NO_SCORE_STABILITY = "noscorestab"

private const val NO_PARTIAL_ITERATIONS = "nopartial"

private const val NO_ONE_MOVE_SHORTCUT = "noonemove"
