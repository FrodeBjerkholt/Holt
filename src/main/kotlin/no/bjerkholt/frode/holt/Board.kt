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
        whiteQueenSideRookSquare.right()!!
            .traceUntilBlockerInclusive(Square::right, whiteKingStartingSquare.toBitboard())
    override val blackCastleQueenSideAttacked: Bitboard =
        blackQueenSideRookSquare.right()!!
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

open class DefaultBoard2(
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
        whiteQueenSideRookSquare.right()!!
            .traceUntilBlockerInclusive(Square::right, whiteKingStartingSquare.toBitboard())
    override val blackCastleQueenSideAttacked: Bitboard =
        blackQueenSideRookSquare.right()!!
            .traceUntilBlockerInclusive(Square::right, blackKingStartingSquare.toBitboard())
    override val whiteCastleKingSideOccupied: Bitboard =
        whiteKingStartingSquare.traceUntilBlockerExclusive(Square::right, whiteKingSideRookSquare.toBitboard())
    override val blackCastleKingSideOccupied: Bitboard =
        blackKingStartingSquare.traceUntilBlockerExclusive(Square::right, blackKingSideRookSquare.toBitboard())
    override val whiteCastleKingSideAttacked: Bitboard =
        whiteKingSideRookSquare.traceUntilBlockerInclusive(Square::left, whiteKingStartingSquare.toBitboard())
    override val blackCastleKingSideAttacked: Bitboard =
        blackKingSideRookSquare.traceUntilBlockerInclusive(Square::left, blackKingStartingSquare.toBitboard())

    val colors: BitboardArray = BitboardArray(2)
    val bitboards: BitboardArray = BitboardArray(12)
    val pieces: PieceArray = PieceArray(64) { Piece.NONE }

    final override val white: Bitboard
        inline get() = colors[1]
    final override val black: Bitboard
        inline get() = colors[0]

    final override val whiteKingSquare: Square
        inline get() = whiteKing.square

    final override val blackKingSquare: Square
        inline get() = blackKing.square

    final override val pawns: Bitboard
        inline get() = whitePawns or blackPawns
    final override val knights: Bitboard
        inline get() = whiteKnights or blackKnights
    final override val bishops: Bitboard
        inline get() = whiteBishops or blackBishops
    final override val rooks: Bitboard
        inline get() = whiteRooks or blackRooks
    final override val queens: Bitboard
        inline get() = whiteQueens or blackQueens
    final override val king: Bitboard
        inline get() = whiteKing or blackKing

    final override val whitePawns: Bitboard
        inline get() = bitboards[1]

    final override val whiteKnights: Bitboard
        inline get() = bitboards[3]

    final override val whiteBishops: Bitboard
        inline get() = bitboards[5]

    final override val whiteRooks: Bitboard
        inline get() = bitboards[7]

    final override val whiteQueens: Bitboard
        inline get() = bitboards[9]

    final override val whiteKing: Bitboard
        inline get() = bitboards[11]

    final override val blackPawns: Bitboard
        inline get() = bitboards[0]

    final override val blackKnights: Bitboard
        inline get() = bitboards[2]

    final override val blackBishops: Bitboard
        inline get() = bitboards[4]

    final override val blackRooks: Bitboard
        inline get() = bitboards[6]

    final override val blackQueens: Bitboard
        inline get() = bitboards[8]

    final override val blackKing: Bitboard
        inline get() = bitboards[10]

    override fun getPiece(square: Square): Piece {
        return pieces[square.index]
    }

    override fun placePiece(piece: Piece, square: Square) {
        val bitboard = square.toBitboard()
        val color = piece.color
        colors[color.index] = colors[color.index] or bitboard
        bitboards[piece.index] = bitboards[piece.index] or bitboard
        pieces[square.index] = piece
    }

    override fun removePiece(piece: Piece, square: Square) {
        val mask = square.toBitboard().inv()
        val color = piece.color
        colors[color.index] = colors[color.index] and mask
        bitboards[piece.index] = bitboards[piece.index] and mask
        pieces[square.index] = Piece.NONE
    }
}
