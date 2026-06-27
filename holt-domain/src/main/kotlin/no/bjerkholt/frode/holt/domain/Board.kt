/*
                                * This file is part of Holt, an UCI chess engine written in Kotlin.
                                *
                                * Copyright (c) 2026-2026. Frode Bjerkholt <frode.bjerkholt@gmail.com>.
                                *
                                * This program is free software: you can redistribute it and/or modify
                                * it under the terms of the GNU General Public License as published by
                                * the Free Software Foundation, either version 3 of the License, or
                                * (at your option) any later version.
                                *
                                * This program is distributed in the hope that it will be useful,
                                * but WITHOUT ANY WARRANTY; without even the implied warranty of
                                * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
                                * GNU General Public License for more details.
                                *
                                * You should have received a copy of the GNU General Public License
                                * along with this program.  If not, see <https://www.gnu.org/licenses/>.
                                */
package no.bjerkholt.frode.holt.domain

interface Board {

    var whiteKingStartingSquare: Square
    var blackKingStartingSquare: Square
    var whiteKingSideRookSquare: Square
    var blackKingSideRookSquare: Square
    var whiteQueenSideRookSquare: Square
    var blackQueenSideRookSquare: Square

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

    fun getPiece(square: Square): Piece?

    fun placePiece(piece: Piece, square: Square)

    fun removePiece(piece: Piece, square: Square)
}

inline operator fun Board.get(square: Square): Piece? = getPiece(square)

inline operator fun Board.set(square: Square, piece: Piece) = placePiece(piece, square)

inline fun Board.movePiece(from: Square, to: Square) {
    val movedPiece = getPiece(from) ?: throw IllegalArgumentException("No piece at from square!")
    removePiece(movedPiece, from)
    placePiece(movedPiece, to)
}

open class DefaultBoard(
    override var whiteKingStartingSquare: Square = Square.E1,
    override var blackKingStartingSquare: Square = Square.E8,
    override var whiteKingSideRookSquare: Square = Square.H1,
    override var blackKingSideRookSquare: Square = Square.H8,
    override var whiteQueenSideRookSquare: Square = Square.A1,
    override var blackQueenSideRookSquare: Square = Square.A8,
) : Board {

    override var white: Bitboard = Bitboard()
    override var black: Bitboard = Bitboard()
    val pieceTypes: Array<Bitboard> = Array(6) { Bitboard() }

    override val whiteKingSquare: Square
        get() = (white and king).toBit().square

    override val blackKingSquare: Square
        get() = (black and king).toBit().square

    override val pawns: Bitboard
        get() = pieceTypes[0]

    override val knights: Bitboard
        get() = pieceTypes[1]

    override val bishops: Bitboard
        get() = pieceTypes[2]

    override val rooks: Bitboard
        get() = pieceTypes[3]

    override val queens: Bitboard
        get() = pieceTypes[4]

    override val king: Bitboard
        get() = pieceTypes[5]

    override fun getPiece(square: Square): Piece? {
        val bit = square.bit
        return getPieceType(bit)?.let {
            return if (white contains bit) it.white else it.black
        }
    }

    private fun getPieceType(bit: Bit): PieceType? {
        if (pieceTypes[0] contains bit) {
            return PieceType.PAWN
        }
        if (pieceTypes[1] contains bit) {
            return PieceType.KNIGHT
        }
        if (pieceTypes[2] contains bit) {
            return PieceType.BISHOP
        }
        if (pieceTypes[3] contains bit) {
            return PieceType.ROOK
        }
        if (pieceTypes[4] contains bit) {
            return PieceType.QUEEN
        }
        if (pieceTypes[5] contains bit) {
            return PieceType.KING
        }

        return null
    }

    override fun placePiece(piece: Piece, square: Square) {
        val bit = square.bit
        if (piece.isWhite) {
            white = white or bit
        } else {
            black = black or bit
        }
        val pieceTypeIndex = piece.type.ordinal
        pieceTypes[pieceTypeIndex] = pieceTypes[pieceTypeIndex] or bit
    }

    override fun removePiece(piece: Piece, square: Square) {
        val mask = square.bit.inv()
        if (piece.isWhite) {
            white = white and mask
        } else {
            black = black and mask
        }
        val pieceTypeIndex = piece.type.ordinal
        pieceTypes[pieceTypeIndex] = pieceTypes[pieceTypeIndex] and mask
    }
}

// open class DefaultBoard2 : Board {
//
//    override var white: Bitboard = Bitboard()
//    override var black: Bitboard = Bitboard()
//    override var whiteKingSquare: Square? = null
//    override var blackKingSquare: Square? = null
//    private val squares: Array<Piece?> = Array(64) { null }
//
//    override fun getPiece(square: Square): Piece? = squares[square.ordinal]
//
//    override fun placePiece(
//        piece: Piece,
//        square: Square
//    ) {
//        if (piece.color == Color.WHITE) {
//            white = white or square.bit
//            if (piece == Piece.WHITE_KING) {
//                whiteKingSquare = square
//            }
//        } else {
//            black = black or square.bit
//            if (piece == Piece.BLACK_KING) {
//                blackKingSquare = square
//            }
//        }
//
//        squares[square.ordinal] = piece
//    }
//
//    override fun removePiece(piece: Piece, square: Square) {
//        if (piece.color == Color.WHITE) {
//            white = white and square.bit.inv()
//            if (piece == Piece.WHITE_KING) {
//                whiteKingSquare = null
//            }
//        } else {
//            black = black and square.bit.inv()
//            if (piece == Piece.BLACK_KING) {
//                blackKingSquare = null
//            }
//        }
//
//        squares[square.ordinal] = null
//    }
//
//    override fun equals(other: Any?): Boolean {
//        if (this === other) return true
//        if (other !is DefaultBoard) return false
//
//        if (!squares.contentEquals(other.squares)) return false
//
//        return true
//    }
//
//    override fun hashCode(): Int {
//        return squares.contentHashCode()
//    }
// }
