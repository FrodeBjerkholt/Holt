package no.bjerkholt.frode.holt.domain

interface Board {

    val white: Bitboard
    val black: Bitboard
    val occupied: Bitboard
    val pawns: Bitboard
    val knights: Bitboard
    val bishops: Bitboard
    val rooks: Bitboard
    val queens: Bitboard
    val king: Bitboard

    val occupiedByWhite: Bitboard get() = white and occupied
    val whitePawns: Bitboard get() = white and pawns
    val whiteKnights: Bitboard get() = white and knights
    val whiteBishops: Bitboard get() = white and bishops
    val whiteRooks: Bitboard get() = white and rooks
    val whiteQueens: Bitboard get() = white and queens
    val whiteKing: Bitboard get() = white and king

    val occupiedByBlack: Bitboard get() = black and occupied
    val blackPawns: Bitboard get() = black and pawns
    val blackKnights: Bitboard get() = black and knights
    val blackBishops: Bitboard get() = black and bishops
    val blackRooks: Bitboard get() = black and rooks
    val blackQueens: Bitboard get() = black and queens
    val blackKing: Bitboard get() = black and king
}