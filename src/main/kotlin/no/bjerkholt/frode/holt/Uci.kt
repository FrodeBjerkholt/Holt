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
@file:JvmName("Holt")

package no.bjerkholt.frode.holt

import java.io.BufferedReader
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * The legal move [uci] names in long algebraic notation, or [Move.NONE] if this position has no such move.
 *
 * Castling answers to both of its names, the king's two squares as in `e1g1` and the king onto its own rook as in
 * `e1h1`, which is how Chess960 writes it. A plain move of the king is taken before either: in Chess960 a king may
 * have both a step to a square and a castling that lands there, which is the reason the rook's square is the name used
 * when Chess960 is being played.
 */
fun Position.moveFor(uci: String): Move {
    if (uci.length < 4) return Move.NONE

    val from = Square[uci.substring(0, 2)]
    val to = Square[uci.substring(2, 4)]
    val promoteTo = if (uci.length > 4) PieceType.fromLetter(uci[4]) else PieceType.NONE

    var castling = Move.NONE

    for (move in legalMoves) {
        if (move.from != from) continue

        if (move.type == MoveType.CASTLING) {
            if (move.to == to || move.castlingKingDestination == to) castling = move
            continue
        }

        if (move.to != to) continue

        // Only a promotion is asked what it promotes to: every other move type leaves those bits
        // unset and would answer with a knight.
        if (promoteTo != PieceType.NONE && move.promoteTo != promoteTo) continue

        return move
    }

    return castling
}

/**
 * What a `go` command asked the engine to do.
 *
 * Everything is optional, and anything left out means the search is not limited that way. A `go` naming none of them
 * runs until the GUI says `stop`.
 */
data class Limits(
    val depth: Depth = Search.MAX_DEPTH,
    val nodes: Long = Long.MAX_VALUE,
    val moveMillis: Long = 0,
    val whiteMillis: Long = 0,
    val blackMillis: Long = 0,
    val whiteIncrement: Long = 0,
    val blackIncrement: Long = 0,
    val movesToGo: Int = 0,
    val infinite: Boolean = false,
    /**
     * Whether the search is to be run on the move the opponent is expected to play, with the clock not running until
     * the GUI says `ponderhit`. See [Uci.ponderHit].
     */
    val ponder: Boolean = false,
    /**
     * Held back from every move for the time it takes to notice the clock and answer the GUI. See [OVERHEAD_MILLIS].
     */
    val overheadMillis: Long = OVERHEAD_MILLIS,
) {

    /**
     * The most the side to move may spend, or [Long.MAX_VALUE] when nothing is pressing.
     *
     * A `movetime` is an instruction and is obeyed. A clock is a budget, and a move's share of it is worked out by
     * [shareFor]. What a move is meant to take is a part of that share, see [softMillisFor], and what it may take is
     * [HARD_SHARES] of them: the room a search is given to finish the iteration it is in the middle of, or to settle a
     * best move that keeps changing. It is held to half the clock whatever the share says, so that one bad guess at
     * how long a move would take cannot lose the game on time.
     */
    fun millisFor(whiteToMove: Boolean): Long {
        if (infinite) return Long.MAX_VALUE
        if (moveMillis > 0) return (moveMillis - overheadMillis).coerceAtLeast(1)

        val share = shareFor(whiteToMove)
        if (share == NO_CLOCK) return Long.MAX_VALUE

        val remaining = if (whiteToMove) whiteMillis else blackMillis

        return ((share * HARD_SHARES).coerceAtMost(remaining / 2) - overheadMillis).coerceAtLeast(1)
    }

    /**
     * What the side to move is meant to spend: once a search has used this much it does not begin another iteration.
     * [Long.MAX_VALUE] where there is no clock to budget, a `movetime` included, which is to be spent and not saved.
     *
     * [SOFT_PERCENT] of the move's share rather than the whole of it, for two reasons. An iteration takes two or three
     * times as long as the one before it, so a search that stops at the first iteration to end past the mark has on
     * average spent a good deal more than the mark. And the search stretches the mark itself where the best move has
     * only just changed, see [Search.search], which has to be paid for out of the moves where it has not.
     */
    fun softMillisFor(whiteToMove: Boolean): Long {
        if (infinite || moveMillis > 0) return Long.MAX_VALUE

        val share = shareFor(whiteToMove)
        if (share == NO_CLOCK) return Long.MAX_VALUE

        return (share * SOFT_PERCENT / 100).coerceAtMost(millisFor(whiteToMove)).coerceAtLeast(1)
    }

    /**
     * The side to move's share of its clock for this move, or [NO_CLOCK] where it has none: an even part of what is
     * left over the moves the engine expects to still have to play, plus most of the increment, since the increment
     * comes back after the move.
     */
    private fun shareFor(whiteToMove: Boolean): Long {
        val remaining = if (whiteToMove) whiteMillis else blackMillis
        if (remaining <= 0) return NO_CLOCK

        val increment = if (whiteToMove) whiteIncrement else blackIncrement
        val moves = if (movesToGo > 0) movesToGo else EXPECTED_MOVES

        return remaining / moves + increment * 3 / 4
    }

    companion object {
        /**
         * Held back from every move for the time it takes to notice the clock and answer the GUI, unless the GUI has
         * said otherwise through the `MoveOverhead` option: a slow link or a busy machine wants more.
         */
        const val OVERHEAD_MILLIS = 30L

        /** Moves the game is assumed to have left when the GUI does not say. */
        const val EXPECTED_MOVES = 30

        /** How much of a move's share of the clock the move is meant to take, in hundredths. See [softMillisFor]. */
        const val SOFT_PERCENT = 60

        /** How many of its shares of the clock a move may take at the most. See [millisFor]. */
        const val HARD_SHARES = 3

        /** What [shareFor] answers for a side with no clock running. */
        private const val NO_CLOCK = -1L

        /**
         * Reads the arguments of a `go` command.
         *
         * Each keyword takes the token after it, so anything unrecognised, such as the moves after `searchmoves`, is
         * passed over rather than upsetting what follows.
         */
        fun parse(arguments: List<String>, overheadMillis: Long = OVERHEAD_MILLIS): Limits {
            var limits = Limits(overheadMillis = overheadMillis)

            arguments.forEachIndexed { index, token ->
                val value = arguments.getOrNull(index + 1)

                limits =
                    when (token) {
                        "depth" ->
                            limits.copy(depth = Depth(value.asInt(limits.depth.plies).coerceIn(1, Search.MAX_PLY)))
                        "nodes" -> limits.copy(nodes = value.asLong(limits.nodes).coerceAtLeast(1))
                        "movetime" -> limits.copy(moveMillis = value.asLong(limits.moveMillis))
                        // A clock that has run out, or run past nought as some GUIs let it, is
                        // still
                        // a clock. Read as it stands it would look like no clock at all, and the
                        // engine would think until it was told to stop.
                        "wtime" -> limits.copy(whiteMillis = value.asLong(limits.whiteMillis).coerceAtLeast(1))
                        "btime" -> limits.copy(blackMillis = value.asLong(limits.blackMillis).coerceAtLeast(1))
                        "winc" -> limits.copy(whiteIncrement = value.asLong(limits.whiteIncrement))
                        "binc" -> limits.copy(blackIncrement = value.asLong(limits.blackIncrement))
                        "movestogo" -> limits.copy(movesToGo = value.asInt(limits.movesToGo))
                        "infinite" -> limits.copy(infinite = true)
                        "ponder" -> limits.copy(ponder = true)
                        else -> limits
                    }
            }

            return limits
        }

        private fun String?.asInt(fallback: Int): Int = this?.toIntOrNull() ?: fallback

        private fun String?.asLong(fallback: Long): Long = this?.toLongOrNull() ?: fallback
    }
}

/**
 * The protocol loop, reading commands from a GUI and writing the engine's replies back.
 *
 * Commands are read on the thread that called [run] while a search runs on its own, which is what lets `stop` and
 * `isready` be answered while the engine is thinking rather than once it has finished.
 */
class Uci(
    private val input: BufferedReader,
    private val send: (String) -> Unit,
    /** How long the first `isready` spends searching before it is answered, or nought not to. See [warmUp]. */
    private val warmUpMillis: Long = 0,
    /** What draws a book move and a move among those nearly as good as the best; a test hands one it can predict. */
    private val random: Random = Random.Default,
) {

    private val table = TranspositionTable()

    /** Whether [warmUp] has had its turn, which it gets once. */
    private var warmedUp = false

    /**
     * The one board the game is kept on. It is loaded afresh for every `position` command rather than replaced, since
     * the searches in [search] are built around it and are kept from move to move.
     */
    private val position = DefaultChess()

    /** Cleared rather than rebuilt whenever a new game begins or the thread count moves on. See [group]. */
    private var search: ParallelSearch? = null

    /**
     * Threads a search is to run on, which takes effect at the next position rather than in the middle of a search.
     */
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
     * Whether the GUI is playing Chess960, which changes one thing on the wire: castling is written as the king onto
     * its own rook, `e1h1`, since with the king and rooks anywhere on the back rank the king's two squares can name a
     * plain step as well. Moves are read either way whatever this says; see [moveFor].
     */
    private var chess960 = false

    /**
     * Whether to play one of the moves the search found nearly as good as the best, drawn at random, and how far below
     * the best such a move may score. On by default, so that Holt does not play the same game twice against the same
     * opponent; a match or a suite wanting the search's own answer every time turns it off. See [Search.nearBest] and
     * [chosen].
     */
    private var randomizeRootMoves = true

    /** What the GUI asked to be held back from every move, in milliseconds. See [Limits.overheadMillis]. */
    private var moveOverhead = Limits.OVERHEAD_MILLIS
    private var rootMoveDelta = Search.NEAR_BEST_DELTA

    /**
     * The last move of the game, by the position's own count, on which a move may be drawn: after it the search's best
     * is played and the search is not asked for anything else.
     *
     * Drawing through the whole game was measured and lost 32.5 Elo, give or take 22, over 493 games: on the openings
     * of those games a move other than the best was played one time in eight, and seven or eight second choices a game
     * is what that is made of. Not playing the same game twice needs only the opening to differ, so the draw stops
     * where the opening does: drawn until move eight it played level with the search's own choice, 245-216-539 over
     * 1,000 games, ten Elo up, give or take 15.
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

    /**
     * Held by the search that is pondering until the GUI says what came of it, `ponderhit` or `stop`. The protocol
     * does not let a pondering engine answer by itself, however soon the search has run out of depth or found a mate,
     * so the answer waits on this. Null when nothing is being pondered.
     */
    private var ponderLatch: CountDownLatch? = null

    /** What the move is allowed once the opponent has played the move pondered on. See [ponderHit]. */
    @Volatile private var ponderMillis = Long.MAX_VALUE
    @Volatile private var ponderSoftMillis = Long.MAX_VALUE

    private var worker: Thread? = null

    /** Held while writing, since a search reports from its own thread while commands are answered from another. */
    private val pen = Any()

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
                // Taken and ignored: there is nothing extra to report.
                "debug" -> Unit
            }
        } catch (e: Exception) {
            // A GUI sending something the engine cannot make sense of should not be able to take
            // the engine down with it.
            output("info string $command failed: ${e.message}")
        }

        return true
    }

    /** Waits for a running search to finish of its own accord, unlike [stopSearch], which cuts it short. */
    fun awaitSearch() {
        worker?.join()
        worker = null
    }

    private fun identify() {
        output("id name $NAME")
        output("id author $AUTHOR")
        output(
            "option name Hash type spin default ${TranspositionTable.DEFAULT_MEGABYTES} " +
                "min $MIN_HASH_MEGABYTES max $MAX_HASH_MEGABYTES"
        )
        output("option name Threads type spin default 1 min 1 max ${ParallelSearch.MAX_THREADS}")
        output("option name Clear Hash type button")
        output("option name SyzygyPath type string default <empty>")
        output("option name EvalFile type string default <empty>")
        output("option name OwnBook type check default false")
        output("option name BookFile type string default <empty>")
        output("option name UCI_Chess960 type check default false")
        output("option name RandomizeRootMoves type check default true")
        output("option name RootMoveDelta type spin default ${Search.NEAR_BEST_DELTA} min 0 max $MAX_ROOT_MOVE_DELTA")
        output(
            "option name RandomizeUntilMove type spin default $RANDOMIZE_UNTIL_MOVE min 0 max $MAX_RANDOMIZE_UNTIL_MOVE"
        )
        output("option name MoveOverhead type spin default ${Limits.OVERHEAD_MILLIS} min 0 max $MAX_MOVE_OVERHEAD")
        output("option name Ponder type check default false")
        output("option name MultiPV type spin default 1 min 1 max $MAX_MULTI_PV")
        output("uciok")
    }

    private fun setOption(arguments: List<String>) {
        val nameAt = arguments.indexOf("name")
        if (nameAt < 0) return

        val valueAt = arguments.indexOf("value")

        // An option name may be several words long, so both parts run to wherever the next keyword
        // starts.
        val name = arguments.subList(nameAt + 1, if (valueAt < 0) arguments.size else valueAt).joinToString(" ")
        val value = if (valueAt < 0) "" else arguments.subList(valueAt + 1, arguments.size).joinToString(" ")

        when (name.lowercase()) {
            "hash" -> {
                val megabytes = value.toIntOrNull() ?: return
                table.resize(megabytes.coerceIn(MIN_HASH_MEGABYTES, MAX_HASH_MEGABYTES))
            }
            "threads" -> {
                val wanted = value.toIntOrNull() ?: return

                stopSearch()
                threads = wanted.coerceIn(1, ParallelSearch.MAX_THREADS)

                // A group is built around the boards it searches, so a different number of them is
                // a different group rather than a setting on this one.
                search = null
            }
            "clear hash" -> table.clear()
            "syzygypath" -> {
                stopSearch()

                // The old tables are closed first: only a search could still be reading them, and
                // the search has just been stopped.
                tablebases?.close()
                tablebases = null
                search = null

                if (value.isNotBlank() && value != "<empty>") {
                    val found = Tablebases.open(value)
                    tablebases = found
                    output("info string found $found")
                }
            }
            "evalfile" -> {
                stopSearch()

                // The searches were built around the evaluators they were given, so other
                // evaluators
                // are other searches. A board told to keep a network's sums stops being told.
                search = null
                position.accumulator = null
                evaluators = Evaluators.DEFAULT

                if (value.isNotBlank() && value != "<empty>") {
                    val file = File(value)

                    if (file.isFile) {
                        val network = Network.read(file)
                        evaluators = Evaluators.of(network)
                        output("info string network ${file.name}, ${network.shape}")
                    } else {
                        output("info string no network at $value, playing with the one in the jar")
                    }
                }
            }
            "ownbook" -> ownBook = value.equals("true", ignoreCase = true)
            "uci_chess960" -> chess960 = value.equals("true", ignoreCase = true)
            "randomizerootmoves" -> {
                stopSearch()
                randomizeRootMoves = value.equals("true", ignoreCase = true)

                // A search is built to look for the nearly-as-good moves or not, so the group is
                // built again.
                search = null
            }
            "rootmovedelta" -> {
                val delta = value.toIntOrNull() ?: return

                stopSearch()
                rootMoveDelta = delta.coerceIn(0, MAX_ROOT_MOVE_DELTA)
                search = null
            }
            "ponder" -> ponderOption = value.equals("true", ignoreCase = true)
            "multipv" -> {
                val lines = value.toIntOrNull() ?: return

                stopSearch()
                multiPv = lines.coerceIn(1, MAX_MULTI_PV)
            }
            "moveoverhead" -> value.toLongOrNull()?.let { moveOverhead = it.coerceIn(0L, MAX_MOVE_OVERHEAD) }
            "randomizeuntilmove" -> {
                val move = value.toIntOrNull() ?: return

                randomizeUntilMove = move.coerceIn(0, MAX_RANDOMIZE_UNTIL_MOVE)
            }
            "bookfile" -> {
                book = null

                if (value.isNotBlank() && value != "<empty>") {
                    book = Book.read(File(value)) { output("info string $it") }
                    book?.let { output("info string book ${File(value).name}, ${it.size} moves") }
                }
            }
        }
    }

    /**
     * Answers `isready`, warming the engine up first if this is the first time of asking and nothing is being
     * searched. Asked again later, in the middle of a search as a GUI may, it is answered at once.
     */
    private fun ready() {
        if (!warmedUp && worker?.isAlive != true) {
            warmedUp = true
            warmUp()
        }

        output("readyok")
    }

    /**
     * Searches a few positions for [warmUpMillis] between them and throws the answers away.
     *
     * A virtual machine that has just started reads the search as written, tens of times slower than it will run it
     * once it has seen which parts are worth compiling, and the first positions it meets also pay for every table that
     * is built on first use, the magic numbers among them. Left alone, all of that lands on the first moves of a game
     * with the clock running: started cold on an eight second clock, the first move took two seconds where it was
     * given a fifth of one, and was searched to a depth that played a rook pawn. `isready` is the one moment a GUI has
     * said it will wait, so that is when it is paid for instead. The searches use a table of their own, and leave
     * nothing behind but a warm machine.
     */
    private fun warmUp() {
        if (warmUpMillis <= 0) return

        val scratch = TranspositionTable(WARM_UP_MEGABYTES)

        WARM_UP_POSITIONS.forEach { fen ->
            val chess = DefaultChess()
            chess.load(FEN(fen))

            ParallelSearch(chess, evaluators, table = scratch, threads = 1)
                .search(Search.MAX_DEPTH, maxMillis = warmUpMillis / WARM_UP_POSITIONS.size)
        }
    }

    private fun newGame() {
        stopSearch()
        table.clear()

        // What the searches learned belongs to the game they learned it in.
        search = null

        setUp(FEN.STARTING_POSITION)
    }

    private fun setPosition(arguments: List<String>) {
        stopSearch()

        val movesAt = arguments.indexOf("moves")
        val placement = if (movesAt < 0) arguments else arguments.subList(0, movesAt)

        setUp(
            when (placement.firstOrNull()) {
                "fen" -> FEN(placement.drop(1).joinToString(" "))
                // Holt's own words, beside the protocol's: a Chess960 or Chess324 starting position
                // by its number, so that one can be set up without writing its FEN out. A number
                // out of range is brought into it.
                "chess960" ->
                    FEN.chess960(
                        (placement.getOrNull(1)?.toIntOrNull() ?: CHESS960_STANDARD).coerceIn(
                            0,
                            FEN.CHESS960_POSITIONS - 1,
                        )
                    )
                "chess324" ->
                    FEN.chess324(
                        (placement.getOrNull(1)?.toIntOrNull() ?: FEN.CHESS324_STANDARD).coerceIn(
                            0,
                            FEN.CHESS324_POSITIONS - 1,
                        )
                    )
                else -> FEN.STARTING_POSITION
            }
        )

        if (movesAt < 0) return

        for (uci in arguments.subList(movesAt + 1, arguments.size)) {
            val move = position.moveFor(uci)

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
     * Starts again from [fen].
     *
     * The position is built afresh rather than reloaded, both because a FEN is written over whatever the board already
     * held and because the moves replayed onto it are what lets a repetition be seen. The search goes with it, since
     * its killers and history describe the game being left behind. The transposition table is kept: it is keyed by
     * position, so nothing in it becomes wrong by starting somewhere else.
     */
    /** A time [limit] with the milliseconds already [gone] taken off it, where it is a limit at all. */
    private fun less(limit: Long, gone: Long): Long =
        if (limit == Long.MAX_VALUE) limit else (limit - gone).coerceAtLeast(1)

    private fun setUp(fen: FEN) {
        // Tried on a board of its own first, so that a FEN the engine cannot read leaves it playing
        // the game it already had rather than half of another one.
        DefaultChess().load(fen)

        position.load(fen)
    }

    /**
     * The threads that will search the position as it now stands, built if they have not been already.
     *
     * Each of them wants a board of its own holding the same game, copied from this one, so the group cannot be made
     * until the position is finished with. A `position` command is not finished with until its moves have been played
     * onto the board, which is why this waits to be asked rather than being built in [setUp].
     */
    private fun group(): ParallelSearch =
        search?.also { it.follow() }
            ?: ParallelSearch(position, evaluators, table, threads, tablebases) { board, index ->
                    Search(
                        board,
                        evaluators,
                        table,
                        thread = index,
                        threads = threads,
                        tablebases = tablebases,
                        nearBest = randomizeRootMoves,
                        nearBestDelta = rootMoveDelta,
                    )
                }
                .also { search = it }

    private fun go(arguments: List<String>) {
        // The clock the GUI is watching started when it sent the command, not when the search gets
        // going, so everything between the two is counted against the move.
        val started = System.nanoTime()

        stopSearch()

        val limits = Limits.parse(arguments, moveOverhead)

        // Pondering is thinking on the opponent's time, about the move it is expected to play. The
        // clock the GUI sent is the one the answer will be played against, and it does not start
        // until the opponent has played that move, so the search runs without one until it hears
        // `ponderhit`, and is held back from answering until then. See [ponderHit].
        val latch = if (limits.ponder) CountDownLatch(1) else null
        ponderLatch = latch

        // A move the book knows is played as it stands. Nothing is searched, so nothing of the
        // clock is spent, and
        // because the book draws among its moves by weight the game takes a different turn each
        // time. See [Book].
        if (ownBook) {
            val fromBook = book?.moveFor(position, random) ?: Move.NONE

            if (fromBook != Move.NONE) {
                output("info string book move ${uci(fromBook)}")

                if (latch == null) {
                    output("bestmove ${uci(fromBook)}")
                } else {
                    worker =
                        thread(name = "$NAME book", isDaemon = true) {
                            latch.await()
                            output("bestmove ${uci(fromBook)}")
                        }
                }

                return
            }
        }

        val whiteToMove = position.isWhiteToMove()
        val allowed = limits.millisFor(whiteToMove)
        val soft = limits.softMillisFor(whiteToMove)

        // What the search is given: no limit while it ponders, and what the clock allows from the
        // moment of `ponderhit` is kept for then.
        ponderMillis = allowed
        ponderSoftMillis = soft

        val millis = if (limits.ponder) Long.MAX_VALUE else allowed
        val softMillis = if (limits.ponder) Long.MAX_VALUE else soft
        val searching = group()

        // Asked for the moves nearly as good as the best only while one of them may be played.
        searching.findNearBest(varying() && multiPv == 1)
        searching.findLines(multiPv)

        // Cleared here rather than on the search's own thread, so that a stop arriving straight
        // after cannot be cleared by the very search it was meant to stop.
        searching.clearStop()

        worker =
            thread(name = "$NAME search", isDaemon = true) {
                // The GUI waits for a move and has no other way of learning that one is not
                // coming, so one is sent whatever happens in here.
                val best =
                    try {
                        val late = (System.nanoTime() - started) / 1_000_000

                        chosen(
                            searching.search(limits.depth, limits.nodes, less(millis, late), less(softMillis, late)) {
                                report(it, started)
                            }
                        )
                    } catch (e: Exception) {
                        output("info string search failed: ${e.message}")
                        Move.NONE
                    }

                // A thread that fell over still let the others answer, so it is worth saying and
                // not worth stopping for.
                searching.failure?.let { output("info string search thread failed: ${it.message}") }

                // A search that ended of its own accord, out of depth or on a mate, still has to
                // wait to be told what came of the move it was pondering.
                latch?.await()

                output("bestmove ${if (best == Move.NONE) NO_MOVE else uci(best) + ponderAfter(best)}")
            }
    }

    /**
     * What the GUI says when the opponent has played the move that was being pondered on: the clock now runs, and the
     * search that has been thinking all along is given what is left of it.
     *
     * Nothing is restarted, since the search is on the very position the game has come to, and everything it has
     * learnt stands. A `ponderhit` with nothing being pondered is taken and ignored, as the protocol allows.
     */
    private fun ponderHit() {
        val latch = ponderLatch ?: return

        search?.ponderHit(ponderMillis, ponderSoftMillis)

        ponderLatch = null
        latch.countDown()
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

    /** [move] as the GUI wants it written: castling as the king onto its rook when it is playing Chess960. */
    private fun uci(move: Move): String =
        if (chess960 && move.type == MoveType.CASTLING) "${move.from}${move.to}" else move.toString()

    /** Whether a move may be drawn in the position as it stands: the option on, and the game not yet past the move. */
    private fun varying(): Boolean = randomizeRootMoves && position.fullMoveCount <= randomizeUntilMove

    /**
     * The move to play: the best, or with `RandomizeRootMoves` on, one drawn among the moves the search found nearly
     * as good as it, the best included. Nothing the search reported is touched: the score and the line shown are the
     * best move's, and only the move sent is drawn. A list the search could not vouch for is empty, and the best move
     * is then played as it always was.
     */
    private fun chosen(result: SearchResult): Move {
        val near = result.nearBest

        if (!varying() || near.size < 2) return result.bestMove

        val move = near[random.nextInt(near.size)]

        if (move != result.bestMove) {
            output(
                "info string playing ${uci(move)}, one of ${near.size} moves within $rootMoveDelta of ${uci(result.bestMove)}"
            )
        }

        return move
    }

    /** Asks a running search to stop, and waits for it, since the GUI is owed a move before anything else happens. */
    private fun stopSearch() {
        val running = worker ?: return

        search?.stop()

        // A search holding its answer back until the GUI says how the pondering went has been told.
        ponderLatch?.countDown()
        ponderLatch = null

        running.join()
        worker = null
    }

    private fun report(result: SearchResult, started: Long) {
        val millis = (System.nanoTime() - started) / 1_000_000
        val nps = result.nodes * 1000 / millis.coerceAtLeast(1)

        val lines = listOf(RootLine(result.bestMove, result.score)) + result.otherLines

        // Each line is written under its number where more than one was asked for, the first of
        // them too.
        lines.forEachIndexed { index, line ->
            val info =
                "info depth ${result.depth}" +
                    (if (multiPv > 1) " multipv ${index + 1}" else "") +
                    " score ${scoreOf(line.score)} " +
                    "nodes ${result.nodes} nps $nps time $millis" +
                    (if (tablebases == null) "" else " tbhits ${result.tablebaseHits}")

            val principalVariation = principalVariation(line.move, result.depth)

            output(if (principalVariation.isEmpty()) info else "$info pv $principalVariation")
        }
    }

    /** A mate is reported in moves rather than plies, and negative when the engine is the side being mated. */
    private fun scoreOf(score: Score): String {
        if (!score.isMate) return "cp $score"

        val plies = score.matePlies

        return "mate ${if (plies > 0) (plies + 1) / 2 else -((1 - plies) / 2)}"
    }

    /**
     * The line the search expects to be played.
     *
     * Only the first move is the search's actual answer. The rest are read back out of the transposition table, which
     * is not asked to keep them and may have given the slots away, so the walk stops at the first position the table
     * has nothing for or that it answers with a move this position cannot play.
     *
     * It is cut off at [depth], since the table still holds what a deeper search of the same position found earlier,
     * and a line longer than the iteration reporting it belongs to a score that iteration never saw.
     *
     * It runs from the searching thread between iterations, with the position back at the root, and puts every move it
     * played back before returning.
     */
    private fun principalVariation(best: Move, depth: Depth): String {
        val moves = StringBuilder()
        val longest = depth.plies.coerceAtMost(MAX_PRINCIPAL_VARIATION)
        var move = best
        var played = 0

        while (move != Move.NONE && played < longest && position.legalMoves.contains(move)) {
            if (played > 0) moves.append(' ')
            moves.append(uci(move))

            position.make(move)
            played++

            move = table.probe(position.zobristKey).move
        }

        repeat(played) { position.unmake() }

        return moves.toString()
    }

    companion object {
        const val NAME = "Holt"

        /** How long the engine run from the command line warms up for. See [warmUp]. */
        const val WARM_UP_MILLIS = 1_000L

        /** The table the warming up is done in, which needs to be no size at all. */
        private const val WARM_UP_MEGABYTES = 8

        /**
         * What is searched to warm up: the opening, a middlegame with captures, checks, castling and promotions all
         * within reach, and an endgame of kings and pawns, so that most of what a game will run has been run once.
         */
        private val WARM_UP_POSITIONS =
            listOf(
                "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1",
                "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1",
                "8/5pk1/6p1/8/3K4/6P1/5P2/8 w - - 0 1",
            )
        const val AUTHOR = "Frode Bjerkholt"

        const val MIN_HASH_MEGABYTES = 1
        const val MAX_HASH_MEGABYTES = 1024

        /** The Chess960 number of the ordinary starting position, which `position chess960` without one sets up. */
        const val CHESS960_STANDARD = 518
        /** The most `RootMoveDelta` may be set to: ten pawns, which is any move at all in most positions. */
        const val MAX_ROOT_MOVE_DELTA = 1000

        /** The most lines `MultiPV` may ask for, which is as many as a position has moves. */
        const val MAX_MULTI_PV = MoveList.MAX_MOVES

        /** The most a GUI may ask to be held back from every move, in milliseconds. */
        const val MAX_MOVE_OVERHEAD = 5000L

        /** The move a game is varied until, unless `RandomizeUntilMove` says another. */
        const val RANDOMIZE_UNTIL_MOVE = 8

        const val MAX_RANDOMIZE_UNTIL_MOVE = 1000

        /** What the protocol asks for when there is no move to make, because the game is already over. */
        const val NO_MOVE = "(none)"

        private const val MAX_PRINCIPAL_VARIATION = 32

        private val WHITESPACE = Regex("\\s+")

        private val COMMANDS =
            setOf("uci", "debug", "isready", "setoption", "ucinewgame", "position", "go", "stop", "ponderhit", "quit")
    }
}

fun main() {
    Network.requireVectorApi()

    val out = System.out

    Uci(
            System.`in`.bufferedReader(),
            { line ->
                out.println(line)
                out.flush()
            },
            warmUpMillis = Uci.WARM_UP_MILLIS,
        )
        .run()
}
