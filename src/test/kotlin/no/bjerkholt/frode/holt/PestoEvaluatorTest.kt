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
import io.kotest.datatest.withTests
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.equals.shouldEqual

internal class PestoEvaluatorTest :
    FunSpec({
        fun evaluate(fen: String): Int {
            val position = DefaultPosition()
            position.load(FEN(fen))

            // The evaluator for whoever is to move, which is the score a search reads.
            val own = if (position.isWhiteToMove()) position.whiteSide else position.blackSide
            val enemy = if (position.isWhiteToMove()) position.blackSide else position.whiteSide

            return PestoEvaluator(position, own, enemy).evaluate()
        }

        /** The same position with the colours swapped and the board turned around. */
        fun mirror(fen: String): String {
            val fields = fen.split(" ")

            val placement =
                fields[0].split("/").reversed().joinToString("/") { rank ->
                    rank.map { if (it.isUpperCase()) it.lowercaseChar() else it.uppercaseChar() }.joinToString("")
                }

            val sideToMove = if (fields[1] == "w") "b" else "w"

            val castling =
                if (fields[2] == "-") "-"
                else
                    fields[2]
                        .map { if (it.isUpperCase()) it.lowercaseChar() else it.uppercaseChar() }
                        .sorted()
                        .joinToString("")

            return "$placement $sideToMove $castling -"
        }

        test("the starting position is balanced") {
            evaluate("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -") shouldEqual 0
        }

        withTests(
            nameFn = { "$it scores the same as its mirror image" },
            listOf(
                "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -",
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -",
                "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -",
                "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -",
                "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -",
                "8/8/4k3/8/8/3K1B2/8/8 w - -",
            ),
        ) { fen ->
            // Whatever the tables say, they must say the same thing to both sides.
            evaluate(fen) shouldEqual evaluate(mirror(fen))
        }

        test("a missing knight tells against the side that is missing it") {
            val short = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKB1R"

            evaluate("$short w KQkq -") shouldBeLessThan 0
            evaluate("$short b KQkq -") shouldBeGreaterThan 0
        }

        test("the score is read from the side to move") {
            val board = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKB1R"

            evaluate("$board w KQkq -") shouldEqual -evaluate("$board b KQkq -")
        }

        test("a pawn near promotion is worth more than one at home") {
            evaluate("7k/P7/8/8/8/8/8/7K w - -") shouldBeGreaterThan evaluate("7k/8/8/8/8/8/P7/7K w - -")
        }

        test("the king belongs in the centre once the pieces are gone") {
            evaluate("7k/8/8/8/4K3/8/8/8 w - -") shouldBeGreaterThan evaluate("7k/8/8/8/8/8/8/K7 w - -")
        }

        test("the king belongs behind its pawns while the queens are on") {
            // The same pieces either way, differing only in whether the white king sits on g1 or
            // still on e1.
            val castled = evaluate("rnbq1rk1/pppppppp/8/8/8/8/PPPPPPPP/RNBQ1RK1 w - -")
            val central = evaluate("rnbq1rk1/pppppppp/8/8/8/8/PPPPPPPP/RNBQKR2 w - -")

            castled shouldBeGreaterThan central
        }
    })
