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

            return PestoEvaluator(position, own, enemy).evaluate().cp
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

/** The blend the tables are read through: by phase, clamped where promotions push the phase past the opening's. */
internal class PestoBlendTest :
    FunSpec({
        fun board(fen: String): DefaultPosition = DefaultPosition().apply { load(FEN(fen)) }

        fun blend(board: DefaultPosition): Int {
            val tables = board.pieceSquares
            val phase = minOf(tables.phase, PestoEvaluator.TOTAL_PHASE)

            return (tables.middlegame * phase + tables.endgame * (PestoEvaluator.TOTAL_PHASE - phase)) /
                PestoEvaluator.TOTAL_PHASE
        }

        withTests(
            nameFn = { "the score of $it is the tables blended by the phase, white's way up and black's the other" },
            listOf(
                "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -",
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -",
                "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -",
                "7k/P7/8/8/8/8/8/7K w - -",
                "4k3/8/8/3q4/4B3/8/4P3/4K3 b - -",
            ),
        ) { fen ->
            val board = board(fen)

            PestoEvaluator(board, board.whiteSide, board.blackSide).evaluate().cp shouldEqual blend(board)
            PestoEvaluator(board, board.blackSide, board.whiteSide).evaluate().cp shouldEqual -blend(board)
        }

        test("with the pieces gone the endgame table speaks alone, and with all of them on the middlegame table") {
            val pawns = board("7k/P7/8/8/8/8/8/7K w - -")
            val opening = board("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -")

            pawns.pieceSquares.phase shouldEqual 0
            PestoEvaluator(pawns, pawns.whiteSide, pawns.blackSide).evaluate().cp shouldEqual
                pawns.pieceSquares.endgame
            opening.pieceSquares.phase shouldEqual PestoEvaluator.TOTAL_PHASE
            PestoEvaluator(opening, opening.whiteSide, opening.blackSide).evaluate().cp shouldEqual
                opening.pieceSquares.middlegame
        }

        test("promoted queens push the phase past the opening's, and the blend is held at the middlegame table") {
            val queens = board("QQQQQQQQ/QQQQQQQQ/8/8/8/8/8/K6k w - -")

            (queens.pieceSquares.phase > PestoEvaluator.TOTAL_PHASE) shouldEqual true
            PestoEvaluator(queens, queens.whiteSide, queens.blackSide).evaluate().cp shouldEqual
                queens.pieceSquares.middlegame
        }

        test(
            "the pieces are worth more the bigger they are, the king nothing, and the phase is what holds a game open"
        ) {
            PestoEvaluator.MIDDLEGAME_VALUES.toList() shouldEqual PestoEvaluator.MIDDLEGAME_VALUES.take(5).sorted() + 0
            PestoEvaluator.ENDGAME_VALUES.toList() shouldEqual PestoEvaluator.ENDGAME_VALUES.take(5).sorted() + 0
            PestoEvaluator.PHASE_BY_TYPE.toList() shouldEqual listOf(0, 1, 1, 2, 4, 0)
            // Two knights, two bishops, two rooks and a queen a side add up to the whole phase.
            (2 * 1 + 2 * 1 + 2 * 2 + 4) * 2 shouldEqual PestoEvaluator.TOTAL_PHASE
        }
    })
