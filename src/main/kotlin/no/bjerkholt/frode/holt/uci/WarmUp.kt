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
package no.bjerkholt.frode.holt.uci

import java.lang.management.ManagementFactory
import javax.management.ObjectName
import kotlin.random.Random
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.eval.Evaluators
import no.bjerkholt.frode.holt.search.Deadline
import no.bjerkholt.frode.holt.search.ParallelSearch
import no.bjerkholt.frode.holt.search.SearchBudget
import no.bjerkholt.frode.holt.search.TranspositionTable
import no.bjerkholt.frode.holt.search.millisSince
import no.bjerkholt.frode.holt.syzygy.Tablebases

/**
 * Runs the engine through what a game will ask of it before the first game does, and says nothing while it is at it.
 *
 * A virtual machine that has just started reads the search as written, tens of times slower than it will run it once
 * it has seen which parts are worth compiling, and the first positions it meets also pay for every table that is built
 * on first use, the magic numbers among them. Left alone, all of that lands on the first moves of a game with the
 * clock running: started cold on an eight second clock, the first move took two seconds where it was given a fifth of
 * one, and was searched to a depth that played a rook pawn.
 *
 * What is done is work and not time. A second on the clock is a different amount of search on a slow machine, or
 * beside seven other engines starting at once, and too little of it leaves the engine cold exactly where a cold engine
 * costs most; the same positions to the same depth are the same nodes everywhere. But the work has a ceiling in time,
 * [LIMIT_MILLIS] for all of it, since a GUI waits only so long for an engine to say it is ready and the work alone
 * knows no end: twenty eight engines started together on sixteen threads, a match of fourteen games at once, took half
 * a minute each over it and were all taken for dead. There are three parts, each done once for the thing it warms: the
 * bench's positions, the starting position first among them, for the search; endings searched with the endgame tables,
 * where there are tables; and lines followed through the opening book from the starting position, where there is a
 * book. Tables or a book named after the first warming up are warmed when [run] is next called. Last, it waits for the
 * virtual machine to finish compiling what the work has shown it to be worth compiling, see [CompileQueue], since that
 * is done on threads of the machine's own and may well not be over when the work is.
 *
 * Nothing is written. Whoever calls [run] says the engine is ready when it returns, so a GUI's log holds no line from
 * before the engine was fit to use.
 */
internal class WarmUp(
    private val depth: Depth,
    private val limitMillis: Long = LIMIT_MILLIS,
    /**
     * What waits for the compiler, given the milliseconds it may take: [CompileQueue] unless a test says otherwise.
     */
    private val awaitCompiler: (Long) -> Long = { CompileQueue.awaitEmpty(it) },
) {

    private var searched = false

    /** The tables the endings were last searched with: others, loaded since, have their own files to be read. */
    private var probed: Tablebases? = null

    /** The book lines were last followed through. */
    private var followed: Book? = null

    /** Warms whatever of the search, [tablebases] and [book] has not been warmed yet. */
    fun run(evaluators: Evaluators, tablebases: Tablebases?, book: Book?) {
        val probing = tablebases != null && tablebases !== probed
        val following = book != null && book !== followed

        if (searched && !probing && !following) return

        val deadline = Deadline.after(limitMillis)

        if (!searched) {
            searched = true
            Bench(evaluators, HASH_MEGABYTES).run(depth, deadline = deadline)
        }

        if (probing) {
            probed = tablebases
            probe(evaluators, tablebases, deadline)
        }

        if (following) {
            followed = book
            follow(book)
        }

        awaitCompiler(deadline.millisLeft())
    }

    /**
     * Searches [ENDINGS] with [tablebases]. Those small enough to be in the tables are answered at the root, which
     * reads the distance tables; the larger are searched until captures bring them into the tables, which reads the
     * tables of wins, draws and losses as a search in a game does. An ending is left at the [deadline] and those after
     * it are not begun: their files are then first read in a game, as they were before there was any warming up.
     */
    private fun probe(evaluators: Evaluators, tablebases: Tablebases, deadline: Deadline) {
        val table = TranspositionTable(HASH_MEGABYTES)

        ENDINGS.forEach { fen ->
            if (deadline.hasPassed()) return

            table.clear()
            ParallelSearch(DefaultChess(FEN(fen)), evaluators, table, threads = 1, tablebases = tablebases)
                .search(SearchBudget(depth, maxMillis = deadline.millisLeft()))
        }
    }

    /**
     * Plays [BOOK_LINES] lines out of [book] from the starting position, each as far as the book goes or [BOOK_PLIES].
     * The moves are drawn by a random of this class's own, started from the same seed each time, so the lines are the
     * same ones on every start and the engine's own drawing is left where it was.
     */
    private fun follow(book: Book) {
        val random = Random(BOOK_SEED)

        repeat(BOOK_LINES) {
            val chess = DefaultChess(FEN.STARTING_POSITION)
            var plies = 0

            while (plies++ < BOOK_PLIES) {
                val move = book.moveFor(chess, random)
                if (move == Move.NONE) break

                chess.make(move)
            }
        }
    }

    companion object {
        /**
         * How deep the engine run from the command line searches to warm up.
         *
         * Measured on the laptop the engine is developed on, by the speed of a first search of 300,000 nodes in a
         * middlegame: 0.68 million nodes a second started cold, 1.53 after the bench to depth 8 (a third of a second),
         * 1.73 after depth 10 (half a second) and 1.78 after depth 11 (two thirds of one), with nothing gained by 12
         * or 14; the second it waited before gave 1.70. Eleven is one ply past where it stopped mattering.
         */
        val DEPTH = Depth(11)

        /** The table the warming up is done in, which needs to be no size at all. */
        private const val HASH_MEGABYTES = 8

        /**
         * The longest a warming up takes, the waiting for the compiler counted in.
         *
         * Alone on the laptop the work is two thirds of a second and on the desktop about one and a half, so a machine
         * with cores to spare does all of it. The ceiling is for the crowd: of 28 engines started together on 16
         * threads, with the work unbounded, the quickest was ready after 23 seconds and the slowest after 30, where
         * the second of waiting the work replaced had them ready after 7 to 12, and cutechess gave them up.
         */
        const val LIMIT_MILLIS = 2_000L

        /**
         * Endings of three to seven pieces, with pawns and without, since the tables for the two are laid out
         * differently: king and pawn, queen against rook, bishop and knight, rook and pawn against rook, and the same
         * with a pawn more and a pawn each, which only larger tables hold and smaller ones are reached from.
         */
        private val ENDINGS =
            listOf(
                "8/8/8/8/8/2k5/2P5/2K5 w - - 0 1",
                "8/8/8/3k4/3r4/8/1Q6/1K6 w - - 0 1",
                "8/8/8/8/8/2k5/8/KBN5 w - - 0 1",
                "8/5k2/8/4P3/8/4K3/r7/4R3 w - - 0 1",
                "8/5k2/8/4PP2/8/4K3/r7/4R3 b - - 0 1",
                "8/4kp2/8/4PP2/8/4K3/r7/4R3 w - - 0 1",
            )

        /** Enough lines for the virtual machine to have compiled the looking up, at a few microseconds each. */
        private const val BOOK_LINES = 256

        /** As far as a line is followed: books seldom run deeper, and the looking up is the same at every ply. */
        private const val BOOK_PLIES = 24

        private const val BOOK_SEED = 1
    }
}

/**
 * What the virtual machine has yet to compile, asked of HotSpot by its diagnostic command `Compiler.queue`.
 *
 * The machine compiles on threads of its own, a method at a time as each is seen to be run often, so when a stretch of
 * work ends there may be methods still being compiled or waiting to be: they would be finished some way into whatever
 * is run next, which after a warming up is the first move of a game. There is no asking the machine to compile
 * everything now, but it will say what it has in hand, and that can be waited out.
 *
 * The answer is text, a heading for what is being compiled and for each compiler's queue with `Empty` or its methods
 * beneath. A machine that is not HotSpot, one that does not know the command, or one put together without the module
 * the asking is done through (`java.management`, which a runtime made by `jlink` may leave out) is taken to have
 * nothing waiting, and so is not waited for.
 */
internal object CompileQueue {

    private const val COMMAND = "com.sun.management:type=DiagnosticCommand"

    private const val OPERATION = "compilerQueue"

    private const val EMPTY = "Empty"

    private const val POLL_MILLIS = 5L

    /** Whether nothing is being compiled and nothing waits to be, so far as the machine will tell. */
    fun isEmpty(): Boolean {
        // The name is made here and not kept in a field: its class is in the module a runtime may
        // lack, and the object would then fail as it was first touched, outside anything that
        // catches. A class that is not there is a LinkageError and no Exception.
        val said =
            try {
                ManagementFactory.getPlatformMBeanServer()
                    .invoke(
                        ObjectName(COMMAND),
                        OPERATION,
                        arrayOf(emptyArray<String>()),
                        arrayOf(Array<String>::class.java.name),
                    ) as String
            } catch (_: Exception) {
                return true
            } catch (_: LinkageError) {
                return true
            }

        // Anything beside the headings and the word for an empty queue is a method in hand.
        return said.lineSequence().map { it.trim() }.all { it.isEmpty() || it.endsWith(":") || it == EMPTY }
    }

    /** Waits until the queue [isEmpty], or [limitMillis] have gone, and answers the milliseconds it waited. */
    fun awaitEmpty(limitMillis: Long): Long {
        val started = System.nanoTime()

        while (!isEmpty() && millisSince(started) < limitMillis) Thread.sleep(POLL_MILLIS)

        return millisSince(started)
    }
}
