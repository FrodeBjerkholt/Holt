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

package no.bjerkholt.frode.holt.core

import no.bjerkholt.frode.holt.core.piece.bishopAttacks
import no.bjerkholt.frode.holt.core.piece.blackPawnAttacks
import no.bjerkholt.frode.holt.core.piece.kingMoves
import no.bjerkholt.frode.holt.core.piece.knightMoves
import no.bjerkholt.frode.holt.core.piece.rookAttacks
import no.bjerkholt.frode.holt.core.piece.whitePawnAttacks
import no.bjerkholt.frode.holt.eval.Accumulator

interface Board {

    val whiteKingStartingSquare: Square
    val blackKingStartingSquare: Square
    val whiteKingSideRookSquare: Square
    val blackKingSideRookSquare: Square
    val whiteQueenSideRookSquare: Square
    val blackQueenSideRookSquare: Square

    /**
     * Tells the board which rooks castle, before [afterSetup] works out what castling needs. They are read from the
     * FEN with the castling rights, since in Chess960 the king and either rook may start anywhere on the back rank;
     * [Square.NONE] for a right the position does not have. See [FEN.fill].
     */
    fun setCastlingRooks(whiteKingSide: Square, whiteQueenSide: Square, blackKingSide: Square, blackQueenSide: Square)

    /**
     * The running sums of an evaluation network, for a board that has been given one to keep. They are sums over the
     * pieces like the rest, only wider, and are told of every piece that comes and goes. See [Accumulator].
     */
    var accumulator: Accumulator?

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

    // Worked out from the piece boards by calculate().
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

    val pawnKey: PawnKey

    val whiteNonPawnKey: NonPawnKey

    val blackNonPawnKey: NonPawnKey

    /** A key for the knights, bishops and kings of both colours. See [MinorKey]. */
    val minorKey: MinorKey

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

    override fun setCastlingRooks(
        whiteKingSide: Square,
        whiteQueenSide: Square,
        blackKingSide: Square,
        blackQueenSide: Square,
    ) {
        whiteKingSideRookSquare = whiteKingSide
        whiteQueenSideRookSquare = whiteQueenSide
        blackKingSideRookSquare = blackKingSide
        blackQueenSideRookSquare = blackQueenSide
    }

    val colors: BitboardArray = BitboardArray(2)
    val pieceBoards: BitboardArray = BitboardArray(12)
    val pieces: PieceArray = PieceArray(64) { Piece.NONE }

    final override var accumulator: Accumulator? = null

    final override var pawnKey = PawnKey()
        private set

    final override var whiteNonPawnKey = NonPawnKey()
        private set

    final override var blackNonPawnKey = NonPawnKey()
        private set

    final override var minorKey = MinorKey()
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

    // Worked out from the piece boards by calculate().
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
        pawnKey = pawnKey.toggle(piece, square)
        toggleNonPawnKey(piece, square)
        minorKey = minorKey.toggle(piece, square)
        accumulator?.add(piece, square)
    }

    override fun removePiece(piece: Piece, square: Square) {
        val mask = square.toBitboard().inv()
        val colorIndex = piece.color.index
        colors[colorIndex] = colors[colorIndex] and mask
        val pieceIndex = piece.index
        pieceBoards[pieceIndex] = pieceBoards[pieceIndex] and mask
        pieces[square.index] = Piece.NONE
        pawnKey = pawnKey.toggle(piece, square)
        toggleNonPawnKey(piece, square)
        minorKey = minorKey.toggle(piece, square)
        accumulator?.remove(piece, square)
    }

    /**
     * [placePiece] for taking a move back: the keys are left alone, since [restoreKeys] puts them back whole, and sums
     * kept by ply are not told, since they go back a ply instead.
     */
    internal fun putPiece(piece: Piece, square: Square) {
        val bitboard = square.toBitboard()
        val colorIndex = piece.color.index
        colors[colorIndex] = colors[colorIndex] or bitboard
        val pieceIndex = piece.index
        pieceBoards[pieceIndex] = pieceBoards[pieceIndex] or bitboard
        pieces[square.index] = piece
        val accumulator = accumulator
        if (accumulator != null && !accumulator.stacked) accumulator.add(piece, square)
    }

    /** [removePiece] for taking a move back, as [putPiece] is [placePiece]. */
    internal fun liftPiece(piece: Piece, square: Square) {
        val mask = square.toBitboard().inv()
        val colorIndex = piece.color.index
        colors[colorIndex] = colors[colorIndex] and mask
        val pieceIndex = piece.index
        pieceBoards[pieceIndex] = pieceBoards[pieceIndex] and mask
        pieces[square.index] = Piece.NONE
        val accumulator = accumulator
        if (accumulator != null && !accumulator.stacked) accumulator.remove(piece, square)
    }

    internal fun restoreKeys(pawn: Long, whiteNonPawn: Long, blackNonPawn: Long, minor: Long) {
        pawnKey = PawnKey(pawn)
        whiteNonPawnKey = NonPawnKey(whiteNonPawn)
        blackNonPawnKey = NonPawnKey(blackNonPawn)
        minorKey = MinorKey(minor)
    }

    /** A piece that is not a pawn comes in or goes out of its colour's key; a pawn leaves both alone. */
    private fun toggleNonPawnKey(piece: Piece, square: Square) {
        if (piece.color == Color.WHITE) whiteNonPawnKey = whiteNonPawnKey.toggle(piece, square)
        else blackNonPawnKey = blackNonPawnKey.toggle(piece, square)
    }

    /**
     * Every piece of either colour that attacks [square], as seen through [occupied].
     *
     * Taking the occupancy as a parameter is what makes this usable for static exchange evaluation: remove each
     * attacker from [occupied] as the exchange is played out and call again, and any slider lined up behind it is
     * revealed.
     */
    override fun attackersTo(square: Square, occupied: Bitboard): Bitboard =
        ((square.whitePawnAttacks() and blackPawns) or
            (square.blackPawnAttacks() and whitePawns) or
            (square.knightMoves() and knights) or
            (square.bishopAttacks(occupied) and bishopsAndQueens) or
            (square.rookAttacks(occupied) and rooksAndQueens) or
            (square.kingMoves() and king)) and occupied

    override fun afterSetup() {
        // The sums are built from where the kings stand and, for a network kept apart by stage of
        // the game, from how many pieces there are, which calculate() works out: before it they are
        // those of whatever the board held before, and a position set up over another was summed
        // with the old kings' buckets and the old stage. The position calculates again afterwards,
        // which does no harm.
        calculate()
        accumulator?.refresh(this)

        whiteKingStartingSquare = whiteKing.square
        blackKingStartingSquare = blackKing.square

        // The rooks that castle were named with the castling rights, by setCastlingRooks, rather
        // than read off the board: a side with one rook out and one at home once had its castling
        // worked out against the wrong rook. In chess they are the corners; in Chess960 they and
        // the king may stand anywhere on the back rank, and the king still lands on g or c with
        // the rook beside it on f or d, so what has to be empty and what has to be safe follow
        // from the four squares rather than being the same squares every time.
        whiteCastleKingSideOccupied = castlingOccupied(whiteKingStartingSquare, whiteKingSideRookSquare)
        whiteCastleKingSideAttacked = castlingAttacked(whiteKingStartingSquare, whiteKingSideRookSquare)
        whiteCastleQueenSideOccupied = castlingOccupied(whiteKingStartingSquare, whiteQueenSideRookSquare)
        whiteCastleQueenSideAttacked = castlingAttacked(whiteKingStartingSquare, whiteQueenSideRookSquare)
        blackCastleKingSideOccupied = castlingOccupied(blackKingStartingSquare, blackKingSideRookSquare)
        blackCastleKingSideAttacked = castlingAttacked(blackKingStartingSquare, blackKingSideRookSquare)
        blackCastleQueenSideOccupied = castlingOccupied(blackKingStartingSquare, blackQueenSideRookSquare)
        blackCastleQueenSideAttacked = castlingAttacked(blackKingStartingSquare, blackQueenSideRookSquare)
    }

    private companion object {
        /**
         * The squares that must be empty for a king on [king] to castle with a rook on [rook]: every square either of
         * them passes over or lands on, the two of them themselves excepted, since in Chess960 the king may be going
         * where the rook stands. Nothing where there is no such rook, or no king.
         */
        fun castlingOccupied(king: Square, rook: Square): Bitboard {
            if (king == Square.NONE || rook == Square.NONE) return Bitboard()

            return (span(king, kingLanding(king, rook)) or span(rook, rookLanding(king, rook))) and
                (king.toBitboard() or rook.toBitboard()).inv()
        }

        /**
         * The squares that must not be attacked for the king on [king] to castle with the rook on [rook]: where it
         * stands, what it passes over and where it lands. The rook's path may be attacked. Nothing where there is no
         * rook to castle with.
         */
        fun castlingAttacked(king: Square, rook: Square): Bitboard =
            if (king == Square.NONE || rook == Square.NONE) Bitboard() else span(king, kingLanding(king, rook))

        /**
         * Where a king on [king] lands castling with the rook on [rook]: the g file of its own rank when the rook
         * stands to its right, which is the king's side, and the c file when it stands to its left, wherever the two
         * start from. The rank is the king's, which is its back rank in any position it can castle in, and the squares
         * are the ones [Board.whiteCastleKingSideKingDestination] and the three beside it name.
         */
        fun kingLanding(king: Square, rook: Square): Square =
            Square.from(if (rook.file > king.file) File.G else File.C, king.rank)

        /** Where the rook lands: beside the king it castled with, on the f file or the d file. See [kingLanding]. */
        fun rookLanding(king: Square, rook: Square): Square =
            Square.from(if (rook.file > king.file) File.F else File.D, king.rank)

        /** Every square from [a] to [b] along their rank, both included. */
        fun span(a: Square, b: Square): Bitboard {
            var mask = Bitboard()

            for (index in minOf(a.index, b.index)..maxOf(a.index, b.index)) mask = mask or Square(index).toBitboard()

            return mask
        }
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
