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

internal class DefaultEvaluatorTest :
    FunSpec({
        val evaluator = DefaultEvaluator()
        val pesto = PestoEvaluator()

        fun evaluate(fen: String): Int {
            val position = DefaultPosition()
            position.load(FEN(fen))

            return evaluator.evaluate(position)
        }

        /**
         * What the added terms are worth on their own.
         *
         * Both evaluators read the same tables and blend them the same way, so the difference between them is mobility
         * and king safety and nothing else. Comparing that rather than the whole score is what keeps a test of these
         * terms from being answered by the material on the board.
         */
        fun added(fen: String): Int {
            val position = DefaultPosition()
            position.load(FEN(fen))

            return evaluator.evaluate(position) - pesto.evaluate(position)
        }

        /** The same position with the colours swapped and the board turned round, which must score the same. */
        fun mirror(fen: String): String {
            val parts = fen.split(" ")
            val board =
                parts[0].split("/").reversed().joinToString("/") { rank ->
                    rank.map { if (it.isUpperCase()) it.lowercaseChar() else it.uppercaseChar() }.joinToString("")
                }

            return (listOf(board, if (parts[1] == "w") "b" else "w") + parts.drop(2)).joinToString(" ")
        }

        test("the opening position is even") {
            evaluate("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -") shouldEqual 0
        }

        test("a position and its mirror are worth the same to whoever is to move") {
            listOf(
                    "r1bqk1r1/1p1p1n2/p1n2pN1/2p1b2Q/2P1Pp2/1PN5/PB4PP/R4RK1 w q -",
                    "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -",
                    "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -",
                    "4k3/8/8/3q4/4B3/8/4P3/4K3 w - -",
                )
                .forEach { fen -> evaluate(fen) shouldEqual evaluate(mirror(fen)) }
        }

        test("the same board is worth the opposite to the other side") {
            val board = "rnbq1rk1/pppp1ppp/5n2/2b1p3/2B1P3/5N2/PPPP1PPP/RNBQ1RK1"

            evaluate("$board w - -") shouldEqual -evaluate("$board b - -")
        }

        test("a knight with somewhere to go beats one with nowhere") {
            // Boxed into the corner behind its own pieces it has one square; in the open middle it
            // has eight.
            val boxed = added("4k3/8/8/8/8/8/PPP5/NK6 w - -")
            val free = added("4k3/8/8/4N3/8/8/PPP5/1K6 w - -")

            free shouldBeGreaterThan boxed
        }

        test("a rook on an open file beats one shut in behind its own pawns") {
            val shut = added("4k3/8/8/8/8/8/PPPPPPPP/R3K3 w - -")
            val open = added("4k3/8/8/8/8/8/PPP1PPPP/3RK3 w - -")

            open shouldBeGreaterThan shut
        }

        test("a square an enemy pawn covers is not somewhere to go") {
            // The knight on d4 reaches eight empty squares either way. In the second the pawns on
            // b7, d7 and f7 cover two of them, c6 and e6, which stop being squares it can use.
            val open = added("4k3/8/8/8/3N4/8/8/4K3 w - -")
            val covered = added("4k3/1p1p1p2/8/8/3N4/8/8/4K3 w - -")

            covered shouldBeLessThan open
        }

        test("a king that has kept its pawns beats one that has lost them") {
            // The same pieces and the same pawns on both sides. Black's three have simply stepped
            // off the squares
            // beside its king, which is the only thing between the two positions.
            val sheltered = added("r2q1rk1/ppp2ppp/8/8/8/8/PPP2PPP/R2Q1RK1 w - -")
            val stripped = added("r2q1rk1/ppp5/5ppp/8/8/8/PPP2PPP/R2Q1RK1 w - -")

            stripped shouldBeGreaterThan sheltered
        }

        test("two pieces aimed at a king are an attack where one is a coincidence") {
            // The same black queen and rook either way, on squares with the same number of moves.
            // In the first the
            // rook joins the queen in looking at the white king, in the second it is doing
            // something else.
            val attacked = added("6k1/ppp2ppp/8/8/8/5rq1/PPP2PPP/R2Q2K1 w - -")
            val alone = added("6k1/ppp2ppp/8/8/8/1r4q1/PPP2PPP/R2Q2K1 w - -")

            attacked shouldBeLessThan alone
        }

        test("what the tables already knew is still there") {
            // Every position PeSTO could order, this one orders the same way. The new terms break
            // ties, they do not
            // overturn material.
            val positions =
                listOf(
                    "4k3/8/8/8/8/8/4P3/4K3 w - -" to "4k3/8/8/8/8/8/8/4K3 w - -",
                    "4k3/8/8/8/8/8/4Q3/4K3 w - -" to "4k3/8/8/8/8/8/4R3/4K3 w - -",
                    "4k3/8/8/8/8/8/4R3/4K3 w - -" to "4k3/8/8/8/8/8/4N3/4K3 w - -",
                )

            positions.forEach { (better, worse) ->
                evaluate(better) shouldBeGreaterThan evaluate(worse)
                pesto.evaluate(DefaultPosition().apply { load(FEN(better)) }) shouldBeGreaterThan
                    pesto.evaluate(DefaultPosition().apply { load(FEN(worse)) })
            }
        }

        test("the score stays in the range a search expects of it") {
            // Anything reaching a mate score would be read as a forced mate that was never proved.
            listOf(
                    "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -",
                    "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -",
                    "QQQQQQQQ/QQQQQQQQ/8/8/8/8/8/K6k w - -",
                    "qqqqqqqq/qqqqqqqq/8/8/8/8/8/K6k b - -",
                )
                .forEach { fen -> evaluate(fen).let { Search.isMate(it) shouldEqual false } }
        }
    })
