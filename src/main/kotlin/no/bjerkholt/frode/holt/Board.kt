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
    val pieceTypes: BitboardArray = BitboardArray(6)
    val pieces: Array<Piece?> = Array(64) { null }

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

    override fun getPiece(square: Square): Piece? {
        return pieces[square.ordinal]
    }

    override fun placePiece(piece: Piece, square: Square) {
        val bitboard = square.bitboard
        if (piece.isWhite) {
            white = white or bitboard
        } else {
            black = black or bitboard
        }
        val pieceTypeIndex = piece.typeIndex
        pieceTypes[pieceTypeIndex] = pieceTypes[pieceTypeIndex] or bitboard
        pieces[square.ordinal] = piece
    }

    override fun removePiece(piece: Piece, square: Square) {
        val mask = square.bitboardInv
        if (piece.isWhite) {
            white = white and mask
        } else {
            black = black and mask
        }
        val pieceTypeIndex = piece.typeIndex
        pieceTypes[pieceTypeIndex] = pieceTypes[pieceTypeIndex] and mask
        pieces[square.ordinal] = null
    }
}
