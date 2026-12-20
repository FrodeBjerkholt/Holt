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
package no.bjerkholt.frode.holt.tools

import java.io.File
import java.util.Locale
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.eval.Evaluators
import no.bjerkholt.frode.holt.eval.Network
import no.bjerkholt.frode.holt.eval.of
import no.bjerkholt.frode.holt.search.RootSearch
import no.bjerkholt.frode.holt.search.Search
import no.bjerkholt.frode.holt.search.SearchBudget
import no.bjerkholt.frode.holt.search.SearchOptions
import no.bjerkholt.frode.holt.search.TranspositionTable
import no.bjerkholt.frode.holt.syzygy.Tablebases

/**
 * One of the words `RunSuite` takes beside its positional arguments, each of which gives the search the way it was
 * before a technique, so that the technique can be measured against its absence.
 *
 * A word is a name, a line saying what the run is doing without it, and what it does to the [SearchOptions] the run
 * searches with. Adding a technique's word is adding one entry to [SWITCHES]: that is where the word is recognised,
 * told to the person running, and acted on.
 */
private class SwitchWord(
    val word: String,
    /** What the run is doing with the word given, which it says of itself and `help` says of the word. */
    val description: String,
    /** Whether the line above the results says it already, so that the run need not say it twice. */
    val saidAbove: Boolean = false,
    val change: (SearchOptions) -> SearchOptions,
)

/**
 * The switch words, in the order a run tells of the ones it was given, and `RunSuite help` lists them.
 *
 * Five of them bear on the clock alone, and so change nothing in a run to a depth: `noeffort`, `noscorestab`,
 * `nopartial`, `noovertake` and `noonemove`. Two of those, `nopartial` and `noovertake`, judge an iteration cut short,
 * and a run to a node count is cut short as a clock cuts it, so they do change what such a run finds. `nofinny`,
 * `noaccstack` and `noevalcache` change how fast the search goes, never what it finds.
 */
private val SWITCHES =
    listOf(
        SwitchWord("nearbest", "root moves nearly as good as the best scored exactly") { it.copy(nearBest = true) },
        SwitchWord("wide", "every iteration searched in the widest window there is", saidAbove = true) {
            it.copy(aspiration = false)
        },
        SwitchWord("norfp", "no reverse futility pruning") { it.copy(reverseFutility = false) },
        SwitchWord("nolmp", "no late move pruning") { it.copy(lateMovePruning = false) },
        SwitchWord("nolmpdrop", "the quiet moves past the late move limit passed over one at a time") {
            it.copy(lateQuietsDropped = false)
        },
        SwitchWord("nofp", "no futility pruning") { it.copy(futilityPruning = false) },
        SwitchWord("nolmrfut", "quiet moves pruned by the plies left rather than the depth they are searched to") {
            it.copy(reducedDepthPruning = false)
        },
        SwitchWord("nocapfut", "no futility pruning of the captures") { it.copy(captureFutility = false) },
        SwitchWord("nocont", "no continuation history, nor the corrections by the moves before") {
            it.copy(continuationHistory = false)
        },
        SwitchWord("nohistred", "reductions without history") { it.copy(historyReductions = false) },
        SwitchWord("nolinhist", "history moved by the square of the depth") { it.copy(linearHistory = false) },
        SwitchWord("nocapthist", "captures ordered by what they take alone") { it.copy(captureHistory = false) },
        SwitchWord("nopawnhist", "quiet moves ordered and reduced blind to the pawn structure") {
            it.copy(pawnHistory = false)
        },
        SwitchWord("nocutmalus", "quiet moves not held against after a capture cuts off") {
            it.copy(captureCutoffMalus = false)
        },
        SwitchWord("nofaillowbonus", "the quiet move leading to a node that fails low not credited") {
            it.copy(failLowBonus = false)
        },
        SwitchWord("nottcutlearn", "the history taught nothing where the table cuts a node off") {
            it.copy(tableCutoffLearning = false)
        },
        SwitchWord("noevaldiff", "the history not taught by how the evaluation moved across the move before") {
            it.copy(evalDifferenceHistory = false)
        },
        SwitchWord("nodoubleext", "a move standing alone extended one ply at most") {
            it.copy(doubleExtension = false)
        },
        SwitchWord("nonegext", "the table's move searched to its full depth where it does not stand alone") {
            it.copy(negativeExtension = false)
        },
        SwitchWord("nosingular", "no asking whether a move stands alone") { it.copy(singular = false) },
        SwitchWord("noextlimit", "a move asked to stand alone however deep the line") {
            it.copy(extensionLimit = false)
        },
        SwitchWord("nomulticut", "a node given up on only when a move stands alone") { it.copy(multiCut = false) },
        SwitchWord("noprobcut", "no shallow look at the captures before the node is searched") {
            it.copy(probCut = false)
        },
        SwitchWord("nopruning", "a plain alpha beta search, guessing at nothing") { it.copy(pruning = false) },
        SwitchWord("nonull", "no null move") { it.copy(nullMove = false) },
        SwitchWord("nolmr", "no late move reductions") { it.copy(lateMoveReductions = false) },
        SwitchWord("nokillers", "no killers kept") { it.copy(killers = false) },
        SwitchWord("norootcorr", "the root's evaluation kept uncorrected for the nodes below to compare with") {
            it.copy(rootEvalCorrected = false)
        },
        SwitchWord("nomatedon", "the iterations ended by a mate against the side to move too") {
            it.copy(searchOnWhenMated = false)
        },
        SwitchWord("nosee", "no SEE pruning") { it.copy(seePruning = false) },
        SwitchWord("nopvprune", "late move, futility and SEE pruning off the principal variation only") {
            it.copy(principalPruning = false)
        },
        SwitchWord("nopawnprune", "pruning kept out of the pawn endings") { it.copy(pawnEndingPruning = false) },
        SwitchWord("noimp", "pruning and reductions blind to improving") { it.copy(trackImproving = false) },
        SwitchWord("noimpred", "reductions blind to improving") { it.copy(improvingReductions = false) },
        SwitchWord("noqtt", "no table in the quiescence search") { it.copy(quiescenceTable = false) },
        SwitchWord("noqttscore", "the quiescence search standing on the evaluation alone") {
            it.copy(quiescenceTableScore = false)
        },
        SwitchWord("noqsfut", "no futility pruning in the quiescence search") { it.copy(quiescenceFutility = false) },
        SwitchWord("nocorr", "the evaluation taken as it comes") { it.copy(correctionHistory = false) },
        SwitchWord("notteval", "the evaluation worked out afresh at every node") { it.copy(tableEval = false) },
        SwitchWord("noevalcache", "the network asked again of a position evaluated just before") {
            it.copy(evaluationCache = false)
        },
        // Changes how fast a king's new sums are built, never what they come to, so it leaves the
        // options alone: judgeOf hands it to Evaluators.of instead.
        SwitchWord(NO_REFRESH_CACHE, "a king's new bucket summed from nothing") { it },
        // Likewise changes how fast the sums are kept, never what they come to; the same way.
        SwitchWord(NO_STACK, "the sums kept move by move, made and taken back") { it },
        SwitchWord("nottscore", "the pruning judging by the evaluation alone") { it.copy(tableScoreEval = false) },
        SwitchWord("nottclock", "the table's score taken however near the fifty move rule") {
            it.copy(tableCutoffClockGuard = false)
        },
        SwitchWord("nottmove", "a refused store into the table leaves its move as it was") {
            it.copy(tableFreshMoves = false)
        },
        SwitchWord("nonpcorr", "no correction by the pieces besides the pawns") { it.copy(nonPawnCorrection = false) },
        SwitchWord("nocontcorr", "no correction by the move just played") { it.copy(continuationCorrection = false) },
        SwitchWord("nominorcorr", "no correction by the minor pieces and the kings") {
            it.copy(minorCorrection = false)
        },
        SwitchWord("nocont2corr", "no correction by the last two moves together") {
            it.copy(continuation2Correction = false)
        },
        SwitchWord("noqscontext", "the correction by the move just played blind to the quiescence search's moves") {
            it.copy(quiescenceContext = false)
        },
        SwitchWord("nostaged", "every move generated before the first is tried") { it.copy(stagedPicker = false) },
        SwitchWord("nolategen", "the rest of the moves generated and exchanged at once after the table's") {
            it.copy(lateGeneration = false)
        },
        SwitchWord("noqsunder", "promotions to a rook or a bishop ordered and searched as captures") {
            it.copy(slightPromotionsLast = false)
        },
        SwitchWord("notwofold", "a repetition is a draw only the third time") { it.copy(twofoldDraws = false) },
        SwitchWord("nocycle", "no look ahead for a move that repeats") { it.copy(upcomingRepetition = false) },
        SwitchWord("nonullwall", "a repetition looked for behind a null move too") {
            it.copy(repetitionStopsAtNull = false)
        },
        SwitchWord("nokindred", "reductions blind to the kind of node") { it.copy(nodeKindReductions = false) },
        SwitchWord("nocapred", "captures never reduced") { it.copy(captureReductions = false) },
        SwitchWord("nokillred", "killers reduced like any quiet move") { it.copy(killerReductions = false) },
        SwitchWord("nodeeper", "no deeper re-search") { it.copy(deeperResearch = false) },
        SwitchWord("noiir", "no internal iterative reductions") { it.copy(iterativeReductions = false) },
        SwitchWord("noeffort", "the clock blind to the best move's share of the work") {
            it.copy(effortTiming = false)
        },
        SwitchWord("noscorestab", "the clock blind to the score holding still") {
            it.copy(scoreStabilityTiming = false)
        },
        SwitchWord("nopartial", "an interrupted iteration thrown away whole") { it.copy(partialIterations = false) },
        SwitchWord("noovertake", "an interrupted iteration's new move kept only above the old score") {
            it.copy(overtakingKept = false)
        },
        SwitchWord("noonemove", "one legal move searched like any position") { it.copy(oneMoveShortcut = false) },
        SwitchWord("nofhreduce", "every pass of the aspiration window searched to the iteration's depth") {
            it.copy(failHighReduction = false)
        },
        SwitchWord("norootnodes", "the root moves in the move picker's order, not by the last iteration's nodes") {
            it.copy(rootNodeOrdering = false)
        },
    )

/** Builds a king's new bucket from nothing instead of from the cache of the last one. See [Evaluators.of]. */
private const val NO_REFRESH_CACHE = "nofinny"

/** Keeps the sums as the board changes rather than by ply when they are wanted. See [Evaluators.of]. */
private const val NO_STACK = "noaccstack"

private const val DELTA = "delta="

private const val DEPTH = "depth="

private const val SYZYGY = "syzygy="

private const val NETWORK = "net="

/** The file, the nodes, the megabytes of table and the threads. See [runSuite]. */
private const val POSITIONAL_ARGUMENTS = 4

/** Lists the arguments and words a run takes, and runs nothing. */
private const val HELP = "help"

/** What `RunSuite help` prints: the arguments in order, the settings, and every word with what it does. */
private fun printUsage() {
    val arguments =
        listOf(
            "file" to "the suite to run, ERET unless given",
            "nodes" to
                "nodes each position may have on each thread, ${Suite.DEFAULT_NODES} unless given, or no limit " +
                    "where a depth is given",
            "hash" to "megabytes of table, ${Suite.DEFAULT_HASH_MEGABYTES} unless given",
            "threads" to "threads to search on, ${Suite.DEFAULT_THREADS} unless given",
            "${DEPTH}N" to "every position searched to depth N, however many nodes it takes",
            "${DELTA}N" to "the aspiration window opened N either side, ${RootSearch.ASPIRATION_DELTA} unless given",
            "${NETWORK}FILE" to "positions judged by the network in FILE rather than the one in the jar",
            "${SYZYGY}PATH" to "the Syzygy tables in PATH probed, several separated as the platform does paths",
        ) + SWITCHES.map { it.word to it.description }

    println("RunSuite [file] [nodes] [hash] [threads] [words and settings, anywhere among them]")
    arguments.forEach { (name, meaning) -> println("  %-14s %s".format(Locale.ROOT, name, meaning)) }
}

/**
 * Runs a suite from the command line, giving every position the same number of nodes so that the answer is the
 * engine's and not the machine's.
 *
 * The first argument is the file to read, the second how many nodes each position may have, the third how many
 * megabytes of table to give it and the fourth how many threads to search on. Left out, they run ERET the way it is
 * measured: [Suite.DEFAULT_NODES] on each of [Suite.DEFAULT_THREADS] threads. Words and `name=value` settings may
 * appear anywhere among them; `RunSuite help` lists every one, the switch words from [SWITCHES] itself, so that the
 * list cannot fall behind them as one written out here did.
 *
 * The node count is what each thread is given rather than what they share, so that a run on four threads is the same
 * search four times over with a table between them and can be read against a run on one. Only a run on one thread is
 * reproducible.
 */
fun runSuite(args: Array<String>) {
    val line =
        CommandLine(
            args,
            prefixes = listOf(DELTA, DEPTH, SYZYGY, NETWORK),
            words = SWITCHES.map { it.word }.toSet() + HELP,
        )

    if (line.has(HELP)) return printUsage()

    Network.requireVectorApi()

    val settings = RunSettings.of(line)
    val suite = Suite.of(File(settings.path).readText())

    printHeader(settings, suite)

    // No clock at all, so that a run on one thread gives the same answer back wherever it is run.
    val result = suite.run(SearchBudget(settings.depth, settings.nodes), settings.engine()) { println(it) }

    printSummary(result, settings.tablebases)
}

/** What a run was asked for, read off its command line and checked. See [runSuite]. */
private class RunSettings(
    val path: String,
    val nodes: Long,
    val hash: Int,
    val threads: Int,
    /** Every position searched to this depth, or [Search.MAX_DEPTH] where the run is held to [nodes] instead. */
    val depth: Depth,
    val delta: Int,
    val options: SearchOptions,
    val switches: List<SwitchWord>,
    val evaluators: Evaluators,
    /** How the first line of the run names [evaluators]. */
    val judge: String,
    val tablebases: Tablebases?,
) {
    /** The engine the run is made with, its table new. */
    fun engine(): SuiteEngine = SuiteEngine(TranspositionTable(hash), evaluators, options, threads, tablebases)

    companion object {
        fun of(line: CommandLine): RunSettings {
            val positional = line.positional

            // Past the four positional arguments anything left is a word the run does not know,
            // most likely a switch word mistyped or never added, and a run that went on without it
            // would measure the search as it is while seeming to measure it without something.
            require(positional.size <= POSITIONAL_ARGUMENTS) {
                "words not known: ${positional.drop(POSITIONAL_ARGUMENTS).joinToString(" ")}; RunSuite help lists them"
            }

            val threads = line.int(3, "threads", Suite.DEFAULT_THREADS)
            require(threads >= 1) { "threads must be at least one: $threads" }

            // A network named after the flag judges the positions in place of the one carried in
            // the jar.
            val network = line.value(NETWORK)?.let { Network.read(File(it)) }

            // The refresh cache changes how fast the sums are built again, never what they come to,
            // so turning it off must leave every node count as it was.
            val (evaluators, judge) =
                judgeOf(network, refreshCache = !line.has(NO_REFRESH_CACHE), stacked = !line.has(NO_STACK))

            val delta = line.int(DELTA) ?: RootSearch.ASPIRATION_DELTA
            val switches = SWITCHES.filter { line.has(it.word) }

            // A depth given instead of a node count turns the run round: every position is
            // searched to the same depth and what is measured is what that cost. It is the one way
            // to ask what a search technique is worth, since a budget in nodes fixes the cost and
            // lets the depth vary. So a depth given alone lifts the node budget, which would
            // otherwise cut a deep position short of the depth asked for; a node count given beside
            // it is a ceiling the run keeps.
            val depth =
                line.int(DEPTH)?.let {
                    require(it in 1..Search.MAX_DEPTH.plies) {
                        "depth must be from 1 to ${Search.MAX_DEPTH.plies}: $it"
                    }
                    Depth(it)
                }
            val nodes = line.long(1, "nodes", if (depth != null) Long.MAX_VALUE else Suite.DEFAULT_NODES)
            require(nodes >= 1) { "nodes must be at least one: $nodes" }
            val hash = line.int(2, "hash", Suite.DEFAULT_HASH_MEGABYTES)
            require(hash >= 1) { "hash must be at least one megabyte: $hash" }

            return RunSettings(
                path = positional.getOrNull(0) ?: "src/test/resources/eret.epd",
                nodes = nodes,
                hash = hash,
                threads = threads,
                depth = depth ?: Search.MAX_DEPTH,
                delta = delta,
                options =
                    switches.fold(SearchOptions(aspirationDelta = delta)) { options, switch ->
                        switch.change(options)
                    },
                switches = switches,
                evaluators = evaluators,
                judge = judge,
                // Tables to probe, in the directories named after the flag; one given up is said on
                // the error stream, clear of the results. See Tablebases.open.
                tablebases =
                    line.value(SYZYGY)?.let { Tablebases.open(it) { System.err.println("tablebase left out: $it") } },
            )
        }
    }
}

/** What a run says of itself before it starts: the suite, the budget, the evaluation and every switch it was given. */
private fun printHeader(settings: RunSettings, suite: Suite) {
    with(settings) {
        println(
            "$path, ${suite.records.size} records, " +
                (if (nodes < Long.MAX_VALUE) "$nodes nodes a position a thread, " else "") +
                "${if (depth < Search.MAX_DEPTH) "depth $depth, " else ""}$threads thread(s), $hash MB of table, $judge, " +
                if (options.aspiration) "aspiration window of $delta" else "widest window"
        )
        tablebases?.let { println("probing $it") }
        switches.filterNot { it.saidAbove }.forEach { println(it.description) }
        println()
    }
}

/** The evaluators the words ask for, and how the first line of a run names them. */
private fun judgeOf(network: Network?, refreshCache: Boolean, stacked: Boolean): Pair<Evaluators, String> =
    when {
        network != null -> Evaluators.of(network, refreshCache, stacked) to "a ${network.shape} network"
        !refreshCache || !stacked ->
            Evaluators.of(Network.EMBEDDED, refreshCache, stacked) to
                "the ${Network.EMBEDDED.shape} network in the jar"
        else -> Evaluators.DEFAULT to "the ${Network.EMBEDDED.shape} network in the jar"
    }

/** What a run says once it is over: how each theme went, the totals, and what the tables were asked. */
private fun printSummary(result: SuiteResult, tablebases: Tablebases?) {
    val breakdown = result.breakdown()

    if (breakdown.isNotEmpty()) {
        println()
        breakdown.forEach { println(it) }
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
