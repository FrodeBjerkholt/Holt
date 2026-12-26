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
package no.bjerkholt.frode.holt.tools

import java.io.File
import java.io.FileOutputStream
import java.io.Writer
import java.util.Locale
import java.util.SplittableRandom
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPOutputStream
import kotlin.math.abs
import kotlin.random.Random
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.GameResult
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.eval.Evaluators
import no.bjerkholt.frode.holt.eval.Network
import no.bjerkholt.frode.holt.eval.of
import no.bjerkholt.frode.holt.search.Search
import no.bjerkholt.frode.holt.search.SearchBudget
import no.bjerkholt.frode.holt.search.SearchOptions
import no.bjerkholt.frode.holt.search.SearchResult
import no.bjerkholt.frode.holt.search.TranspositionTable
import no.bjerkholt.frode.holt.search.isTactical

/** A position a game passed through, and what the search made of it in centipawns, as white sees it. */
data class Sample(val fen: String, val score: Int)

/**
 * A game played for its positions: the ones worth keeping, how it ended, and how long it ran; and of the [moves]
 * played, how many were drawn among several the search found nearly as good, [drawn], and how many were not the best,
 * [notBest].
 */
class SelfPlayGame(
    val samples: List<Sample>,
    val result: GameResult,
    val plies: Int,
    val moves: Int = 0,
    val drawn: Int = 0,
    val notBest: Int = 0,
) {

    /**
     * The game as lines of text, one for each position kept: the position, the score and the result, the last two as
     * white sees them and the result as the point white took. It is the form the bullet trainer's tools read.
     */
    fun lines(): List<String> {
        val point =
            when (result) {
                GameResult.WHITE_WON -> "1.0"
                GameResult.DRAW -> "0.5"
                GameResult.BLACK_WON -> "0.0"
            }

        return samples.map { "${it.fen} | ${it.score} | $point" }
    }
}

/**
 * Plays Holt against itself and keeps the positions the games pass through, for an evaluation network to learn from.
 *
 * A network is taught by example: a position, what a search made of it, and how the game it came from ended. The
 * examples have to be many, varied and cheap. So the games are played fast, [nodes] to a move, and unless a [book] is
 * given from openings no book has seen: [randomPlies] moves, or one more, picked at random from the starting position,
 * which is how the games come to differ when the same engine plays both sides. An opening that the first search
 * already calls lost is thrown away.
 *
 * Not every position of a game is an example worth having. The score should be one that a judgement made without
 * looking ahead could be expected to give, so a position where the side to move is in check, or where the move the
 * search wants is a capture or a promotion, or where the score is a mate or a tablebase win, is played through but not
 * kept.
 *
 * A game is called early where there is nothing left in it to learn: won once the score has stood at [WIN_SCORE] or
 * more for the same side for [WIN_PLIES] plies, drawn once it has stood within [DRAW_SCORE] for [DRAW_PLIES] plies
 * from move [DRAW_FROM_MOVE] on, and drawn at [MAX_PLIES] plies whatever the score.
 *
 * The games begin from the ordinary starting position unless [start] names a variant, when each game begins from one
 * of its starting positions drawn at random: Chess324 for openings that are chess in every rule but asymmetric from
 * the first move, Chess960 for the whole range of where the pieces can stand. See [FEN.chess324].
 *
 * Or they begin from a [book], where [start] is [Start.BOOK]: each game from one of its positions drawn at random, and
 * then not [randomPlies] random moves but up to [bookPlies], none, one or more drawn at random. The book's openings
 * are ones that players chose, so the games pass through the positions games are played in rather than the strange
 * ones eight random moves leave; the few random moves after it keep the games of a small book apart. The generations
 * from the fifty-second on are played so.
 *
 * The random opening is not the only thing that keeps the games apart. A game plays one of the moves the search found
 * within [vary] of the best, drawn at random, wherever there are several: two games from like openings then part
 * company at the first such move rather than running down the same line to the same end, which is more of the board
 * seen for the same games played. What is written is still what the search made of the position, its best move's
 * score, so the label is not the drawn move's. See [Search.nearBest] and [VARY_DELTA].
 *
 * One of these belongs to one thread: it has a transposition table of its own, emptied before every game so that no
 * game is played with what another found out.
 */
class DataGen(
    private val nodes: Long = DEFAULT_NODES,
    private val randomPlies: Int = RANDOM_PLIES,
    private val evaluators: Evaluators = Evaluators.DEFAULT,
    megabytes: Int = TABLE_MEGABYTES,
    private val start: Start = Start.CHESS,
    /**
     * How far below the best a move may score and still be drawn in its place, or nought to play the best every time.
     * See [VARY_DELTA].
     */
    private val vary: Int = VARY_DELTA,
    /** The positions the games begin from where [start] is [Start.BOOK], and only then. See [readOpenings]. */
    private val book: List<String> = emptyList(),
    /** The most random moves played after a book's position, where [start] is [Start.BOOK]. */
    private val bookPlies: Int = BOOK_PLIES,
) {
    enum class Start {
        CHESS,
        CHESS324,
        CHESS960,
        BOOK,
    }

    init {
        require((start == Start.BOOK) == book.isNotEmpty()) {
            "a book is given where the games start from one, and only then"
        }
        require(bookPlies >= 0) { "the random moves after a book's position are nought or more: $bookPlies" }
    }

    private val table = TranspositionTable(megabytes)

    // The count past which a search is stopped wherever it has got to: a ceiling that only an
    // iteration that blows up far beyond the ones before it reaches. See [HARD_NODES_TIMES].
    private val hardNodes = if (nodes > Long.MAX_VALUE / HARD_NODES_TIMES) Long.MAX_VALUE else nodes * HARD_NODES_TIMES

    /** Plays one game, or returns null where the opening drawn by [random] was over or lost before it began. */
    fun play(random: Random): SelfPlayGame? {
        val chess = DefaultChess(startingPosition(random))

        if (!playRandomOpening(chess, random)) return null

        table.clear()

        // A search for the whole game, so the next move can use what one learns about ordering.
        val search = searchOf(chess)
        val record = GameRecord()
        val adjudication = Adjudication()
        var opening = true

        while (true) {
            val state = chess.gameState
            if (state.finished) {
                val result = checkNotNull(state.result) { "a finished game has a result" }
                return record.ended(result, chess.pliesPlayed)
            }
            if (chess.pliesPlayed >= MAX_PLIES) return record.ended(GameResult.DRAW, chess.pliesPlayed)

            val found = search.search(SearchBudget(softNodes = nodes, nodes = hardNodes))
            val move = chosen(found, random)
            val score = found.score.cp * chess.colorToMove.sign

            if (opening && abs(score) > OPENING_LIMIT) return null
            opening = false

            adjudication.verdict(score, chess.fullMoveCount)?.let {
                return record.ended(it, chess.pliesPlayed)
            }

            // Judged by the move the search wanted, whatever is played: it is that move's score
            // that is written.
            if (worthKeeping(chess, found.bestMove, found.score)) record.keep(Sample(FEN(chess).string, score))

            record.countMove(found, move)
            chess.make(move)
        }
    }

    /**
     * The search that plays both sides of [chess]. An iteration the ceiling cuts short is thrown away whole, so that
     * the score kept is always that of a whole iteration. See [HARD_NODES_TIMES].
     */
    private fun searchOf(chess: DefaultChess): Search =
        Search(
            chess,
            evaluators,
            table,
            options = SearchOptions(nearBest = vary > 0, nearBestDelta = vary, partialIterations = false),
        )

    /** Where a game begins: the ordinary position, or one of the variant's drawn by [random]. */
    private fun startingPosition(random: Random): FEN =
        when (start) {
            Start.CHESS -> FEN.STARTING_POSITION
            Start.CHESS324 -> FEN.chess324(random.nextInt(FEN.CHESS324_POSITIONS))
            Start.CHESS960 -> FEN.chess960(random.nextInt(FEN.CHESS960_POSITIONS))
            Start.BOOK -> FEN(book[random.nextInt(book.size)])
        }

    /**
     * Plays [randomPlies] moves of [chess], or one more, picked by [random]: the opening that makes the games differ.
     * After a book's position it is from none to [bookPlies], the book having made the opening already. Answers false
     * where the game is over by the end of the opening, which after a book's position may be with no move played.
     */
    private fun playRandomOpening(chess: DefaultChess, random: Random): Boolean {
        val plies = if (start == Start.BOOK) random.nextInt(bookPlies + 1) else randomPlies + random.nextInt(2)

        repeat(plies) {
            if (chess.gameState.finished) return false

            val moves = chess.legalMoves
            chess.make(moves[random.nextInt(moves.size)])
        }

        return !chess.gameState.finished
    }

    /** The best move, or one drawn by [random] among those the search found nearly as good, where there are any. */
    private fun chosen(found: SearchResult, random: Random): Move {
        val near = found.nearBest

        return if (near.size < 2) found.bestMove else near[random.nextInt(near.size)].move
    }

    private fun worthKeeping(chess: DefaultChess, move: Move, score: Score): Boolean =
        chess.checkers.isEmpty() && !chess.isTactical(move) && !score.isDecisive

    companion object {
        /**
         * The nodes a move is searched for, as a soft mark: past it no further iteration is begun, and the one under
         * way is finished whole, so that every position kept is scored by a search that ended on a whole iteration
         * (see [SearchBudget.softNodes] and [HARD_NODES_TIMES]). Twice the nodes plays about half as many positions a
         * second, which is days more for a generation of a billion.
         */
        const val DEFAULT_NODES = 5_000L

        /**
         * How many times the soft mark a search may run before it is stopped wherever it has got to. An iteration
         * takes a small multiple of the nodes of the one before, so one begun just under the mark ends well under ten
         * times it as a rule; the ceiling is for the rare iteration that blows up, which would otherwise hold a game
         * up, and the iteration it cuts short is thrown away, the last whole one standing as the answer.
         */
        const val HARD_NODES_TIMES = 10L

        const val RANDOM_PLIES = 8

        /**
         * The most random moves after a book's position: none, one or two, each as likely. Chosen with the owner for
         * the fifty-second generation, the first played from a book, whose 34,700 openings come round some three
         * hundred times in a generation of ten million games; a move or two at random parts them from the start
         * without taking them far from the positions the book's players chose.
         */
        const val BOOK_PLIES = 2

        /** An opening the first search scores further from level than this, in centipawns, is not played. */
        const val OPENING_LIMIT = 1_000

        const val WIN_SCORE = 2_000

        const val WIN_PLIES = 6

        const val DRAW_SCORE = 10

        const val DRAW_PLIES = 16

        const val DRAW_FROM_MOVE = 40

        const val MAX_PLIES = 400

        /**
         * How far below the best a move may score and still be drawn.
         *
         * Many positions have moves within a few centipawns of each other, so a wider margin draws among several at a
         * good share of the moves and plays games much weaker than their search. Five keeps the games near what the
         * search would play, moves that close being as good as each other, and still parts games from like openings at
         * about one move in ten.
         */
        const val VARY_DELTA = 5

        /** Plenty for a search of some tens of thousands of nodes, and small enough to empty before every game. */
        const val TABLE_MEGABYTES = 4
    }
}

/** What is kept of a game while it is played, and made a [SelfPlayGame] when it ends. */
private class GameRecord {
    private val samples = ArrayList<Sample>()
    private var moves = 0
    private var drawn = 0
    private var notBest = 0

    fun keep(sample: Sample) {
        samples.add(sample)
    }

    /** Counts [move], played on what the search [found]. The search that ends a game plays none and is not counted. */
    fun countMove(found: SearchResult, move: Move) {
        moves++
        if (found.nearBest.size >= 2) drawn++
        if (move != found.bestMove) notBest++
    }

    fun ended(result: GameResult, plies: Int): SelfPlayGame =
        SelfPlayGame(samples, result, plies, moves, drawn, notBest)
}

/**
 * Decides when a game is over before it has been played out: won once the score has stood at [DataGen.WIN_SCORE] or
 * more for the same side for [DataGen.WIN_PLIES] plies, drawn once it has stood within [DataGen.DRAW_SCORE] for
 * [DataGen.DRAW_PLIES] plies from move [DataGen.DRAW_FROM_MOVE] on. It is told the score of each move in turn, as
 * white sees it, and remembers how long the score has stood where it is.
 */
private class Adjudication {
    private var winning = 0
    private var winner = 0
    private var level = 0

    /** How the game ends at this [score] on move [fullMove], or null where it goes on. */
    fun verdict(score: Int, fullMove: Int): GameResult? {
        val side = if (score > 0) 1 else -1

        winning = if (abs(score) < DataGen.WIN_SCORE) 0 else if (side == winner) winning + 1 else 1
        winner = side

        if (winning >= DataGen.WIN_PLIES) return if (side > 0) GameResult.WHITE_WON else GameResult.BLACK_WON

        level = if (fullMove >= DataGen.DRAW_FROM_MOVE && abs(score) <= DataGen.DRAW_SCORE) level + 1 else 0

        return if (level >= DataGen.DRAW_PLIES) GameResult.DRAW else null
    }
}

/**
 * Generates training positions: `RunDataGen <output> <positions> [nodes] [threads] [seed] [net=FILE] [vary=N]
 * [start=WHERE]`.
 *
 * With `net=FILE` the games are played with the network in that file for an evaluation, which is how a second
 * generation of positions comes to be better than the first. `vary=N` draws each move among those within N of the
 * best, [DataGen.VARY_DELTA] unless given, and `vary=0` plays the search's best move every time. With `start=chess324`
 * or `start=chess960` each game begins from a starting position of that variant drawn at random, and without it from
 * the ordinary one. Any other `start=FILE` names an opening book, and each game begins from one of its positions drawn
 * at random and up to [DataGen.BOOK_PLIES] random moves. The file's name decides how it is read: a name ending in
 * `.pgn` is a PGN file, and any other is a FEN or EPD record to a line, with `#` beginning a line to pass over; a book
 * named like a variant is given with its folder, `./chess960`. The whole book is read and set up before the first
 * game, so that a line of it the generator could not play from stops the run then. An argument beyond these, or a book
 * that is not there, stops the run before a game is played, as a number that is no number does.
 *
 * Games are played on [threads] threads until [positions] positions have been written to [output], which is added to
 * if it is already there and compressed if its name ends in `.gz`. A game is written whole or not at all, and a run
 * that is stopped by hand closes the file before the machine goes down, so what it leaves can be read whole, a `.gz`
 * with its trailer too, and added to later. A thread that fails stops the run the same way, and the failure is thrown
 * once the file is closed. The seed is printed; a run without one takes the clock's, so that two runs never play the
 * same games. Runs given seeds close together play games of their own as well: each thread's sequence is drawn from
 * the seed by [threadSeeds], not counted on from it.
 */
fun runDataGen(args: Array<String>) {
    Network.requireVectorApi()

    val line = CommandLine(args, prefixes = listOf(NETWORK, START, VARY))

    if (line.tooFew(2, USAGE)) return

    val settings = GenerationSettings.of(line)
    val book = settings.readBook()

    printHeader(settings, book)

    with(settings) { Playing(output, wanted, threads, seed) { generator(book) }.run() }
}

/** What a run was asked for, read off its command line and checked. See [runDataGen]. */
private class GenerationSettings(
    val output: File,
    val wanted: Long,
    val nodes: Long,
    val threads: Int,
    val seed: Long,
    val vary: Int,
    /** The network the games are played with, or null for the one carried in the jar. */
    val network: Network?,
    val start: DataGen.Start,
    /** The book's file where [start] is [DataGen.Start.BOOK], and only then. */
    val bookFile: File?,
) {
    private val evaluators = network?.let { Evaluators.of(it) } ?: Evaluators.DEFAULT

    /**
     * The positions of the book, or none where the games do not start from one. Read once and shared by the threads,
     * which only ever read it.
     */
    fun readBook(): List<String> {
        if (bookFile == null) return emptyList()

        // Said first, since a book of millions of lines takes a while to set up and a silent
        // start looks like a hang.
        println("reading the book $bookFile")
        val openings = readOpenings(bookFile)
        if (openings.over > 0) println("${openings.over} positions of the book left out, the game over there")
        return openings.positions
    }

    /** A generator of these games, for one thread. */
    fun generator(book: List<String>): DataGen =
        DataGen(nodes, evaluators = evaluators, start = start, vary = vary, book = book)

    companion object {
        fun of(line: CommandLine): GenerationSettings {
            requireKnown(line.positional)

            val network = line.value(NETWORK)?.let { Network.read(File(it)) }
            val where = line.value(START) ?: ORDINARY
            val start = VARIANTS[where] ?: DataGen.Start.BOOK
            val bookFile = if (start == DataGen.Start.BOOK) bookNamed(where) else null
            val vary = line.int(VARY) ?: DataGen.VARY_DELTA
            val wanted = line.long(1, "positions", 0)
            val nodes = line.long(2, "nodes", DataGen.DEFAULT_NODES)
            val threads = line.int(3, "threads", 1)
            val seed = line.long(4, "seed", System.nanoTime())

            // Stopped here rather than played: no positions would write nothing and say it was
            // done, and a search of no nodes has no move to play.
            require(wanted >= 1) { "positions must be at least one: $wanted" }
            require(nodes >= 1) { "nodes must be at least one: $nodes" }
            require(threads >= 1) { "threads must be at least one: $threads" }
            require(vary >= 0) { "vary= must be nought or more: $vary" }

            return GenerationSettings(
                output = File(line.positional[0]),
                wanted = wanted,
                nodes = nodes,
                threads = threads,
                seed = seed,
                vary = vary,
                network = network,
                start = start,
                bookFile = bookFile,
            )
        }

        /**
         * Refuses a run given more than the five arguments that have a place: anything left is one the run does not
         * know, most likely a setting mistyped, and a run that went on without it would play days of games as if it
         * had not been given. A name with a value is the one to point at wherever it stands, since it has pushed the
         * others out of their places; without one it is what comes after the five.
         */
        private fun requireKnown(positional: List<String>) {
            require(positional.size <= POSITIONAL_ARGUMENTS) {
                val strangers = positional.filter { '=' in it }.ifEmpty { positional.drop(POSITIONAL_ARGUMENTS) }

                "arguments not known: ${strangers.joinToString(" ")}; usage: $USAGE"
            }
        }

        /**
         * The book's file named [name], refused as a bad number is where there is none, so that a script running the
         * generator sees it fail rather than a run that ended at once having written nothing.
         */
        private fun bookNamed(name: String): File {
            val file = File(name)

            require(file.isFile) {
                "start= is chess, chess324, chess960 or a book's file, and there is no such file: " +
                    "'$name' (${file.absolutePath})"
            }
            return file
        }
    }
}

/** What a run says of itself before the first game: how much of what, and where the games begin. */
private fun printHeader(settings: GenerationSettings, book: List<String>) {
    with(settings) {
        println(
            "$wanted positions to $output, $nodes nodes a move, $threads threads, seed $seed" +
                (network?.let { ", judged by a ${it.shape} network" } ?: "") +
                (if (vary > 0) ", moves drawn among those within $vary of the best"
                else ", the best move every time") +
                when (start) {
                    DataGen.Start.CHESS -> ""
                    DataGen.Start.BOOK ->
                        ", from ${book.size} positions of the book $bookFile " +
                            "and up to ${DataGen.BOOK_PLIES} random moves"
                    else -> ", from ${start.name.lowercase()} starting positions"
                }
        )
    }
}

/**
 * One run of the generator from the command line: games on [threads] threads until [wanted] positions have been
 * written to [output], with a word now and then on how it is going. Each thread makes its own generator, with
 * [newGenerator], and draws from a random sequence of its own that [seed] and its number decide, by [threadSeeds].
 *
 * The file is closed by [stop], which a shutdown hook calls while the run goes, so that a run stopped by hand leaves a
 * whole file: a compressed one is of no use without the trailer its closing writes. A thread that fails stops the run
 * too, and [run] throws the failure once the file is closed and the count said; so does one that is given up opening
 * after opening, [MAX_OPENINGS_LOST] in a row.
 */
internal class Playing(
    private val output: File,
    private val wanted: Long,
    private val threads: Int,
    seed: Long,
    private val newGenerator: () -> DataGen,
) {
    private val seeds = threadSeeds(seed, threads)

    private val writer: Writer =
        FileOutputStream(output, true)
            .let { if (output.isCompressed) GZIPOutputStream(it, true) else it }
            .bufferedWriter()

    /** Whether the threads are to begin no more games: enough are in, the run was stopped, or a thread failed. */
    @Volatile private var stopping = false

    /** Whether the file is closed, which only [stop] does; read and written under the writer's lock. */
    private var closed = false

    /** The first thread's failure, where one failed. */
    private val failure = AtomicReference<Throwable?>()

    private val tally = Tally()
    private val started = System.nanoTime()

    /** The positions written so far. */
    val positions: Long
        get() = tally.positions

    /**
     * Plays until enough positions are in, or [stop] is called, or a thread fails, and closes the file. A failure is
     * thrown after that, with what was written said, so that the command ends as a failed one does and the file is
     * still whole.
     */
    fun run() {
        // The machine going down by hand, or by a signal, runs this before it is gone: the file is
        // closed under its lock, so a game half written is finished first, and the count is said.
        val hook = Thread {
            stop()
            report()
        }
        Runtime.getRuntime().addShutdownHook(hook)

        val workers = List(threads) { index -> Thread { play(index) } }

        workers.forEach { it.start() }

        var reported = System.nanoTime()

        while (workers.any { it.isAlive }) {
            Thread.sleep(POLL_MILLIS)

            if (System.nanoTime() - reported >= REPORT_MILLIS * 1_000_000) {
                report()
                reported = System.nanoTime()
            }
        }

        stop()
        try {
            Runtime.getRuntime().removeShutdownHook(hook)
        } catch (e: IllegalStateException) {
            // The machine is going down already, and the hook has run or is running: nothing to
            // take back.
        }

        report()

        failure.get()?.let {
            throw IllegalStateException(
                "a thread failed, and the run stopped with $positions positions in $output",
                it,
            )
        }
    }

    /**
     * Stops the run and closes the file: no thread begins another game, a game being written is finished, and one that
     * is not yet is dropped whole. Called a second time it does nothing, so the end of a run and a shutdown that comes
     * at the same moment do not fall over each other.
     */
    fun stop() {
        stopping = true

        synchronized(writer) {
            if (closed) return
            closed = true
            writer.close()
        }
    }

    /**
     * What the thread numbered [index] does: games, written whole, until enough positions are in or the run is
     * stopped. A failure, an error as well as an exception, is kept for [run] to throw and stops the run: the other
     * threads finish the game they are on, write it, and begin no more, so that the file is whole with what was good.
     */
    private fun play(index: Int) {
        try {
            val generator = newGenerator()
            val random = Random(seeds[index])
            var lost = 0

            while (!stopping && positions < wanted) {
                val game = generator.play(random)
                if (game == null) {
                    // An opening given up is the generator's way and costs at most one search, but
                    // nothing else in a long row means openings no game is played from, such as the
                    // ends of whole games, and the run would search for ever and write nothing.
                    check(++lost < MAX_OPENINGS_LOST) {
                        "$lost openings in a row were over or too one-sided to play from, so the run stops"
                    }
                    continue
                }
                lost = 0
                val lines = game.lines()

                synchronized(writer) {
                    // Closed under this lock by a stop that came while the game was played: the
                    // game is lost whole rather than written in part.
                    if (closed) return

                    lines.forEach { writer.appendLine(it) }
                    writer.flush()
                }

                tally.add(game)
            }
        } catch (e: Throwable) {
            failure.compareAndSet(null, e)
            stopping = true
        }
    }

    private fun report() = println(tally.report(seconds(started)))
}

/** The count of what the threads of a run have written, which they add to as each game is in the file. */
private class Tally {
    private val written = AtomicLong()
    private val games = AtomicLong()
    private val results = Array(GameResult.entries.size) { AtomicLong() }
    private val moves = AtomicLong()
    private val drawn = AtomicLong()
    private val notBest = AtomicLong()

    val positions: Long
        get() = written.get()

    fun add(game: SelfPlayGame) {
        written.addAndGet(game.samples.size.toLong())
        games.incrementAndGet()
        results[game.result.ordinal].incrementAndGet()
        moves.addAndGet(game.moves.toLong())
        drawn.addAndGet(game.drawn.toLong())
        notBest.addAndGet(game.notBest.toLong())
    }

    /** How a run of [seconds] so far is going, in a line. */
    fun report(seconds: Double): String {
        val ends = GameResult.entries.joinToString(", ") { "${it.name.lowercase()} ${results[it.ordinal].get()}" }
        val played = maxOf(moves.get(), 1L)

        return ("%,d positions from %,d games in %.0f s, %.0f a second (%s); " +
                "%.1f%% of moves drawn among several, %.1f%% not the best")
            .format(
                Locale.ROOT,
                positions,
                games.get(),
                seconds,
                positions / seconds,
                ends,
                100.0 * drawn.get() / played,
                100.0 * notBest.get() / played,
            )
    }
}

/**
 * The seeds of the random sequences a run under [seed] gives its [threads] threads, the first [threads] numbers of a
 * [SplittableRandom] begun at the seed.
 *
 * Not `seed + i`, which gives a run one seed on the sequence of the first run's thread i + 1 for its thread i, and so
 * the same games move for move with the same jar; runs are seeded one apart. Drawn this way, the threads of runs a
 * seed apart begin at places in the sequence far from each other.
 */
internal fun threadSeeds(seed: Long, threads: Int): LongArray {
    val random = SplittableRandom(seed)

    return LongArray(threads) { random.nextLong() }
}

private const val NETWORK = "net="

private const val START = "start="

/** The word for the ordinary starting position, which is where the games begin unless `start=` says otherwise. */
private const val ORDINARY = "chess"

/** The words `start=` takes for a variant's starting positions; anything else it is given is a book's file. */
private val VARIANTS =
    mapOf(ORDINARY to DataGen.Start.CHESS, "chess324" to DataGen.Start.CHESS324, "chess960" to DataGen.Start.CHESS960)

private const val VARY = "vary="

/** The arguments of a run that have a place: the output, the positions, the nodes, the threads and the seed. */
private const val POSITIONAL_ARGUMENTS = 5

private const val REPORT_MILLIS = 60_000L

private const val POLL_MILLIS = 500L

/** The openings given up in a row past which a thread stops the run. See [Playing]. */
private const val MAX_OPENINGS_LOST = 1_000

private const val USAGE = "RunDataGen <output> <positions> [nodes] [threads] [seed] [net=FILE] [vary=N] [start=WHERE]"
