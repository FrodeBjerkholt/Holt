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

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.core.Square.Companion.a1
import no.bjerkholt.frode.holt.core.Square.Companion.a5
import no.bjerkholt.frode.holt.core.Square.Companion.b1
import no.bjerkholt.frode.holt.core.Square.Companion.c1
import no.bjerkholt.frode.holt.core.Square.Companion.c3
import no.bjerkholt.frode.holt.core.Square.Companion.c4
import no.bjerkholt.frode.holt.core.Square.Companion.d1
import no.bjerkholt.frode.holt.core.Square.Companion.d2
import no.bjerkholt.frode.holt.core.Square.Companion.d5
import no.bjerkholt.frode.holt.core.Square.Companion.d8
import no.bjerkholt.frode.holt.core.Square.Companion.e1
import no.bjerkholt.frode.holt.core.Square.Companion.e2
import no.bjerkholt.frode.holt.core.Square.Companion.e4
import no.bjerkholt.frode.holt.core.Square.Companion.e6
import no.bjerkholt.frode.holt.core.Square.Companion.e8
import no.bjerkholt.frode.holt.core.Square.Companion.f1
import no.bjerkholt.frode.holt.core.Square.Companion.g1
import no.bjerkholt.frode.holt.core.Square.Companion.g8
import no.bjerkholt.frode.holt.core.Square.Companion.h1
import no.bjerkholt.frode.holt.core.Square.Companion.h8

/**
 * The board is the piece boards and the sums kept over them. What goes on must show up on every board it belongs to,
 * what comes off must leave nothing behind, and the castling squares worked out at setup must follow from where the
 * king and the rooks stand, since in Chess960 that is anywhere on the back rank.
 */
internal class BoardTest :
    FunSpec({
        fun bits(squares: List<Square>): Bitboard =
            squares.fold(Bitboard.empty) { acc, square -> acc or square.toBitboard() }

        test("a piece placed is found on its square and on every board it belongs to") {
            val board = DefaultBoard()

            board.placePiece(Piece.WHITE_QUEEN, d1)
            board.placePiece(Piece.BLACK_KNIGHT, g8)
            board.placePiece(Piece.WHITE_PAWN, e2)

            board.getPiece(d1) shouldEqual Piece.WHITE_QUEEN
            board[g8] shouldEqual Piece.BLACK_KNIGHT
            board[e4] shouldEqual Piece.NONE
            board.white shouldEqual bits(listOf(d1, e2))
            board.black shouldEqual bits(listOf(g8))
            board.whiteQueens shouldEqual bits(listOf(d1))
            board.queens shouldEqual bits(listOf(d1))
            board.blackKnights shouldEqual bits(listOf(g8))
            board.knights shouldEqual bits(listOf(g8))
            board.whitePawns shouldEqual bits(listOf(e2))
            board.blackPawns shouldEqual Bitboard.empty
            board.pawns shouldEqual bits(listOf(e2))
            board.bishops shouldEqual Bitboard.empty
            board.rooks shouldEqual Bitboard.empty
            board.king shouldEqual Bitboard.empty
        }

        test("a piece removed leaves nothing behind") {
            val board = DefaultBoard()
            board.placePiece(Piece.WHITE_QUEEN, d1)
            board.placePiece(Piece.BLACK_PAWN, e6)

            board.removePiece(Piece.WHITE_QUEEN, d1)
            board.removePiece(Piece.BLACK_PAWN, e6)

            board[d1] shouldEqual Piece.NONE
            board.white shouldEqual Bitboard.empty
            board.black shouldEqual Bitboard.empty
            board.queens shouldEqual Bitboard.empty
            board.pawns shouldEqual Bitboard.empty
            board.pawnKey shouldEqual PawnKey()
        }

        test("the pawn key follows the pawns and nothing else") {
            val board = DefaultBoard()

            board.placePiece(Piece.WHITE_PAWN, e4)

            board.pawnKey shouldEqual PawnKey().toggle(Piece.WHITE_PAWN, e4)

            board.placePiece(Piece.BLACK_KNIGHT, g8)
            board.placePiece(Piece.WHITE_KING, e1)

            board.pawnKey shouldEqual PawnKey().toggle(Piece.WHITE_PAWN, e4)

            board.placePiece(Piece.BLACK_PAWN, d5)

            board.pawnKey shouldEqual PawnKey().toggle(Piece.WHITE_PAWN, e4).toggle(Piece.BLACK_PAWN, d5)

            board.removePiece(Piece.WHITE_PAWN, e4)

            board.pawnKey shouldEqual PawnKey().toggle(Piece.BLACK_PAWN, d5)
        }

        test("a piece moved is gone from where it was and is what it was where it went") {
            val board = DefaultBoard()
            board[e2] = Piece.WHITE_PAWN

            board.movePiece(e2, e4)

            board[e2] shouldEqual Piece.NONE
            board[e4] shouldEqual Piece.WHITE_PAWN
            board.whitePawns shouldEqual bits(listOf(e4))
            board.white shouldEqual bits(listOf(e4))
            board.pawnKey shouldEqual PawnKey().toggle(Piece.WHITE_PAWN, e4)
        }

        test("each side's pieces besides its pawns have a key of their own, which the pawns leave alone") {
            val board = DefaultBoard()

            board.whiteNonPawnKey shouldEqual NonPawnKey()
            board.blackNonPawnKey shouldEqual NonPawnKey()

            board.placePiece(Piece.WHITE_PAWN, e4)
            board.whiteNonPawnKey shouldEqual NonPawnKey()

            board.placePiece(Piece.WHITE_KNIGHT, c3)
            board.whiteNonPawnKey shouldEqual NonPawnKey().toggle(Piece.WHITE_KNIGHT, c3)
            board.blackNonPawnKey shouldEqual NonPawnKey()

            board.placePiece(Piece.BLACK_KING, e8)
            board.blackNonPawnKey shouldEqual NonPawnKey().toggle(Piece.BLACK_KING, e8)
            board.whiteNonPawnKey shouldEqual NonPawnKey().toggle(Piece.WHITE_KNIGHT, c3)

            board.removePiece(Piece.WHITE_KNIGHT, c3)
            board.whiteNonPawnKey shouldEqual NonPawnKey()
            board.pawnKey shouldEqual PawnKey().toggle(Piece.WHITE_PAWN, e4)
        }

        test("the sums over the boards are added up when asked, not as the pieces come and go") {
            val board = DefaultBoard()
            board[e1] = Piece.WHITE_KING
            board[e8] = Piece.BLACK_KING
            board[d1] = Piece.WHITE_QUEEN
            board[c1] = Piece.WHITE_BISHOP
            board[a1] = Piece.WHITE_ROOK
            board[d8] = Piece.BLACK_QUEEN
            board[h8] = Piece.BLACK_ROOK
            board[g8] = Piece.BLACK_KNIGHT

            board.occupied shouldEqual Bitboard.empty

            board.calculate()

            board.occupied shouldEqual bits(listOf(e1, e8, d1, c1, a1, d8, h8, g8))
            board.empty shouldEqual board.occupied.inv()
            board.whiteKingSquare shouldEqual e1
            board.blackKingSquare shouldEqual e8
            board.bishopsAndQueens shouldEqual bits(listOf(d1, c1, d8))
            board.whiteBishopsAndQueens shouldEqual bits(listOf(d1, c1))
            board.blackBishopsAndQueens shouldEqual bits(listOf(d8))
            board.rooksAndQueens shouldEqual bits(listOf(d1, a1, d8, h8))
            board.whiteRooksAndQueens shouldEqual bits(listOf(d1, a1))
            board.blackRooksAndQueens shouldEqual bits(listOf(d8, h8))
            board.whiteSliders shouldEqual bits(listOf(d1, c1, a1))
            board.blackSliders shouldEqual bits(listOf(d8, h8))
        }

        test("the attackers of a square are every piece of either colour bearing on it") {
            val board = DefaultBoard()
            board[c4] = Piece.WHITE_KING
            board[c3] = Piece.WHITE_KNIGHT
            board[e4] = Piece.WHITE_PAWN
            board[h8] = Piece.BLACK_KING
            board[e6] = Piece.BLACK_PAWN
            board[d8] = Piece.BLACK_QUEEN
            board[a5] = Piece.BLACK_ROOK
            board[g1] = Piece.WHITE_BISHOP // on no diagonal through d5
            board[e2] = Piece.WHITE_ROOK // on no line to d5 at all
            board.calculate()

            board.attackersTo(d5, board.occupied) shouldEqual bits(listOf(c4, c3, e4, e6, d8, a5))
        }

        test("an attacker taken off the occupancy uncovers the slider behind it") {
            // Two white rooks doubled on the d file and a black bishop behind a black pawn on the
            // diagonal: what static exchange evaluation sees as it plays the captures out.
            val board = DefaultBoard()
            board[e1] = Piece.WHITE_KING
            board[d1] = Piece.WHITE_ROOK
            board[d2] = Piece.WHITE_ROOK
            board[h8] = Piece.BLACK_KING
            board[e6] = Piece.BLACK_PAWN
            board[g8] = Piece.BLACK_BISHOP
            board.calculate()

            board.attackersTo(d5, board.occupied) shouldEqual bits(listOf(d2, e6))

            val withoutFront = board.occupied and (d2.toBitboard() or e6.toBitboard()).inv()

            board.attackersTo(d5, withoutFront) shouldEqual bits(listOf(d1, g8))
        }

        test("castling in chess needs the squares between king and rook empty and the king's way safe") {
            val board = DefaultBoard()
            board[e1] = Piece.WHITE_KING
            board[a1] = Piece.WHITE_ROOK
            board[h1] = Piece.WHITE_ROOK
            board[e8] = Piece.BLACK_KING
            board.setCastlingRooks(h1, a1, Square.NONE, Square.NONE)

            board.afterSetup()

            board.whiteKingStartingSquare shouldEqual e1
            board.blackKingStartingSquare shouldEqual e8
            board.whiteKingSideRookSquare shouldEqual h1
            board.whiteQueenSideRookSquare shouldEqual a1
            board.whiteCastleKingSideOccupied shouldEqual bits(listOf(f1, g1))
            board.whiteCastleKingSideAttacked shouldEqual bits(listOf(e1, f1, g1))
            board.whiteCastleQueenSideOccupied shouldEqual bits(listOf(b1, c1, d1))
            board.whiteCastleQueenSideAttacked shouldEqual bits(listOf(c1, d1, e1))
            // No rook to castle with means nothing to clear and nothing to keep safe.
            board.blackCastleKingSideOccupied shouldEqual Bitboard.empty
            board.blackCastleKingSideAttacked shouldEqual Bitboard.empty
            board.blackCastleQueenSideOccupied shouldEqual Bitboard.empty
            board.blackCastleQueenSideAttacked shouldEqual Bitboard.empty
        }

        test("in Chess960 the squares follow from where the king and the rook stand") {
            // King on b1, rooks on a1 and h1. Queen side the king steps to c1 and the rook goes
            // round it to d1; king side the king walks all the way to g1.
            val board = DefaultBoard()
            board[b1] = Piece.WHITE_KING
            board[a1] = Piece.WHITE_ROOK
            board[h1] = Piece.WHITE_ROOK
            board[e8] = Piece.BLACK_KING
            board.setCastlingRooks(h1, a1, Square.NONE, Square.NONE)

            board.afterSetup()

            board.whiteCastleQueenSideOccupied shouldEqual bits(listOf(c1, d1))
            board.whiteCastleQueenSideAttacked shouldEqual bits(listOf(b1, c1))
            board.whiteCastleKingSideOccupied shouldEqual bits(listOf(c1, d1, e1, f1, g1))
            board.whiteCastleKingSideAttacked shouldEqual bits(listOf(b1, c1, d1, e1, f1, g1))
        }

        test("a king already on its castling square has only the rook to move") {
            // King on g1 with the rook on h1: the king stays put and the rook hops over to f1, so
            // only f1 has to be empty and only g1 has to be safe.
            val board = DefaultBoard()
            board[g1] = Piece.WHITE_KING
            board[h1] = Piece.WHITE_ROOK
            board[e8] = Piece.BLACK_KING
            board.setCastlingRooks(h1, Square.NONE, Square.NONE, Square.NONE)

            board.afterSetup()

            board.whiteCastleKingSideOccupied shouldEqual bits(listOf(f1))
            board.whiteCastleKingSideAttacked shouldEqual bits(listOf(g1))
            board.whiteCastleQueenSideOccupied shouldEqual Bitboard.empty
            board.whiteCastleQueenSideAttacked shouldEqual Bitboard.empty
        }
    })
