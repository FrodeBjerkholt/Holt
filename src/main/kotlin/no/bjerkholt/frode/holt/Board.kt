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

import no.bjerkholt.frode.holt.piece.*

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

    val pawns: Bitboard
    val knights: Bitboard
    val bishops: Bitboard
    val rooks: Bitboard
    val queens: Bitboard
    val king: Bitboard

    val whitePawns: Bitboard
    val whiteKnights: Bitboard
    val whiteBishops: Bitboard
    val whiteRooks: Bitboard
    val whiteQueens: Bitboard
    val whiteKing: Bitboard
    val blackPawns: Bitboard
    val blackKnights: Bitboard
    val blackBishops: Bitboard
    val blackRooks: Bitboard
    val blackQueens: Bitboard
    val blackKing: Bitboard

    // Calculated
    val occupied: Bitboard
    val empty: Bitboard
    val whiteKingSquare: Square
    val blackKingSquare: Square
    val bishopsAndQueens: Bitboard
    val whiteBishopsAndQueens: Bitboard
    val blackBishopsAndQueens: Bitboard
    val rooksAndQueens: Bitboard
    val whiteRooksAndQueens: Bitboard
    val blackRooksAndQueens: Bitboard
    val whiteSliders: Bitboard
    val blackSliders: Bitboard

    /**
     * The piece square tables and the phase, summed over the board and kept up to date as it changes.
     *
     * A board maintains this for the same reason it maintains a Zobrist key: both are sums over the pieces, and both
     * are wanted far more often than the board changes. See [PieceSquares].
     */
    val pieceSquares: PieceSquares

    /** A key for the pawns alone, kept up to date the same way and for the same kind of reason. See [PawnKey]. */
    val pawnKey: Long

    fun getPiece(square: Square): Piece

    fun placePiece(piece: Piece, square: Square)

    fun removePiece(piece: Piece, square: Square)

    fun attackersTo(square: Square, occupied: Bitboard): Bitboard

    fun afterSetup()

    fun calculate()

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

open class DefaultBoard : Board {

    override var whiteKingStartingSquare: Square = Square.NONE
    override var blackKingStartingSquare: Square = Square.NONE
    override var whiteKingSideRookSquare: Square = Square.NONE
    override var blackKingSideRookSquare: Square = Square.NONE
    override var whiteQueenSideRookSquare: Square = Square.NONE
    override var blackQueenSideRookSquare: Square = Square.NONE

    override var whiteCastleQueenSideOccupied: Bitboard = Bitboard()
    override var blackCastleQueenSideOccupied: Bitboard = Bitboard()
    override var whiteCastleQueenSideAttacked: Bitboard = Bitboard()
    override var blackCastleQueenSideAttacked: Bitboard = Bitboard()
    override var whiteCastleKingSideOccupied: Bitboard = Bitboard()
    override var blackCastleKingSideOccupied: Bitboard = Bitboard()
    override var whiteCastleKingSideAttacked: Bitboard = Bitboard()
    override var blackCastleKingSideAttacked: Bitboard = Bitboard()

    val colors: BitboardArray = BitboardArray(2)
    val pieceBoards: BitboardArray = BitboardArray(12)
    val pieces: PieceArray = PieceArray(64) { Piece.NONE }

    final override val pieceSquares: PieceSquares = PieceSquares()

    /**
     * The running sums of an evaluation network, for a board that has been given one to keep. They are sums over the
     * pieces like the rest, only wider, and are told of every piece that comes and goes. See [Accumulator].
     */
    var accumulator: Accumulator? = null

    final override var pawnKey: Long = 0L
        private set

    final override val white: Bitboard
        inline get() = colors[1]

    final override val black: Bitboard
        inline get() = colors[0]

    final override val pawns: Bitboard
        inline get() = pieceBoards[0] or pieceBoards[1]

    final override val knights: Bitboard
        inline get() = pieceBoards[2] or pieceBoards[3]

    final override val bishops: Bitboard
        inline get() = pieceBoards[4] or pieceBoards[5]

    final override val rooks: Bitboard
        inline get() = pieceBoards[6] or pieceBoards[7]

    final override val queens: Bitboard
        inline get() = pieceBoards[8] or pieceBoards[9]

    final override val king: Bitboard
        inline get() = pieceBoards[10] or pieceBoards[11]

    override val whitePawns: Bitboard
        get() = pieceBoards[1]

    override val whiteKnights: Bitboard
        get() = pieceBoards[3]

    override val whiteBishops: Bitboard
        get() = pieceBoards[5]

    override val whiteRooks: Bitboard
        get() = pieceBoards[7]

    override val whiteQueens: Bitboard
        get() = pieceBoards[9]

    override val whiteKing: Bitboard
        get() = pieceBoards[11]

    override val blackPawns: Bitboard
        get() = pieceBoards[0]

    override val blackKnights: Bitboard
        get() = pieceBoards[2]

    override val blackBishops: Bitboard
        get() = pieceBoards[4]

    override val blackRooks: Bitboard
        get() = pieceBoards[6]

    override val blackQueens: Bitboard
        get() = pieceBoards[8]

    override val blackKing: Bitboard
        get() = pieceBoards[10]

    // Calculated
    final override var occupied: Bitboard = Bitboard()
    final override var empty: Bitboard = Bitboard()
    final override var whiteKingSquare: Square = Square.NONE
    final override var blackKingSquare: Square = Square.NONE
    final override var bishopsAndQueens: Bitboard = Bitboard()
    final override var whiteBishopsAndQueens: Bitboard = Bitboard()
    final override var blackBishopsAndQueens: Bitboard = Bitboard()
    final override var rooksAndQueens: Bitboard = Bitboard()
    final override var whiteRooksAndQueens: Bitboard = Bitboard()
    final override var blackRooksAndQueens: Bitboard = Bitboard()
    final override var whiteSliders: Bitboard = Bitboard()
    final override var blackSliders: Bitboard = Bitboard()

    override fun getPiece(square: Square): Piece {
        return pieces[square.index]
    }

    override fun placePiece(piece: Piece, square: Square) {
        val bitboard = square.toBitboard()
        val colorIndex = piece.color.index
        colors[colorIndex] = colors[colorIndex] or bitboard
        val pieceIndex = piece.index
        pieceBoards[pieceIndex] = pieceBoards[pieceIndex] or bitboard
        pieces[square.index] = piece
        pieceSquares.add(piece, square)
        pawnKey = PawnKey.toggle(pawnKey, piece, square)
        accumulator?.add(piece, square)
    }

    override fun removePiece(piece: Piece, square: Square) {
        val mask = square.toBitboard().inv()
        val colorIndex = piece.color.index
        colors[colorIndex] = colors[colorIndex] and mask
        val pieceIndex = piece.index
        pieceBoards[pieceIndex] = pieceBoards[pieceIndex] and mask
        pieces[square.index] = Piece.NONE
        pieceSquares.remove(piece, square)
        pawnKey = PawnKey.toggle(pawnKey, piece, square)
        accumulator?.remove(piece, square)
    }

    /**
     * Every piece of either colour that attacks [square], as seen through [occupied].
     *
     * Taking the occupancy as a parameter is what makes this usable for static exchange evaluation: remove each attacker
     * from [occupied] as the exchange is played out and call again, and any slider lined up behind it is revealed.
     */
    override fun attackersTo(square: Square, occupied: Bitboard): Bitboard =
        ((square.whitePawnAttacks() and blackPawns) or
                (square.blackPawnAttacks() and whitePawns) or
                (square.knightMoves() and knights) or
                (square.bishopAttacks(occupied) and bishopsAndQueens) or
                (square.rookAttacks(occupied) and rooksAndQueens) or
                (square.kingMoves() and king)) and occupied

    override fun afterSetup() {
        // Added up from scratch here and carried along from here on. See PieceSquares.reset.
        pieceSquares.reset(this)
        accumulator?.refresh(this)

        whiteKingStartingSquare = whiteKing.square
        blackKingStartingSquare = blackKing.square
        // The corners, not wherever the rooks happen to be. These were read off the board whenever
        // a side had two rooks, taking the lowest square for the queen side and the highest for
        // the king side, which only holds while both are still at home. A side with one rook out
        // and one in the corner had its castling worked out against the wrong square: at best the
        // move went missing, at worst castling would have lifted the rook from the middle of the
        // board and set it down beside the king.
        whiteKingSideRookSquare = Square.h1
        blackKingSideRookSquare = Square.h8
        whiteQueenSideRookSquare = Square.a1
        blackQueenSideRookSquare = Square.a8

        whiteCastleQueenSideOccupied =
            whiteQueenSideRookSquare.traceUntilBlockerExclusive(Square::right, whiteKingStartingSquare.toBitboard())
        blackCastleQueenSideOccupied =
            blackQueenSideRookSquare.traceUntilBlockerExclusive(Square::right, blackKingStartingSquare.toBitboard())
        whiteCastleQueenSideAttacked =
            whiteQueenSideRookSquare
                .right()
                .traceUntilBlockerInclusive(Square::right, whiteKingStartingSquare.toBitboard())
        blackCastleQueenSideAttacked =
            blackQueenSideRookSquare
                .right()
                .traceUntilBlockerInclusive(Square::right, blackKingStartingSquare.toBitboard())
        whiteCastleKingSideOccupied =
            whiteKingStartingSquare.traceUntilBlockerExclusive(Square::right, whiteKingSideRookSquare.toBitboard())
        blackCastleKingSideOccupied =
            blackKingStartingSquare.traceUntilBlockerExclusive(Square::right, blackKingSideRookSquare.toBitboard())
        whiteCastleKingSideAttacked =
            whiteKingSideRookSquare.traceUntilBlockerInclusive(Square::left, whiteKingStartingSquare.toBitboard())
        blackCastleKingSideAttacked =
            blackKingSideRookSquare.traceUntilBlockerInclusive(Square::left, blackKingStartingSquare.toBitboard())
    }

    override fun calculate() {
        occupied = white or black
        empty = occupied.inv()
        whiteKingSquare = whiteKing.square
        blackKingSquare = blackKing.square
        bishopsAndQueens = bishops or queens
        whiteBishopsAndQueens = bishopsAndQueens and white
        blackBishopsAndQueens = bishopsAndQueens and black
        rooksAndQueens = rooks or queens
        whiteRooksAndQueens = rooksAndQueens and white
        blackRooksAndQueens = rooksAndQueens and black
        val sliders = bishopsAndQueens or rooksAndQueens
        whiteSliders = sliders and white
        blackSliders = sliders and black
    }
}
