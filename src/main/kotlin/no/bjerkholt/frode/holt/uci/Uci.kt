/*
* This file is part of Holt, a UCI chess engine written in Kotlin.
*
* Copyright (c) 2026-2026. Frode Bjerkholt <frode.bjerkholt@gmail.com>.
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
* along with this program. If not, see <https://www.gnu.org/licenses/>.
*/
package no.bjerkholt.frode.holt.uci

import java.io.BufferedReader
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.random.Random
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.MAX_PLY
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveList
import no.bjerkholt.frode.holt.core.WHITESPACE
import no.bjerkholt.frode.holt.core.load
import no.bjerkholt.frode.holt.eval.Evaluators
import no.bjerkholt.frode.holt.eval.Network
import no.bjerkholt.frode.holt.eval.of
import no.bjerkholt.frode.holt.search.Bound
import no.bjerkholt.frode.holt.search.ParallelSearch
import no.bjerkholt.frode.holt.search.RootLine
import no.bjerkholt.frode.holt.search.RootSearch
import no.bjerkholt.frode.holt.search.Search
import no.bjerkholt.frode.holt.search.SearchBudget
import no.bjerkholt.frode.holt.search.SearchOptions
import no.bjerkholt.frode.holt.search.SearchResult
import no.bjerkholt.frode.holt.search.TranspositionTable
import no.bjerkholt.frode.holt.search.Tuning
import no.bjerkholt.frode.holt.search.millisSince
import no.bjerkholt.frode.holt.syzygy.Tablebases

/**
 * The protocol loop, reading commands from a GUI and writing the engine's replies back.
 *
 * Commands are read on the thread that called [run] while a search runs on its own, which is what lets `stop` and
 * `isready` be answered while the engine is thinking rather than once it has finished.
 */
class Uci
internal constructor(
    private val input: BufferedReader,
    private val send: (String) -> Unit,
    /** What warms the engine up, and remembers what it has warmed. Null where it is not to be. */
    private val warmUp: WarmUp?,
    /** What draws a book move and a move among those nearly as good as the best; a test hands one it can predict. */
    private val random: Random,
    /**
     * What the engine has to say about how it was started, each said once as an `info string` before the first
     * `readyok`, as [LargePages] is when the engine is run: asked for no earlier, since the machine takes a fifth of a
     * second to answer the first such question, which `uci` need not wait for and the warming up has paid by then.
     */
    private val notes: () -> List<String> = { emptyList() },
) {
    /**
     * The loop as the engine is run with it: [warmUpDepth] is how deep the engine searches to warm up before it
     * answers `isready`, or null not to, see [WarmUp].
     */
    constructor(
        input: BufferedReader,
        send: (String) -> Unit,
        warmUpDepth: Depth? = null,
        random: Random = Random.Default,
        notes: () -> List<String> = { emptyList() },
    ) : this(input, send, warmUpDepth?.let { WarmUp(it) }, random, notes)

    /** Whether [notes] have been said. */
    private var noted = false

    /**
     * Made small, and brought to [DEFAULT_HASH_MEGABYTES] by [sizeTable] only where no `Hash` came before the engine
     * needed it, so that an engine started with a heap too small for the default and told a smaller size starts.
     */
    private val table = TranspositionTable()

    /** Whether the table has been given its size, by `Hash` or by [sizeTable]. */
    private var tableSized = false

    /**
     * The one board the game is kept on. It is loaded afresh for every `position` command rather than replaced, since
     * the searches in [search] are built around it and are kept from move to move.
     */
    private val position = DefaultChess()

    /**
     * A board to try a FEN on before [position] is given it. See [setUp].
     *
     * Kept rather than made for every `position` command, since a board comes to more than half a megabyte and a GUI
     * sends a position before every move: made afresh, it was nearly all of what a move cost the thread that reads the
     * commands.
     */
    private val trial = DefaultChess()

    /** The group of searches, or null until the next `go` builds one. See [group] and [dropGroup]. */
    private var search: ParallelSearch? = null

    /** Threads a search is to run on, what `Threads` says. It takes effect at the next `go`, see [dropGroup]. */
    private var threads = 1

    /** The endgame tables searches probe, or null until a SyzygyPath is set. See [Tablebases]. */
    private var tablebases: Tablebases? = null

    /** What judges a position: the network carried in the jar, until `EvalFile` names another one to ask instead. */
    private var evaluators: Evaluators = Evaluators.DEFAULT

    /**
     * The opening book, when `BookFile` names one that could be read, and whether `OwnBook` lets it be asked.
     *
     * Both are needed: a GUI that runs its own openings, and every match and rating list, wants the engine's book off,
     * so it stays off until it is asked for. See [Book].
     */
    private var book: Book? = null
    private var ownBook = false

    /**
     * Writes the moves, scores and `info` lines the GUI is sent. It is told about Chess960 by the `UCI_Chess960`
     * option.
     */
    private val info = UciInfo(position, table)

    /**
     * Whether to play one of the moves the search found nearly as good as the best, drawn at random. Off by default: a
     * rating list varies its games with an opening book of its own, and plays then the Holt the matches measured,
     * where a move drawn costs a little and the wider look at the root it needs costs a little more. Play against
     * people, where Holt should not play the same game twice against the same opponent, turns it on. See
     * [Search.nearBest] and [chosen].
     */
    private var randomizeRootMoves = false

    /** How far below the best a move may score and still be drawn, in centipawns: what `RootMoveDelta` says. */
    private var rootMoveDelta = RootSearch.NEAR_BEST_DELTA

    private var moveOverhead = Limits.OVERHEAD_MILLIS

    /**
     * The last move of the game, by the position's own count, on which a move may be drawn: after it the search's best
     * is played and the search is not asked for anything else.
     *
     * Drawing through the whole game lost strength, a second choice now and then adding up over a game. Not playing
     * the same game twice needs only the opening to differ, so the draw stops where the opening does; see `doc/uci.md`
     * for the match that set it.
     */
    private var randomizeUntilMove = RANDOMIZE_UNTIL_MOVE

    /**
     * Whether the GUI will have the engine think on the opponent's time, which is what `Ponder` says. The protocol has
     * the engine name the reply it expects, `bestmove e2e4 ponder e7e5`, only where the GUI is going to use it.
     */
    private var ponderOption = false

    /**
     * How many lines the GUI wants to see, which is what `MultiPV` says. One is the search as it was: a single line,
     * with no `multipv` in it. More is for analysis, where each of the best moves is searched for in turn and reported
     * under its number; the move played is still the first line's, and no move is drawn among the near best.
     */
    private var multiPv = 1

    /** The answer held back until the GUI says `stop`, or `ponderhit`, see [Held]. Null when nothing is held. */
    private var held: Held? = null

    /** The thread searching, or holding a book move back until the GUI asks for it. Null when the engine is idle. */
    private var worker: Thread? = null

    /**
     * The move the last exact `info` line of the search under way began its line with, or none where nothing has been
     * written yet or the last line was a bound. What is played is told again before `bestmove` wherever it is not
     * this, see [tellPlayed]. Written and read only on the thread that searches.
     */
    private var shown = Move.NONE

    /** Held while writing, since a search reports from its own thread while commands are answered from another. */
    private val pen = Any()

    /**
     * What a GUI may set, in the order it is told. Each option is announced to the GUI and carried out here, and
     * nowhere else; see [UciOption].
     */
    private val options =
        listOf(
            UciOption.spin("Hash", DEFAULT_HASH_MEGABYTES, MIN_HASH_MEGABYTES, MAX_HASH_MEGABYTES) { megabytes ->
                tableSized = true
                resizeTable(megabytes)
            },
            UciOption.spin("Threads", 1, 1, ParallelSearch.MAX_THREADS) { wanted -> dropGroup { threads = wanted } },
            UciOption.button("Clear Hash") {
                stopSearch()
                table.clear()
            },
            UciOption.string("SyzygyPath", ::useTablebases),
            UciOption.string("EvalFile", ::useNetwork),
            UciOption.check("OwnBook", false) { ownBook = it },
            UciOption.string("BookFile", ::useBook),
            UciOption.check("UCI_Chess960", false) { info.chess960 = it },
            UciOption.check("RandomizeRootMoves", false) { on -> dropGroup { randomizeRootMoves = on } },
            UciOption.spin("RootMoveDelta", RootSearch.NEAR_BEST_DELTA, 0, MAX_ROOT_MOVE_DELTA) { delta ->
                dropGroup { rootMoveDelta = delta }
            },
            UciOption.spin("RandomizeUntilMove", RANDOMIZE_UNTIL_MOVE, 0, MAX_RANDOMIZE_UNTIL_MOVE) {
                randomizeUntilMove = it
            },
            UciOption.spin("MoveOverhead", Limits.OVERHEAD_MILLIS, 0L, MAX_MOVE_OVERHEAD) { moveOverhead = it },
            UciOption.check("Ponder", false) { ponderOption = it },
            UciOption.spin("MultiPV", 1, 1, MAX_MULTI_PV) { lines ->
                stopSearch()
                multiPv = lines
            },
        )

    init {
        setUp(FEN.STARTING_POSITION)
    }

    private fun output(line: String) {
        synchronized(pen) { send(line) }
    }

    /** Reads commands until `quit` arrives or the input runs out, which is how a GUI that has gone away reads. */
    fun run() {
        while (true) {
            val line = input.readLine() ?: break

            if (!handle(line)) break
        }

        stopSearch()
    }

    /** Handles one command, answering false once the engine has been told to quit. */
    fun handle(line: String): Boolean {
        val tokens = line.trim().split(WHITESPACE).filter { it.isNotEmpty() }

        // A leading word the engine does not know is passed over rather than the line dropped, so
        // that "joho position startpos" still sets the position up, as the protocol asks.
        val start = tokens.indexOfFirst { it in COMMANDS }
        if (start < 0) return true

        val command = tokens[start]
        val arguments = tokens.subList(start + 1, tokens.size)

        try {
            when (command) {
                "uci" -> identify()
                "isready" -> ready()
                "setoption" -> setOption(arguments)
                "ucinewgame" -> newGame()
                "position" -> setPosition(arguments)
                "go" -> go(arguments)
                "stop" -> stopSearch()
                "quit" -> return false
                "ponderhit" -> ponderHit()
                "bench" -> bench(arguments)
                "tune" -> listTunables()
                // Taken and ignored: there is nothing extra to report.
                "debug" -> Unit
            }
        } catch (e: Throwable) {
            // A GUI sending something the engine cannot make sense of should not be able to take
            // the engine down with it, and neither should the memory running out on a `go` after a
            // `Threads` the heap has no room for, which at 512 MB it has not for 256. That is an
            // error rather than an exception, and let through it ended this thread, and with it
            // the engine, with nothing said to the GUI; its trace goes to the error stream, as a
            // search's does in [searchAndAnswer].
            // The exception itself where it has no message to give, as a null pointer may not.
            output("info string $command failed: ${e.message ?: e}")
            if (e is Error) e.printStackTrace()

            // A `go` that failed before its search was started has sent no move, and the GUI has
            // no other way of learning that none is coming.
            if (command == "go") output("bestmove $NO_MOVE")
        }

        return true
    }

    /** Waits for a running search to finish of its own accord, unlike [stopSearch], which cuts it short. */
    fun awaitSearch() {
        worker?.join()
        worker = null
    }

    private fun identify() {
        output("id name $NAME_AND_VERSION")
        output("id author $AUTHOR")
        options.forEach { output(it.announcement) }
        output("uciok")
    }

    private fun setOption(arguments: List<String>) {
        val nameAt = arguments.indexOf("name")
        if (nameAt < 0) return

        val valueAt = arguments.indexOf("value")

        // An option name may be several words long, so both parts run to the next keyword.
        val name = arguments.subList(nameAt + 1, if (valueAt < 0) arguments.size else valueAt).joinToString(" ")
        val value = if (valueAt < 0) "" else arguments.subList(valueAt + 1, arguments.size).joinToString(" ")

        options.firstOrNull { it.matches(name) }?.set(value)
    }

    /** Points the searches at the endgame tables in [path], or at none where it is null. */
    private fun useTablebases(path: String?) {
        dropGroup {
            // Only a search could still be reading the old tables, and it has just been stopped.
            tablebases?.close()
            tablebases = null
        }

        if (path == null) return

        // A file that is no table, or not all there, is said the first time a search needs it,
        // from that search's thread, and the search goes on without it.
        val found = Tablebases.open(path) { output("info string tablebase left out: $it") }
        tablebases = found
        output("info string found $found")
    }

    /**
     * Sizes the table to [megabytes]. A size the virtual machine was not started with the memory for is said and the
     * table kept at its old size, emptied, since a table of many gigabytes can be asked of an engine started with a
     * small heap.
     *
     * The search that may be running is stopped first, as for `Clear Hash` and every option a group is built from: its
     * threads read the table as they go, and one swapped out under them is read half old and half new.
     */
    private fun resizeTable(megabytes: Int) {
        stopSearch()

        try {
            table.resize(megabytes)
        } catch (_: OutOfMemoryError) {
            output("info string no memory for a table of $megabytes MB, start the engine with a larger -Xmx")
        }
    }

    /** Gives the table the default size where no `Hash` has given it one, once. */
    private fun sizeTable() {
        if (tableSized) return
        tableSized = true
        resizeTable(DEFAULT_HASH_MEGABYTES)
    }

    /**
     * Has the engine judge positions by the network in the file at [path], or by the one in the jar where it is null.
     */
    private fun useNetwork(path: String?) {
        dropGroup {
            // A board told to keep a network's sums stops being told.
            position.accumulator = null
            evaluators = Evaluators.DEFAULT
        }

        if (path == null) return

        val file = File(path)

        if (file.isFile) {
            val network = Network.read(file)
            evaluators = Evaluators.of(network)
            output("info string network ${file.name}, ${network.shape}")
        } else {
            output("info string no network at $path, playing with the one in the jar")
        }
    }

    /** Reads the opening book in the file at [path], or goes without one where it is null. */
    private fun useBook(path: String?) {
        book = null

        if (path == null) return

        book = Book.read(File(path)) { output("info string $it") }
        book?.let { output("info string book ${File(path).name}, ${it.size} moves") }
    }

    /**
     * Answers `isready`, warming the engine up first where there is something not yet warmed and nothing is being
     * searched: `isready` is the one moment a GUI has said it will wait. Asked in the middle of a search, as a GUI
     * may, it is answered at once. See [WarmUp]. The first time, the [notes] are said before `readyok`, and nothing
     * else is. They come after the warming up, so that they take nothing from its time and one that fails cannot keep
     * it from being done.
     *
     * It is answered where the warming up fails as well, and the failure is said after it, as [handle] says any: a GUI
     * waits for `readyok` and nothing else, and the engine that has not been warmed plays all the same.
     */
    private fun ready() {
        try {
            if (worker?.isAlive != true) {
                warmUp?.run(evaluators, tablebases, book)
                sizeTable()
            }
        } finally {
            if (!noted) {
                noted = true
                runCatching(notes).getOrDefault(emptyList()).forEach { output("info string $it") }
            }
            output("readyok")
        }
    }

    /**
     * Answers `bench [depth]`, Holt's own word beside the protocol's: the fixed positions searched to the depth given,
     * [Bench.DEFAULT_DEPTH] unless one is, with a line for each and the totals last. Run on this thread, since whoever
     * asks is waiting for the number and nothing else is to be searched meanwhile. See [Bench].
     */
    private fun bench(arguments: List<String>) {
        stopSearch()

        val depth =
            arguments.firstOrNull()?.toIntOrNull()?.let { Depth(it.coerceIn(1, MAX_PLY)) } ?: Bench.DEFAULT_DEPTH
        val result = Bench(evaluators).run(depth, report = ::output)

        output("bench depth $depth: $result")
    }

    /**
     * Answers `tune`, Holt's own word beside the protocol's: every number the search runs on that a tuning run may
     * set, one a line with its value and its range, for the driver of a run to read. See [Tuning].
     */
    private fun listTunables() = Tuning.all.forEach { output("tune $it") }

    private fun newGame() {
        // What the searches learned belongs to the game they learned it in, and so does what the
        // table holds.
        dropGroup { table.clear() }

        setUp(FEN.STARTING_POSITION)
    }

    private fun setPosition(arguments: List<String>) {
        stopSearch()

        val movesAt = arguments.indexOf("moves")
        val placement = if (movesAt < 0) arguments else arguments.subList(0, movesAt)

        setUp(startingPosition(placement))

        if (movesAt < 0) return

        for (uci in arguments.subList(movesAt + 1, arguments.size)) {
            val move = position.moveFor(UciMove(uci))

            // Everything after a move that cannot be played describes a game this position never
            // had, so there is nothing sensible left to do with the line.
            if (move == Move.NONE) {
                output("info string unknown move $uci")
                return
            }

            position.make(move)
        }
    }

    /**
     * The position a `position` command starts from, given what comes before its `moves`.
     *
     * Holt's own words stand beside the protocol's: a Chess960 or Chess324 starting position by its number, so that
     * one can be set up without writing its FEN out. A number out of range is brought into it.
     */
    private fun startingPosition(placement: List<String>): FEN =
        when (placement.firstOrNull()) {
            "fen" -> FEN(placement.drop(1).joinToString(" "))
            "chess960" -> FEN.chess960(numberIn(placement, CHESS960_STANDARD, FEN.CHESS960_POSITIONS))
            "chess324" -> FEN.chess324(numberIn(placement, FEN.CHESS324_STANDARD, FEN.CHESS324_POSITIONS))
            else -> FEN.STARTING_POSITION
        }

    /** The number after the command word, brought into `0 until count`, or [standard] where there is none. */
    private fun numberIn(placement: List<String>, standard: Int, count: Int): Int =
        (placement.getOrNull(1)?.toIntOrNull() ?: standard).coerceIn(0, count - 1)

    /**
     * Starts again from [fen].
     *
     * The FEN is loaded over the board the engine already has, and the game the board held goes with what stood on it:
     * the moves the `position` command replays onto it afterwards are what lets a repetition be seen. The group of
     * searches is kept, and brought to the new game at the next `go`, see [group]: what it has learned of which moves
     * do well, after which moves, is still mostly true a move later, which is when a GUI sends the next position. Only
     * `ucinewgame` and a change to something it was built from drop it, see [dropGroup]. The transposition table is
     * kept too: it is keyed by position, so nothing in it becomes wrong by starting somewhere else.
     */
    private fun setUp(fen: FEN) {
        // Tried on a board of its own first, so that a FEN the engine cannot read leaves it playing
        // the game it already had rather than half of another one.
        trial.load(fen)

        position.load(fen)
    }

    /**
     * The threads that will search the position as it now stands, built if they have not been already.
     *
     * Each of them wants a board of its own holding the same game, copied from this one, so the group cannot be made
     * until the position is finished with. A `position` command is not finished with until its moves have been played
     * onto the board, which is why this waits to be asked rather than being built in [setUp].
     *
     * A group a search fell over in is built again too: what it holds is no longer to be trusted, see
     * [ParallelSearch.broken].
     */
    private fun group(): ParallelSearch =
        search?.takeUnless { it.broken }?.also { it.follow() }
            ?: ParallelSearch(
                    position,
                    evaluators,
                    table,
                    threads,
                    tablebases,
                    SearchOptions(nearBest = randomizeRootMoves, nearBestDelta = rootMoveDelta),
                )
                .also { search = it }

    /**
     * Stops the search that may be running and drops the group, then makes [change] to something the group was built
     * from.
     *
     * A group is built around its boards, their evaluators, the tables and the options it was given, see [group], so a
     * different one of any of them is a different group rather than a setting on this one, and the next `go` builds it
     * afresh. What the searches had learned of the game goes with them: right where the game is a new one, and the
     * price of changing the rest in the middle of one, which a GUI seldom does.
     */
    private fun dropGroup(change: () -> Unit) {
        stopSearch()
        search = null
        change()
    }

    /** What a search is started with, and what is needed to answer once it is over. See [startSearch]. */
    private class SearchRequest(
        /** What the search may spend, as the clock stood on `go`. */
        val budget: SearchBudget,
        /** When the `go` arrived, by [System.nanoTime]: what the GUI's clock is measured from. */
        val started: Long,
        /** What holds the answer back until the GUI asks for it, or null where it is given as soon as it is found. */
        val held: Held?,
    )

    /**
     * An answer held back until the GUI asks for it: what a `go` with `ponder` or `infinite` in it gets.
     *
     * The protocol does not let such a search answer by itself, however soon it has run out of depth or found a mate,
     * or even where the position has no move to find: the answer waits for `stop`, or for `ponderhit` where the search
     * is pondering, which is what [await] waits for and [release] tells.
     *
     * A pondering search thinks on the opponent's time, about the move the opponent is expected to play, and the clock
     * the GUI sent is the one the answer will be played against, which does not start until the opponent has played
     * the move: so the search runs without one until the `ponderhit`, and is given [maxMillis] and [softMillis] then.
     * See [ponderHit].
     */
    private class Held(
        /** What the move is allowed once the clock runs, and what it is meant to take. See [Limits.millisFor]. */
        val maxMillis: Long,
        val softMillis: Long,
        /** Whether the search is pondering, so that a `ponderhit` is for it. Over once the `ponderhit` has come. */
        var pondering: Boolean,
        /** Whether the `go` said `infinite`, so that the answer waits for `stop` whatever else is said. */
        val infinite: Boolean,
    ) {
        private val latch = CountDownLatch(1)

        fun await() = latch.await()

        fun release() = latch.countDown()
    }

    private fun go(arguments: List<String>) {
        // The clock the GUI is watching started when it sent the command, not when the search gets
        // going, so everything between the two is counted against the move.
        val started = System.nanoTime()

        stopSearch()
        sizeTable()

        val limits = Limits.parse(arguments, moveOverhead)
        val allowed = limits.millisFor(position.colorToMove)
        val soft = limits.softMillisFor(position.colorToMove)

        // A pondering or an infinite search holds its answer back, and a pondering one keeps what
        // the clock will allow from the moment of `ponderhit` for then. See [Held].
        val held =
            if (limits.ponder || limits.infinite)
                Held(allowed, soft, pondering = limits.ponder, infinite = limits.infinite)
            else null
        this.held = held

        if (ownBook && answerFromBook(held)) return

        // No limit while it ponders, the clock not running, and none to an infinite search.
        val budget =
            SearchBudget(
                limits.depth,
                limits.nodes,
                maxMillis = if (held == null) allowed else Long.MAX_VALUE,
                softMillis = if (held == null) soft else Long.MAX_VALUE,
            )

        startSearch(SearchRequest(budget, started, held))
    }

    /**
     * Plays the move the book has for this position, if it has one, and says whether it did.
     *
     * Nothing is searched, so nothing of the clock is spent, and because the book draws among its moves by weight the
     * game takes a different turn each time. See [Book].
     */
    private fun answerFromBook(held: Held?): Boolean {
        val fromBook = book?.moveFor(position, random) ?: Move.NONE

        if (fromBook == Move.NONE) return false

        output("info string book move ${uci(fromBook)}")

        if (held == null) {
            output("bestmove ${uci(fromBook)}")
        } else {
            worker =
                thread(name = "$NAME book", isDaemon = true) {
                    held.await()
                    output("bestmove ${uci(fromBook)}")
                }
        }

        return true
    }

    /** Runs [request] on a thread of its own, on the group of searches, which is built first where there is none. */
    private fun startSearch(request: SearchRequest) {
        val searching = group()

        // Asked for the moves nearly as good as the best only while one of them may be played.
        searching.findNearBest(varying() && multiPv == 1)
        searching.findLines(multiPv)

        // Cleared here rather than on the search's own thread, so that a stop arriving straight
        // after cannot be cleared by the very search it was meant to stop.
        searching.clearStop()

        worker = thread(name = "$NAME search", isDaemon = true) { searchAndAnswer(searching, request) }
    }

    /** Runs the search to its end on the thread it has been given, and sends the GUI the move it came to. */
    private fun searchAndAnswer(searching: ParallelSearch, request: SearchRequest) {
        // The GUI waits for a move and has no other way of learning that one is not
        // coming, so one is sent whatever happens in here.
        val best =
            try {
                // Whatever went by between the `go` and here was on the GUI's clock.
                val budget = request.budget.late(millisSince(request.started))

                shown = Move.NONE
                val result =
                    searching.search(budget, onBound = { report(it, request.started) }) { report(it, request.started) }
                val played = chosen(result)

                tellPlayed(result, played, request.started)

                played.move
            } catch (e: Throwable) {
                // An error as well as an exception: a stack overflow or the memory running out
                // would otherwise end this thread with no move sent, and the GUI would wait for
                // ever. The trace goes to the error stream for whoever reads it.
                output("info string search failed: ${e.message ?: e}")
                if (e is Error) e.printStackTrace()
                Move.NONE
            }

        // A thread that fell over still let the others answer, so it is worth saying and
        // not worth stopping for. The group is built again at the next `go`; see [group]. An
        // error's trace goes to the error stream, as above.
        searching.failure?.let {
            output("info string search thread failed: ${it.message ?: it}")
            if (it is Error) it.printStackTrace()
        }

        // A search that ended of its own accord, out of depth or on a mate, still has to
        // wait where its answer is held back, for the GUI's `ponderhit` or `stop`.
        request.held?.await()

        output("bestmove ${if (best == Move.NONE) NO_MOVE else uci(best) + ponderAfter(best)}")
    }

    /**
     * What the GUI says when the opponent has played the move that was being pondered on: the clock now runs, and the
     * search that has been thinking all along is given what is left of it.
     *
     * Nothing is restarted, since the search is on the very position the game has come to, and everything it has
     * learnt stands. A `ponderhit` with nothing being pondered is taken and ignored, as the protocol allows, and after
     * the `ponderhit` an infinite search keeps its answer back until `stop` all the same.
     */
    private fun ponderHit() {
        val hit = held?.takeIf { it.pondering } ?: return

        search?.ponderHit(maxMillis = hit.maxMillis, softMillis = hit.softMillis)
        hit.pondering = false

        if (hit.infinite) return

        held = null
        hit.release()
    }

    /**
     * ` ponder e7e5` after the move to play, the reply the search expects to it, where the GUI has said it will ponder
     * and the transposition table holds a reply that can be played; otherwise nothing.
     *
     * Read out of the table the way the line shown is, the position being the one the move leads to. Called from the
     * search's own thread once the search is over, so the board is its own and is put back.
     */
    private fun ponderAfter(best: Move): String {
        if (!ponderOption || !position.legalMoves.contains(best)) return ""

        position.make(best)
        val reply = table.probe(position.zobristKey).move
        val playable = reply != Move.NONE && position.legalMoves.contains(reply)
        val written = if (playable) " ponder ${uci(reply)}" else ""
        position.unmake()

        return written
    }

    private fun uci(move: Move): String = info.notation(move)

    /** Whether a move may be drawn in the position as it stands: the option on, and the game not yet past the move. */
    private fun varying(): Boolean = randomizeRootMoves && position.fullMoveCount <= randomizeUntilMove

    /**
     * The move to play, with its score: the best, or with `RandomizeRootMoves` on, one drawn among the moves the
     * search found nearly as good as it, the best included, each with its own exact score. A list the search could not
     * vouch for is empty, and the best move is then played as it always was.
     */
    private fun chosen(result: SearchResult): RootLine {
        val best = RootLine(result.bestMove, result.score)
        val near = result.nearBest

        if (!varying() || near.size < 2) return best

        val line = near[random.nextInt(near.size)]

        if (line.move != result.bestMove) {
            output(
                "info string playing ${uci(line.move)}, one of ${near.size} moves within $rootMoveDelta of ${uci(result.bestMove)}"
            )
        }

        return line
    }

    /**
     * Writes an `info` line for the move about to be played, [played], where the last line written was not one for it:
     * the GUI takes the last line as the engine's word on the move it plays, the score it adjudicates on and the line
     * it shows, and fastchess warns of a `bestmove` that its last line does not begin with.
     *
     * Three things leave the last line saying something else. A move drawn among those nearly as good as the best is
     * not the best that was reported; see [chosen]. A group of threads answers with whichever thread searched deepest,
     * where the lines written are the first thread's; see [ParallelSearch.search]. And a line marking a bound, written
     * when an aspiration pass failed, is a passing word that a GUI reading the final score passes over, and is not to
     * be the last; see [RootSearch.aspirate]. The line written here has [result]'s depth and count, the played move's
     * own exact score, and the line the table holds after it, as every line does.
     */
    private fun tellPlayed(result: SearchResult, played: RootLine, started: Long) {
        if (played.move == Move.NONE || played.move == shown) return

        report(result.copy(bestMove = played.move, score = played.score, bound = Bound.EXACT), started)
    }

    /** Asks a running search to stop, and waits for it, since the GUI is owed a move before anything else happens. */
    private fun stopSearch() {
        val running = worker ?: return

        search?.stop()

        // A search holding its answer back until the GUI asked for it has been asked.
        held?.release()
        held = null

        running.join()
        worker = null
    }

    private fun report(result: SearchResult, started: Long) {
        val millis = millisSince(started)

        shown = if (result.bound == Bound.EXACT) result.bestMove else Move.NONE

        info.lines(result, millis, multiPv, tablebases != null).forEach(::output)
    }

    companion object {
        const val NAME = "Holt"

        /**
         * The name with the version the jar's manifest gives, which the release build takes from its tag, so that a
         * rating list tells one release from the next; the bare name where there is no jar, as in the tests.
         */
        val NAME_AND_VERSION: String =
            listOfNotNull(NAME, Uci::class.java.`package`?.implementationVersion).joinToString(" ")

        const val AUTHOR = "Frode Bjerkholt"

        /** The least the table can be made, as in Stockfish. */
        const val MIN_HASH_MEGABYTES = 1

        /** As large as the table can be made. */
        const val MAX_HASH_MEGABYTES = TranspositionTable.MAX_MEGABYTES

        /** What CCRL asks an engine to come with, beside one thread. */
        const val DEFAULT_HASH_MEGABYTES = 256

        /** The Chess960 number of the ordinary starting position, which `position chess960` without one sets up. */
        const val CHESS960_STANDARD = 518
        /** The most `RootMoveDelta` may be set to: ten pawns, which is any move at all in most positions. */
        const val MAX_ROOT_MOVE_DELTA = 1000

        /** The most lines `MultiPV` may ask for, which is as many as a position has moves. */
        const val MAX_MULTI_PV = MoveList.MAX_MOVES

        const val MAX_MOVE_OVERHEAD = 5000L

        const val RANDOMIZE_UNTIL_MOVE = 8

        const val MAX_RANDOMIZE_UNTIL_MOVE = 1000

        /** What the protocol asks for when there is no move to make, because the game is already over. */
        const val NO_MOVE = "(none)"

        private val COMMANDS =
            setOf(
                "uci",
                "debug",
                "isready",
                "setoption",
                "ucinewgame",
                "position",
                "go",
                "stop",
                "ponderhit",
                "quit",
                "bench",
                "tune",
            )
    }
}

/** Plays as a UCI engine on standard input and output until told to quit. The jar's main class, `Holt`, starts it. */
fun runEngine() {
    Network.requireVectorApi()

    val out = System.out

    Uci(
            System.`in`.bufferedReader(),
            { line ->
                out.println(line)
                out.flush()
            },
            warmUpDepth = WarmUp.DEPTH,
            notes = { listOfNotNull(LargePages.advice()) },
        )
        .run()
}
