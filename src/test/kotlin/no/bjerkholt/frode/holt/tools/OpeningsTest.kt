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

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeIn
import io.kotest.matchers.comparables.shouldBeGreaterThanOrEqualTo
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.string.shouldContain
import java.io.File
import kotlin.random.Random
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.SAN

/** Opening books read for the generator, and games begun from them. */
internal class OpeningsTest :
    FunSpec({
        fun book(suffix: String, text: String): File =
            File.createTempFile("holt-book", suffix).also {
                it.deleteOnExit()
                it.writeText(text)
            }

        /** The position [moves] lead to from [from], as the board writes it. */
        fun after(vararg moves: String, from: FEN = FEN.STARTING_POSITION): String {
            val chess = DefaultChess(from)

            for (san in moves) chess.make(chess.legalMoves.get(SAN(san), chess))

            return FEN(chess).string
        }

        val endgame = FEN("4k3/8/8/8/8/8/4P3/4K3 w - - 0 1")
        val foolsMate = "rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3"

        test("a PGN book gives where each of its games ended, its comments, variations and marks passed over") {
            val pgn =
                "\uFEFF" +
                    """
                [Event "?"]
                [Result "1/2-1/2"]

                1. e4 {the king's pawn; a { is not nested} e5 2. Nf3 (2. f4 exf4 (2... d5) 3. Nf3) Nc6 3.
                Bb5 a6! ${'$'}1 1/2-1/2

                [Event "?"]
                [FEN "4k3/8/8/8/8/8/4P3/4K3 w - - 0 1"]

                1. e4 Kd7 2. Kd2 ; a comment to the end of the line
                *

                1.d4{touching}d5 2.c4 {a comment over two lines,
                [with a line that looks like a tag]} 2...e6 1-0

                [Event "?"]
                [FEN "4k3/8/8/8/8/8/4P3/4K3 w - - 0 1"]
                *

                1. c4 c5
                [Event "?"]
                1. Nf3 Nf6 2...
                """
                        .trimIndent()

            readOpenings(book(".pgn", pgn)).positions shouldEqual
                listOf(
                    after("e4", "e5", "Nf3", "Nc6", "Bb5", "a6"),
                    after("e4", "Kd7", "Kd2", from = endgame),
                    after("d4", "d5", "c4", "e6"),
                    // A game of tags alone is its starting position.
                    endgame.string,
                    // Left without its result, a game ends where the next one's tags begin, and the
                    // last one at the end of the file.
                    after("c4", "c5"),
                    after("Nf3", "Nf6"),
                )
        }

        test("a book of FENs gives a position a line, an EPD record's operations and blank lines left out") {
            val text =
                "\uFEFF# a comment\n" +
                    "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1\n" +
                    "\n" +
                    "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - bm Nf3; id \"x\";\n"

            // The record leaves the clocks out, so the board takes them as nought and one.
            readOpenings(book(".epd", text)).positions shouldEqual
                listOf(after("e4"), "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 1")
        }

        test("a book the generator could not play from is refused before a game is begun, saying where") {
            fun refused(suffix: String, text: String): String =
                shouldThrow<IllegalArgumentException> { readOpenings(book(suffix, text)) }.message!!

            refused(".pgn", "1. e4 e5 *\n1. e4 e4 *\n") shouldContain "game 2 of"
            refused(".pgn", "1. e4 {never closed e5 *\n[Event \"?\"]\n1. d4 *\n") shouldContain "game 1 of"
            refused(".pgn", "1. e4 (1. d4 e5 *\n") shouldContain "variation it never closes"
            refused(".epd", "8/8/8/8 w - -\n") shouldContain "line 1 of"
            refused(".txt", "[Event \"?\"]\n1. e4 *\n") shouldContain "a PGN tag in a file not named .pgn"
            refused(".epd", "\n# nothing\n") shouldContain "no positions"
            refused(".pgn", "1. f3 e5 2. g4 Qh4# 0-1\n") shouldContain "only games already over, 1 of them"
        }

        test("a position where the game is already over, by mate or stalemate, is left out of the book and counted") {
            // Mate, then stalemate, then a position to play from.
            val text = "$foolsMate\n" + "k7/8/1Q6/8/8/8/8/7K b - - 0 1\n" + "${endgame.string}\n"
            val openings = readOpenings(book(".epd", text))

            openings.positions shouldEqual listOf(endgame.string)
            openings.over shouldEqual 2
        }

        test("a game begun from a book's position where the game is already over is given up, not played") {
            val generator = DataGen(nodes = 300, start = DataGen.Start.BOOK, book = listOf(foolsMate), bookPlies = 0)

            generator.play(Random(1)) shouldEqual null
        }

        test("a game from a book begins at one of its positions, with no more random moves than it is given") {
            // A position no game from the starting position could reach: its moves are counted
            // from five hundred, where a game of at most four hundred plies from the start ends
            // by move two hundred and one.
            val opening = "r1bqk2r/1pppbppp/p1n2n2/4p3/B3P3/5N2/PPPP1PPP/RNBQ1RK1 w kq - 4 500"

            for (bookPlies in listOf(0, 2)) {
                val generator =
                    DataGen(nodes = 300, start = DataGen.Start.BOOK, book = listOf(opening), bookPlies = bookPlies)
                val random = Random(7)
                // A game whose random moves leave it too one-sided to play comes back as none, as
                // the generator means it to, so the first three played are taken.
                val games = (1..20).asSequence().mapNotNull { generator.play(random) }.take(3).toList()

                games.size shouldEqual 3
                games.forEach { game ->
                    // The plies played are the random ones and the ones the search chose.
                    (game.plies - game.moves) shouldBeIn (0..bookPlies).toList()
                    game.samples.forEach { DefaultChess(FEN(it.fen)).fullMoveCount shouldBeGreaterThanOrEqualTo 500 }
                }
            }
        }

        test("a generator is given a book where its games start from one, and only then") {
            shouldThrow<IllegalArgumentException> { DataGen(nodes = 300, start = DataGen.Start.BOOK) }
            shouldThrow<IllegalArgumentException> { DataGen(nodes = 300, book = listOf(FEN.STARTING_POSITION.string)) }
        }

        test("a run given a book that is not there is refused before a game is played") {
            val output = File.createTempFile("holt-datagen", ".txt").also { it.deleteOnExit() }

            shouldThrow<IllegalArgumentException> {
                    runDataGen(arrayOf(output.path, "10", "100", "1", "1", "start=no-such-book.pgn"))
                }
                .message!! shouldContain "no such file: 'no-such-book.pgn'"
            output.length() shouldEqual 0L
        }
    })
