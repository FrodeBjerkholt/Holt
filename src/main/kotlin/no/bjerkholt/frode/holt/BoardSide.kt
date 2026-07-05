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

interface BoardSide {

    val kingSquare: Square

    val occupied: Bitboard
    val pawns: Bitboard
    val knights: Bitboard
    val bishops: Bitboard
    val rooks: Bitboard
    val queens: Bitboard
    val king: Bitboard

    val pawnsFirstRank: Rank
    val pawnsPushToRank: Rank
    val pawnsBeforePromotionRank: Rank
    val pawnsPromotionRank: Rank

    val enPassantRank: Rank
    val enPassantTarget: Square?

    val kingStartingSquare: Square
    val kingSideRookSquare: Square
    val queenSideRookSquare: Square

    val castleQueenSideOccupied: Bitboard
    val castleQueenSideAttacked: Bitboard
    val castleKingSideOccupied: Bitboard
    val castleKingSideAttacked: Bitboard

    val castleKingSideDestination: Square
    val castleQueenSideDestination: Square

    val pawnType: Piece

    val pawnForwardDelta: Int
    val pawnPushDelta: Int
    val pawnCapturesLeftDelta: Int
    val pawnCapturesRightDelta: Int

    fun castleKingSide()

    fun castleQueenSide()

    fun reverseCastleKingSide()

    fun reverseCastleQueenSide()

    fun canCastleKingSide(): Boolean

    fun canCastleQueenSide(): Boolean

    fun removeCastlingRights()

    fun removeKingSideCastlingRights()

    fun removeQueenSideCastlingRights()

    fun pawnsCapturesLeft(pawns: Bitboard): Bitboard

    fun pawnsCapturesRight(pawns: Bitboard): Bitboard

    fun pawnsForward(pawns: Bitboard): Bitboard

    fun pawnsPush(pawns: Bitboard): Bitboard

    fun pawnForward(pawn: Square): Square

    fun pawnBackward(pawn: Square): Square

    fun pawnPush(pawn: Square): Square

    fun pawnCapturesLeft(pawn: Square): Square

    fun pawnCapturesRight(pawn: Square): Square
}

@JvmInline
value class WhiteBoardSide(val board: StatefulBoard) : BoardSide {
    override inline val kingSquare
        inline get() = board.whiteKingSquare

    override inline val occupied
        inline get() = board.white

    override inline val pawns
        inline get() = board.whitePawns

    override inline val knights
        inline get() = board.whiteKnights

    override inline val bishops
        inline get() = board.whiteBishops

    override inline val rooks
        inline get() = board.whiteRooks

    override inline val queens
        inline get() = board.whiteQueens

    override inline val king
        inline get() = board.whiteKing

    override inline val pawnsFirstRank: Rank
        inline get() = Rank.TWO

    override inline val pawnsPushToRank: Rank
        inline get() = Rank.FOUR

    override inline val pawnsBeforePromotionRank: Rank
        inline get() = Rank.SEVEN

    override inline val pawnsPromotionRank: Rank
        inline get() = Rank.EIGHT

    override inline val enPassantRank: Rank
        inline get() = Rank.FIVE

    override inline val enPassantTarget: Square?
        inline get() = board.enPassantSquare?.blackPawnForward

    override inline val kingStartingSquare: Square
        inline get() = board.whiteKingStartingSquare

    override inline val kingSideRookSquare: Square
        inline get() = board.whiteKingSideRookSquare

    override inline val queenSideRookSquare: Square
        inline get() = board.whiteQueenSideRookSquare

    override inline val castleQueenSideOccupied: Bitboard
        inline get() = Square.B1.bitboard or Square.C1.bitboard or Square.D1.bitboard

    override inline val castleQueenSideAttacked: Bitboard
        inline get() = Square.C1.bitboard or Square.D1.bitboard or Square.E1.bitboard

    override inline val castleKingSideOccupied: Bitboard
        inline get() = Square.F1.bitboard or Square.G1.bitboard

    override inline val castleKingSideAttacked: Bitboard
        inline get() = Square.E1.bitboard or Square.F1.bitboard or Square.G1.bitboard

    override inline val castleKingSideDestination: Square
        inline get() = Square.G1

    override inline val castleQueenSideDestination: Square
        inline get() = Square.C1

    override inline val pawnType: Piece
        inline get() = Piece.WHITE_PAWN

    override inline val pawnForwardDelta: Int
        inline get() = 8

    override inline val pawnPushDelta: Int
        inline get() = 16

    override inline val pawnCapturesLeftDelta: Int
        inline get() = 7

    override inline val pawnCapturesRightDelta: Int
        inline get() = 9

    override fun castleKingSide() {
        board.removePiece(Piece.WHITE_KING, kingStartingSquare)
        board.placePiece(Piece.WHITE_KING, Square.G1)
        board.removePiece(Piece.WHITE_ROOK, kingSideRookSquare)
        board.placePiece(Piece.WHITE_ROOK, Square.F1)
    }

    override fun castleQueenSide() {
        board.removePiece(Piece.WHITE_KING, kingStartingSquare)
        board.placePiece(Piece.WHITE_KING, Square.C1)
        board.removePiece(Piece.WHITE_ROOK, queenSideRookSquare)
        board.placePiece(Piece.WHITE_ROOK, Square.D1)
    }

    override fun reverseCastleKingSide() {
        board.removePiece(Piece.WHITE_KING, Square.G1)
        board.placePiece(Piece.WHITE_KING, kingStartingSquare)
        board.removePiece(Piece.WHITE_ROOK, Square.F1)
        board.placePiece(Piece.WHITE_ROOK, kingSideRookSquare)
    }

    override fun reverseCastleQueenSide() {
        board.removePiece(Piece.WHITE_KING, Square.C1)
        board.placePiece(Piece.WHITE_KING, kingStartingSquare)
        board.removePiece(Piece.WHITE_ROOK, Square.D1)
        board.placePiece(Piece.WHITE_ROOK, queenSideRookSquare)
    }

    override inline fun canCastleKingSide(): Boolean =
        board.castlingAbilities.contains(CastlingAbility.WHITE_KING_SIDE)

    override inline fun canCastleQueenSide(): Boolean =
        board.castlingAbilities.contains(CastlingAbility.WHITE_QUEEN_SIDE)

    override inline fun removeCastlingRights() {
        board.castlingAbilities -= CastlingAbilities.WHITE
    }

    override inline fun removeKingSideCastlingRights() {
        board.castlingAbilities -= CastlingAbility.WHITE_KING_SIDE
    }

    override inline fun removeQueenSideCastlingRights() {
        board.castlingAbilities -= CastlingAbility.WHITE_QUEEN_SIDE
    }

    override inline fun pawnsCapturesLeft(pawns: Bitboard): Bitboard = pawns.leftUp()

    override inline fun pawnsCapturesRight(pawns: Bitboard): Bitboard = pawns.rightUp()

    override inline fun pawnsForward(pawns: Bitboard): Bitboard = pawns.up()

    override inline fun pawnsPush(pawns: Bitboard): Bitboard = pawns.pushUp()

    override inline fun pawnForward(pawn: Square): Square = pawn.whitePawnForward

    override inline fun pawnBackward(pawn: Square): Square = pawn.blackPawnForward

    override inline fun pawnPush(pawn: Square): Square = pawn.whitePawnPush

    override inline fun pawnCapturesLeft(pawn: Square): Square = pawn.whitePawnCapturesLeft

    override inline fun pawnCapturesRight(pawn: Square): Square = pawn.whitePawnCapturesRight
}

@JvmInline
value class BlackBoardSide(val board: StatefulBoard) : BoardSide {
    override inline val kingSquare
        inline get() = board.blackKingSquare

    override inline val occupied
        inline get() = board.black

    override inline val pawns
        inline get() = board.blackPawns

    override inline val knights
        inline get() = board.blackKnights

    override inline val bishops
        inline get() = board.blackBishops

    override inline val rooks
        inline get() = board.blackRooks

    override inline val queens
        inline get() = board.blackQueens

    override inline val king
        inline get() = board.blackKing

    override inline val pawnsFirstRank: Rank
        inline get() = Rank.SEVEN

    override inline val pawnsPushToRank: Rank
        inline get() = Rank.FIVE

    override inline val pawnsBeforePromotionRank: Rank
        inline get() = Rank.TWO

    override inline val pawnsPromotionRank: Rank
        inline get() = Rank.ONE

    override inline val enPassantRank: Rank
        inline get() = Rank.FOUR

    override inline val enPassantTarget: Square?
        inline get() = board.enPassantSquare?.whitePawnForward

    override inline val kingStartingSquare: Square
        inline get() = board.blackKingStartingSquare

    override inline val kingSideRookSquare: Square
        inline get() = board.blackKingSideRookSquare

    override inline val queenSideRookSquare: Square
        inline get() = board.blackQueenSideRookSquare

    override inline val castleQueenSideOccupied: Bitboard
        inline get() = Square.B8.bitboard or Square.C8.bitboard or Square.D8.bitboard

    override inline val castleQueenSideAttacked: Bitboard
        inline get() = Square.C8.bitboard or Square.D8.bitboard or Square.E8.bitboard

    override inline val castleKingSideOccupied: Bitboard
        inline get() = Square.F8.bitboard or Square.G8.bitboard

    override inline val castleKingSideAttacked: Bitboard
        inline get() = Square.E8.bitboard or Square.F8.bitboard or Square.G8.bitboard

    override inline val castleKingSideDestination: Square
        inline get() = Square.G8

    override inline val castleQueenSideDestination: Square
        inline get() = Square.C8

    override inline val pawnType: Piece
        inline get() = Piece.BLACK_PAWN

    override inline val pawnForwardDelta: Int
        inline get() = -8

    override inline val pawnPushDelta: Int
        inline get() = -16

    override inline val pawnCapturesLeftDelta: Int
        inline get() = -9

    override inline val pawnCapturesRightDelta: Int
        inline get() = -7

    override fun castleKingSide() {
        board.removePiece(Piece.BLACK_KING, kingStartingSquare)
        board.placePiece(Piece.BLACK_KING, Square.G8)
        board.removePiece(Piece.BLACK_ROOK, kingSideRookSquare)
        board.placePiece(Piece.BLACK_ROOK, Square.F8)
    }

    override fun castleQueenSide() {
        board.removePiece(Piece.BLACK_KING, kingStartingSquare)
        board.placePiece(Piece.BLACK_KING, Square.C8)
        board.removePiece(Piece.BLACK_ROOK, queenSideRookSquare)
        board.placePiece(Piece.BLACK_ROOK, Square.D8)
    }

    override fun reverseCastleKingSide() {
        board.removePiece(Piece.BLACK_KING, Square.G8)
        board.placePiece(Piece.BLACK_KING, kingStartingSquare)
        board.removePiece(Piece.BLACK_ROOK, Square.F8)
        board.placePiece(Piece.BLACK_ROOK, kingSideRookSquare)
    }

    override fun reverseCastleQueenSide() {
        board.removePiece(Piece.BLACK_KING, Square.C8)
        board.placePiece(Piece.BLACK_KING, kingStartingSquare)
        board.removePiece(Piece.BLACK_ROOK, Square.D8)
        board.placePiece(Piece.BLACK_ROOK, queenSideRookSquare)
    }

    override inline fun canCastleKingSide(): Boolean =
        board.castlingAbilities.contains(CastlingAbility.BLACK_KING_SIDE)

    override inline fun canCastleQueenSide(): Boolean =
        board.castlingAbilities.contains(CastlingAbility.BLACK_QUEEN_SIDE)

    override inline fun removeCastlingRights() {
        board.castlingAbilities -= CastlingAbilities.BLACK
    }

    override inline fun removeKingSideCastlingRights() {
        board.castlingAbilities -= CastlingAbility.BLACK_KING_SIDE
    }

    override inline fun removeQueenSideCastlingRights() {
        board.castlingAbilities -= CastlingAbility.BLACK_QUEEN_SIDE
    }

    override inline fun pawnsCapturesLeft(pawns: Bitboard): Bitboard = pawns.leftDown()

    override inline fun pawnsCapturesRight(pawns: Bitboard): Bitboard = pawns.rightDown()

    override inline fun pawnsForward(pawns: Bitboard): Bitboard = pawns.down()

    override inline fun pawnsPush(pawns: Bitboard): Bitboard = pawns.pushDown()

    override inline fun pawnForward(pawn: Square): Square = pawn.blackPawnForward

    override inline fun pawnBackward(pawn: Square): Square = pawn.whitePawnForward

    override inline fun pawnPush(pawn: Square): Square = pawn.blackPawnPush

    override inline fun pawnCapturesLeft(pawn: Square): Square = pawn.blackPawnCapturesLeft

    override inline fun pawnCapturesRight(pawn: Square): Square = pawn.blackPawnCapturesRight
}
