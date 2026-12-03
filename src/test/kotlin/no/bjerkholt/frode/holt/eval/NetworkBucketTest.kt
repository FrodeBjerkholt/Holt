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

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual
import java.io.ByteArrayOutputStream
import kotlin.random.Random
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.core.Square
import no.bjerkholt.frode.holt.search.Search

/** A network of the second format with made-up weights: four king buckets and eight output buckets by default. */
internal fun randomBucketNetwork(
    hidden: Int = 16,
    kingBuckets: Int = 4,
    outputBuckets: Int = 8,
    seed: Long = 3,
    phases: Int = 1,
): Network {
    val random = Random(seed)
    val shape = Shape(hidden, kingBuckets, outputBuckets, phases)

    return Network(
        shape,
        ShortArray(shape.featureWeightCount) { random.nextInt(-60, 61).toShort() },
        ShortArray(hidden) { random.nextInt(-60, 61).toShort() },
        ShortArray(shape.outputWeightCount) { random.nextInt(-100, 101).toShort() },
        ShortArray(outputBuckets) { random.nextInt(-2000, 2001).toShort() },
    )
}

/** The board of [fen] with the files turned round, a to h, castling and en passant dropped. */
internal fun mirroredFen(fen: String): String {
    val parts = fen.split(" ")
    val board = parts[0].split("/").joinToString("/") { rank -> rank.reversed() }

    return "$board ${parts[1]} - -"
}

internal class NetworkBucketTest :
    FunSpec({
        val kiwipete = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"

        fun board(fen: String, network: Network): DefaultChess {
            val chess = DefaultChess(FEN(fen))
            Evaluators.of(network).of(chess, chess.whiteSide, chess.blackSide)

            return chess
        }

        fun score(fen: String, network: Network): Int {
            val chess = board(fen, network)
            val own = if (chess.isWhiteToMove()) chess.whiteSide else chess.blackSide
            val enemy = if (chess.isWhiteToMove()) chess.blackSide else chess.whiteSide

            return Evaluators.of(network).of(chess, own, enemy).evaluate().cp
        }

        test("a king's key names its bucket and whether its side sees the board in a mirror") {
            val four = Shape(16, kingBuckets = 4)

            // White's king: the corner files of the back ranks are the first bucket, the middle
            // files the
            // second, and a king on the e to h files is mirrored onto the a to d files first.
            four.key(true, Square.a1) shouldEqual ViewKey(bucket = 0, mirrored = false)
            four.key(true, Square.g1) shouldEqual ViewKey(bucket = 0, mirrored = true)
            four.key(true, Square.c1) shouldEqual ViewKey(bucket = 1, mirrored = false)
            four.key(true, Square.e1) shouldEqual ViewKey(bucket = 1, mirrored = true)
            four.key(true, Square.d4) shouldEqual ViewKey(bucket = 2, mirrored = false)
            four.key(true, Square.e4) shouldEqual ViewKey(bucket = 2, mirrored = true)
            four.key(true, Square.a8) shouldEqual ViewKey(bucket = 3, mirrored = false)
            // Black's king sees its own back rank at the bottom: g8 is to black what g1 is to
            // white.
            four.key(false, Square.g8) shouldEqual ViewKey(bucket = 0, mirrored = true)
            four.key(false, Square.e8) shouldEqual ViewKey(bucket = 1, mirrored = true)
            // The first format has one bucket and no mirror.
            Shape(16).key(true, Square.e1) shouldEqual ViewKey(bucket = 0, mirrored = false)
        }

        test("eight king buckets cut each of the four in two and never mix them") {
            val eightBuckets = Shape(16, kingBuckets = 8)
            val fourBuckets = Shape(16, kingBuckets = 4)
            val halves = mutableMapOf<Int, Int>()

            for (view in 0 ..< 64) {
                if ((view and 7) >= 4) continue

                val eight = eightBuckets.kingBucket(view)
                val four = fourBuckets.kingBucket(view)

                halves.getOrPut(eight) { four } shouldEqual four
            }

            halves shouldEqual mapOf(0 to 0, 1 to 1, 2 to 0, 3 to 1, 4 to 2, 5 to 2, 6 to 3, 7 to 3)

            // The corner files of the back rank, then of the second, then the middle files of each,
            // and so on up.
            listOf(
                    Square.a1 to ViewKey(bucket = 0, mirrored = false),
                    Square.g1 to ViewKey(bucket = 0, mirrored = true),
                    Square.c1 to ViewKey(bucket = 1, mirrored = false),
                    Square.e1 to ViewKey(bucket = 1, mirrored = true),
                    Square.a2 to ViewKey(bucket = 2, mirrored = false),
                    Square.e2 to ViewKey(bucket = 3, mirrored = true),
                    Square.e3 to ViewKey(bucket = 4, mirrored = true),
                    Square.d4 to ViewKey(bucket = 5, mirrored = false),
                    Square.a5 to ViewKey(bucket = 6, mirrored = false),
                    Square.a6 to ViewKey(bucket = 6, mirrored = false),
                    Square.a7 to ViewKey(bucket = 7, mirrored = false),
                    Square.a8 to ViewKey(bucket = 7, mirrored = false),
                )
                .forEach { (square, key) -> eightBuckets.key(true, square) shouldEqual key }
        }

        test("a network with stages of the game reads back as it was written, and says its stages in the header") {
            val network = randomBucketNetwork(hidden = 8, phases = 4)
            val bytes = ByteArrayOutputStream().also { network.write(it) }.toByteArray()
            val read = Network.read(bytes.inputStream())

            bytes[12] shouldEqual 4.toByte()
            bytes[13] shouldEqual 0.toByte()
            read.shape shouldEqual Shape(8, kingBuckets = 4, outputBuckets = 8, phases = 4)
            read.featureWeights.toList() shouldEqual network.featureWeights.toList()
            read.outputWeights.toList() shouldEqual network.outputWeights.toList()

            // Without stages the short is nought, as it was before there were any.
            val plain = ByteArrayOutputStream().also { randomBucketNetwork(hidden = 8).write(it) }.toByteArray()
            plain[12] shouldEqual 0.toByte()
        }

        test("a network of eight king buckets reads back as it was written") {
            val network = randomBucketNetwork(hidden = 8, kingBuckets = 8)
            val read = Network.read(ByteArrayOutputStream().also { network.write(it) }.toByteArray().inputStream())

            read.shape shouldEqual Shape(8, kingBuckets = 8, outputBuckets = 8)
            read.shape.toString() shouldEqual "(768x8 -> 8)x2 -> 1x8"
            read.featureWeights.toList() shouldEqual network.featureWeights.toList()
        }

        test("a switch in the first bucket without a mirror is the switch the first format always had") {
            for (piece in 0 ..< 12) {
                for (square in 0 ..< 64) {
                    Network.feature(true, ViewKey.PLAIN, Piece(piece), Square(square)) shouldEqual
                        Network.whiteFeature(Piece(piece), Square(square))
                    Network.feature(false, ViewKey.PLAIN, Piece(piece), Square(square)) shouldEqual
                        Network.blackFeature(Piece(piece), Square(square))
                }
            }
        }

        test("a mirrored point of view sees a pawn on a2 as a pawn on h2, and a bucket is a set of 768 further on") {
            Network.feature(true, ViewKey(bucket = 0, mirrored = true), Piece.WHITE_PAWN, Square.a2) shouldEqual
                Network.feature(true, ViewKey(bucket = 0, mirrored = false), Piece.WHITE_PAWN, Square.h2)
            Network.feature(true, ViewKey(bucket = 1, mirrored = false), Piece.WHITE_PAWN, Square.a2) shouldEqual
                Network.feature(true, ViewKey(bucket = 0, mirrored = false), Piece.WHITE_PAWN, Square.a2) +
                    Network.FEATURES
        }

        test("the output bucket goes up one for every four pieces, from five down to the first") {
            listOf(2 to 0, 5 to 0, 6 to 1, 9 to 1, 10 to 2, 29 to 6, 30 to 7, 32 to 7).forEach { (pieces, bucket) ->
                Shape(16, outputBuckets = 8).outputBucket(pieces) shouldEqual bucket
            }
            Shape(16).outputBucket(32) shouldEqual 0
        }

        test("a network says its shape the way the README writes it") {
            randomNetwork(16).shape.toString() shouldEqual "(768 -> 16)x2 -> 1"
            randomBucketNetwork(hidden = 8).shape.toString() shouldEqual "(768x4 -> 8)x2 -> 1x8"
        }

        test("a network of the second format reads back as it was written, behind its header") {
            val network = randomBucketNetwork(hidden = 8)
            val bytes = ByteArrayOutputStream().also { network.write(it) }.toByteArray()
            val read = Network.read(bytes.inputStream())

            bytes.size % 64 shouldEqual 0
            read.shape shouldEqual Shape(8, kingBuckets = 4, outputBuckets = 8)
            read.featureWeights.toList() shouldEqual network.featureWeights.toList()
            read.featureBiases.toList() shouldEqual network.featureBiases.toList()
            read.outputWeights.toList() shouldEqual network.outputWeights.toList()
            read.outputBiases.toList() shouldEqual network.outputBiases.toList()
        }

        listOf(4, 8).forEach { buckets ->
            test(
                "sums kept move by move and rebuilt from the cache are the sums built from nothing, $buckets buckets"
            ) {
                val network = randomBucketNetwork(kingBuckets = buckets)
                val chess = board(kiwipete, network)
                val random = Random(11)

                fun check() {
                    val kept = chess.accumulator!!
                    kept.freshen(chess)
                    val fresh = Accumulator(network, refreshCache = false).also { it.refresh(chess) }

                    kept.white.toList() shouldEqual fresh.white.toList()
                    kept.black.toList() shouldEqual fresh.black.toList()
                }

                check()

                repeat(400) {
                    if (chess.gameState.finished || (chess.pliesPlayed > 0 && random.nextInt(4) == 0)) {
                        chess.unmake()
                    } else {
                        val moves = chess.legalMoves
                        // Kings are moved more often than chance would, since the king is what the
                        // test
                        // is about.
                        val kingMoves = moves.toList().filter { chess.getPiece(it.from).type == PieceType.KING }
                        val move =
                            if (kingMoves.isNotEmpty() && random.nextInt(3) == 0)
                                kingMoves[random.nextInt(kingMoves.size)]
                            else moves[random.nextInt(moves.size)]
                        chess.make(move)
                    }

                    check()
                }
            }
        }

        test("a position and its mirror image score the same, with the king on either half of the board") {
            val network = randomBucketNetwork()

            listOf(
                    kiwipete,
                    "4k3/8/8/8/8/8/4P3/4K3 w - -",
                    "r1bqkbnr/pppppppp/2n5/8/4P3/8/PPPP1PPP/RNBQKBNR b - -",
                    "8/8/4k3/8/2K5/8/8/8 w - -",
                )
                .forEach { fen -> score(fen, network) shouldEqual score(mirroredFen(fen), network) }
        }

        test("a search can be given a network of the second format to judge by") {
            val chess = DefaultChess(FEN(kiwipete))

            Search(chess, Evaluators.of(randomBucketNetwork())).search(Depth(5)).bestMove shouldEqual
                Search(chess, Evaluators.of(randomBucketNetwork())).search(Depth(5)).bestMove
        }
    })
