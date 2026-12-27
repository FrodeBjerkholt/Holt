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
@file:OptIn(ExperimentalJsExport::class, kotlin.js.ExperimentalWasmJsInterop::class)

package no.bjerkholt.frode.holt.web

import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.Ending
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.GameEndReason
import no.bjerkholt.frode.holt.core.GameResult
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.Ply
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.core.System
import no.bjerkholt.frode.holt.core.load
import no.bjerkholt.frode.holt.core.toFEN
import no.bjerkholt.frode.holt.core.toSAN
import no.bjerkholt.frode.holt.eval.Evaluators
import no.bjerkholt.frode.holt.eval.Network
import no.bjerkholt.frode.holt.eval.of
import no.bjerkholt.frode.holt.search.ParallelSearch
import no.bjerkholt.frode.holt.search.RootLine
import no.bjerkholt.frode.holt.search.Search
import no.bjerkholt.frode.holt.search.SearchBudget
import no.bjerkholt.frode.holt.search.SearchOptions
import no.bjerkholt.frode.holt.search.SearchResult
import no.bjerkholt.frode.holt.search.TimeLimits
import no.bjerkholt.frode.holt.search.TranspositionTable
import no.bjerkholt.frode.holt.uci.moveFor

/*
 * The engine as a web page sees it: one game at a time, kept here, and a handful of functions the page's worker
 * calls, each answering with a line of JSON. The network comes in as the words of an Int32Array the worker has set
 * on globalThis, since a Kotlin/Wasm array cannot be handed across the boundary; a search reports each depth it
 * finishes through `holtReport`, a function the worker sets, and answers with the move when its time is up.
 *
 * The protocol is deliberately not UCI. A page asks for one thing at a time and holds no clock of its own, so the
 * position lives here, the moves are checked here, and the page learns the legal moves and the game's state with
 * every answer rather than keeping rules of its own.
 */

@JsFun("(i) => globalThis.holtNet[i]") private external fun netWord(i: Int): Int

@JsFun("() => globalThis.holtNet.length") private external fun netWords(): Int

@JsFun("() => globalThis.holtNetBase") private external fun netBase(): Int

@JsFun("(s) => globalThis.holtReport(s)") private external fun report(s: String)

/** Hash in megabytes: enough for a few seconds a move, small enough for a phone. */
private const val HASH_MEGABYTES = 32

/** How many moves of a line are written out to the page. */
private const val LONGEST_LINE = 12

/** The most lines an analysis may ask for at once. */
private const val MOST_LINES = 8

private var network: Network? = null
private var evaluators: Evaluators? = null
private val position = DefaultChess(FEN.STARTING_POSITION)
private val table = TranspositionTable(HASH_MEGABYTES)
private var searcher: ParallelSearch? = null

/** The moves of the game in algebraic notation, kept as they are played so that the page never has to write them. */
private val notation = ArrayList<String>()

/** Reads the network from the Int32Array on globalThis and answers its shape. */
@JsExport
fun loadNetwork(): String {
    val words = netWords()
    val bytes = ByteArray(words * 4)

    for (i in 0 ..< words) {
        val w = netWord(i)
        val at = 4 * i
        bytes[at] = w.toByte()
        bytes[at + 1] = (w shr 8).toByte()
        bytes[at + 2] = (w shr 16).toByte()
        bytes[at + 3] = (w shr 24).toByte()
    }

    val net = Network.read(bytes)
    val second = bytes.size > 16 && "HN2".indices.all { bytes[2 * it] == "HN2"[it].code.toByte() && bytes[2 * it + 1] == 0.toByte() }

    // The worker has copied the same file into holtsimd.wat's memory, where the sums are added up.
    net.attach(netBase(), header = if (second) Network.HEADER_SHORTS * 2 else 0)
    network = net
    evaluators = Evaluators.of(net)

    return net.shape.toString()
}

/** Starts a game from [fen], or from the starting position where it is blank, and answers the state. */
@JsExport
fun newGame(fen: String): String {
    val start =
        try {
            FEN(fen.trim().ifEmpty { FEN.STARTING_POSITION.string }).also { DefaultChess(it) }
        } catch (e: Exception) {
            return error("cannot read the FEN: ${e.message ?: e}")
        }

    position.load(start)
    notation.clear()
    table.clear()
    searcher = null

    return state()
}

/** Plays [uci] if it is legal and answers the state; an illegal move answers an error and changes nothing. */
@JsExport
fun play(uci: String): String {
    val move = position.moveFor(uci.trim())

    if (move == Move.NONE) return error("not a legal move: $uci")

    notation.add(move.toSAN(position).toString())
    position.make(move)

    return state()
}

/** Takes the last move back and answers the state. */
@JsExport
fun undo(): String {
    if (position.pliesPlayed > 0) {
        position.unmake()
        notation.removeAt(notation.size - 1)
    }

    return state()
}

/**
 * Searches the position for up to [millis] milliseconds, never deeper than [depth], reporting every finished depth
 * through `holtReport`, and answers the move. The position is left as it was: the page plays the move it is given.
 */
@JsExport
fun search(millis: Int, depth: Int): String {
    val evaluate = evaluators ?: return error("the network is not loaded")

    val searching = searcherFor(evaluate)

    searching.findLines(1)

    val started = System.nanoTime()
    val allowed = millis.coerceAtLeast(50).toLong()
    val budget =
        SearchBudget(
            depth = Depth(depth.coerceIn(1, Search.MAX_DEPTH.plies)),
            time = TimeLimits(maxMillis = allowed, softMillis = allowed * 3 / 5),
        )

    val result = searching.search(budget, onIteration = { report(info(it, started)) })
    val move = result.bestMove

    if (move == Move.NONE) return error("no move found")

    return "{\"bestmove\":\"$move\",\"san\":\"${move.toSAN(position)}\",${scoreJson(result.score)},\"depth\":${result.depth.plies}}"
}

/**
 * Analyses the position for [lines] lines at once, to [depth] but for no longer than [millis] milliseconds, and
 * answers the deepest finished iteration with every line's score and moves, and how deep that was. The page asks
 * in slices, since a call into the module cannot be interrupted, and stops between two: the table keeps what the
 * slice before found, so a slice passes the depths below its own quickly. Nothing is reported on the way.
 *
 * With [threat] the other side is given the move first, by a null move, so the lines are what it threatens: the
 * moves it would play if it were to move, with their scores from its side. There is no such thing while the side
 * to move is in check, since a null move out of check is not a position.
 */
@JsExport
fun analyse(millis: Int, depth: Int, lines: Int, threat: Boolean): String {
    val evaluate = evaluators ?: return error("the network is not loaded")

    if (position.gameState.finished) return error("the game is over")
    if (threat && position.checkers.isNotEmpty()) return error("in check")

    val searching = searcherFor(evaluate)

    searching.findLines(lines.coerceIn(1, MOST_LINES))

    val started = System.nanoTime()
    val allowed = millis.coerceAtLeast(50).toLong()
    val budget =
        SearchBudget(
            depth = Depth(depth.coerceIn(1, Search.MAX_DEPTH.plies)),
            time = TimeLimits(maxMillis = allowed, softMillis = allowed),
        )

    var deepest = ""
    var reached = 0

    if (threat) position.makeNull()
    try {
        searching.search(
            budget,
            onIteration = {
                deepest = analysis(it, started)
                reached = it.depth.plies
            },
        )
    } finally {
        if (threat) position.unmakeNull()
        searching.findLines(1)
    }

    if (deepest.isEmpty()) return error("no line found")

    return "{\"reached\":$reached,\"analysis\":$deepest}"
}

/** The search over the game's position, made the first time it is wanted and kept for the game. */
private fun searcherFor(evaluate: Evaluators): ParallelSearch =
    searcher
        ?: ParallelSearch(position, evaluate, table, threads = 1, options = SearchOptions()).also { searcher = it }

/** The game as it stands, as one JSON object. */
@JsExport
fun state(): String {
    val moves = position.legalMoves
    val legal = StringBuilder()

    for (i in 0 ..< moves.size) {
        if (i > 0) legal.append(',')
        legal.append('"').append(moves[i].toString()).append('"')
    }

    val game = position.gameState
    val result =
        when (game.result) {
            GameResult.WHITE_WON -> "1-0"
            GameResult.BLACK_WON -> "0-1"
            GameResult.DRAW -> "1/2-1/2"
            null -> "*"
        }
    val reason =
        when (game.endReason) {
            GameEndReason.CHECKMATE -> "checkmate"
            GameEndReason.STALEMATE -> "stalemate"
            GameEndReason.INSUFFICIENT_MATERIAL -> "insufficient material"
            GameEndReason.MOVE_CLOCK_RULE -> "the fifty-move rule"
            GameEndReason.REPETITION -> "threefold repetition"
            else -> ""
        }
    val last = if (position.pliesPlayed > 0) position.history[position.pliesPlayed - 1].move.toString() else ""

    return "{\"fen\":\"${position.toFEN().string}\"," +
        "\"turn\":\"${if (position.isWhiteToMove()) "w" else "b"}\"," +
        "\"check\":${position.checkers.isNotEmpty()}," +
        "\"over\":${game.finished}," +
        "\"result\":\"$result\"," +
        "\"reason\":\"$reason\"," +
        "\"plies\":${position.pliesPlayed}," +
        "\"last\":\"$last\"," +
        "\"legal\":[$legal]," +
        "\"moves\":[${notation.joinToString(",") { "\"$it\"" }}]}"
}

/** One finished depth of a search, as the page shows it: the score from the mover's side and the line in SAN. */
private fun info(result: SearchResult, started: Long): String {
    val millis = (System.nanoTime() - started) / 1_000_000
    val nps = result.nodes * 1000 / millis.coerceAtLeast(1)

    return "{\"depth\":${result.depth.plies},\"seldepth\":${result.selectiveDepth.index}," +
        "${scoreJson(result.score)},\"nodes\":${result.nodes},\"nps\":$nps,\"time\":$millis," +
        "\"pv\":[${principalVariation(result.bestMove, result.depth)}]}"
}

/**
 * One finished depth of an analysis: the depth, the counts, and every line found, the best first, each with its
 * first move, its score from the mover's side and its moves in algebraic notation.
 */
private fun analysis(result: SearchResult, started: Long): String {
    val millis = (System.nanoTime() - started) / 1_000_000
    val nps = result.nodes * 1000 / millis.coerceAtLeast(1)
    val lines = listOf(RootLine(result.bestMove, result.score)) + result.otherLines
    val written =
        lines.joinToString(",") { line ->
            "{\"uci\":\"${line.move}\",${scoreJson(line.score)},\"pv\":[${principalVariation(line.move, result.depth)}]}"
        }

    return "{\"depth\":${result.depth.plies},\"seldepth\":${result.selectiveDepth.index}," +
        "\"nodes\":${result.nodes},\"nps\":$nps,\"time\":$millis,\"lines\":[$written]}"
}

/** `"cp":N` or `"mate":N`, mate in moves and negative when it is the mover who is mated, as UCI has it. */
private fun scoreJson(score: Score): String {
    if (!score.isMate) return "\"cp\":${score.cp}"

    val plies = score.matePlies
    val moves = if (plies > 0) (plies + 1) / 2 else -((1 - plies) / 2)

    return "\"mate\":$moves"
}

/**
 * The line the search would play from [best], in algebraic notation, read from the transposition table the way the
 * UCI layer reads it: move by move while the table has one and the game goes on.
 */
private fun principalVariation(best: Move, depth: Depth): String {
    val line = StringBuilder()
    val longest = depth.plies.coerceAtMost(LONGEST_LINE)
    var move = best
    var played = 0

    while (move != Move.NONE && played < longest && position.legalMoves.contains(move)) {
        if (played > 0) line.append(',')
        line.append('"').append(move.toSAN(position).toString()).append('"')

        position.make(move)
        played++

        move =
            if (position.ending(Ply(played), SearchOptions().twofoldDraws) == Ending.ONGOING)
                table.probe(position.zobristKey).move
            else Move.NONE
    }

    repeat(played) { position.unmake() }

    return line.toString()
}

private fun error(message: String): String = "{\"error\":\"${message.replace('"', '\'')}\"}"

fun main() {}
