package no.bjerkholt.frode.holt.domain

import no.bjerkholt.frode.holt.domain.Square.Companion.squares

interface Board {

//    val white: Bitboard
//    val black: Bitboard
//    val pawns: Bitboard
//    val knights: Bitboard
//    val bishops: Bitboard
//    val rooks: Bitboard
//    val queens: Bitboard
//    val king: Bitboard
//
//    val occupied: Bitboard get() = white or black
//    val occupiedByWhite: Bitboard get() = white and occupied
//    val whitePawns: Bitboard get() = white and pawns
//    val whiteKnights: Bitboard get() = white and knights
//    val whiteBishops: Bitboard get() = white and bishops
//    val whiteRooks: Bitboard get() = white and rooks
//    val whiteQueens: Bitboard get() = white and queens
//    val whiteKing: Bitboard get() = white and king
//
//    val occupiedByBlack: Bitboard get() = black and occupied
//    val blackPawns: Bitboard get() = black and pawns
//    val blackKnights: Bitboard get() = black and knights
//    val blackBishops: Bitboard get() = black and bishops
//    val blackRooks: Bitboard get() = black and rooks
//    val blackQueens: Bitboard get() = black and queens
//    val blackKing: Bitboard get() = black and king

    fun getPiece(square: Square): Piece?
    fun placePiece(piece: Piece, square: Square)
    fun removePiece(piece: Piece, square: Square)
    fun clearSquare(square: Square)
}

inline operator fun Board.get(square: Square): Piece? = getPiece(square)
inline operator fun Board.set(square: Square, piece: Piece)= placePiece(piece, square)

inline fun Board.movePiece(from: Square, to: Square) {
    val movedPiece = getPiece(from) ?: throw IllegalArgumentException("No piece at from square!")
    removePiece(movedPiece, from)
    placePiece(movedPiece, to)
}

//class DefaultBoard2 : Board {
//    var white: Bitboard = Bitboard()
//    var black: Bitboard = Bitboard()
//    var pawns: Bitboard = Bitboard()
//    var knights: Bitboard = Bitboard()
//    var bishops: Bitboard = Bitboard()
//    var rooks: Bitboard = Bitboard()
//    var queens: Bitboard = Bitboard()
//    var king: Bitboard = Bitboard()
//
//    override fun getPiece(square: Square): Piece? {
//        val bit = square.bit
//        return getPieceType(bit)?.let {
//            return if (white contains bit) it.white else it.black
//        }
//    }
//
//    private fun getPieceType(bit: Bit): PieceType? {
//        if (pawns contains bit) {
//            return PieceType.PAWN
//        }
//        if (knights contains bit) {
//            return PieceType.KNIGHT
//        }
//        if (bishops contains bit) {
//            return PieceType.BISHOP
//        }
//        if (rooks contains bit) {
//            return PieceType.ROOK
//        }
//        if (queens contains bit) {
//            return PieceType.QUEEN
//        }
//        if (king contains bit) {
//            return PieceType.KING
//        }
//
//        return null
//    }
//
//    override fun placePiece(
//        square: Square,
//        piece: Piece
//    ) {
//        val bit = square.bit
//
//        if (piece.isWhite) {
//            white = white or bit
//        } else {
//            black = black or bit
//        }
//
//        when (piece.type) {
//            PieceType.PAWN -> pawns = pawns or bit
//            PieceType.KNIGHT -> knights = knights or bit
//            PieceType.BISHOP -> bishops = bishops or bit
//            PieceType.ROOK -> rooks = rooks or bit
//            PieceType.QUEEN -> queens = queens or bit
//            PieceType.KING -> king = king or bit
//        }
//    }
//
//    override fun removePiece(square: Square) {
//        val mask = square.bit.inv()
//        white = white and mask
//        black = black and mask
//        pawns = pawns and mask
//        knights = knights and mask
//        bishops = bishops and mask
//        rooks = rooks and mask
//        queens = queens and mask
//        king = king and mask
//    }
//
//    override fun movePiece(
//        from: Square,
//        to: Square
//    ) {
//        val mask = from.bit or to.bit
//        white = white xor mask
//        black = black and mask
//        pawns = pawns and mask
//        knights = knights and mask
//        bishops = bishops and mask
//        rooks = rooks and mask
//        queens = queens and mask
//        king = king and mask
//    }
//
//    override fun clear() {
//        white = Bitboard.empty
//        black = Bitboard.empty
//        pawns = Bitboard.empty
//        knights = Bitboard.empty
//        bishops = Bitboard.empty
//        rooks = Bitboard.empty
//        queens = Bitboard.empty
//        king = Bitboard.empty
//    }
//}

data class DefaultBoard(val squares: Array<Piece?> = Array<Piece?>(64) { null }) : Board {
    override fun getPiece(square: Square): Piece? = squares[square.ordinal]

    override fun placePiece(
        piece: Piece,
        square: Square
    ) {
        squares[square.ordinal] = piece
    }

    override fun removePiece(piece: Piece, square: Square) {
        squares[square.ordinal] = null
    }

    override fun clearSquare(square: Square) {
        squares[square.ordinal] = null
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DefaultBoard) return false

        if (!squares.contentEquals(other.squares)) return false

        return true
    }

    override fun hashCode(): Int {
        return squares.contentHashCode()
    }
}