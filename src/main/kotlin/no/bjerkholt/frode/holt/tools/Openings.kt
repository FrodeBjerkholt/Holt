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
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.SAN
import no.bjerkholt.frode.holt.core.load

/**
 * The positions an opening book leaves its games in, as FENs, for the generator to begin its games from. The file's
 * name decides how it is read: one ending in `.pgn` is read as PGN, and each game's end is kept, played from its `FEN`
 * tag where it has one; any other is read as one position to a line, a FEN or an EPD record, its operations left out,
 * with blank lines and lines begun with `#` passed over.
 *
 * Each position is set up on a board as it is read, so that a book with a line the generator could not play from is
 * refused before a game is begun, with the line or game named, rather than failing a thread hours into a run. What is
 * kept is the position as the board writes it. A position where the game is already over, mate or a draw by rule, is
 * counted and left out, since no game can be played from it, and a book with nothing else is refused. The positions
 * are held as plain strings and one board is used for the whole file: a book of two and a half million lines would
 * otherwise be as many boards made and thrown away, each with its history of a thousand plies, and as many FENs boxed
 * in the list.
 */
internal fun readOpenings(file: File): Openings {
    val openings = Kept()

    if (file.name.endsWith(".pgn", ignoreCase = true)) pgnEndings(file, openings) else fenLines(file, openings)

    require(openings.positions.isNotEmpty()) {
        if (openings.over == 0) "the book $file holds no positions"
        else "the book $file holds only games already over, ${openings.over} of them"
    }

    return Openings(openings.positions, openings.over)
}

/** The positions of a book the games can begin from, and how many it held where the game was already [over]. */
internal class Openings(val positions: List<String>, val over: Int)

private class Kept {
    val positions = ArrayList<String>()
    var over = 0

    fun add(board: DefaultChess) {
        if (board.gameState.finished) over++ else positions.add(FEN(board).string)
    }
}

private fun fenLines(file: File, openings: Kept) {
    val board = DefaultChess()

    file.useLines { lines ->
        lines.forEachIndexed { index, text ->
            val line = (if (index == 0) text.removePrefix(BYTE_ORDER_MARK) else text).trim()

            if (line.isNotEmpty() && !line.startsWith("#")) {
                val fields = line.split(WHITESPACE)
                // An EPD record's operations follow the four fields of the position, where a FEN
                // has its two clocks: the fields after the four are taken as the clocks as long as
                // they are whole numbers, and what is not a number is not the position's. A clock
                // too large for the board is refused by the board.
                val clocks =
                    fields.drop(4).take(2).takeWhile { field -> field.isNotEmpty() && field.all { it.isDigit() } }

                setUp(board, (fields.take(4) + clocks).joinToString(" ")) {
                    "line ${index + 1} of $file" +
                        (if (line.startsWith("[")) ", a PGN tag in a file not named .pgn" else "")
                }
                openings.add(board)
            }
        }
    }
}

/**
 * Plays out each game of a PGN file, from its `FEN` tag where it has one, and keeps where it ended. A game ends at its
 * result, or at the next game's tags where the result was left out, or at the end of the file.
 */
private fun pgnEndings(file: File, openings: Kept) {
    val board = DefaultChess()
    var start: FEN = FEN.STARTING_POSITION
    val moves = ArrayList<String>()
    var tagged = false
    var games = 0
    // Comments and variations can run over the end of a line, so how deep the reading stands in
    // either is carried from one line to the next.
    var comment = false
    var depth = 0

    fun endGame() {
        games++
        setUp(board, start.string) { "the FEN tag of game $games of $file" }

        for (san in moves) {
            val move =
                try {
                    board.legalMoves.get(SAN(san), board)
                } catch (e: IllegalArgumentException) {
                    throw IllegalArgumentException("game $games of $file: $san: ${e.message}", e)
                }
            board.make(move)
        }

        openings.add(board)
        start = FEN.STARTING_POSITION
        moves.clear()
        tagged = false
    }

    file.useLines { lines ->
        lines.forEachIndexed { index, text ->
            val line = (if (index == 0) text.removePrefix(BYTE_ORDER_MARK) else text).trim()

            if (!comment && depth == 0 && line.startsWith("[")) {
                // Tags after moves begin the next game, the one before having been left without
                // its result.
                if (moves.isNotEmpty()) endGame()
                FEN_TAG.matchEntire(line)?.let { start = FEN(it.groupValues[1]) }
                tagged = true
                return@forEachIndexed
            }

            // What is taken out is put back as a space, so that a comment or a variation written
            // against a move, "e4{best}e5", leaves the two moves apart.
            val tokens = StringBuilder()
            for (c in line) {
                when {
                    comment ->
                        if (c == '}') {
                            comment = false
                            tokens.append(' ')
                        }
                    c == '{' -> {
                        comment = true
                        tokens.append(' ')
                    }
                    c == '(' -> {
                        depth++
                        tokens.append(' ')
                    }
                    c == ')' -> {
                        depth = maxOf(depth - 1, 0)
                        tokens.append(' ')
                    }
                    c == ';' -> break
                    depth > 0 -> {}
                    else -> tokens.append(c)
                }
            }

            for (word in tokens.split(WHITESPACE)) {
                // A move number, "12." or "12...", may stand on its own or before its move.
                val token = word.replace(MOVE_NUMBER, "").trimEnd('!', '?')

                when {
                    token.isEmpty() || token.startsWith("$") -> {}
                    token in RESULTS -> endGame()
                    else -> moves.add(token)
                }
            }
        }
    }

    // A comment or variation never closed has swallowed what came after it, tags and games, and
    // the book would come out short with nothing said.
    require(!comment && depth == 0) {
        "game ${games + 1} of $file opens a " + (if (comment) "comment" else "variation") + " it never closes"
    }
    // A last game written without its result is a game all the same, as one of tags alone is.
    if (moves.isNotEmpty() || tagged) endGame()
}

/** Sets [board] up at [fen], or fails saying, by [where], which part of the book it came from. */
private fun setUp(board: DefaultChess, fen: String, where: () -> String) {
    try {
        board.load(FEN(fen))
    } catch (e: IllegalArgumentException) {
        throw IllegalArgumentException("${where()}: ${e.message}", e)
    }
}

private const val BYTE_ORDER_MARK = "\uFEFF"
private val WHITESPACE = Regex("\\s+")
private val MOVE_NUMBER = Regex("^\\d+\\.+")
private val FEN_TAG = Regex("""^\[FEN\s+"([^"]*)"\s*]$""")
private val RESULTS = setOf("1-0", "0-1", "1/2-1/2", "*")
