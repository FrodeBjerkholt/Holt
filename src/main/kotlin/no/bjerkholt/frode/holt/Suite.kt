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
data class SuiteResult(val entries: List<SuiteEntry>, val skipped: Int, val millisPerPosition: Long) {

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

    /** The one line worth reading: how many were answered, at what cost. */
    fun summary(): String {
        val skippedNote = if (skipped == 0) "" else ", $skipped record(s) asked for nothing and were left out"

        // Written one fixed way rather than the machine's, so two runs can be read side by side.
        return "solved $solved of $total (${"%.1f".format(Locale.ROOT, rate)}%) at $millisPerPosition ms a position, " +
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
                Search(position, evaluator, table, singular = singular).search(depth, nodes, millisPerPosition)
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

        return SuiteResult(entries, skipped, millisPerPosition)
    }

    companion object {
        const val DEFAULT_MILLIS = 1000L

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
                    .map { it.trim() }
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
                .filter { it.isNotEmpty() }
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
 * Runs a suite from the command line.
 *
 * The first argument is the file to read and the second how many milliseconds each position may have. A third of
 * `pesto` searches with material and piece squares alone, which is what the added terms are worth measuring against.
 */
fun main(args: Array<String>) {
    val path = args.getOrNull(0) ?: "src/test/resources/eret.epd"
    val millis = args.getOrNull(1)?.toLongOrNull() ?: Suite.DEFAULT_MILLIS
    val evaluator = if (args.getOrNull(2) == "pesto") PestoEvaluator() else DefaultEvaluator()

    val suite = Suite.of(File(path).readText())

    println("$path, ${suite.records.size} records, $millis ms a position, ${evaluator.javaClass.simpleName}")
    println()

    val result = suite.run(millis, evaluator = evaluator) { println(it) }

    println()
    println(result.summary())
}
