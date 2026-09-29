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
@file:JvmName("RunDataGen")

package no.bjerkholt.frode.holt

import java.io.File
import java.io.FileOutputStream
import java.io.Writer
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPOutputStream
import kotlin.math.abs
import kotlin.random.Random

/** A position a game passed through, and what the search made of it in centipawns, as white sees it. */
data class Sample(val fen: String, val score: Int)

/** A game played for its positions: the ones worth keeping, how it ended, and how long it ran. */
class SelfPlayGame(val samples: List<Sample>, val result: GameResult, val plies: Int) {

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
 * examples have to be many, varied and cheap. So the games are played fast, [nodes] to a move, and from openings no
 * book has seen: [randomPlies] moves, or one more, picked at random from the starting position, which is how the games
 * come to differ when the same engine plays both sides. An opening that the first search already calls lost is thrown
 * away.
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
) {
    /** Where the games begin. */
    enum class Start {
        CHESS,
        CHESS324,
        CHESS960,
    }

    private val table = TranspositionTable(megabytes)

    /** Plays one game, or returns null where the opening drawn by [random] was over or lost before it began. */
    fun play(random: Random): SelfPlayGame? {
        val chess = DefaultChess()
        chess.load(
            when (start) {
                Start.CHESS -> FEN.STARTING_POSITION
                Start.CHESS324 -> FEN.chess324(random.nextInt(FEN.CHESS324_POSITIONS))
                Start.CHESS960 -> FEN.chess960(random.nextInt(FEN.CHESS960_POSITIONS))
            }
        )

        repeat(randomPlies + random.nextInt(2)) {
            if (chess.gameState.finished) return null

            val moves = chess.legalMoves
            chess.make(moves[random.nextInt(moves.size)])
        }

        table.clear()

        // A search for the whole game, so that what one move learns about ordering the next can
        // use.
        val search = Search(chess, evaluators, table, nearBest = vary > 0, nearBestDelta = vary)
        val samples = ArrayList<Sample>()

        var opening = true
        var winning = 0
        var winner = 0
        var level = 0

        while (true) {
            val state = chess.gameState
            if (state.finished) return SelfPlayGame(samples, state.result!!, chess.depth)
            if (chess.depth >= MAX_PLIES) return SelfPlayGame(samples, GameResult.DRAW, chess.depth)

            val found = search.search(Search.MAX_PLY, maxNodes = nodes)
            val move = chosen(found, random)
            val score = if (chess.isWhiteToMove()) found.score else -found.score

            if (opening && abs(score) > OPENING_LIMIT) return null
            opening = false

            val side = if (score > 0) 1 else -1

            winning = if (abs(score) < WIN_SCORE) 0 else if (side == winner) winning + 1 else 1
            winner = side

            if (winning >= WIN_PLIES) {
                return SelfPlayGame(samples, if (side > 0) GameResult.WHITE_WON else GameResult.BLACK_WON, chess.depth)
            }

            level = if (chess.fullMoveCount >= DRAW_FROM_MOVE && abs(score) <= DRAW_SCORE) level + 1 else 0

            if (level >= DRAW_PLIES) return SelfPlayGame(samples, GameResult.DRAW, chess.depth)

            // Judged by the move the search wanted, whatever is played: it is that move's score
            // that is written.
            if (worthKeeping(chess, found.bestMove, found.score)) samples.add(Sample(FEN(chess).string, score))

            chess.make(move)
        }
    }

    /** The best move, or one drawn by [random] among those the search found nearly as good, where there are any. */
    private fun chosen(found: SearchResult, random: Random): Move {
        val near = found.nearBest

        return if (near.size < 2) found.bestMove else near[random.nextInt(near.size)]
    }

    private fun worthKeeping(chess: DefaultChess, move: Move, score: Int): Boolean =
        chess.checkers.isEmpty() && !chess.isTactical(move) && !Search.isDecisive(score)

    companion object {
        /** Nodes searched for each move: enough for seven or eight plies, which is what makes a game take a second. */
        const val DEFAULT_NODES = 5_000L

        const val RANDOM_PLIES = 8

        /** An opening the first search scores further from level than this, in centipawns, is not played. */
        const val OPENING_LIMIT = 1_000

        const val WIN_SCORE = 2_000

        const val WIN_PLIES = 6

        const val DRAW_SCORE = 10

        const val DRAW_PLIES = 16

        const val DRAW_FROM_MOVE = 40

        const val MAX_PLIES = 400

        /**
         * How far below the best a move may score and still be drawn: thirty, three times what the engine plays with,
         * because at a few thousand nodes the search's own view of its second move stands further under its first than
         * a search of that move alone would put it. Measured at 300 and at 2,000 nodes over forty five searches of
         * three positions: at ten, no move but the best was ever drawn; at thirty, one in six was.
         */
        const val VARY_DELTA = 30

        /** Plenty for a search of a few thousand nodes, and small enough to empty before every game. */
        const val TABLE_MEGABYTES = 4
    }
}

/**
 * Generates training positions: `RunDataGen <output> <positions> [nodes] [threads] [seed] [net=FILE] [vary=N]
 * [start=WHERE]`.
 *
 * With `net=FILE` the games are played with the network in that file for an evaluation, which is how a second
 * generation of positions comes to be better than the first. `vary=N` draws each move among those within N of the
 * best, [DataGen.VARY_DELTA] unless given, and `vary=0` plays the search's best move every time, which is how the
 * generator played before it could draw. With `start=chess324` or `start=chess960` each game begins from a starting
 * position of that variant drawn at random, and without it from the ordinary one.
 *
 * Games are played on [threads] threads until [positions] positions have been written to [output], which is added to
 * if it is already there and compressed if its name ends in `.gz`. A game is written whole or not at all, so a run
 * that is stopped by hand leaves a file that can be used and added to later. The seed is printed; a run without one
 * takes the clock's, so that two runs never play the same games.
 */
fun main(arguments: Array<String>) {
    Network.requireVectorApi()

    val network =
        arguments.firstOrNull { it.startsWith(NETWORK) }?.removePrefix(NETWORK)?.let { Network.read(File(it)) }
    val evaluators = network?.let { Evaluators.of(it) } ?: Evaluators.DEFAULT
    val start =
        when (arguments.firstOrNull { it.startsWith(START) }?.removePrefix(START)) {
            null,
            "chess" -> DataGen.Start.CHESS
            "chess324" -> DataGen.Start.CHESS324
            "chess960" -> DataGen.Start.CHESS960
            else -> {
                println("start= is chess, chess324 or chess960")
                return
            }
        }
    val vary = arguments.firstOrNull { it.startsWith(VARY) }?.removePrefix(VARY)?.toIntOrNull() ?: DataGen.VARY_DELTA
    val args = arguments.filterNot { it.startsWith(NETWORK) || it.startsWith(START) || it.startsWith(VARY) }

    if (args.size < 2) {
        println("usage: RunDataGen <output> <positions> [nodes] [threads] [seed] [net=FILE] [vary=N] [start=WHERE]")
        return
    }

    val output = File(args[0])
    val wanted = args[1].toLong()
    val nodes = args.getOrNull(2)?.toLongOrNull() ?: DataGen.DEFAULT_NODES
    val threads = args.getOrNull(3)?.toIntOrNull() ?: 1
    val seed = args.getOrNull(4)?.toLongOrNull() ?: System.nanoTime()

    println(
        "$wanted positions to $output, $nodes nodes a move, $threads threads, seed $seed" +
            (network?.let { ", judged by a (768 -> ${it.hidden})x2 -> 1 network" } ?: "") +
            (if (vary > 0) ", moves drawn among those within $vary of the best" else ", the best move every time") +
            (if (start == DataGen.Start.CHESS) "" else ", from ${start.name.lowercase()} starting positions")
    )

    val stream = FileOutputStream(output, true)
    val writer: Writer = (if (output.name.endsWith(".gz")) GZIPOutputStream(stream, true) else stream).bufferedWriter()

    val written = AtomicLong()
    val games = AtomicLong()
    val results = Array(GameResult.entries.size) { AtomicLong() }
    val started = System.nanoTime()

    val workers =
        List(threads) { index ->
            Thread {
                val generator = DataGen(nodes, evaluators = evaluators, start = start, vary = vary)
                val random = Random(seed + index)

                while (written.get() < wanted) {
                    val game = generator.play(random) ?: continue
                    val lines = game.lines()

                    synchronized(writer) {
                        lines.forEach { writer.appendLine(it) }
                        writer.flush()
                    }

                    written.addAndGet(lines.size.toLong())
                    games.incrementAndGet()
                    results[game.result.ordinal].incrementAndGet()
                }
            }
        }

    workers.forEach { it.start() }

    fun report() {
        val seconds = (System.nanoTime() - started) / 1_000_000_000.0
        val tally = GameResult.entries.joinToString(", ") { "${it.name.lowercase()} ${results[it.ordinal].get()}" }

        println(
            "%,d positions from %,d games in %.0f s, %.0f a second (%s)"
                .format(Locale.ROOT, written.get(), games.get(), seconds, written.get() / seconds, tally)
        )
    }

    var reported = System.nanoTime()

    while (workers.any { it.isAlive }) {
        Thread.sleep(POLL_MILLIS)

        if (System.nanoTime() - reported >= REPORT_MILLIS * 1_000_000) {
            report()
            reported = System.nanoTime()
        }
    }

    report()

    writer.close()
}

private const val NETWORK = "net="

private const val START = "start="
private const val VARY = "vary="

private const val REPORT_MILLIS = 60_000L

private const val POLL_MILLIS = 500L
