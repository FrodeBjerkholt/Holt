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
import no.bjerkholt.frode.holt.CastlingAbility.Companion.BLACK_KING_SIDE
import no.bjerkholt.frode.holt.CastlingAbility.Companion.WHITE_KING_SIDE
import no.bjerkholt.frode.holt.CastlingAbility.Companion.WHITE_QUEEN_SIDE
import no.bjerkholt.frode.holt.Square.Companion.a1
import no.bjerkholt.frode.holt.Square.Companion.a8
import no.bjerkholt.frode.holt.Square.Companion.b2
import no.bjerkholt.frode.holt.Square.Companion.c1
import no.bjerkholt.frode.holt.Square.Companion.c5
import no.bjerkholt.frode.holt.Square.Companion.c6
import no.bjerkholt.frode.holt.Square.Companion.c8
import no.bjerkholt.frode.holt.Square.Companion.d1
import no.bjerkholt.frode.holt.Square.Companion.d3
import no.bjerkholt.frode.holt.Square.Companion.d4
import no.bjerkholt.frode.holt.Square.Companion.d5
import no.bjerkholt.frode.holt.Square.Companion.d8
import no.bjerkholt.frode.holt.Square.Companion.e1
import no.bjerkholt.frode.holt.Square.Companion.e2
import no.bjerkholt.frode.holt.Square.Companion.e3
import no.bjerkholt.frode.holt.Square.Companion.e4
import no.bjerkholt.frode.holt.Square.Companion.e5
import no.bjerkholt.frode.holt.Square.Companion.e6
import no.bjerkholt.frode.holt.Square.Companion.e7
import no.bjerkholt.frode.holt.Square.Companion.e8
import no.bjerkholt.frode.holt.Square.Companion.f1
import no.bjerkholt.frode.holt.Square.Companion.f3
import no.bjerkholt.frode.holt.Square.Companion.f4
import no.bjerkholt.frode.holt.Square.Companion.f5
import no.bjerkholt.frode.holt.Square.Companion.f8
import no.bjerkholt.frode.holt.Square.Companion.g1
import no.bjerkholt.frode.holt.Square.Companion.g8
import no.bjerkholt.frode.holt.Square.Companion.h1
import no.bjerkholt.frode.holt.Square.Companion.h8

/**
 * A side is a colour's view of the position: its own pieces, its own way up the board and its own castling. The move
 * generator is written once against it, so white's and black's answers have to mirror each other exactly.
 */
internal class SideTest :
    FunSpec({
        fun bits(squares: List<Square>): Bitboard =
            squares.fold(Bitboard.empty) { acc, square -> acc or square.toBitboard() }

        fun position(fen: String): DefaultPosition {
            val position = DefaultPosition()
            position.load(FEN(fen))

            return position
        }

        // Both sides may castle either way and white may take on c6 in passing.
        val bothWays = "r3k2r/pp1ppppp/8/1Pp5/8/8/P1PPPPPP/R3K2R w KQkq c6"

        test("a side sees its own pieces and nothing of the other's") {
            val position = position(bothWays)
            val white = position.whiteSide
            val black = position.blackSide

            white.color shouldEqual Color.WHITE
            black.color shouldEqual Color.BLACK
            white.pieces shouldEqual position.white
            black.pieces shouldEqual position.black
            white.pawns shouldEqual position.whitePawns
            black.pawns shouldEqual position.blackPawns
            white.knights shouldEqual Bitboard.empty
            black.knights shouldEqual Bitboard.empty
            white.rooks shouldEqual bits(listOf(a1, h1))
            black.rooks shouldEqual bits(listOf(a8, h8))
            white.king shouldEqual bits(listOf(e1))
            black.king shouldEqual bits(listOf(e8))
            white.kingSquare shouldEqual e1
            black.kingSquare shouldEqual e8
            white.rooksAndQueens shouldEqual position.whiteRooksAndQueens
            black.bishopsAndQueens shouldEqual position.blackBishopsAndQueens
            white.sliders shouldEqual bits(listOf(a1, h1))
            black.sliders shouldEqual bits(listOf(a8, h8))
            white.pawnType shouldEqual Piece.WHITE_PAWN
            black.pawnType shouldEqual Piece.BLACK_PAWN
        }

        test("the ranks a pawn starts on, pushes to and promotes from are mirrored") {
            val position = position(bothWays)
            val white = position.whiteSide
            val black = position.blackSide

            white.pawnsFirstRank shouldEqual Rank.TWO
            white.pawnsPushToRank shouldEqual Rank.FOUR
            white.pawnsBeforePromotionRank shouldEqual Rank.SEVEN
            white.pawnsPromotionRank shouldEqual Rank.EIGHT
            white.enPassantRank shouldEqual Rank.FIVE
            black.pawnsFirstRank shouldEqual Rank.SEVEN
            black.pawnsPushToRank shouldEqual Rank.FIVE
            black.pawnsBeforePromotionRank shouldEqual Rank.TWO
            black.pawnsPromotionRank shouldEqual Rank.ONE
            black.enPassantRank shouldEqual Rank.FOUR
        }

        test("the squares a pawn attacks are one rank on and a file either side, the way each side goes") {
            val position = position(bothWays)
            val white = position.whiteSide
            val black = position.blackSide

            white.pawnAttacks(Square.e4) shouldEqual bits(listOf(Square.d5, Square.f5))
            black.pawnAttacks(Square.e5) shouldEqual bits(listOf(Square.d4, Square.f4))
            white.pawnAttacks(Square.a2) shouldEqual bits(listOf(Square.b3))
            black.pawnAttacks(Square.h7) shouldEqual bits(listOf(Square.g6))
        }

        test("how far a pawn has come is counted from the side it belongs to, from one on its first rank") {
            val position = position(bothWays)

            position.whiteSide.pawnAdvance(Square.a2) shouldEqual 1
            position.whiteSide.pawnAdvance(Square.a7) shouldEqual 6
            position.blackSide.pawnAdvance(Square.a7) shouldEqual 1
            position.blackSide.pawnAdvance(Square.a2) shouldEqual 6
        }

        test("the squares ahead of a pawn on its own file are above it for white and below it for black") {
            val position = position(bothWays)

            position.whiteSide.aheadMask(Square.d4) shouldEqual
                bits(listOf(Square.d5, Square.d6, Square.d7, Square.d8))
            position.blackSide.aheadMask(Square.d5) shouldEqual
                bits(listOf(Square.d4, Square.d3, Square.d2, Square.d1))
            position.whiteSide.aheadMask(Square.d8) shouldEqual Bitboard.empty
            position.blackSide.aheadMask(Square.d1) shouldEqual Bitboard.empty
        }

        test("the squares a friend could defend a pawn from are beside it and level or behind it") {
            val position = position(bothWays)

            position.whiteSide.supportMask(Square.d3) shouldEqual
                bits(listOf(Square.c1, Square.c2, Square.c3, Square.e1, Square.e2, Square.e3))
            position.blackSide.supportMask(Square.d6) shouldEqual
                bits(listOf(Square.c6, Square.c7, Square.c8, Square.e6, Square.e7, Square.e8))
            position.whiteSide.supportMask(Square.a2) shouldEqual bits(listOf(Square.b1, Square.b2))
        }

        test("a pawn is passed when none of the squares in its mask holds an enemy pawn, which is two sides' masks") {
            val position = position(bothWays)

            position.whiteSide.passedMask(Square.d4) shouldEqual
                bits(
                    listOf(Square.c5, Square.c6, Square.c7, Square.c8, Square.d5, Square.d6, Square.d7, Square.d8) +
                        listOf(Square.e5, Square.e6, Square.e7, Square.e8)
                )
            position.blackSide.passedMask(Square.d4) shouldEqual
                bits(
                    listOf(Square.c3, Square.c2, Square.c1, Square.d3, Square.d2, Square.d1, Square.e3, Square.e2) +
                        listOf(Square.e1)
                )
        }

        test("a pawn's steps are up the board for white and down it for black") {
            val position = position(bothWays)
            val white = position.whiteSide
            val black = position.blackSide

            white.pawnForwardDelta shouldEqual 8
            white.pawnPushDelta shouldEqual 16
            white.pawnCapturesLeftDelta shouldEqual 7
            white.pawnCapturesRightDelta shouldEqual 9
            black.pawnForwardDelta shouldEqual -8
            black.pawnPushDelta shouldEqual -16
            black.pawnCapturesLeftDelta shouldEqual -9
            black.pawnCapturesRightDelta shouldEqual -7

            white.pawnForward(e2) shouldEqual e3
            white.pawnBackward(e3) shouldEqual e2
            white.pawnPush(e2) shouldEqual e4
            white.pawnCapturesLeft(e4) shouldEqual d5
            white.pawnCapturesRight(e4) shouldEqual f5
            black.pawnForward(e7) shouldEqual e6
            black.pawnBackward(e6) shouldEqual e7
            black.pawnPush(e7) shouldEqual e5
            black.pawnCapturesLeft(e5) shouldEqual d4
            black.pawnCapturesRight(e5) shouldEqual f4

            // The same on whole sets of pawns at once.
            white.pawnsForward(bits(listOf(e2, b2))) shouldEqual bits(listOf(e3, Square.b3))
            white.pawnsPush(bits(listOf(e2, b2))) shouldEqual bits(listOf(e4, Square.b4))
            white.pawnsCapturesLeft(bits(listOf(e4))) shouldEqual bits(listOf(d5))
            white.pawnsCapturesRight(bits(listOf(e4))) shouldEqual bits(listOf(f5))
            black.pawnsForward(bits(listOf(e5))) shouldEqual bits(listOf(e4))
            black.pawnsPush(bits(listOf(e7))) shouldEqual bits(listOf(e5))
            black.pawnsCapturesLeft(bits(listOf(e4))) shouldEqual bits(listOf(d3))
            black.pawnsCapturesRight(bits(listOf(e4))) shouldEqual bits(listOf(f3))
        }

        test("the en passant target is the pawn that just passed, seen from the side that may take it") {
            val position = position(bothWays)

            position.enPassantSquare shouldEqual c6
            position.whiteSide.enPassantTarget shouldEqual c5
            position.whiteSide.enPassantTargetBit shouldEqual bits(listOf(c5))

            position.load(FEN(FEN.STARTING_POSITION.string))

            position.whiteSide.enPassantTarget shouldEqual Square.NONE
            position.whiteSide.enPassantTargetBit shouldEqual Bitboard.empty
            position.blackSide.enPassantTarget shouldEqual Square.NONE
            position.blackSide.enPassantTargetBit shouldEqual Bitboard.empty
        }

        test("a side knows where its king and rooks started and where a castle puts them") {
            val position = position(bothWays)
            val white = position.whiteSide
            val black = position.blackSide

            white.kingStartingSquare shouldEqual e1
            white.kingSideRookSquare shouldEqual h1
            white.queenSideRookSquare shouldEqual a1
            white.castleKingSideDestination shouldEqual g1
            white.castleKingSideRookDestination shouldEqual f1
            white.castleQueenSideDestination shouldEqual c1
            white.castleQueenSideRookDestination shouldEqual d1
            white.castleKingSideOccupied shouldEqual position.whiteCastleKingSideOccupied
            white.castleKingSideAttacked shouldEqual position.whiteCastleKingSideAttacked
            white.castleQueenSideOccupied shouldEqual position.whiteCastleQueenSideOccupied
            white.castleQueenSideAttacked shouldEqual position.whiteCastleQueenSideAttacked

            black.kingStartingSquare shouldEqual e8
            black.kingSideRookSquare shouldEqual h8
            black.queenSideRookSquare shouldEqual a8
            black.castleKingSideDestination shouldEqual g8
            black.castleKingSideRookDestination shouldEqual f8
            black.castleQueenSideDestination shouldEqual c8
            black.castleQueenSideRookDestination shouldEqual d8
            black.castleKingSideOccupied shouldEqual position.blackCastleKingSideOccupied
            black.castleQueenSideAttacked shouldEqual position.blackCastleQueenSideAttacked
        }

        test("the castling rights a side reads and gives up are its own") {
            val position = position(bothWays)
            val white = position.whiteSide
            val black = position.blackSide

            white.canCastleKingSide() shouldEqual true
            white.canCastleQueenSide() shouldEqual true
            black.canCastleKingSide() shouldEqual true
            black.canCastleQueenSide() shouldEqual true

            white.removeKingSideCastlingRights()

            white.canCastleKingSide() shouldEqual false
            white.canCastleQueenSide() shouldEqual true
            position.castlingAbilities shouldEqual CastlingAbilities.ALL - WHITE_KING_SIDE

            black.removeQueenSideCastlingRights()

            black.canCastleQueenSide() shouldEqual false
            black.canCastleKingSide() shouldEqual true
            position.castlingAbilities shouldEqual CastlingAbilities.NONE + WHITE_QUEEN_SIDE + BLACK_KING_SIDE

            white.removeCastlingRights()

            white.canCastleQueenSide() shouldEqual false
            position.castlingAbilities shouldEqual CastlingAbilities.NONE + BLACK_KING_SIDE

            black.removeCastlingRights()

            position.castlingAbilities shouldEqual CastlingAbilities.NONE
        }

        test("a castle moves the king and the rook of that side, and its reverse puts them back") {
            val position = position(bothWays)
            val white = position.whiteSide
            val black = position.blackSide

            white.castleKingSide()

            position.getPiece(g1) shouldEqual Piece.WHITE_KING
            position.getPiece(f1) shouldEqual Piece.WHITE_ROOK
            position.getPiece(e1) shouldEqual Piece.NONE
            position.getPiece(h1) shouldEqual Piece.NONE

            white.reverseCastleKingSide()

            position.getPiece(e1) shouldEqual Piece.WHITE_KING
            position.getPiece(h1) shouldEqual Piece.WHITE_ROOK
            position.getPiece(g1) shouldEqual Piece.NONE
            position.getPiece(f1) shouldEqual Piece.NONE

            black.castleQueenSide()

            position.getPiece(c8) shouldEqual Piece.BLACK_KING
            position.getPiece(d8) shouldEqual Piece.BLACK_ROOK
            position.getPiece(e8) shouldEqual Piece.NONE
            position.getPiece(a8) shouldEqual Piece.NONE
            // The other rook and the other side are untouched.
            position.getPiece(h8) shouldEqual Piece.BLACK_ROOK
            position.getPiece(e1) shouldEqual Piece.WHITE_KING

            black.reverseCastleQueenSide()

            position.getPiece(e8) shouldEqual Piece.BLACK_KING
            position.getPiece(a8) shouldEqual Piece.BLACK_ROOK
            position.getPiece(c8) shouldEqual Piece.NONE
            position.getPiece(d8) shouldEqual Piece.NONE
        }

        test("in Chess960 a castle may put the king where the rook stood") {
            // King on b1, rook on a1: the king goes to c1 and the rook to d1 by the same names.
            val position = position("1k6/8/8/8/8/8/8/RK6 w Q -")
            val white = position.whiteSide

            white.queenSideRookSquare shouldEqual a1
            white.kingStartingSquare shouldEqual Square.b1

            white.castleQueenSide()

            position.getPiece(c1) shouldEqual Piece.WHITE_KING
            position.getPiece(d1) shouldEqual Piece.WHITE_ROOK
            position.getPiece(a1) shouldEqual Piece.NONE
            position.getPiece(Square.b1) shouldEqual Piece.NONE

            white.reverseCastleQueenSide()

            position.getPiece(Square.b1) shouldEqual Piece.WHITE_KING
            position.getPiece(a1) shouldEqual Piece.WHITE_ROOK
            position.getPiece(c1) shouldEqual Piece.NONE
            position.getPiece(d1) shouldEqual Piece.NONE
        }
    })
