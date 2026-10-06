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

import no.bjerkholt.frode.holt.piece.blackAheadMask
import no.bjerkholt.frode.holt.piece.blackPassedMask
import no.bjerkholt.frode.holt.piece.blackPawnAttacks
import no.bjerkholt.frode.holt.piece.blackSupportMask
import no.bjerkholt.frode.holt.piece.whiteAheadMask
import no.bjerkholt.frode.holt.piece.whitePassedMask
import no.bjerkholt.frode.holt.piece.whitePawnAttacks
import no.bjerkholt.frode.holt.piece.whiteSupportMask

interface Side {

    val color: Color
    val kingSquare: Square

    val pieces: Bitboard
    val pawns: Bitboard
    val knights: Bitboard
    val bishops: Bitboard
    val rooks: Bitboard
    val queens: Bitboard
    val king: Bitboard

    val bishopsAndQueens: Bitboard
    val rooksAndQueens: Bitboard
    val sliders: Bitboard

    val pawnsFirstRank: Rank
    val pawnsPushToRank: Rank
    val pawnsBeforePromotionRank: Rank
    val pawnsPromotionRank: Rank

    val enPassantRank: Rank
    val enPassantTarget: Square
    val enPassantTargetBit: Bitboard

    val kingStartingSquare: Square
    val kingSideRookSquare: Square
    val queenSideRookSquare: Square

    val castleQueenSideOccupied: Bitboard
    val castleQueenSideAttacked: Bitboard
    val castleKingSideOccupied: Bitboard
    val castleKingSideAttacked: Bitboard

    val castleKingSideDestination: Square
    val castleQueenSideDestination: Square

    val castleKingSideRookDestination: Square
    val castleQueenSideRookDestination: Square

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

    /** The squares a pawn of this side standing on [square] attacks. */
    fun pawnAttacks(square: Square): Bitboard

    /**
     * How far a pawn of this side on [square] has come, counted from its own side: one where it started and six a step
     * from queening.
     *
     * Counted from one rather than from nought so that a passed pawn that has not moved is still worth something. It
     * is passed whatever rank it stands on, and a term that paid nothing for it until it moved would be saying
     * otherwise.
     */
    fun pawnAdvance(square: Square): Int

    /** The squares that must be clear of enemy pawns for a pawn of this side on [square] to be passed. */
    fun passedMask(square: Square): Bitboard

    /**
     * The squares of its own file ahead of a pawn of this side on [square], where a pawn of its own makes it doubled.
     */
    fun aheadMask(square: Square): Bitboard

    /** Where a friendly pawn could still come to the defence of a pawn of this side on [square]. */
    fun supportMask(square: Square): Bitboard
}

@JvmInline
value class WhiteSide(val position: Position) : Side {
    override inline val color: Color
        inline get() = Color.WHITE

    override inline val kingSquare
        inline get() = position.whiteKingSquare

    override inline val pieces
        inline get() = position.white

    override inline val pawns
        inline get() = position.whitePawns

    override inline val knights
        inline get() = position.whiteKnights

    override inline val bishops
        inline get() = position.whiteBishops

    override inline val rooks
        inline get() = position.whiteRooks

    override inline val queens
        inline get() = position.whiteQueens

    override inline val king
        inline get() = position.whiteKing

    override inline val bishopsAndQueens: Bitboard
        inline get() = position.whiteBishopsAndQueens

    override inline val rooksAndQueens: Bitboard
        inline get() = position.whiteRooksAndQueens

    override inline val sliders: Bitboard
        inline get() = position.whiteSliders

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
            if (position.enPassantSquare != Square.NONE) position.enPassantSquare.blackPawnForward else Square.NONE

    override inline val enPassantTargetBit: Bitboard
        get() =
            if (position.enPassantSquare != Square.NONE) position.enPassantSquare.blackPawnForward.toBitboard()
            else Bitboard()

    override inline val kingStartingSquare: Square
        inline get() = position.whiteKingStartingSquare

    override inline val kingSideRookSquare: Square
        inline get() = position.whiteKingSideRookSquare

    override inline val queenSideRookSquare: Square
        inline get() = position.whiteQueenSideRookSquare

    override val castleQueenSideOccupied: Bitboard
        inline get() = position.whiteCastleQueenSideOccupied

    override inline val castleQueenSideAttacked: Bitboard
        inline get() = position.whiteCastleQueenSideAttacked

    override inline val castleKingSideOccupied: Bitboard
        inline get() = position.whiteCastleKingSideOccupied

    override inline val castleKingSideAttacked: Bitboard
        inline get() = position.whiteCastleKingSideAttacked

    override inline val castleKingSideDestination: Square
        inline get() = Board.whiteCastleKingSideKingDestination

    override inline val castleQueenSideDestination: Square
        inline get() = Board.whiteCastleQueenSideKingDestination

    override inline val castleKingSideRookDestination: Square
        inline get() = Board.whiteCastleKingSideRookDestination

    override inline val castleQueenSideRookDestination: Square
        inline get() = Board.whiteCastleQueenSideRookDestination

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

    // Both pieces are lifted before either is set down: in Chess960 the king may be going where the
    // rook stands, or the rook where the king stood, and a piece set down on an occupied square
    // would be lost.
    override fun castleKingSide() {
        position.removePiece(Piece.WHITE_KING, kingStartingSquare)
        position.removePiece(Piece.WHITE_ROOK, kingSideRookSquare)
        position.placePiece(Piece.WHITE_KING, Board.whiteCastleKingSideKingDestination)
        position.placePiece(Piece.WHITE_ROOK, Board.whiteCastleKingSideRookDestination)
    }

    override fun castleQueenSide() {
        position.removePiece(Piece.WHITE_KING, kingStartingSquare)
        position.removePiece(Piece.WHITE_ROOK, queenSideRookSquare)
        position.placePiece(Piece.WHITE_KING, Board.whiteCastleQueenSideKingDestination)
        position.placePiece(Piece.WHITE_ROOK, Board.whiteCastleQueenSideRookDestination)
    }

    override fun reverseCastleKingSide() {
        position.removePiece(Piece.WHITE_KING, Board.whiteCastleKingSideKingDestination)
        position.removePiece(Piece.WHITE_ROOK, Board.whiteCastleKingSideRookDestination)
        position.placePiece(Piece.WHITE_KING, kingStartingSquare)
        position.placePiece(Piece.WHITE_ROOK, kingSideRookSquare)
    }

    override fun reverseCastleQueenSide() {
        position.removePiece(Piece.WHITE_KING, Board.whiteCastleQueenSideKingDestination)
        position.removePiece(Piece.WHITE_ROOK, Board.whiteCastleQueenSideRookDestination)
        position.placePiece(Piece.WHITE_KING, kingStartingSquare)
        position.placePiece(Piece.WHITE_ROOK, queenSideRookSquare)
    }

    // Read through the packed state rather than the castlingAbilities property: subclasses override
    // that property to hook writes, which makes the call site polymorphic and stops it inlining on
    // this move generation hot path.
    override inline fun canCastleKingSide(): Boolean =
        position.castlingAbilities.contains(CastlingAbility.WHITE_KING_SIDE)

    override inline fun canCastleQueenSide(): Boolean =
        position.castlingAbilities.contains(CastlingAbility.WHITE_QUEEN_SIDE)

    override inline fun removeCastlingRights() {
        position.castlingAbilities -= CastlingAbilities.WHITE
    }

    override inline fun removeKingSideCastlingRights() {
        position.castlingAbilities -= CastlingAbility.WHITE_KING_SIDE
    }

    override inline fun removeQueenSideCastlingRights() {
        position.castlingAbilities -= CastlingAbility.WHITE_QUEEN_SIDE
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

    override inline fun pawnAttacks(square: Square): Bitboard = square.whitePawnAttacks()

    override inline fun pawnAdvance(square: Square): Int = square.rank.index

    override inline fun passedMask(square: Square): Bitboard = square.whitePassedMask()

    override inline fun aheadMask(square: Square): Bitboard = square.whiteAheadMask()

    override inline fun supportMask(square: Square): Bitboard = square.whiteSupportMask()
}

@JvmInline
value class BlackSide(val position: Position) : Side {
    override inline val color: Color
        inline get() = Color.BLACK

    override inline val kingSquare
        inline get() = position.blackKingSquare

    override inline val pieces
        inline get() = position.black

    override inline val pawns
        inline get() = position.blackPawns

    override inline val knights
        inline get() = position.blackKnights

    override inline val bishops
        inline get() = position.blackBishops

    override inline val rooks
        inline get() = position.blackRooks

    override inline val queens
        inline get() = position.blackQueens

    override inline val king
        inline get() = position.blackKing

    override inline val bishopsAndQueens: Bitboard
        inline get() = position.blackBishopsAndQueens

    override inline val rooksAndQueens: Bitboard
        inline get() = position.blackRooksAndQueens

    override inline val sliders: Bitboard
        inline get() = position.blackSliders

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
            if (position.enPassantSquare != Square.NONE) position.enPassantSquare.whitePawnForward else Square.NONE

    override inline val enPassantTargetBit: Bitboard
        get() =
            if (position.enPassantSquare != Square.NONE) position.enPassantSquare.whitePawnForward.toBitboard()
            else Bitboard()

    override inline val kingStartingSquare: Square
        inline get() = position.blackKingStartingSquare

    override inline val kingSideRookSquare: Square
        inline get() = position.blackKingSideRookSquare

    override inline val queenSideRookSquare: Square
        inline get() = position.blackQueenSideRookSquare

    override val castleQueenSideOccupied: Bitboard
        inline get() = position.blackCastleQueenSideOccupied

    override inline val castleQueenSideAttacked: Bitboard
        inline get() = position.blackCastleQueenSideAttacked

    override inline val castleKingSideOccupied: Bitboard
        inline get() = position.blackCastleKingSideOccupied

    override inline val castleKingSideAttacked: Bitboard
        inline get() = position.blackCastleKingSideAttacked

    override inline val castleKingSideDestination: Square
        inline get() = Board.blackCastleKingSideKingDestination

    override inline val castleQueenSideDestination: Square
        inline get() = Board.blackCastleQueenSideKingDestination

    override inline val castleKingSideRookDestination: Square
        inline get() = Board.blackCastleKingSideRookDestination

    override inline val castleQueenSideRookDestination: Square
        inline get() = Board.blackCastleQueenSideRookDestination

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

    // Lifted before set down, as for white: see there.
    override fun castleKingSide() {
        position.removePiece(Piece.BLACK_KING, kingStartingSquare)
        position.removePiece(Piece.BLACK_ROOK, kingSideRookSquare)
        position.placePiece(Piece.BLACK_KING, Board.blackCastleKingSideKingDestination)
        position.placePiece(Piece.BLACK_ROOK, Board.blackCastleKingSideRookDestination)
    }

    override fun castleQueenSide() {
        position.removePiece(Piece.BLACK_KING, kingStartingSquare)
        position.removePiece(Piece.BLACK_ROOK, queenSideRookSquare)
        position.placePiece(Piece.BLACK_KING, Board.blackCastleQueenSideKingDestination)
        position.placePiece(Piece.BLACK_ROOK, Board.blackCastleQueenSideRookDestination)
    }

    override fun reverseCastleKingSide() {
        position.removePiece(Piece.BLACK_KING, Board.blackCastleKingSideKingDestination)
        position.removePiece(Piece.BLACK_ROOK, Board.blackCastleKingSideRookDestination)
        position.placePiece(Piece.BLACK_KING, kingStartingSquare)
        position.placePiece(Piece.BLACK_ROOK, kingSideRookSquare)
    }

    override fun reverseCastleQueenSide() {
        position.removePiece(Piece.BLACK_KING, Board.blackCastleQueenSideKingDestination)
        position.removePiece(Piece.BLACK_ROOK, Board.blackCastleQueenSideRookDestination)
        position.placePiece(Piece.BLACK_KING, kingStartingSquare)
        position.placePiece(Piece.BLACK_ROOK, queenSideRookSquare)
    }

    override inline fun canCastleKingSide(): Boolean =
        position.castlingAbilities.contains(CastlingAbility.BLACK_KING_SIDE)

    override inline fun canCastleQueenSide(): Boolean =
        position.castlingAbilities.contains(CastlingAbility.BLACK_QUEEN_SIDE)

    override inline fun removeCastlingRights() {
        position.castlingAbilities -= CastlingAbilities.BLACK
    }

    override inline fun removeKingSideCastlingRights() {
        position.castlingAbilities -= CastlingAbility.BLACK_KING_SIDE
    }

    override inline fun removeQueenSideCastlingRights() {
        position.castlingAbilities -= CastlingAbility.BLACK_QUEEN_SIDE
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

    override inline fun pawnAttacks(square: Square): Bitboard = square.blackPawnAttacks()

    override inline fun pawnAdvance(square: Square): Int = 7 - square.rank.index

    override inline fun passedMask(square: Square): Bitboard = square.blackPassedMask()

    override inline fun aheadMask(square: Square): Bitboard = square.blackAheadMask()

    override inline fun supportMask(square: Square): Bitboard = square.blackSupportMask()
}
