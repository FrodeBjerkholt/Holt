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
package no.bjerkholt.frode.holt

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.equals.shouldEqual
import java.io.File
import java.util.zip.GZIPOutputStream
import kotlin.random.Random

/**
 * Positions with the kings at home and whatever else the dice put on the middle six ranks, scored by counting the
 * material: nothing a game would reach, and all a network needs to be shown to learn what the pieces are worth.
 */
internal fun materialLines(count: Int, seed: Long): List<String> {
    val random = Random(seed)
    val letters = "PNBRQpnbrq"
    val values = intArrayOf(100, 300, 300, 500, 900, -100, -300, -300, -500, -900)

    return List(count) { _ ->
        var score = 0
        val ranks =
            (0 ..< 6).joinToString("/") { _ ->
                val rank = StringBuilder()
                var empty = 0

                repeat(8) { _ ->
                    if (random.nextInt(4) == 0) {
                        val piece = random.nextInt(letters.length)
                        if (empty > 0) rank.append(empty)
                        empty = 0
                        rank.append(letters[piece])
                        score += values[piece]
                    } else {
                        empty++
                    }
                }

                if (empty > 0) rank.append(empty)
                rank.toString()
            }

        val side = if (random.nextBoolean()) "w" else "b"
        val point = if (score > 100) "1.0" else if (score < -100) "0.0" else "0.5"

        "4k3/$ranks/4K3 $side - - 0 1 | ${score.coerceIn(-2000, 2000)} | $point"
    }
}

internal class TrainingSetTest :
    FunSpec({
        val rookUp = "8/8/4k3/8/8/3K1R2/8/8"

        /** The switches of one position, which are packed four to a word and read out one at a time. */
        fun switchesOf(set: TrainingSet, position: Int): List<Int> =
            (set.offsets[position] ..< set.offsets[position + 1]).map { set.featureAt(it) }

        /** Every switch of a set, in the order they are kept, for comparing one reading of a file with another. */
        fun switchesOf(set: TrainingSet): List<Int> = (0 ..< set.offsets.last()).map { set.featureAt(it) }

        test("a position is kept as the side to move sees it: its switches, its score and its point") {
            val set = TrainingSet.of(listOf("$rookUp w - - 0 1 | 512 | 1.0", "$rookUp b - - 0 1 | 512 | 1.0"))

            set.size shouldEqual 2

            switchesOf(set, 0).toSet() shouldEqual
                setOf(
                    Network.whiteFeature(Piece.BLACK_KING, Square.e6),
                    Network.whiteFeature(Piece.WHITE_KING, Square.d3),
                    Network.whiteFeature(Piece.WHITE_ROOK, Square.f3),
                )
            set.scores[0] shouldEqual 512.toShort()
            set.results[0] shouldEqual 2.toByte()

            switchesOf(set, 1).toSet() shouldEqual
                setOf(
                    Network.blackFeature(Piece.BLACK_KING, Square.e6),
                    Network.blackFeature(Piece.WHITE_KING, Square.d3),
                    Network.blackFeature(Piece.WHITE_ROOK, Square.f3),
                )
            set.scores[1] shouldEqual (-512).toShort()
            set.results[1] shouldEqual 0.toByte()
        }

        test("switches survive being packed four to a word, across the words and at their edges") {
            // Thirty two pieces to a position and several positions, so that positions begin and
            // end at every one
            // of the four places in a word and no switch is read out of a neighbour's bits. A
            // switch was a short of
            // its own until the pile of positions outgrew what one array holds; the packing is the
            // only thing
            // between the file and what the teaching sees, so it is worth saying plainly what it
            // must do.
            val full = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR"
            val lines = (0 ..< 9).map { "$full ${if (it % 2 == 0) "w" else "b"} - - 0 1 | ${it * 10} | 0.5" }
            val set = TrainingSet.of(lines)

            set.offsets.last() shouldEqual 9L * 32

            lines.indices.forEach { position ->
                val white = position % 2 == 0
                val switches = switchesOf(set, position)

                switches.size shouldEqual 32
                switches.toSet() shouldEqual
                    (0 ..< 64)
                        .mapNotNull { index ->
                            val square = Square(index)
                            val piece = DefaultChess().apply { load(FEN("$full w - - 0 1")) }.getPiece(square)

                            if (piece == Piece.NONE) null
                            else if (white) Network.whiteFeature(piece, square)
                            else Network.blackFeature(piece, square)
                        }
                        .toSet()
            }
        }

        test("a drawn game is a draw to both sides") {
            val set = TrainingSet.of(listOf("$rookUp w - - 0 1 | -7 | 0.5", "$rookUp b - - 0 1 | -7 | 0.5"))

            set.results.toList() shouldEqual listOf<Byte>(1, 1)
            set.scores.toList() shouldEqual listOf<Short>(-7, 7)
        }

        test("a file reads as its lines do, compressed or not") {
            val lines = materialLines(200, seed = 3)
            val expected = TrainingSet.of(lines)

            val plain = File.createTempFile("holt-positions", ".txt").also { it.deleteOnExit() }
            plain.writeText(lines.joinToString("\n", postfix = "\n"))

            val compressed = File.createTempFile("holt-positions", ".txt.gz").also { it.deleteOnExit() }
            GZIPOutputStream(compressed.outputStream()).bufferedWriter().use { writer ->
                lines.forEach { writer.appendLine(it) }
            }

            // Two files read one after the other are their lines one after the other.
            val both = TrainingSet.read(listOf(plain, compressed))

            both.size shouldEqual 2 * expected.size
            both.scores.toList() shouldEqual expected.scores.toList() + expected.scores.toList()
            both.offsets.last() shouldEqual 2 * expected.offsets.last()

            for (file in listOf(plain, compressed)) {
                val read = TrainingSet.read(file)

                read.offsets.toList() shouldEqual expected.offsets.toList()
                switchesOf(read) shouldEqual switchesOf(expected)
                read.scores.toList() shouldEqual expected.scores.toList()
                read.results.toList() shouldEqual expected.results.toList()
            }
        }
    })

internal class TrainerTest :
    FunSpec({
        fun evaluate(network: Network, fen: String): Int {
            val chess = DefaultChess()
            chess.load(FEN(fen))

            return Evaluators.of(network).of(chess, chess.whiteSide, chess.blackSide).evaluate()
        }

        test("teaching brings the error down, and the network that comes out knows what a queen is worth") {
            val set = TrainingSet.of(materialLines(4000, seed = 1))
            // Steps ten times the usual size, since a few thousand positions make for few steps.
            val trainer = Trainer(hidden = 8, threads = 2, batchSize = 256, stepStart = 0.01, stepEnd = 0.001)

            val before = trainer.error(set, 0, set.size)
            trainer.train(set, epochs = 40)
            val after = trainer.error(set, 0, set.size)
            val network = trainer.network()
            trainer.close()

            after shouldBeLessThan before / 3

            // What was taught survives being written in whole numbers.
            Trainer.error(network, set, 0, set.size) shouldBeLessThan before / 3

            evaluate(network, "4k3/pppppppp/8/8/8/3Q4/PPPPPPPP/4K3 w - -") shouldBeGreaterThan 300
            evaluate(network, "4k3/pppppppp/3q4/8/8/8/PPPPPPPP/4K3 w - -") shouldBeLessThan -300
        }

        test("the same positions, threads and seed give the same network") {
            val set = TrainingSet.of(materialLines(1000, seed = 2))

            fun trained(): Network {
                val trainer = Trainer(hidden = 4, threads = 2, batchSize = 128, seed = 9)
                trainer.train(set, epochs = 3)

                return trainer.network().also { trainer.close() }
            }

            trained().featureWeights.toList() shouldEqual trained().featureWeights.toList()
        }

        test("the error over positions that are held back moves nothing") {
            val set = TrainingSet.of(materialLines(500, seed = 4))
            val trainer = Trainer(hidden = 4, batchSize = 100)

            val first = trainer.error(set, 0, set.size)
            trainer.error(set, 0, set.size) shouldEqual first

            // And leaves nothing behind for the next step to be taken against.
            val untouched = Trainer(hidden = 4, batchSize = 100)
            trainer.train(set, train = 400, epochs = 1)
            untouched.train(set, train = 400, epochs = 1)

            trainer.network().featureWeights.toList() shouldEqual untouched.network().featureWeights.toList()
            trainer.close()
            untouched.close()
        }
    })
