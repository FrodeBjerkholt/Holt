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
package no.bjerkholt.frode.holt.eval

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.equals.shouldNotEqual
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.random.Random
import no.bjerkholt.frode.holt.core.DefaultBoard
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.core.Square
import no.bjerkholt.frode.holt.core.load
import no.bjerkholt.frode.holt.core.set
import no.bjerkholt.frode.holt.search.Search

/** A network of numbers drawn at random, which knows nothing about chess and is as good as any for these tests. */
internal fun randomNetwork(hidden: Int = 16, seed: Long = 1): Network {
    val random = Random(seed)

    return Network(
        hidden,
        ShortArray(Network.FEATURES * hidden) { random.nextInt(-60, 61).toShort() },
        ShortArray(hidden) { random.nextInt(-60, 61).toShort() },
        ShortArray(2 * hidden) { random.nextInt(-100, 101).toShort() },
        random.nextInt(-2000, 2001).toShort(),
    )
}

/**
 * The score of [network] for the sums [own] and [other] in [bucket] by the plain formula, with nothing vectorised in
 * it: the sums clamped to nought and 255, squared and weighed, and added up one at a time in sixty four bits.
 */
private fun plainEvaluation(network: Network, own: ShortArray, other: ShortArray, bucket: Int): Int {
    val hidden = network.shape.hidden
    val offset = bucket * 2 * hidden
    var sum = 0L

    for (i in 0 ..< hidden) {
        val a = own[i].toInt().coerceIn(0, Network.FEATURE_SCALE)
        val b = other[i].toInt().coerceIn(0, Network.FEATURE_SCALE)
        sum += a.toLong() * a * network.outputWeights[offset + i]
        sum += b.toLong() * b * network.outputWeights[offset + hidden + i]
    }

    return ((sum / Network.FEATURE_SCALE + network.outputBiases[bucket]) * Network.SCORE_SCALE /
            (Network.FEATURE_SCALE * Network.OUTPUT_SCALE))
        .toInt()
}

/** A network of four king buckets and eight output buckets whose last weights are drawn by [weight]. */
private fun bucketedNetwork(hidden: Int, weight: (Random) -> Int): Network {
    val random = Random(hidden)

    val shape = Shape(hidden, kingBuckets = 4, outputBuckets = 8)

    return Network(
        shape,
        ShortArray(shape.featureWeightCount),
        ShortArray(hidden),
        ShortArray(shape.outputWeightCount) { weight(random).toShort() },
        ShortArray(8) { random.nextInt(-2000, 2001).toShort() },
    )
}

internal class NetworkTest :
    FunSpec({
        val kiwipete = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"

        fun board(fen: String, network: Network): DefaultChess {
            val chess = DefaultChess(FEN(fen))
            Evaluators.of(network).of(chess, chess.whiteSide, chess.blackSide)

            return chess
        }

        test("the last step is the sum it was written as at every width, the wide ones and the extremes included") {
            // 512 wide is the case that was added up one number at a time because its whole could
            // overflow thirty two bits, which its lanes cannot; the extremes, every sum at the top
            // and every weight as large as the trainers let it be, are where a lane would overflow
            // first. 52 and 100 leave half a vector of eight shorts over, or a quarter of sixteen,
            // which the loop must leave to the plain loop below it.
            fun reference(network: Network, own: ShortArray, other: ShortArray, bucket: Int): Int =
                plainEvaluation(network, own, other, bucket)

            fun network(hidden: Int, weight: (Random) -> Int): Network = bucketedNetwork(hidden, weight)

            val random = Random(11)

            for (hidden in listOf(48, 52, 100, 128, 256, 400, 512, 1024)) {
                val mixed = network(hidden) { it.nextInt(-127, 128) }
                val largest = network(hidden) { 127 }
                val smallest = network(hidden) { -127 }

                for (net in listOf(mixed, largest, smallest)) {
                    for (bucket in 0 ..< 8) {
                        val own = ShortArray(hidden) { random.nextInt(-300, 400).toShort() }
                        val other = ShortArray(hidden) { random.nextInt(-300, 400).toShort() }
                        val top = ShortArray(hidden) { 400 }

                        net.evaluate(own, other, bucket) shouldEqual reference(net, own, other, bucket)
                        net.evaluate(top, top, bucket) shouldEqual reference(net, top, top, bucket)
                    }
                }
            }
        }

        test("the last step answers as the plain formula for any sums, and for weights it cannot take in shorts") {
            // The step takes a clamped sum times its weight in a short, which holds for weights up
            // to 128 either way: 128 and -128 are the edge, and 129 and 250 are past it, where the
            // network must fall back to adding up one number at a time and still answer the same.
            // The sums are drawn from the whole range a short holds, and from around the clamp's
            // bounds, where a sum is most often found and an even or odd place mixed up would show.
            val random = Random(23)

            for (hidden in listOf(8, 16, 24, 52, 1024)) {
                for (largest in listOf(1, 127, 128, 129, 250)) {
                    val net = bucketedNetwork(hidden) { it.nextInt(-largest, largest + 1) }
                    val edge = bucketedNetwork(hidden) { if (it.nextBoolean()) largest else -largest }

                    repeat(20) {
                        val bucket = random.nextInt(8)
                        val own = ShortArray(hidden) { random.nextInt(Short.MIN_VALUE.toInt(), 32768).toShort() }
                        val other = ShortArray(hidden) { random.nextInt(-20, 280).toShort() }

                        net.evaluate(own, other, bucket) shouldEqual plainEvaluation(net, own, other, bucket)
                        net.evaluate(other, own, bucket) shouldEqual plainEvaluation(net, other, own, bucket)
                        edge.evaluate(other, other, bucket) shouldEqual plainEvaluation(edge, other, other, bucket)
                    }
                }
            }
        }

        test("a side's own piece on its own side of the board is the same switch to either side") {
            Network.whiteFeature(Piece.WHITE_PAWN, Square.e2) shouldEqual
                Network.blackFeature(Piece.BLACK_PAWN, Square.e7)
            Network.whiteFeature(Piece.BLACK_QUEEN, Square.d8) shouldEqual
                Network.blackFeature(Piece.WHITE_QUEEN, Square.d1)

            // A side's own pieces come first, a pawn before a knight, and a1 before b1.
            Network.whiteFeature(Piece.WHITE_PAWN, Square.a1) shouldEqual 0
            Network.whiteFeature(Piece.WHITE_KNIGHT, Square.b1) shouldEqual 65
            Network.whiteFeature(Piece.BLACK_PAWN, Square.a1) shouldEqual 384
            Network.blackFeature(Piece.BLACK_PAWN, Square.a8) shouldEqual 0
        }

        test("what one side sees follows from what the other sees, for every piece on every square") {
            for (piece in 0 ..< 12) {
                for (square in 0 ..< 64) {
                    val white = Network.whiteFeature(Piece(piece), Square(square))
                    val black = Network.blackFeature(Piece(piece), Square(square))

                    Network.mirrored(white) shouldEqual black
                    Network.mirrored(black) shouldEqual white
                }
            }
        }

        test("the sums kept move by move are the sums worked out from nothing, through moves made and taken back") {
            val network = randomNetwork()
            // Kept move by move, so that the sums are right after every move without being asked
            // for. The sums kept by ply are tested in AccumulatorTest.
            val chess = DefaultChess(FEN(kiwipete))
            Evaluators.of(network, stacked = false).of(chess, chess.whiteSide, chess.blackSide)
            val random = Random(7)

            fun check() {
                val fresh = Accumulator(network).also { it.refresh(chess) }

                chess.accumulator!!.white.toList() shouldEqual fresh.white.toList()
                chess.accumulator!!.black.toList() shouldEqual fresh.black.toList()
            }

            check()

            // Captures, castling, promotions and en passant all come up in a few hundred random
            // moves from here.
            repeat(300) {
                if (chess.gameState.finished || (chess.pliesPlayed > 0 && random.nextInt(4) == 0)) {
                    chess.unmake()
                } else {
                    val moves = chess.legalMoves
                    chess.make(moves[random.nextInt(moves.size)])
                }

                check()
            }
        }

        test("a position set up anew starts the sums again") {
            val network = randomNetwork()
            val chess = board(kiwipete, network)

            chess.load(FEN.STARTING_POSITION)

            val fresh = Accumulator(network).also { it.refresh(chess) }
            chess.accumulator!!.white.toList() shouldEqual fresh.white.toList()
        }

        listOf(true, false).forEach { stacked ->
            test("a position set up over another starts the sums from its own kings and stage, by ply $stacked") {
                // Kiwipete has thirty two pieces and both kings at home, on the e file and so
                // mirrored; the ending has five, in the first stage, and both kings on the c and
                // b files, in other buckets or no longer mirrored.
                val network = randomBucketNetwork(phases = 4)
                val chess = DefaultChess(FEN(kiwipete))
                Evaluators.of(network, stacked = stacked).of(chess, chess.whiteSide, chess.blackSide)

                chess.load(FEN("8/2k5/3p4/8/2P5/1K6/8/6R1 w - -"))

                val kept = chess.accumulator!!
                if (kept.stale) kept.freshen(chess)
                val fresh = Accumulator(network, refreshCache = false, stacked = false).also { it.refresh(chess) }
                kept.white.toList() shouldEqual fresh.white.toList()
                kept.black.toList() shouldEqual fresh.black.toList()
            }
        }

        test("the score is the same with the colours changed and the board turned round") {
            val network = randomNetwork()

            val white = board("r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq -", network)
            val black = board("rnbqkb1r/pppp1ppp/5n2/4p3/4P3/2N5/PPPP1PPP/R1BQKBNR b KQkq -", network)

            val forWhite = Evaluators.of(network).of(white, white.whiteSide, white.blackSide).evaluate().cp
            val forBlack = Evaluators.of(network).of(black, black.blackSide, black.whiteSide).evaluate().cp

            forWhite shouldEqual forBlack
            forWhite shouldNotEqual 0
        }

        test("each colour's evaluator reads its own side's sums first, and does not ask whose move it is") {
            val network = randomNetwork()
            val chess = board(kiwipete, network)
            val sums = chess.accumulator!!

            val forWhite = Evaluators.of(network).of(chess, chess.whiteSide, chess.blackSide).evaluate().cp
            val forBlack = Evaluators.of(network).of(chess, chess.blackSide, chess.whiteSide).evaluate().cp

            forWhite shouldEqual network.evaluate(sums.white, sums.black)
            forBlack shouldEqual network.evaluate(sums.black, sums.white)
        }

        test("the two evaluators of a board share its sums") {
            val network = randomNetwork()
            val chess = board(kiwipete, network)
            val first = chess.accumulator

            Evaluators.of(network).of(chess, chess.blackSide, chess.whiteSide)

            (chess.accumulator === first) shouldEqual true
        }

        test("a network reads back as it was written, in a file filled out to sixty four bytes") {
            val network = randomNetwork(hidden = 24)
            val bytes = ByteArrayOutputStream().also { network.write(it) }.toByteArray()

            bytes.size % 64 shouldEqual 0

            val read = Network.read(ByteArrayInputStream(bytes))

            read.shape shouldEqual Shape(24)
            read.featureWeights.toList() shouldEqual network.featureWeights.toList()
            read.featureBiases.toList() shouldEqual network.featureBiases.toList()
            read.outputWeights.toList() shouldEqual network.outputWeights.toList()
            read.outputBias shouldEqual network.outputBias
        }

        test("a network adds up to the same whether or not its weights let it add up in thirty two bits") {
            val random = Random(3)
            val hidden = 32

            for (large in listOf(false, true)) {
                val weights = ShortArray(2 * hidden) { random.nextInt(-100, 101).toShort() }
                if (large) weights[5] = 30_000

                val network = Network(hidden, ShortArray(Network.FEATURES * hidden), ShortArray(hidden), weights, 123)
                val own = ShortArray(hidden) { random.nextInt(-300, 600).toShort() }
                val other = ShortArray(hidden) { random.nextInt(-300, 600).toShort() }

                var sum = 0L

                for (i in 0 ..< hidden) {
                    val mine = own[i].toLong().coerceIn(0, 255)
                    val theirs = other[i].toLong().coerceIn(0, 255)

                    sum += mine * mine * weights[i] + theirs * theirs * weights[hidden + i]
                }

                network.evaluate(own, other) shouldEqual ((sum / 255 + 123) * 400 / (255 * 64)).toInt()
            }
        }

        test("a search can be given a network to judge by") {
            val chess = DefaultChess(FEN(kiwipete))

            val result = Search(chess, Evaluators.of(randomNetwork())).search(Depth(4))

            chess.legalMoves.contains(result.bestMove) shouldEqual true
        }

        test("an evaluator holds the score to what an evaluation may say, however far the network adds up") {
            // Every sum at the top of its clamp and every weight as large as the trainers let it be
            // comes to some two hundred and fifty pawns either way at sixteen wide, which the
            // network answers as it adds up and the evaluator holds to the edge.
            fun extreme(weight: Int): Network =
                Network(
                    16,
                    ShortArray(Network.FEATURES * 16),
                    ShortArray(16) { Network.FEATURE_SCALE.toShort() },
                    ShortArray(32) { weight.toShort() },
                    0,
                )

            val top = ShortArray(16) { Network.FEATURE_SCALE.toShort() }
            (extreme(127).evaluate(top, top, 0) > Score.MAX_EVAL.cp) shouldEqual true
            (extreme(-127).evaluate(top, top, 0) < -Score.MAX_EVAL.cp) shouldEqual true

            for ((network, expected) in listOf(extreme(127) to Score.MAX_EVAL, extreme(-127) to -Score.MAX_EVAL)) {
                val chess = board(kiwipete, network)

                Evaluators.of(network).of(chess, chess.whiteSide, chess.blackSide).evaluate() shouldEqual expected
                Evaluators.of(network).of(chess, chess.blackSide, chess.whiteSide).evaluate() shouldEqual expected
            }
        }
    })

/** The shape a network must have, the files it is read from, and the sums an accumulator keeps at the edges. */
internal class NetworkShapeTest :
    FunSpec({
        test("a network whose arrays are not the size its width says is refused, naming the array") {
            val hidden = 8
            val rows = ShortArray(Network.FEATURES * hidden)
            val biases = ShortArray(hidden)
            val outputs = ShortArray(2 * hidden)

            Network(hidden, rows, biases, outputs, 0).shape shouldEqual Shape(hidden)
            shouldThrow<IllegalArgumentException> { Network(hidden, ShortArray(rows.size - 1), biases, outputs, 0) }
                .message shouldEqual "feature weights: ${rows.size - 1}"
            shouldThrow<IllegalArgumentException> { Network(hidden, rows, ShortArray(hidden + 1), outputs, 0) }
                .message shouldEqual "feature biases: ${hidden + 1}"
            shouldThrow<IllegalArgumentException> { Network(hidden, rows, biases, ShortArray(hidden), 0) }
                .message shouldEqual "output weights: $hidden"
        }

        test("a file that is not a network's length is refused") {
            val bytes = ByteArrayOutputStream().also { randomNetwork(hidden = 8).write(it) }.toByteArray()

            // One byte short of the alignment, nothing at all, and a whole block of padding too
            // many.
            shouldThrow<IllegalArgumentException> { Network.read(ByteArrayInputStream(bytes.copyOf(bytes.size - 1))) }
            shouldThrow<IllegalArgumentException> { Network.read(ByteArrayInputStream(ByteArray(64))) }
            shouldThrow<IllegalArgumentException> { Network.read(ByteArrayInputStream(bytes + ByteArray(64))) }
                .message!!
                .startsWith("not a (768 -> n)x2 -> 1 network") shouldEqual true
        }

        test("a header asking for more numbers than an array holds is refused, not tried") {
            // Eight king buckets in four stages, 32767 wide with as many output buckets, is past
            // what an int counts. The count came round below nought and passed the check on the
            // length, and the first array asked for one and a half gigabytes.
            val header =
                shortArrayOf('H'.code.toShort(), 'N'.code.toShort(), '2'.code.toShort(), 8, 32767, 32767, 4, 0)
            val bytes = ByteArray(64)

            header.forEachIndexed { index, short ->
                bytes[2 * index] = short.toByte()
                bytes[2 * index + 1] = (short.toInt() shr 8).toByte()
            }

            shouldThrow<IllegalArgumentException> { Network.read(ByteArrayInputStream(bytes)) }
        }

        test("a network is read from a file as it is from a stream") {
            val network = randomNetwork(hidden = 8, seed = 4)
            val file = File.createTempFile("holt-network", ".nn").also { it.deleteOnExit() }

            file.outputStream().use { network.write(it) }

            val read = Network.read(file)

            read.shape shouldEqual Shape(8)
            read.featureWeights.toList() shouldEqual network.featureWeights.toList()
            read.outputBias shouldEqual network.outputBias
        }

        test("the network in the jar is as wide as its name says, and the virtual machine has what it needs") {
            Network.EMBEDDED_NAME.contains(Network.EMBEDDED.shape.hidden.toString()) shouldEqual true
            Network.EMBEDDED.shape.hidden % 16 shouldEqual 0
            (Network.EMBEDDED === Network.EMBEDDED) shouldEqual true

            // Would end the process otherwise, and the tests run with the module.
            Network.requireVectorApi()
        }

        test("an empty board's sums are the biases, and a piece added and taken away leaves them so") {
            val network = randomNetwork(hidden = 16)
            // Kept move by move: kept by ply, pieces are only written down until a move begins.
            val accumulator = Accumulator(network, stacked = false)

            accumulator.refresh(DefaultBoard())

            accumulator.white.toList() shouldEqual network.featureBiases.toList()
            accumulator.black.toList() shouldEqual network.featureBiases.toList()

            accumulator.add(Piece.WHITE_QUEEN, Square.d1)
            accumulator.add(Piece.BLACK_KNIGHT, Square.g8)

            accumulator.white.toList() shouldNotEqual network.featureBiases.toList()

            accumulator.remove(Piece.BLACK_KNIGHT, Square.g8)
            accumulator.remove(Piece.WHITE_QUEEN, Square.d1)

            accumulator.white.toList() shouldEqual network.featureBiases.toList()
            accumulator.black.toList() shouldEqual network.featureBiases.toList()
        }

        test("a width that is not a whole number of vectors is added up as the plain loop adds it") {
            val hidden = 19
            val network = randomNetwork(hidden = hidden, seed = 6)
            val accumulator = Accumulator(network)
            val placed =
                listOf(Piece.WHITE_KING to Square.e1, Piece.BLACK_KING to Square.e8, Piece.WHITE_ROOK to Square.a1)

            val board = DefaultBoard()
            placed.forEach { (piece, square) -> board[square] = piece }
            accumulator.refresh(board)

            val white = IntArray(hidden) { network.featureBiases[it].toInt() }
            val black = IntArray(hidden) { network.featureBiases[it].toInt() }

            for ((piece, square) in placed) {
                for (i in 0 ..< hidden) {
                    white[i] += network.featureWeights[Network.whiteFeature(piece, square) * hidden + i]
                    black[i] += network.featureWeights[Network.blackFeature(piece, square) * hidden + i]
                }
            }

            accumulator.white.map { it.toInt() } shouldEqual white.map { it.toShort().toInt() }
            accumulator.black.map { it.toInt() } shouldEqual black.map { it.toShort().toInt() }
        }

        test("what white sees of its own pawn on e2 is what black sees of its own pawn on e7") {
            val network = randomNetwork(hidden = 16)
            val forWhite = Accumulator(network).also { it.add(Piece.WHITE_PAWN, Square.e2) }
            val forBlack = Accumulator(network).also { it.add(Piece.BLACK_PAWN, Square.e7) }

            forWhite.white.toList() shouldEqual forBlack.black.toList()
            forWhite.black.toList() shouldEqual forBlack.white.toList()
        }

        test("a board handed another network keeps sums for that one instead") {
            val first = randomNetwork(seed = 1)
            val second = randomNetwork(seed = 2)
            val chess = DefaultChess(FEN.STARTING_POSITION)

            Evaluators.of(first).of(chess, chess.whiteSide, chess.blackSide)
            val kept = chess.accumulator

            Evaluators.of(first).of(chess, chess.blackSide, chess.whiteSide)
            (chess.accumulator === kept) shouldEqual true

            Evaluators.of(second).of(chess, chess.whiteSide, chess.blackSide)
            (chess.accumulator === kept) shouldEqual false
            (chess.accumulator!!.network === second) shouldEqual true
        }
    })
