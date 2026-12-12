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
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.string.shouldContain
import java.io.File
import java.util.zip.CRC32
import java.util.zip.GZIPOutputStream
import kotlin.random.Random
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.Position
import no.bjerkholt.frode.holt.core.Square
import no.bjerkholt.frode.holt.eval.Accumulator
import no.bjerkholt.frode.holt.eval.Network
import no.bjerkholt.frode.holt.eval.of
import no.bjerkholt.frode.holt.eval.randomBucketNetwork

/**
 * Positions with the kings at home and whatever else the dice put on the middle six ranks, scored by counting the
 * material: nothing a game would reach, and plenty of positions of every kind for the records to be shown to keep.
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
            // The order is the one every switch had when it was kept by itself, the eighth rank
            // first, and the order the engine's own reading of a FEN would give.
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
            // only thing between the file and what a network is measured over, so it is worth
            // saying
            // plainly what it must do.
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
                            val piece = DefaultChess(FEN("$full w - - 0 1")).getPiece(square)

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

            // And records of the format before the fingerprint, which a header eight bytes longer
            // would read eight bytes out, and headers with a count below nought. Each carries the
            // positions' own fingerprint, so that nothing but the mark or the count refuses it.
            val older = 0x31534F50544C4F48L
            val bytes = file.readBytes()
            val fingerprint =
                CRC32().apply { update(bytes, maxOf(0, bytes.size - 4096), minOf(4096, bytes.size)) }.value

            for ((magic, positions, through) in
                listOf(
                    Triple(older, 50L, file.length()),
                    Triple(TrainingSet.MAGIC, -1L, file.length()),
                    Triple(TrainingSet.MAGIC, 50L, -1L),
                )) {
                val records =
                    RecordFile.buffer((TrainingSet.HEADER + 50 * TrainingSet.RECORD).toInt())
                        .putLong(magic)
                        .putLong(TrainingSet.RECORD)
                        .putLong(positions)
                        .putLong(through)
                        .putLong(fingerprint)

                TrainingSet.recordsOf(file).writeBytes(records.array())
                reading(file).first shouldEqual kept(others)
            }

            // Compressed positions are read from the start when they have changed at all.
            val compressed = positionsFile(".txt.gz")

            for (written in listOf(others, lines)) {
                GZIPOutputStream(compressed.outputStream()).bufferedWriter().use { writer ->
                    written.forEach { writer.appendLine(it) }
                }

                reading(compressed).first shouldEqual kept(written)
            }
        }

        test("positions written over with others as long or longer are read again, not added to the records") {
            // The records' header said only how many bytes of the positions they were made from,
            // so other positions of the same length were taken for the ones read, and longer
            // ones had their tail added to records of something else.
            val lines = materialLines(120, seed = 12)
            val file = positionsFile()

            file.writeText(lines.joinToString("\n", postfix = "\n"))
            reading(file).first shouldEqual kept(lines)

            val reversed = lines.reversed()
            file.writeText(reversed.joinToString("\n", postfix = "\n"))
            reading(file).first shouldEqual kept(reversed)

            val longer = materialLines(200, seed = 13)
            file.writeText(longer.joinToString("\n", postfix = "\n"))
            reading(file).first shouldEqual kept(longer)
        }

        test("a file of positions that is not there is refused, saying so, and leaves no records behind") {
            val missing = File(System.getProperty("java.io.tmpdir"), "holt-no-such-positions.txt")
            missing.delete()
            TrainingSet.recordsOf(missing).delete()

            shouldThrow<IllegalArgumentException> { TrainingSet.read(missing) }.message shouldContain missing.path
            TrainingSet.recordsOf(missing).exists() shouldEqual false
        }

        listOf(1, 4).forEach { phases ->
            test("a set sees a position from each king as the engine does, bucket for bucket, $phases stages") {
                // Positions with the kings all over the board, each side's king on either half,
                // so that every king bucket and the mirror are used, and a few pieces so that the
                // output buckets, and the stages of the game, are too. The sums of the switches
                // read for a made-up bucketed network must be the sums the engine's accumulator
                // keeps for the same board, and its bucket the engine's bucket.
                val network = randomBucketNetwork(hidden = 16, phases = phases)
                val fens =
                    listOf(
                        "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
                        "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R b KQkq - 0 1",
                        "r3k2r/pppq1ppp/8/8/8/8/PPPQ1PPP/R3K2R w KQkq - 0 1",
                        "4k3/pppp4/8/8/8/8/PPPP4/R3K3 b - - 0 1",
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
                    val chess = DefaultChess(FEN(fen))
                    val accumulator = Accumulator(network).also { it.refresh(chess) }
                    val white = chess.isWhiteToMove()

                    set.read(index, read)
                    val count = read.perspectives(network.shape, own, other)
                    count shouldEqual chess.occupied.countOneBits()

                    fun sums(switches: IntArray): List<Short> {
                        val sums = network.featureBiases.copyOf()
                        for (p in 0 ..< count) {
                            val row = switches[p] * network.shape.hidden
                            for (i in 0 ..< network.shape.hidden) {
                                sums[i] = (sums[i] + network.featureWeights[row + i]).toShort()
                            }
                        }
                        return sums.toList()
                    }

                    sums(own) shouldEqual (if (white) accumulator.white else accumulator.black).toList()
                    sums(other) shouldEqual (if (white) accumulator.black else accumulator.white).toList()

                    network.shape.outputBucket(count) shouldEqual
                        network.shape.outputBucket(chess.occupied.countOneBits())
                }
            }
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

        test("a board with a rank too many or a rank too long is refused as a piece off the board") {
            // The last a rank too long anywhere but the top, whose piece would have been read as
            // standing on the rank above.
            for (board in listOf("8/8/8/8/8/8/8/8/K7", "8K/8/8/8/8/8/8/7k", "4k3/8/8/8/8/8/8/K7k")) {
                shouldThrow<IllegalArgumentException> { TrainingSet.of(listOf("$board w - - 0 1 | 0 | 0.5")) }
                    .message shouldEqual "a piece off the board"
            }
        }

        test("a board with a rank short of eight squares, or short of eight ranks, is refused, saying so") {
            for (board in
                listOf("4k3/8/8/8/8/8/8/K6", "4k3/7/8/8/8/8/8/K7", "4k3/8/8/8/8/8/K7", "4k3/8/8/8/8/8/8/K17")) {
                shouldThrow<IllegalArgumentException> { TrainingSet.of(listOf("$board w - - 0 1 | 0 | 0.5")) }
                    .message shouldEqual "a board that is not eight ranks of eight squares"
            }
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
    })
