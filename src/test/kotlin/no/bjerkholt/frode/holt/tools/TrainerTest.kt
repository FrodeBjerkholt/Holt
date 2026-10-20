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
import java.util.zip.GZIPOutputStream
import kotlin.math.abs
import kotlin.random.Random
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.Position
import no.bjerkholt.frode.holt.core.Square
import no.bjerkholt.frode.holt.core.load
import no.bjerkholt.frode.holt.eval.Accumulator
import no.bjerkholt.frode.holt.eval.Evaluators
import no.bjerkholt.frode.holt.eval.Network
import no.bjerkholt.frode.holt.eval.of
import no.bjerkholt.frode.holt.eval.randomBucketNetwork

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

        fun switchesOf(set: TrainingSet, position: Int): List<Int> = set.switches(position)

        /** Every switch of a set, in the order they are kept, for comparing one reading of a file with another. */
        fun switchesOf(set: TrainingSet): List<Int> = (0 ..< set.size).flatMap { set.switches(it) }

        fun scoresOf(set: TrainingSet): List<Int> = (0 ..< set.size).map { set.score(it) }

        fun resultsOf(set: TrainingSet): List<Int> = (0 ..< set.size).map { set.result(it) }

        /** A file of positions that is cleared away with its records when the tests are over. */
        fun positionsFile(suffix: String = ".txt"): File =
            File.createTempFile("holt-positions", suffix).also {
                it.deleteOnExit()
                TrainingSet.recordsOf(it).deleteOnExit()
            }

        /** What reading [file] gives, and what was said of its records while it was read. */
        fun reading(file: File): Pair<List<Any>, List<String>> {
            val said = mutableListOf<String>()

            return TrainingSet.read(listOf(file)) { said.add(it) }
                .use { set -> listOf(switchesOf(set), scoresOf(set), resultsOf(set)) } to said
        }

        fun kept(lines: List<String>): List<Any> =
            TrainingSet.of(lines).let { set -> listOf(switchesOf(set), scoresOf(set), resultsOf(set)) }

        test("a position is kept as the side to move sees it: its switches, its score and its point") {
            val set = TrainingSet.of(listOf("$rookUp w - - 0 1 | 512 | 1.0", "$rookUp b - - 0 1 | 512 | 1.0"))

            set.size shouldEqual 2

            switchesOf(set, 0).toSet() shouldEqual
                setOf(
                    Network.whiteFeature(Piece.BLACK_KING, Square.e6),
                    Network.whiteFeature(Piece.WHITE_KING, Square.d3),
                    Network.whiteFeature(Piece.WHITE_ROOK, Square.f3),
                )
            set.score(0) shouldEqual 512
            set.result(0) shouldEqual 2

            switchesOf(set, 1).toSet() shouldEqual
                setOf(
                    Network.blackFeature(Piece.BLACK_KING, Square.e6),
                    Network.blackFeature(Piece.WHITE_KING, Square.d3),
                    Network.blackFeature(Piece.WHITE_ROOK, Square.f3),
                )
            set.score(1) shouldEqual -512
            set.result(1) shouldEqual 0
        }

        test("the switches of a position come out in the order its pieces stand in the FEN, for either side") {
            // The order is part of what is kept: the sums of a position are added up in floating
            // point, and the same positions are to give the same network as when every switch was
            // kept by itself in the order it was read.
            val board = "r3k2r/1p4p1/8/2Pp4/8/8/P6P/R3K2R"
            val standing =
                listOf(
                    Piece.BLACK_ROOK to Square.a8,
                    Piece.BLACK_KING to Square.e8,
                    Piece.BLACK_ROOK to Square.h8,
                    Piece.BLACK_PAWN to Square.b7,
                    Piece.BLACK_PAWN to Square.g7,
                    Piece.WHITE_PAWN to Square.c5,
                    Piece.BLACK_PAWN to Square.d5,
                    Piece.WHITE_PAWN to Square.a2,
                    Piece.WHITE_PAWN to Square.h2,
                    Piece.WHITE_ROOK to Square.a1,
                    Piece.WHITE_KING to Square.e1,
                    Piece.WHITE_ROOK to Square.h1,
                )
            val set = TrainingSet.of(listOf("$board w KQkq - 0 1 | 0 | 0.5", "$board b KQkq - 0 1 | 0 | 0.5"))

            set.switches(0) shouldEqual standing.map { (piece, square) -> Network.whiteFeature(piece, square) }
            set.switches(1) shouldEqual standing.map { (piece, square) -> Network.blackFeature(piece, square) }
        }

        test("a full board survives being kept as a record, every piece of it, one record after another") {
            // Thirty two pieces to a position, which is all a record has room for, and several
            // positions, so that no piece is read out of a neighbour's record. The record is the
            // only thing between the file and what the teaching sees, so it is worth saying plainly
            // what it must do.
            val full = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR"
            val lines = (0 ..< 9).map { "$full ${if (it % 2 == 0) "w" else "b"} - - 0 1 | ${it * 10} | 0.5" }
            val set = TrainingSet.of(lines)

            scoresOf(set) shouldEqual (0 ..< 9).map { if (it % 2 == 0) it * 10 else -it * 10 }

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

            resultsOf(set) shouldEqual listOf(1, 1)
            scoresOf(set) shouldEqual listOf(-7, 7)
        }

        test("a file reads as its lines do, compressed or not") {
            val lines = materialLines(200, seed = 3)
            val expected = TrainingSet.of(lines)

            val plain = positionsFile()
            plain.writeText(lines.joinToString("\n", postfix = "\n"))

            val compressed = positionsFile(".txt.gz")
            GZIPOutputStream(compressed.outputStream()).bufferedWriter().use { writer ->
                lines.forEach { writer.appendLine(it) }
            }

            // Two files read one after the other are their lines one after the other.
            TrainingSet.read(listOf(plain, compressed)).use { both ->
                both.size shouldEqual 2 * expected.size
                scoresOf(both) shouldEqual scoresOf(expected) + scoresOf(expected)
                switchesOf(both) shouldEqual switchesOf(expected) + switchesOf(expected)
            }

            for (file in listOf(plain, compressed)) {
                TrainingSet.read(file).use { read ->
                    read.size shouldEqual expected.size
                    switchesOf(read) shouldEqual switchesOf(expected)
                    scoresOf(read) shouldEqual scoresOf(expected)
                    resultsOf(read) shouldEqual resultsOf(expected)
                }
            }
        }

        test("the records of a file are written once, beside it, and read from there after") {
            val lines = materialLines(300, seed = 5)
            val file = positionsFile()
            file.writeText(lines.joinToString("\n", postfix = "\n"))

            val (first, said) = reading(file)
            val records = TrainingSet.recordsOf(file)

            first shouldEqual kept(lines)
            said.single() shouldContain "300 positions, 300 of them new"
            records.length() shouldEqual TrainingSet.HEADER + 300 * TrainingSet.RECORD

            // Nothing is said the second time because nothing is done: the records are as they
            // were left, to the byte.
            val written = records.readBytes().toList()
            val (second, saidAgain) = reading(file)

            second shouldEqual first
            saidAgain shouldEqual emptyList()
            records.readBytes().toList() shouldEqual written
        }

        test("positions that have grown are added to the records that were there") {
            val lines = materialLines(250, seed = 6)
            val file = positionsFile()
            file.writeText(lines.take(100).joinToString("\n", postfix = "\n"))

            reading(file).first shouldEqual kept(lines.take(100))

            file.appendText(lines.drop(100).joinToString("\n", postfix = "\n"))

            val (grown, said) = reading(file)

            grown shouldEqual kept(lines)
            said.single() shouldContain "250 positions, 150 of them new"
        }

        test("a line caught half written is left until it is whole") {
            // A generation is read while it is being played, and the file may end in the middle
            // of a line. What is there of it is neither kept nor lost.
            val lines = materialLines(40, seed = 7)
            val file = positionsFile()
            val last = lines.last()

            for (cut in listOf(10, last.indexOf('|') + 3, last.length - 2)) {
                TrainingSet.recordsOf(file).delete()
                file.writeText(lines.dropLast(1).joinToString("\n", postfix = "\n") + last.take(cut))

                reading(file).first shouldEqual kept(lines.dropLast(1))

                file.appendText(last.drop(cut) + "\n")

                val (whole, said) = reading(file)

                whole shouldEqual kept(lines)
                said.single() shouldContain "40 positions, 1 of them new"
            }
        }

        test("a line that is not one of positions is passed over and counted, and the lines around it kept") {
            // A longer line first, so that a broken one after it would find a bar in what is
            // left of it in the array if the reading looked past its own end.
            val lines = materialLines(60, seed = 11)
            val broken =
                listOf(
                    "no positions here at all",
                    "${lines[0].substringBefore(" |")} 12 0.5",
                    "4X3/8/8/8/8/8/8/8 w - - 0 1 | 0 | 0.5",
                )
            val file = positionsFile()
            file.writeText(
                (lines.take(20) + broken[0] + lines.slice(20 ..< 40) + broken[1] + broken[2] + lines.drop(40))
                    .joinToString("\n", postfix = "\n")
            )

            val (read, said) = reading(file)

            read shouldEqual kept(lines)
            said.single() shouldContain "60 positions, 60 of them new"
            said.single() shouldContain "3 lines passed over as not positions"
        }

        test("a last line is kept without a new line after it, where it is all there") {
            val lines = materialLines(30, seed = 8)
            val file = positionsFile()
            file.writeText(lines.joinToString("\n"))

            reading(file).first shouldEqual kept(lines)
            reading(file).second shouldEqual emptyList()
        }

        test("records that are not of the file beside them are written again") {
            val lines = materialLines(120, seed = 9)
            val others = materialLines(50, seed = 10)
            val file = positionsFile()

            file.writeText(lines.joinToString("\n", postfix = "\n"))
            reading(file).first shouldEqual kept(lines)

            // Shorter than what the records were made from: not the same file grown.
            file.writeText(others.joinToString("\n", postfix = "\n"))
            reading(file).first shouldEqual kept(others)

            // And records that are no such thing.
            TrainingSet.recordsOf(file).writeText("nothing of the kind, though long enough to hold a header")
            reading(file).first shouldEqual kept(others)

            // Compressed positions are read from the start when they have changed at all.
            val compressed = positionsFile(".txt.gz")

            for (written in listOf(others, lines)) {
                GZIPOutputStream(compressed.outputStream()).bufferedWriter().use { writer ->
                    written.forEach { writer.appendLine(it) }
                }

                reading(compressed).first shouldEqual kept(written)
            }
        }
    })

internal class TrainerTest :
    FunSpec({
        fun evaluate(network: Network, fen: String): Int {
            val chess = DefaultChess()
            chess.load(FEN(fen))

            return Evaluators.of(network).of(chess, chess.whiteSide, chess.blackSide).evaluate().cp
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

        test("positions mapped from a file teach the network that the same positions in memory teach") {
            val lines = materialLines(1500, seed = 11)
            val file =
                File.createTempFile("holt-positions", ".txt").also {
                    it.deleteOnExit()
                    TrainingSet.recordsOf(it).deleteOnExit()
                }
            file.writeText(lines.joinToString("\n", postfix = "\n"))

            fun trained(set: TrainingSet): Network {
                val trainer = Trainer(hidden = 8, threads = 3, batchSize = 128, seed = 5)
                trainer.train(set, train = 1400, epochs = 3)

                return trainer.network().also { trainer.close() }
            }

            val inMemory = trained(TrainingSet.of(lines))
            val mapped = TrainingSet.read(file).use { trained(it) }

            mapped.featureWeights.toList() shouldEqual inMemory.featureWeights.toList()
            mapped.outputWeights.toList() shouldEqual inMemory.outputWeights.toList()
        }

        test("the trainer sees a position from each king as the engine does, bucket for bucket") {
            // Positions with the kings all over the board, each side's king on either half, so that
            // every king bucket and the mirror are used, and a few pieces so that the output
            // buckets
            // are too. The trainer's sums for a made-up bucketed network must be the sums the
            // engine's accumulator keeps for the same board, and its answer the engine's answer.
            val network = randomBucketNetwork(hidden = 16)
            val fens =
                listOf(
                    "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
                    "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R b KQkq - 0 1",
                    "8/2k5/8/8/8/8/5K2/8 w - - 0 1",
                    "1k6/8/8/8/8/8/8/6K1 b - - 0 1",
                    "8/8/8/3k4/8/8/8/4K3 w - - 0 1",
                    "7k/8/8/8/8/8/8/K7 b - - 0 1",
                    "6k1/5ppp/8/8/8/8/PPP5/2K5 w - - 0 1",
                    "2k5/ppp5/8/8/8/8/5PPP/6K1 b - - 0 1",
                    "4k3/8/8/8/8/8/8/R3K2R w KQ - 0 1",
                    "r3k2r/8/8/8/8/8/8/4K3 b kq - 0 1",
                    "8/8/4k3/8/8/4K3/8/8 w - - 0 1",
                    "8/1k6/8/8/8/8/6K1/8 b - - 0 1",
                )
            val set = TrainingSet.of(fens.map { "$it | 0 | 0.5" })
            val read = TrainingSet.Position()
            val own = IntArray(TrainingSet.MAX_PIECES)
            val other = IntArray(TrainingSet.MAX_PIECES)

            fens.forEachIndexed { index, fen ->
                val chess = DefaultChess()
                chess.load(FEN(fen))
                val accumulator = Accumulator(network).also { it.refresh(chess) }
                val white = chess.isWhiteToMove()

                set.read(index, read)
                val count = read.perspectives(network.kingBuckets, own, other)
                count shouldEqual chess.occupied.countOneBits()

                fun sums(switches: IntArray): List<Short> {
                    val sums = network.featureBiases.copyOf()
                    for (p in 0 ..< count) {
                        val row = switches[p] * network.hidden
                        for (i in 0 ..< network.hidden) sums[i] = (sums[i] + network.featureWeights[row + i]).toShort()
                    }
                    return sums.toList()
                }

                sums(own) shouldEqual (if (white) accumulator.white else accumulator.black).toList()
                sums(other) shouldEqual (if (white) accumulator.black else accumulator.white).toList()

                Network.outputBucket(count, network.outputBuckets) shouldEqual
                    Network.outputBucket(chess.occupied.countOneBits(), network.outputBuckets)
            }
        }

        test("a bucketed network is taught, written in the second format and read back as itself") {
            val set = TrainingSet.of(materialLines(3000, seed = 12))
            val trainer =
                Trainer(
                    hidden = 8,
                    threads = 2,
                    batchSize = 256,
                    stepStart = 0.01,
                    stepEnd = 0.001,
                    kingBuckets = 4,
                    outputBuckets = 8,
                )

            val before = trainer.error(set, 0, set.size)
            trainer.train(set, epochs = 30)
            val after = trainer.error(set, 0, set.size)
            val network = trainer.network()
            trainer.close()

            network.shape shouldEqual "(768x4 -> 8)x2 -> 1x8"
            after shouldBeLessThan before / 3
            Trainer.error(network, set, 0, set.size) shouldBeLessThan before / 3

            val bytes = java.io.ByteArrayOutputStream().also { network.write(it) }.toByteArray()
            val read = Network.read(java.io.ByteArrayInputStream(bytes))

            read.kingBuckets shouldEqual 4
            read.outputBuckets shouldEqual 8
            read.featureWeights.toList() shouldEqual network.featureWeights.toList()
            read.outputBiases.toList() shouldEqual network.outputBiases.toList()
        }

        test("a sliding order is every position once, from a few blocks at a time that change one by one") {
            // 2,400 positions in blocks of 100, three open at a time: twenty four blocks.
            val order = IntArray(2400)
            val random = Random(5)

            Trainer.shuffleSliding(order, active = 3, block = 100, random = random)

            order.sorted() shouldEqual (0 ..< 2400).toList()

            // Local: a stretch of 300 draws on the three blocks open at its start and one more for
            // every block used up inside it: at most five, three all but used up at its start and
            // two new ones, so eight in all; the whole pile is twenty four.
            for (start in 0 ..< 2100 step 50) {
                val blocks = (start ..< start + 300).map { order[it] / 100 }.toSet()
                (blocks.size <= 8) shouldEqual true
            }

            // Mixed: the first three hundred are from all three blocks open at the start, and from
            // a
            // fourth if one of them was used up, and in no order.
            ((0 ..< 300).map { order[it] / 100 }.toSet().size >= 3) shouldEqual true
            order.take(300).toList() shouldNotEqual order.take(300).sorted()

            // No jump: the blocks in play from one stretch to the next overlap.
            val first = (0 ..< 300).map { order[it] / 100 }.toSet()
            val second = (150 ..< 450).map { order[it] / 100 }.toSet()
            first.intersect(second).isNotEmpty() shouldEqual true

            // Not the same at the next pass.
            val again = IntArray(2400)
            Trainer.shuffleSliding(again, active = 3, block = 100, random = random)
            again.toList() shouldNotEqual order.toList()
            again.sorted() shouldEqual (0 ..< 2400).toList()

            // A last block that is short, fewer blocks than are to be open, and one block, lose
            // nothing either.
            val ragged = IntArray(1050)
            Trainer.shuffleSliding(ragged, active = 4, block = 100, random = random)
            ragged.sorted() shouldEqual (0 ..< 1050).toList()

            val few = IntArray(250)
            Trainer.shuffleSliding(few, active = 8, block = 100, random = random)
            few.sorted() shouldEqual (0 ..< 250).toList()

            val one = IntArray(80)
            Trainer.shuffleSliding(one, active = 4, block = 100, random = random)
            one.sorted() shouldEqual (0 ..< 80).toList()
        }

        test("teaching from a sliding order brings the error down as teaching all over the pile does") {
            val set = TrainingSet.of(materialLines(4000, seed = 13))

            fun taught(window: Int): Double {
                val trainer = Trainer(hidden = 8, threads = 2, batchSize = 256, stepStart = 0.01, stepEnd = 0.001)
                trainer.train(set, epochs = 30, window = window, block = 200)

                return trainer.error(set, 0, set.size).also { trainer.close() }
            }

            val untaught =
                Trainer(hidden = 8, batchSize = 256).let { t -> t.error(set, 0, set.size).also { t.close() } }
            val allOver = taught(window = 0)
            val inWindows = taught(window = 4)

            allOver shouldBeLessThan untaught / 3
            inWindows shouldBeLessThan untaught / 3
            // Not the same network, since the order is another, but as good a one.
            inWindows shouldBeLessThan allOver * 1.5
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

/** The edges of what a line may say, and of what a trainer does before it has taught anything. */
internal class TrainerEdgeTest :
    FunSpec({
        val rookUp = "8/8/4k3/8/8/3K1R2/8/8"

        test("the curve that turns a score into a result is a half at nought and adds up to one either way") {
            Trainer.sigmoid(0f) shouldEqual 0.5f
            (Trainer.sigmoid(1.5f) + Trainer.sigmoid(-1.5f) - 1f < 1e-6f) shouldEqual true
            (Trainer.sigmoid(20f) > 0.999f) shouldEqual true
            (Trainer.sigmoid(-20f) < 0.001f) shouldEqual true
        }

        test("a score is read with its sign, and one too large for the record is held at its edge") {
            val set =
                TrainingSet.of(
                    listOf(
                        "$rookUp w - - 0 1 | -37 | 0.5",
                        "$rookUp w - - 0 1 | 100000 | 1.0",
                        "$rookUp b - - 0 1 | 100000 | 1.0",
                        "$rookUp w - - 0 1 | -100000 | 0.0",
                    )
                )

            set.score(0) shouldEqual -37
            set.result(0) shouldEqual 1
            set.score(1) shouldEqual 32_000
            set.score(2) shouldEqual -32_000
            set.score(3) shouldEqual -32_000
        }

        test("the point is white's, so black takes the rest of it") {
            val set =
                TrainingSet.of(
                    listOf(
                        "$rookUp b - - 0 1 | 0 | 0.0",
                        "$rookUp b - - 0 1 | 0 | 0.5",
                        "$rookUp b - - 0 1 | 0 | 1.0",
                        "$rookUp w - - 0 1 | 0 | 0.0",
                    )
                )

            (0 ..< 4).map { set.result(it) } shouldEqual listOf(2, 1, 0, 0)
        }

        test("a board with more pieces than a game can have is refused") {
            val crowded = "PPPPPPPP/PPPPPPPP/PPPPPPPP/PPPPPPPP/P7/8/8/8 w - - 0 1 | 0 | 0.5"

            shouldThrow<IllegalArgumentException> { TrainingSet.of(listOf(crowded)) }.message shouldEqual
                "more than ${TrainingSet.MAX_PIECES} pieces on a board"
            TrainingSet.of(listOf("PPPPPPPP/PPPPPPPP/PPPPPPPP/PPPPPPPP/8/8/8/8 w - - 0 1 | 0 | 0.5")).size shouldEqual
                1
        }

        test("several files read as one set, each file's positions after the last's") {
            fun positionsFile(lines: List<String>): File =
                File.createTempFile("holt-positions", ".txt").also {
                    it.deleteOnExit()
                    TrainingSet.recordsOf(it).deleteOnExit()
                    it.writeText(lines.joinToString("\n", postfix = "\n"))
                }

            val first = materialLines(30, seed = 21)
            val second = materialLines(20, seed = 22)
            val together = TrainingSet.of(first + second)

            TrainingSet.read(listOf(positionsFile(first), positionsFile(second))).use { set ->
                set.size shouldEqual 50
                (0 ..< 50).map { set.switches(it) } shouldEqual (0 ..< 50).map { together.switches(it) }
                (0 ..< 50).map { set.score(it) } shouldEqual (0 ..< 50).map { together.score(it) }
                (0 ..< 50).map { set.result(it) } shouldEqual (0 ..< 50).map { together.result(it) }
            }
        }

        test("a trainer that has taught nothing starts from small weights and no biases at all") {
            val trainer = Trainer(hidden = 4, seed = 3)
            val network = trainer.network()
            trainer.close()

            network.hidden shouldEqual 4
            network.featureBiases.toList() shouldEqual List(4) { 0.toShort() }
            network.outputBias shouldEqual 0.toShort()
            // Drawn within one over the root of the inputs, which the scale makes a few whole
            // numbers.
            network.featureWeights.maxOf { abs(it.toInt()) } shouldBeLessThan 12
            network.featureWeights.any { it.toInt() != 0 } shouldEqual true
        }

        test("no passes at all teach nothing, and an empty range has no error") {
            val set = TrainingSet.of(materialLines(200, seed = 8))
            val trainer = Trainer(hidden = 4, batchSize = 50, seed = 3)
            val fresh = Trainer(hidden = 4, batchSize = 50, seed = 3)

            trainer.train(set, epochs = 0)

            trainer.network().featureWeights.toList() shouldEqual fresh.network().featureWeights.toList()
            trainer.error(set, 10, 10) shouldEqual 0.0
            trainer.error(set, 10, 5) shouldEqual 0.0
            Trainer.error(trainer.network(), set, 10, 10) shouldEqual 0.0
            trainer.close()
            fresh.close()
        }

        test("each pass is reported in turn with an error that is a mean over what it taught from") {
            val set = TrainingSet.of(materialLines(200, seed = 9))
            val trainer = Trainer(hidden = 4, batchSize = 50, seed = 3)
            val passes = mutableListOf<Int>()
            val errors = mutableListOf<Double>()

            trainer.train(set, train = 150, epochs = 3) { pass, error ->
                passes += pass
                errors += error
            }
            trainer.close()

            passes shouldEqual listOf(1, 2, 3)
            errors.all { it > 0.0 && it < 1.0 } shouldEqual true
        }
    })
