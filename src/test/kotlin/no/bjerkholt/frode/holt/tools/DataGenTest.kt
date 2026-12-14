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
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.equals.shouldNotEqual
import io.kotest.matchers.string.shouldContain
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.concurrent.thread
import kotlin.random.Random
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.GameResult
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.eval.Evaluators

internal class DataGenTest :
    FunSpec({
        // A few hundred nodes a move plays a whole game in well under a second.
        fun games(seed: Long, count: Int = 3): List<SelfPlayGame> {
            val generator = DataGen(nodes = 300)
            val random = Random(seed)

            return generateSequence { generator.play(random) }.take(count).toList()
        }

        test("a game comes back with positions, and every one of them as a line the trainer's tools can read") {
            val line =
                Regex("""^[pnbrqkPNBRQK1-8/]+ [wb] (-|[KQkq]+) (-|[a-h][36]) \d+ \d+ \| -?\d+ \| (1\.0|0\.5|0\.0)$""")

            games(1).forEach { game ->
                game.samples.size shouldBeGreaterThan 0
                game.lines().size shouldEqual game.samples.size
                game.lines().forEach { line.matches(it) shouldEqual true }
            }
        }

        test("the result is written as the point white took") {
            val sample = listOf(Sample("8/8/4k3/8/8/3K1R2/8/8 w - - 0 1", 512))

            SelfPlayGame(sample, GameResult.WHITE_WON, 1).lines() shouldEqual
                listOf("8/8/4k3/8/8/3K1R2/8/8 w - - 0 1 | 512 | 1.0")
            SelfPlayGame(sample, GameResult.DRAW, 1).lines().single().endsWith("| 0.5") shouldEqual true
            SelfPlayGame(sample, GameResult.BLACK_WON, 1).lines().single().endsWith("| 0.0") shouldEqual true
        }

        test("no position is kept where the side to move is in check or the score is a mate") {
            games(2)
                .flatMap { it.samples }
                .forEach { sample ->
                    val chess = DefaultChess(FEN(sample.fen))

                    chess.checkers.isEmpty() shouldEqual true
                    Score(sample.score).isDecisive shouldEqual false
                }
        }

        test("the random opening is over before the first position is kept") {
            games(3).forEach { game ->
                val first = DefaultChess(FEN(game.samples.first().fen))

                // Eight plies at the least, so white has made four moves and the fifth is the
                // earliest to be written.
                first.fullMoveCount shouldBeGreaterThan 4
            }
        }

        test("a game stops at the latest where it is called a draw for its length") {
            games(4).forEach { it.plies shouldBeLessThan DataGen.MAX_PLIES + 1 }
        }

        test("a game drawn among the moves nearly as good is still the seed's game, and settled it is the best's") {
            // None where the network calls the opening too one-sided to be worth playing, which is
            // the network's to say: a seed that gave a game with one network may give none with the
            // next. Seed 11 gave a game until a later network turned its opening down, so the seed
            // is the first from 11 on that gives a game, drawn and settled.
            fun game(vary: Int, seed: Long): List<String>? =
                DataGen(nodes = 300, vary = vary).play(Random(seed))?.lines()

            val seed = (11L..40L).first { game(vary = 30, seed = it) != null && game(vary = 0, seed = it) != null }

            // Reproducible either way: the draw comes from the same random as the opening, so a
            // seed names a game whether the moves are drawn or not.
            game(vary = 30, seed = seed) shouldEqual game(vary = 30, seed = seed)
            game(vary = 0, seed = seed) shouldEqual game(vary = 0, seed = seed)

            // And drawing changes what is played: over a few seeds, at least one game parts from
            // the settled one, since a move is drawn in place of the best about one time in six.
            (1L..6L).any { seed ->
                val drawn = game(vary = 30, seed = seed)
                val settled = game(vary = 0, seed = seed)

                drawn != null && settled != null && drawn != settled
            } shouldEqual true
        }

        test("the same seed plays the same games, and another seed plays others") {
            val once = games(5).flatMap { it.lines() }

            games(5).flatMap { it.lines() } shouldEqual once
            games(6).flatMap { it.lines() } shouldNotEqual once
        }

        test("runs given seeds close together give no two of their threads the same sequence") {
            // With seed + i, a run one seed on replayed fifteen of the sixteen threads before it.
            val seeds = (20_270_000L until 20_271_000L).flatMap { threadSeeds(it, 16).toList() }

            seeds.toSet().size shouldEqual seeds.size
            threadSeeds(7, 16).toList() shouldEqual threadSeeds(7, 16).toList()
        }
    })

/** A run from the command line: the file it leaves whole, finished, stopped by hand or failed. */
internal class PlayingTest :
    FunSpec({
        val line =
            Regex("""^[pnbrqkPNBRQK1-8/]+ [wb] (-|[KQkq]+) (-|[a-h][36]) \d+ \d+ \| -?\d+ \| (1\.0|0\.5|0\.0)$""")

        fun output(): File = File.createTempFile("holt-datagen", ".gz").also { it.deleteOnExit() }

        /** The lines of a compressed file read to its end, which fails where the trailer is not there. */
        fun linesOf(file: File): List<String> =
            GZIPInputStream(file.inputStream()).bufferedReader().use { it.readLines() }

        fun playing(output: File, wanted: Long, threads: Int = 2, seed: Long = 1) =
            Playing(output, wanted, threads, seed) { DataGen(nodes = 200) }

        test("a run writes whole games until enough positions are in, and a run after it adds to the file") {
            val output = output()

            val first = playing(output, wanted = 10)
            first.run()
            val once = linesOf(output)

            (once.size >= 10) shouldEqual true
            once.size.toLong() shouldEqual first.positions
            once.forEach { line.matches(it) shouldEqual true }

            val second = playing(output, wanted = 10, seed = 2)
            second.run()

            linesOf(output).size.toLong() shouldEqual first.positions + second.positions
        }

        test("a run stopped while it goes leaves the file closed and whole, with the games written before the stop") {
            val output = output()
            val run = playing(output, wanted = Long.MAX_VALUE)
            val runner = thread { run.run() }

            while (run.positions == 0L) Thread.sleep(10)
            run.stop()
            runner.join(30_000)

            runner.isAlive shouldEqual false
            linesOf(output).size.toLong() shouldEqual run.positions
            run.stop() // a second time, as the end of a run and a shutdown together would
        }

        test("a thread that fails stops the run, which closes the file and throws the failure") {
            val output = output()
            val broken = Evaluators { _ -> throw IllegalArgumentException("a broken network") }
            val run = Playing(output, wanted = 10, threads = 2, seed = 1) { DataGen(nodes = 200, evaluators = broken) }

            val thrown = shouldThrow<IllegalStateException> { run.run() }

            thrown.message!! shouldContain "0 positions"
            thrown.cause!!.message!! shouldContain "a broken network"
            linesOf(output) shouldEqual emptyList()
        }

        test("a thread given nothing but openings too one-sided to play stops the run, saying why") {
            val output = output()
            val lopsided = "4k3/8/8/8/8/8/PPPPPPPP/RNBQKBNR w KQ - 0 1"
            val run =
                Playing(output, wanted = 10, threads = 1, seed = 1) {
                    DataGen(nodes = 200, start = DataGen.Start.BOOK, book = listOf(lopsided), bookPlies = 0)
                }

            val thrown = shouldThrow<IllegalStateException> { run.run() }

            thrown.cause!!.message!! shouldContain "openings in a row"
            linesOf(output) shouldEqual emptyList()
        }

        test("a run of no positions or no nodes is refused before it begins") {
            val output = output().path

            shouldThrow<IllegalArgumentException> { runDataGen(arrayOf(output, "0")) }.message!! shouldContain
                "positions"
            shouldThrow<IllegalArgumentException> { runDataGen(arrayOf(output, "10", "0")) }.message!! shouldContain
                "nodes"
            shouldThrow<IllegalArgumentException> { runDataGen(arrayOf(output, "10", "100", "0")) }
                .message!! shouldContain "threads"
            shouldThrow<IllegalArgumentException> { runDataGen(arrayOf(output, "10", "100", "1", "1", "vary=-1")) }
                .message!! shouldContain "vary"
        }

        test("a run given an argument it does not know is refused before it begins") {
            val output = output()

            fun refused(vararg arguments: String): String =
                shouldThrow<IllegalArgumentException> { runDataGen(arrayOf(*arguments)) }.message!!

            // Past the five in their places an argument used to be passed over, so a setting
            // mistyped played the whole run as if it had not been given. The message names the
            // setting wherever it stands, and the last argument where all are numbers.
            refused(output.path, "10", "100", "1", "1", "vray=3") shouldContain "not known: vray=3;"
            refused("Net=a.nn", output.path, "10", "100", "1", "1", "start=chess324") shouldContain
                "not known: Net=a.nn;"
            refused(output.path, "10", "100", "1", "1", "6", "vary=0") shouldContain "not known: 6;"

            output.length() shouldEqual 0L
        }
    })
