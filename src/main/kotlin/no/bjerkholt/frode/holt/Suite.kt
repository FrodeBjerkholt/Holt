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

/** How one record went: what it asked for, what the search answered, and what the answer cost. */
data class SuiteEntry(
    val id: String,
    val wanted: String,
    val played: Move,
    val solved: Boolean,
    val depth: Int,
    val nodes: Long,
    val millis: Long,
) {

    override fun toString(): String =
        "${if (solved) "ok" else "--"}  ${id.padEnd(ID_WIDTH)} ${wanted.padEnd(WANTED_WIDTH)} " +
            "played ${played.toString().padEnd(6)} depth ${depth.toString().padStart(3)} " +
            "${nodes.toString().padStart(11)} nodes ${millis.toString().padStart(6)} ms"

    companion object {
        private const val ID_WIDTH = 34
        private const val WANTED_WIDTH = 20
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

        // Written one fixed way rather than the machine's, so two runs can be read side by side.
        return "solved $solved of $total (${"%.1f".format(Locale.ROOT, rate)}%) at ${budget()}, " +
            "${"%.1f".format(Locale.ROOT, millis / 1000.0)} s and $nodes nodes in all$skippedNote"
    }

    /** Every record, and then the summary. */
    fun report(): String = (entries.map { it.toString() } + listOf("", summary())).joinToString(System.lineSeparator())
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
        depth: Int = Search.MAX_PLY,
        nodes: Long = Long.MAX_VALUE,
        table: TranspositionTable = TranspositionTable(),
        evaluator: StaticEvaluator = DefaultEvaluator(),
        singular: Boolean = true,
        multiCut: Boolean = true,
        singularMargin: Int = Search.SINGULAR_MARGIN,
        singularDepthDivisor: Int = Search.SINGULAR_DEPTH_DIVISOR,
        probCut: Boolean = false,
        probCutMargin: Int = Search.PROB_CUT_MARGIN,
        aspiration: Boolean = true,
        aspirationDelta: Int = Search.ASPIRATION_DELTA,
        threads: Int = 1,
        onEntry: (SuiteEntry) -> Unit = {},
    ): SuiteResult {
        val entries = mutableListOf<SuiteEntry>()
        var skipped = 0

        for (record in records) {
            val position = DefaultChess()
            position.load(record)

            val wanted = movesFor(record, EPD.BEST_MOVE, position)
            val avoided = movesFor(record, EPD.AVOID_MOVE, position)

            if (wanted.isEmpty() && avoided.isEmpty()) {
                skipped++
                continue
            }

            table.clear()

            val started = System.nanoTime()
            val result =
                ParallelSearch(position, evaluator, table, threads) { board, index ->
                        Search(
                            board,
                            evaluator,
                            table,
                            singular = singular,
                            multiCut = multiCut,
                            singularMargin = singularMargin,
                            singularDepthDivisor = singularDepthDivisor,
                            probCut = probCut,
                            probCutMargin = probCutMargin,
                            aspiration = aspiration,
                            aspirationDelta = aspirationDelta,
                            thread = index,
                            threads = threads,
                        )
                    }
                    .search(depth, nodes, millisPerPosition)
            val elapsed = (System.nanoTime() - started) / 1_000_000

            val solved = if (wanted.isEmpty()) result.bestMove !in avoided else result.bestMove in wanted

            val entry =
                SuiteEntry(
                    id = record.operand(EPD.ID) ?: "",
                    wanted = written(record),
                    played = result.bestMove,
                    solved = solved,
                    depth = result.depth,
                    nodes = result.nodes,
                    millis = elapsed,
                )

            entries.add(entry)
            onEntry(entry)
        }

        return SuiteResult(entries, skipped, millisPerPosition, nodes, threads)
    }

    companion object {
        const val DEFAULT_MILLIS = 1000L

        /**
         * Nodes a position gets when a run is to be reproducible.
         *
         * Ten million is the short end of what is worth quoting and takes a few minutes over a suite of a hundred; a
         * hundred million is the long end and takes the best part of an hour.
         */
        const val DEFAULT_NODES = 10_000_000L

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
 * megabytes of table to give it and the fourth how many threads to search on. Two words may appear anywhere among
 * them: `pesto` searches with material and piece squares alone, which is what the added terms are worth measuring
 * against, and `wide` gives every iteration the widest window there is, which is what the aspiration window is worth
 * measuring against.
 *
 * The node count is what each thread is given rather than what they share, so that a run on four threads is the same
 * search four times over with a table between them and can be read against a run on one. Only a run on one thread is
 * reproducible.
 */
fun main(args: Array<String>) {
    val words = setOf(PESTO, WIDE)
    val positional = args.filter { it !in words && !it.startsWith(DELTA) }

    val path = positional.getOrNull(0) ?: "src/test/resources/eret.epd"
    val nodes = positional.getOrNull(1)?.toLongOrNull() ?: Suite.DEFAULT_NODES
    val hash = positional.getOrNull(2)?.toIntOrNull() ?: Suite.DEFAULT_HASH_MEGABYTES
    val threads = positional.getOrNull(3)?.toIntOrNull() ?: 1
    val evaluator = if (args.contains(PESTO)) PestoEvaluator() else DefaultEvaluator()
    val aspiration = !args.contains(WIDE)
    val delta =
        args.firstOrNull { it.startsWith(DELTA) }?.removePrefix(DELTA)?.toIntOrNull() ?: Search.ASPIRATION_DELTA

    val suite = Suite.of(File(path).readText())
    val table = TranspositionTable(hash)

    println(
        "$path, ${suite.records.size} records, $nodes nodes a position a thread, " +
            "$threads thread(s), $hash MB of table, ${evaluator.javaClass.simpleName}, " +
            "${if (aspiration) "aspiration window of $delta" else "widest window"}"
    )
    println()

    // No clock at all, so that a run on one thread gives the same answer back wherever it is run.
    val result =
        suite.run(
            millisPerPosition = Long.MAX_VALUE,
            nodes = nodes,
            table = table,
            evaluator = evaluator,
            aspiration = aspiration,
            aspirationDelta = delta,
            threads = threads,
        ) {
            println(it)
        }

    println()
    println(result.summary())
}

private const val PESTO = "pesto"

private const val WIDE = "wide"

private const val DELTA = "delta="
