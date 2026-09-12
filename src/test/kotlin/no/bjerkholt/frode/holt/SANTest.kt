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
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.equals.shouldEqual

internal class SANCastlingTest :
    FunSpec({
        // Both sides may castle either way, which is what makes the two notations tell apart.
        val bothWays = "r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQkq -"

        fun position(fen: String): Position {
            val position = DefaultPosition()
            position.load(FEN(fen))

            return position
        }

        withTests(
            nameFn = { "${it.first} is the castle that ends on ${it.second}" },
            listOf("O-O" to Square.g1, "0-0" to Square.g1, "O-O-O" to Square.c1, "0-0-0" to Square.c1),
        ) { (san, destination) ->
            // Written with an or, every castling move answered to both notations, so whichever came
            // out of the
            // move list first was the one you got. Half of Silent but Deadly asks this question.
            val position = position(bothWays)

            val move = position.legalMoves.get(SAN(san), position)

            move.type shouldEqual MoveType.CASTLING
            move.to shouldEqual destination
        }

        test("black castles to its own back rank") {
            val position = position("r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R b KQkq -")

            position.legalMoves.get(SAN("O-O"), position).to shouldEqual Square.g8
            position.legalMoves.get(SAN("O-O-O"), position).to shouldEqual Square.c8
        }

        test("a rook out on the board does not stop the one at home from castling") {
            // Silent but Deadly 113. White has rooks on d6 and h1 and the right to castle short.
            // The castling rook
            // used to be read off the board as whichever rook sat highest, which here is the one on
            // d6, so the
            // move was worked out against the wrong square and never appeared.
            val position = position("r4rk1/pp2qpp1/2pRb2p/4P3/2p5/2Q1PN2/PP3PPP/4K2R w K -")

            position.legalMoves.map { it.toString() } shouldContain "e1g1"
            position.legalMoves.get(SAN("O-O"), position).to shouldEqual Square.g1
        }

        test("the rook a castle moves is the one in the corner") {
            val chess = DefaultChess()
            chess.load(FEN("r4rk1/pp2qpp1/2pRb2p/4P3/2p5/2Q1PN2/PP3PPP/4K2R w K -"))

            chess.make(chess.legalMoves.first { it.toString() == "e1g1" })

            // The rook came from h1 and went to f1. The one on d6 never moved.
            chess.getPiece(Square.f1) shouldEqual Piece.WHITE_ROOK
            chess.getPiece(Square.g1) shouldEqual Piece.WHITE_KING
            chess.getPiece(Square.d6) shouldEqual Piece.WHITE_ROOK
            chess.getPiece(Square.h1) shouldEqual Piece.NONE
        }

        test("a move that merely lands on a castling file is not a castle") {
            // The old matcher took any move to the f file for a king side castle and any to the c
            // file for a queen
            // side one, so a knight or a rook could answer to 0-0.
            val position = position("r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQkq -")

            listOf("O-O", "O-O-O").forEach { san ->
                val move = position.legalMoves.get(SAN(san), position)

                move.from shouldEqual Square.e1
            }
        }
    })
