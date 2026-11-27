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

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.util.Locale
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.eval.Accumulator
import no.bjerkholt.frode.holt.eval.Network
import no.bjerkholt.frode.holt.eval.randomBucketNetwork
import no.bjerkholt.frode.holt.eval.randomNetwork

internal class HeldBackTest :
    FunSpec({
        /** Positions with the kings all over the board and their points, white's, as DataGen writes them. */
        val lines =
            listOf(
                "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1 | 25 | 0.5",
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R b KQkq - 0 1 | -140 | 0.0",
                "8/2k5/8/8/8/8/5K2/8 w - - 0 1 | 0 | 0.5",
                "6k1/5ppp/8/8/8/8/PPP5/2K5 w - - 0 1 | 310 | 1.0",
                "2k5/ppp5/8/8/8/8/5PPP/6K1 b - - 0 1 | -55 | 0.5",
                "4k3/8/8/8/8/8/8/R3K2R w KQ - 0 1 | 900 | 1.0",
                "r3k2r/8/8/8/8/8/8/4K3 b kq - 0 1 | -900 | 0.0",
                "8/1k6/8/8/8/8/6K1/8 b - - 0 1 | 12 | 0.5",
            )

        /**
         * The error worked out the long way, a position at a time from the engine's own accumulator: the network's
         * answer for the side to move, put through the curve, against half the point and half the search's score put
         * through it, both for the side to move.
         */
        fun byTheEngine(network: Network, resultShare: Float): Double =
            lines
                .map { line ->
                    val (fen, score, point) = line.split(" | ")
                    val chess = DefaultChess(FEN(fen))
                    val accumulator = Accumulator(network).also { it.refresh(chess) }
                    val white = chess.isWhiteToMove()
                    val own = if (white) accumulator.white else accumulator.black
                    val other = if (white) accumulator.black else accumulator.white
                    val bucket = network.shape.outputBucket(chess.occupied.countOneBits())
                    val said = HeldBack.sigmoid(network.evaluate(own, other, bucket) / Network.SCORE_SCALE.toFloat())
                    val searched =
                        HeldBack.sigmoid((if (white) 1 else -1) * score.toInt() / Network.SCORE_SCALE.toFloat())
                    val result = if (white) point.toFloat() else 1 - point.toFloat()
                    val wanted = resultShare * result + (1 - resultShare) * searched

                    ((said - wanted) * (said - wanted)).toDouble()
                }
                .average()

        test("the curve that turns a score into a result is a half at nought and adds up to one either way") {
            HeldBack.sigmoid(0f) shouldEqual 0.5f
            (HeldBack.sigmoid(1.5f) + HeldBack.sigmoid(-1.5f) - 1f < 1e-6f) shouldEqual true
            (HeldBack.sigmoid(20f) > 0.999f) shouldEqual true
            (HeldBack.sigmoid(-20f) < 0.001f) shouldEqual true
        }

        test("the error is what the engine's own sums say of each position, for either shape and any share") {
            val set = TrainingSet.of(lines)

            for (network in listOf(randomNetwork(hidden = 16), randomBucketNetwork(hidden = 16))) {
                for (share in listOf(0f, 0.5f, 1f)) {
                    HeldBack.error(network, set, 0, set.size, share) shouldBe
                        (byTheEngine(network, share) plusOrMinus 1e-9)
                }
            }
        }

        test("an empty range has no error") {
            val set = TrainingSet.of(lines)

            HeldBack.error(randomNetwork(), set, 3, 3) shouldEqual 0.0
            HeldBack.error(randomNetwork(), set, 3, 1) shouldEqual 0.0
        }

        test("RunHeldBack prints the positions and each network's error at the start of its line") {
            val positions =
                File.createTempFile("holt-held", ".txt").also {
                    it.deleteOnExit()
                    TrainingSet.recordsOf(it).deleteOnExit()
                    it.writeText(lines.joinToString("\n", postfix = "\n"))
                }
            val networks =
                listOf(randomNetwork(hidden = 16), randomBucketNetwork(hidden = 16)).map { network ->
                    File.createTempFile("holt-held", ".nn").also { file ->
                        file.deleteOnExit()
                        file.outputStream().use { network.write(it) }
                    }
                }
            val printed = ByteArrayOutputStream()
            val out = System.out

            System.setOut(PrintStream(printed, true, Charsets.UTF_8))
            try {
                runHeldBack(arrayOf(positions.path) + networks.map { it.path })
            } finally {
                System.setOut(out)
            }

            val said = printed.toString(Charsets.UTF_8).lines().filter { it.isNotBlank() }
            val set = TrainingSet.of(lines)

            said[0] shouldStartWith positions.name
            said[1] shouldEqual "8 positions"
            networks.forEachIndexed { index, file ->
                val error = HeldBack.error(Network.read(file), set, 0, set.size)

                said[2 + index] shouldStartWith "%.6f  %s".format(Locale.ROOT, error, file.path)
            }
        }
    })
