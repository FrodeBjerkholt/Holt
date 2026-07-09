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

import no.bjerkholt.frode.holt.Bitboard.Companion.notLeftFile
import no.bjerkholt.frode.holt.Bitboard.Companion.notRightFile
import no.bjerkholt.frode.holt.piece.*

val NO_CHECK = Bitboard(0xFFFFFFFFFFFFFFFFUL.toLong())
val DOUBLE_CHECK = Bitboard()

interface Board {

    val whiteKingStartingSquare: Square
    val blackKingStartingSquare: Square
    val whiteKingSideRookSquare: Square
    val blackKingSideRookSquare: Square
    val whiteQueenSideRookSquare: Square
    val blackQueenSideRookSquare: Square

    val whiteCastleQueenSideOccupied: Bitboard
    val blackCastleQueenSideOccupied: Bitboard
    val whiteCastleQueenSideAttacked: Bitboard
    val blackCastleQueenSideAttacked: Bitboard
    val whiteCastleKingSideOccupied: Bitboard
    val blackCastleKingSideOccupied: Bitboard
    val whiteCastleKingSideAttacked: Bitboard
    val blackCastleKingSideAttacked: Bitboard

    val white: Bitboard
    val black: Bitboard

    val whiteKingSquare: Square
    val blackKingSquare: Square

    val pawns: Bitboard
    val knights: Bitboard
    val bishops: Bitboard
    val rooks: Bitboard
    val queens: Bitboard
    val king: Bitboard

    val occupied: Bitboard
        get() = white or black

    val whitePawns: Bitboard
        get() = white and pawns

    val whiteKnights: Bitboard
        get() = white and knights

    val whiteBishops: Bitboard
        get() = white and bishops

    val whiteRooks: Bitboard
        get() = white and rooks

    val whiteQueens: Bitboard
        get() = white and queens

    val whiteKing: Bitboard
        get() = white and king

    val blackPawns: Bitboard
        get() = black and pawns

    val blackKnights: Bitboard
        get() = black and knights

    val blackBishops: Bitboard
        get() = black and bishops

    val blackRooks: Bitboard
        get() = black and rooks

    val blackQueens: Bitboard
        get() = black and queens

    val blackKing: Bitboard
        get() = black and king

    fun getPiece(square: Square): Piece

    fun placePiece(piece: Piece, square: Square)

    fun removePiece(piece: Piece, square: Square)

    val whiteChecks: Bitboard
        get() = calculateChecks(white, black) { it.up() }

    val blackChecks: Bitboard
        get() = calculateChecks(black, white) { it.down() }

    private inline fun calculateChecks(
        own: Bitboard,
        enemy: Bitboard,
        ownPawnForward: (Bitboard) -> Bitboard,
    ): Bitboard {
        val ownKingSquare = (king and own).square
        val knightCheck = knights and enemy and ownKingSquare.knightMoves()

        val checks =
            if (knightCheck.isNotEmpty()) {
                knightCheck
            } else {
                val kingBitboard = ownKingSquare.toBitboard()
                val enemyPawns = pawns and enemy
                val kingForward = ownPawnForward.invoke(kingBitboard)

                if ((enemyPawns and notLeftFile and kingForward.left()).isNotEmpty()) {
                    kingForward.left()
                } else if ((enemyPawns and notRightFile and kingForward.right()).isNotEmpty()) {
                    kingForward.right()
                } else {
                    NO_CHECK
                }
            }

        val enemyRooksAndQueens = (rooks or queens) and enemy
        val enemyBishopsAndQueens = (bishops or queens) and enemy

        val enemySlidersOnKingsPath =
            (ownKingSquare.rookMoves() and enemyRooksAndQueens) or
                (ownKingSquare.bishopMoves() and enemyBishopsAndQueens)

        if (enemySlidersOnKingsPath.isNotEmpty()) {
            val enemySliderCaptures =
                ((ownKingSquare.rookAttacks(occupied) and enemyRooksAndQueens) or
                    (ownKingSquare.bishopAttacks(occupied) and enemyBishopsAndQueens))

            if (enemySliderCaptures.isNotEmpty()) {
                if (checks != NO_CHECK) return DOUBLE_CHECK
                val first = enemySliderCaptures.first()
                return if (first == enemySliderCaptures) ownKingSquare.pinBetween(first) else DOUBLE_CHECK
            }
        }

        return checks
    }

    companion object {

        val whiteCastleKingSideKingDestination = Square.g1
        val blackCastleKingSideKingDestination = Square.g8
        val whiteCastleKingSideRookDestination = Square.f1
        val blackCastleKingSideRookDestination = Square.f8
        val whiteCastleQueenSideKingDestination = Square.c1
        val blackCastleQueenSideKingDestination = Square.c8
        val whiteCastleQueenSideRookDestination = Square.d1
        val blackCastleQueenSideRookDestination = Square.d8
    }
}

inline operator fun Board.get(square: Square): Piece = getPiece(square)

inline operator fun Board.set(square: Square, piece: Piece) = placePiece(piece, square)

inline fun Board.movePiece(from: Square, to: Square) {
    val movedPiece = getPiece(from)
    removePiece(movedPiece, from)
    placePiece(movedPiece, to)
}

open class DefaultBoard(
    override val whiteKingStartingSquare: Square = Square.e1,
    override val blackKingStartingSquare: Square = Square.e8,
    override val whiteKingSideRookSquare: Square = Square.h1,
    override val blackKingSideRookSquare: Square = Square.h8,
    override val whiteQueenSideRookSquare: Square = Square.a1,
    override val blackQueenSideRookSquare: Square = Square.a8,
) : Board {

    override val whiteCastleQueenSideOccupied: Bitboard =
        whiteQueenSideRookSquare.traceUntilBlockerExclusive(Square::right, whiteKingStartingSquare.toBitboard())
    override val blackCastleQueenSideOccupied: Bitboard =
        blackQueenSideRookSquare.traceUntilBlockerExclusive(Square::right, blackKingStartingSquare.toBitboard())
    override val whiteCastleQueenSideAttacked: Bitboard =
        whiteQueenSideRookSquare
            .right()
            .traceUntilBlockerInclusive(Square::right, whiteKingStartingSquare.toBitboard())
    override val blackCastleQueenSideAttacked: Bitboard =
        blackQueenSideRookSquare
            .right()
            .traceUntilBlockerInclusive(Square::right, blackKingStartingSquare.toBitboard())
    override val whiteCastleKingSideOccupied: Bitboard =
        whiteKingStartingSquare.traceUntilBlockerExclusive(Square::right, whiteKingSideRookSquare.toBitboard())
    override val blackCastleKingSideOccupied: Bitboard =
        blackKingStartingSquare.traceUntilBlockerExclusive(Square::right, blackKingSideRookSquare.toBitboard())
    override val whiteCastleKingSideAttacked: Bitboard =
        whiteKingSideRookSquare.traceUntilBlockerInclusive(Square::left, whiteKingStartingSquare.toBitboard())
    override val blackCastleKingSideAttacked: Bitboard =
        blackKingSideRookSquare.traceUntilBlockerInclusive(Square::left, blackKingStartingSquare.toBitboard())

    override var white: Bitboard = Bitboard()
    override var black: Bitboard = Bitboard()
    val pieceTypes: BitboardArray = BitboardArray(6)
    val pieces: PieceArray = PieceArray(64) { Piece.NONE }

    final override val whiteKingSquare: Square
        inline get() = (white and king).square

    final override val blackKingSquare: Square
        inline get() = (black and king).square

    final override val pawns: Bitboard
        inline get() = pieceTypes[0]

    final override val knights: Bitboard
        inline get() = pieceTypes[1]

    final override val bishops: Bitboard
        inline get() = pieceTypes[2]

    final override val rooks: Bitboard
        inline get() = pieceTypes[3]

    final override val queens: Bitboard
        inline get() = pieceTypes[4]

    final override val king: Bitboard
        inline get() = pieceTypes[5]

    override fun getPiece(square: Square): Piece {
        return pieces[square.index]
    }

    override fun placePiece(piece: Piece, square: Square) {
        val bitboard = square.toBitboard()
        if (piece.isWhite) {
            white = white or bitboard
        } else {
            black = black or bitboard
        }
        val pieceTypeIndex = piece.type.index
        pieceTypes[pieceTypeIndex] = pieceTypes[pieceTypeIndex] or bitboard
        pieces[square.index] = piece
    }

    override fun removePiece(piece: Piece, square: Square) {
        val mask = square.toBitboard().inv()
        if (piece.isWhite) {
            white = white and mask
        } else {
            black = black and mask
        }
        val pieceTypeIndex = piece.type.index
        pieceTypes[pieceTypeIndex] = pieceTypes[pieceTypeIndex] and mask
        pieces[square.index] = Piece.NONE
    }
}
