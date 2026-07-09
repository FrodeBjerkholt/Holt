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
@file:Suppress("NOTHING_TO_INLINE", "OVERRIDE_BY_INLINE")

package no.bjerkholt.frode.holt

interface Side {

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
    val enPassantTarget: Square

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

    val checks: Bitboard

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
value class WhiteSide(val board: Position) : Side {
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

    override inline val enPassantTarget: Square
        inline get() =
            if (board.enPassantSquare != Square.NONE) board.enPassantSquare.blackPawnForward else Square.NONE

    override inline val kingStartingSquare: Square
        inline get() = board.whiteKingStartingSquare

    override inline val kingSideRookSquare: Square
        inline get() = board.whiteKingSideRookSquare

    override inline val queenSideRookSquare: Square
        inline get() = board.whiteQueenSideRookSquare

    override val castleQueenSideOccupied: Bitboard
        inline get() = board.whiteCastleQueenSideOccupied

    override inline val castleQueenSideAttacked: Bitboard
        inline get() = board.whiteCastleQueenSideAttacked

    override inline val castleKingSideOccupied: Bitboard
        inline get() = board.whiteCastleKingSideOccupied

    override inline val castleKingSideAttacked: Bitboard
        inline get() = board.whiteCastleKingSideAttacked

    override inline val castleKingSideDestination: Square
        inline get() = Board.whiteCastleKingSideKingDestination

    override inline val castleQueenSideDestination: Square
        inline get() = Board.whiteCastleQueenSideKingDestination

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

    override val checks: Bitboard
        inline get() = board.whiteChecks

    override fun castleKingSide() {
        board.removePiece(Piece.WHITE_KING, kingStartingSquare)
        board.placePiece(Piece.WHITE_KING, Board.whiteCastleKingSideKingDestination)
        board.removePiece(Piece.WHITE_ROOK, kingSideRookSquare)
        board.placePiece(Piece.WHITE_ROOK, Board.whiteCastleKingSideRookDestination)
    }

    override fun castleQueenSide() {
        board.removePiece(Piece.WHITE_KING, kingStartingSquare)
        board.placePiece(Piece.WHITE_KING, Board.whiteCastleQueenSideKingDestination)
        board.removePiece(Piece.WHITE_ROOK, queenSideRookSquare)
        board.placePiece(Piece.WHITE_ROOK, Board.whiteCastleQueenSideRookDestination)
    }

    override fun reverseCastleKingSide() {
        board.removePiece(Piece.WHITE_KING, Board.whiteCastleKingSideKingDestination)
        board.placePiece(Piece.WHITE_KING, kingStartingSquare)
        board.removePiece(Piece.WHITE_ROOK, Board.whiteCastleKingSideRookDestination)
        board.placePiece(Piece.WHITE_ROOK, kingSideRookSquare)
    }

    override fun reverseCastleQueenSide() {
        board.removePiece(Piece.WHITE_KING, Board.whiteCastleQueenSideKingDestination)
        board.placePiece(Piece.WHITE_KING, kingStartingSquare)
        board.removePiece(Piece.WHITE_ROOK, Board.whiteCastleQueenSideRookDestination)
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
value class BlackSide(val board: Position) : Side {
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

    override inline val enPassantTarget: Square
        inline get() =
            if (board.enPassantSquare != Square.NONE) board.enPassantSquare.whitePawnForward else Square.NONE

    override inline val kingStartingSquare: Square
        inline get() = board.blackKingStartingSquare

    override inline val kingSideRookSquare: Square
        inline get() = board.blackKingSideRookSquare

    override inline val queenSideRookSquare: Square
        inline get() = board.blackQueenSideRookSquare

    override val castleQueenSideOccupied: Bitboard
        inline get() = board.blackCastleQueenSideOccupied

    override inline val castleQueenSideAttacked: Bitboard
        inline get() = board.blackCastleQueenSideAttacked

    override inline val castleKingSideOccupied: Bitboard
        inline get() = board.blackCastleKingSideOccupied

    override inline val castleKingSideAttacked: Bitboard
        inline get() = board.blackCastleKingSideAttacked

    override inline val castleKingSideDestination: Square
        inline get() = Board.blackCastleKingSideKingDestination

    override inline val castleQueenSideDestination: Square
        inline get() = Board.blackCastleQueenSideKingDestination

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

    override val checks: Bitboard
        inline get() = board.blackChecks

    override fun castleKingSide() {
        board.removePiece(Piece.BLACK_KING, kingStartingSquare)
        board.placePiece(Piece.BLACK_KING, Board.blackCastleKingSideKingDestination)
        board.removePiece(Piece.BLACK_ROOK, kingSideRookSquare)
        board.placePiece(Piece.BLACK_ROOK, Board.blackCastleKingSideRookDestination)
    }

    override fun castleQueenSide() {
        board.removePiece(Piece.BLACK_KING, kingStartingSquare)
        board.placePiece(Piece.BLACK_KING, Board.blackCastleQueenSideKingDestination)
        board.removePiece(Piece.BLACK_ROOK, queenSideRookSquare)
        board.placePiece(Piece.BLACK_ROOK, Board.blackCastleQueenSideRookDestination)
    }

    override fun reverseCastleKingSide() {
        board.removePiece(Piece.BLACK_KING, Board.blackCastleKingSideKingDestination)
        board.placePiece(Piece.BLACK_KING, kingStartingSquare)
        board.removePiece(Piece.BLACK_ROOK, Board.blackCastleKingSideRookDestination)
        board.placePiece(Piece.BLACK_ROOK, kingSideRookSquare)
    }

    override fun reverseCastleQueenSide() {
        board.removePiece(Piece.BLACK_KING, Board.blackCastleQueenSideKingDestination)
        board.placePiece(Piece.BLACK_KING, kingStartingSquare)
        board.removePiece(Piece.BLACK_ROOK, Board.blackCastleQueenSideRookDestination)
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
