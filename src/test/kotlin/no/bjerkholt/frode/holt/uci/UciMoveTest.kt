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
package no.bjerkholt.frode.holt.uci

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveType
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.core.Square
import no.bjerkholt.frode.holt.core.moveFor

/** A move as the protocol writes it, read without a board, and written back the way a GUI wants it. */
internal class UciMoveTest :
    FunSpec({
        fun position(fen: String): DefaultChess = DefaultChess(FEN(fen))

        test("a move is read as the square it leaves, the square it goes to and what a pawn becomes") {
            val move = UciMove("e7e8q")

            move.isWellFormed shouldEqual true
            move.from shouldEqual Square.e7
            move.to shouldEqual Square.e8
            move.promoteTo shouldEqual PieceType.QUEEN
            UciMove("g1f3").promoteTo shouldEqual PieceType.NONE
        }

        test("text without the shape of a move is not well formed, and names no move in any position") {
            val start = position(FEN.STARTING_POSITION.string)

            listOf("", "e2", "e2e", "zzzz", "e2e9", "i2e4", "e2e4qq", "0000").forEach {
                UciMove(it).isWellFormed shouldEqual false
                start.moveFor(UciMove(it)) shouldEqual Move.NONE
            }
        }

        test("a letter that names no piece finds no move rather than the plain one") {
            val promoting = position("7k/4P3/8/8/8/8/7P/4K3 w - -")

            promoting.moveFor(UciMove("e7e8x")) shouldEqual Move.NONE
            promoting.moveFor(UciMove("e7e8q")).promoteTo shouldEqual PieceType.QUEEN
        }

        test("a letter after a move that promotes nothing finds no move rather than the plain one") {
            // A move that is no promotion leaves the bits of what it promotes to unset, and
            // they read as a knight, so e2e4n was taken for e2e4.
            val start = position("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -")
            val castling = position("r3k2r/8/8/8/8/8/8/R3K2R w KQkq -")

            start.moveFor(UciMove("e2e4n")) shouldEqual Move.NONE
            start.moveFor(UciMove("g1f3n")) shouldEqual Move.NONE
            start.moveFor(UciMove("g1f3q")) shouldEqual Move.NONE
            castling.moveFor(UciMove("e1g1n")) shouldEqual Move.NONE
            castling.moveFor(UciMove("e1h1q")) shouldEqual Move.NONE
            start.moveFor(UciMove("e2e4")).toString() shouldEqual "e2e4"
        }

        test("castling is written as the king's two squares, or as the king onto its rook in Chess960") {
            val castling = position("r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQkq -").moveFor(UciMove("e1g1"))
            val step = position(FEN.STARTING_POSITION.string).moveFor("e2e4")

            UciMove.of(castling).text shouldEqual "e1g1"
            UciMove.of(castling, chess960 = true).text shouldEqual "e1h1"
            UciMove.of(step, chess960 = true).text shouldEqual "e2e4"
        }

        test("castling the king would not take two squares for is written as the king onto its rook, in any game") {
            // The king already on g1 would be written g1g1, which no GUI reads as a move, and the
            // king one square from g1 would be written as the step of the king beside it.
            for ((fen, written) in
                listOf("6kr/8/8/8/8/8/8/6KR w Hh - 0 1" to "g1h1", "5k1r/8/8/8/8/8/8/5K1R w Hh - 0 1" to "f1h1")) {
                val chess = position(fen)
                val castling = chess.legalMoves.single { it.type == MoveType.CASTLING }

                castling.toString() shouldEqual written
                UciMove.of(castling).text shouldEqual written
                chess.moveFor(written) shouldEqual castling
            }

            position("5k1r/8/8/8/8/8/8/5K1R w Hh - 0 1").moveFor("f1g1").type shouldEqual MoveType.NORMAL
        }

        test("a move found from its squares is the same as one found from its text") {
            val start = position(FEN.STARTING_POSITION.string)

            start.moveFor(Square.g1, Square.f3) shouldEqual start.moveFor("g1f3")
            start.moveFor(Square.g1, Square.g3) shouldEqual Move.NONE
        }

        test("a move is found by the squares it names") {
            val move = position("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -").moveFor("e2e4")

            move.from shouldEqual Square.e2
            move.to shouldEqual Square.e4
            move.type shouldEqual MoveType.NORMAL
        }

        test("castling is named by the two squares the king uses, and held as the king and its rook") {
            val move = position("r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQkq -").moveFor("e1c1")

            move.type shouldEqual MoveType.CASTLING
            move.to shouldEqual Square.a1
            move.castlingKingDestination shouldEqual Square.c1
            move.toString() shouldEqual "e1c1"
        }

        test("an en passant capture is named like any other") {
            val move = position("rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6").moveFor("e5f6")

            move.type shouldEqual MoveType.EN_PASSANT
        }

        test("a promotion names its piece in lower case") {
            val position = position("7k/4P3/8/8/8/8/8/4K3 w - -")

            position.moveFor("e7e8q").promoteTo shouldEqual PieceType.QUEEN
            position.moveFor("e7e8n").promoteTo shouldEqual PieceType.KNIGHT
            position.moveFor("e7e8r").promoteTo shouldEqual PieceType.ROOK
            position.moveFor("e7e8b").promoteTo shouldEqual PieceType.BISHOP
        }

        test("a move writes itself the way it is read") {
            val position = position("r3k2r/pPpppppp/8/8/8/8/PPPP1PPP/R3K2R w KQkq -")

            listOf("e1g1", "e1c1", "b7b8q", "b7a8n", "a1b1").forEach { uci ->
                position.moveFor(uci).toString() shouldEqual uci
            }
        }

        test("a move the position cannot play is not a move") {
            val position = position("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -")

            position.moveFor("e2e5") shouldEqual Move.NONE
            position.moveFor("e7e5") shouldEqual Move.NONE
            position.moveFor("e2") shouldEqual Move.NONE
            position.moveFor("") shouldEqual Move.NONE
        }
    })
