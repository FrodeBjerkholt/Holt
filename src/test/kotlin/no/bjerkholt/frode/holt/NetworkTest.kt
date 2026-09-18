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
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.equals.shouldNotEqual
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.random.Random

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

internal class NetworkTest :
    FunSpec({
        val kiwipete = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"

        fun board(fen: String, network: Network): DefaultChess {
            val chess = DefaultChess()
            chess.load(FEN(fen))
            Evaluators.of(network).of(chess, chess.whiteSide, chess.blackSide)

            return chess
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
            val chess = board(kiwipete, network)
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
                if (chess.gameState.finished || (chess.depth > 0 && random.nextInt(4) == 0)) {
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

        test("the score is the same with the colours changed and the board turned round") {
            val network = randomNetwork()

            val white = board("r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq -", network)
            val black = board("rnbqkb1r/pppp1ppp/5n2/4p3/4P3/2N5/PPPP1PPP/R1BQKBNR b KQkq -", network)

            val forWhite = Evaluators.of(network).of(white, white.whiteSide, white.blackSide).evaluate()
            val forBlack = Evaluators.of(network).of(black, black.blackSide, black.whiteSide).evaluate()

            forWhite shouldEqual forBlack
            forWhite shouldNotEqual 0
        }

        test("each colour's evaluator reads its own side's sums first, and does not ask whose move it is") {
            val network = randomNetwork()
            val chess = board(kiwipete, network)
            val sums = chess.accumulator!!

            val forWhite = Evaluators.of(network).of(chess, chess.whiteSide, chess.blackSide).evaluate()
            val forBlack = Evaluators.of(network).of(chess, chess.blackSide, chess.whiteSide).evaluate()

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

            read.hidden shouldEqual 24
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
            val chess = DefaultChess()
            chess.load(FEN(kiwipete))

            val result = Search(chess, Evaluators.of(randomNetwork())).search(4)

            chess.legalMoves.contains(result.bestMove) shouldEqual true
        }
    })
