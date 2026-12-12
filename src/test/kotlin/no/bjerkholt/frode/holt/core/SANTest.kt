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
package no.bjerkholt.frode.holt.core

import io.kotest.assertions.throwables.shouldThrow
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
            // out of the move list first was the one you got. Half of Silent but Deadly asks this
            // question.
            val position = position(bothWays)

            val move = position.legalMoves.get(SAN(san), position)

            move.type shouldEqual MoveType.CASTLING
            move.landing shouldEqual destination
        }

        withTests(
            nameFn = { "${it.first}, marked as a check or a mate, is the castle that ends on ${it.second}" },
            listOf("O-O+" to Square.g1, "0-0#" to Square.g1, "O-O-O#" to Square.c1, "0-0-0+" to Square.c1),
        ) { (san, destination) ->
            // A castle can give check, and then it is written with the mark as any move is. The
            // mark was taken for part of the castle, and O-O+ read as nothing at all, so a suite
            // whose answer was a checking castle could not be read.
            val position = position(bothWays)

            val move = position.legalMoves.get(SAN(san), position)

            move.type shouldEqual MoveType.CASTLING
            move.landing shouldEqual destination
        }

        test("black castles to its own back rank") {
            val position = position("r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R b KQkq -")

            position.legalMoves.get(SAN("O-O"), position).landing shouldEqual Square.g8
            position.legalMoves.get(SAN("O-O-O"), position).landing shouldEqual Square.c8
        }

        test("a rook out on the board does not stop the one at home from castling") {
            // Silent but Deadly 113. White has rooks on d6 and h1 and the right to castle short.
            // The castling rook used to be read off the board as whichever rook sat highest, which
            // here is the one on d6, so the move was worked out against the wrong square and never
            // appeared.
            val position = position("r4rk1/pp2qpp1/2pRb2p/4P3/2p5/2Q1PN2/PP3PPP/4K2R w K -")

            position.legalMoves.map { it.toString() } shouldContain "e1g1"
            position.legalMoves.get(SAN("O-O"), position).landing shouldEqual Square.g1
        }

        test("the rook a castle moves is the one in the corner") {
            val chess = DefaultChess(FEN("r4rk1/pp2qpp1/2pRb2p/4P3/2p5/2Q1PN2/PP3PPP/4K2R w K -"))

            chess.make(chess.legalMoves.first { it.toString() == "e1g1" })

            // The rook came from h1 and went to f1. The one on d6 never moved.
            chess.getPiece(Square.f1) shouldEqual Piece.WHITE_ROOK
            chess.getPiece(Square.g1) shouldEqual Piece.WHITE_KING
            chess.getPiece(Square.d6) shouldEqual Piece.WHITE_ROOK
            chess.getPiece(Square.h1) shouldEqual Piece.NONE
        }

        test("a move that merely lands on a castling file is not a castle") {
            // The old matcher took any move to the f file for a king side castle and any to the c
            // file for a queen side one, so a knight or a rook could answer to 0-0.
            val position = position("r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQkq -")

            listOf("O-O", "O-O-O").forEach { san ->
                val move = position.legalMoves.get(SAN(san), position)

                move.from shouldEqual Square.e1
            }
        }
    })

/** The notation is read into its parts first, and the parts are then matched against the legal moves. */
internal class SANParsingTest :
    FunSpec({
        fun position(fen: String): Position {
            val position = DefaultPosition()
            position.load(FEN(fen))

            return position
        }

        fun Position.move(san: String): Move = legalMoves.get(SAN(san), this)

        test("a plain move names its piece and where it goes, and a pawn names no piece") {
            val info = SAN("Nf3").toInfo()

            info.pieceType shouldEqual PieceType.KNIGHT
            info.toFile shouldEqual File.F
            info.toRank shouldEqual Rank.THREE
            info.fromFile shouldEqual File.NONE
            info.fromRank shouldEqual Rank.NONE
            info.capture shouldEqual false
            info.promotion shouldEqual PieceType.NONE
            info.check shouldEqual false
            info.mate shouldEqual false
            info.castleKingSide shouldEqual false
            info.castleQueenSide shouldEqual false
            SAN("e4").toInfo().pieceType shouldEqual PieceType.PAWN
        }

        test("a capture, a check and a mate are read off the marks around the squares") {
            val capture = SAN("Nxe5+").toInfo()

            capture.capture shouldEqual true
            capture.check shouldEqual true
            capture.mate shouldEqual false
            capture.toFile shouldEqual File.E
            capture.toRank shouldEqual Rank.FIVE

            val mate = SAN("Qh7#").toInfo()

            mate.mate shouldEqual true
            mate.check shouldEqual false
            SAN("exd5").toInfo().fromFile shouldEqual File.E
        }

        test("a move told apart by its file or its rank keeps that file or rank") {
            val byFile = SAN("Nbd2").toInfo()

            byFile.fromFile shouldEqual File.B
            byFile.fromRank shouldEqual Rank.NONE

            val byRank = SAN("R1a3").toInfo()

            byRank.fromRank shouldEqual Rank.ONE
            byRank.fromFile shouldEqual File.NONE

            val bySquare = SAN("Qh4xe1").toInfo()

            bySquare.fromFile shouldEqual File.H
            bySquare.fromRank shouldEqual Rank.FOUR
            bySquare.capture shouldEqual true
        }

        test("a promotion names its piece with or without the equals sign") {
            SAN("e8=Q").toInfo().promotion shouldEqual PieceType.QUEEN
            SAN("e8N").toInfo().promotion shouldEqual PieceType.KNIGHT

            val withCheck = SAN("exd8=R+").toInfo()

            withCheck.promotion shouldEqual PieceType.ROOK
            withCheck.capture shouldEqual true
            withCheck.check shouldEqual true
        }

        test("castling is read in either spelling") {
            SAN("O-O").toInfo().castleKingSide shouldEqual true
            SAN("0-0").toInfo().castleKingSide shouldEqual true
            SAN("O-O-O").toInfo().castleQueenSide shouldEqual true
            SAN("0-0-0").toInfo().castleQueenSide shouldEqual true
            SAN("O-O-O").toInfo().castleKingSide shouldEqual false
            SAN("O-O").toInfo().castleQueenSide shouldEqual false
        }

        withTests(
            nameFn = { "'$it' is no move and is refused" },
            listOf("", "  ", "Zd4", "e9", "Nf3f", "i4", "e4=K", "+", "O-O++", "O-O+#"),
        ) {
            shouldThrow<IllegalArgumentException> { SAN(it).toInfo() }
        }

        test("two knights that reach the same square are told apart by the file they start on") {
            val position = position("rnbqkbnr/pppppppp/8/8/8/5N2/PPP1PPPP/RNBQKB1R w KQkq -")

            position.move("Nbd2").from shouldEqual Square.b1
            position.move("Nfd2").from shouldEqual Square.f3
            position.move("Nfd2").to shouldEqual Square.d2
        }

        test("two rooks on one file are told apart by the rank they start on") {
            val position = position("4k3/8/8/R7/8/8/8/R3K3 w - -")

            position.move("R1a3").from shouldEqual Square.a1
            position.move("R5a3").from shouldEqual Square.a5
        }

        test("a pawn capture and a pawn push from the same square are different moves") {
            val position = position("rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR w KQkq -")

            position.move("exd5") shouldEqual Move(Square.e4, Square.d5)
            position.move("e5") shouldEqual Move(Square.e4, Square.e5)
        }

        test("a capture written onto an empty square, or a piece that cannot get there, is no legal move") {
            val position = position("4k3/8/8/8/8/8/8/R3K3 w - -")

            position.move("Ra5") shouldEqual Move(Square.a1, Square.a5)
            shouldThrow<IllegalArgumentException> { position.move("Rxa5") }
            shouldThrow<IllegalArgumentException> { position.move("Bd2") }
        }

        test("an en passant capture is a capture though the square it lands on is empty") {
            val position = position("rnbqkbnr/ppp1pppp/8/3pP3/8/8/PPPP1PPP/RNBQKBNR w KQkq d6 0 3")

            val move = position.move("exd6")

            move.type shouldEqual MoveType.EN_PASSANT
            move.from shouldEqual Square.e5
            move.to shouldEqual Square.d6
        }

        test("a promotion is matched to the piece it names") {
            val position = position("7k/4P3/8/8/8/8/8/4K3 w - -")

            position.move("e8=Q").promoteTo shouldEqual PieceType.QUEEN
            position.move("e8N").promoteTo shouldEqual PieceType.KNIGHT
            position.move("e8=R+").promoteTo shouldEqual PieceType.ROOK
            position.move("e8=B").type shouldEqual MoveType.PROMOTION
        }
    })
