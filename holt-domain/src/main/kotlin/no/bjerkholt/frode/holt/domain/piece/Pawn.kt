package no.bjerkholt.frode.holt.domain.piece

import no.bjerkholt.frode.holt.domain.*

object Pawn {
    val whiteMoves = BitboardArray(LongArray(64) { index ->
        createWhiteMoves(Square[index]).toLong()
    })
    val blackMoves = BitboardArray(LongArray(64) { index ->
        createBlackMoves(Square[index]).toLong()
    })
    val whiteAttacks = BitboardArray(LongArray(64) { index ->
        createWhiteAttacks(Square[index]).toLong()
    })
    val blackAttacks = BitboardArray(LongArray(64) { index ->
        createBlackAttacks(Square[index]).toLong()
    })
    val whiteMoveCounts = IntArray(64) { index ->
        whiteMoves[index].countOneBits()
    }
    val blackMoveCounts = IntArray(64) { index ->
        blackMoves[index].countOneBits()
    }

    private fun createWhiteMoves(square: Square): Bitboard {
        return if (square.rank == Rank.TWO) square.merge(
            Square::leftUp,
            Square::up,
            Square::rightUp,
            { sq: Square -> sq.moveUp(2) }
        ) else square.merge(
            Square::leftUp,
            Square::up,
            Square::rightUp
        )
    }

    private fun createBlackMoves(square: Square): Bitboard {
        return if (square.rank == Rank.SEVEN) square.merge(
            Square::leftDown,
            Square::down,
            Square::rightDown,
            { sq: Square -> sq.moveDown(2) }
        ) else square.merge(
            Square::leftDown,
            Square::down,
            Square::rightDown
        )
    }

    private fun createWhiteAttacks(square: Square): Bitboard {
        return square.merge(
            Square::leftUp,
            Square::rightUp
        )
    }

    private fun createBlackAttacks(square: Square): Bitboard {
        return square.merge(
            Square::leftDown,
            Square::rightDown
        )
    }
}

inline fun Square.countPawns(colorToMove: Color) =
    if (colorToMove == Color.WHITE) countWhitePawnMoves() else countBlackPawnMoves()

inline fun Square.countWhitePawnMoves() = Pawn.whiteMoveCounts[ordinal]
inline fun Square.countBlackPawnMoves() = Pawn.blackMoveCounts[ordinal]

inline fun Square.pawnMoves(colorToMove: Color) = if (colorToMove == Color.WHITE) whitePawnMoves() else blackPawnMoves()
inline fun Square.whitePawnMoves() = Pawn.whiteMoves[ordinal]
inline fun Square.blackPawnMoves() = Pawn.blackMoves[ordinal]

inline fun Square.pawnAttacks(colorToMove: Color) =
    if (colorToMove == Color.WHITE) whitePawnAttacks() else blackPawnAttacks()

inline fun Square.whitePawnAttacks() = Pawn.whiteAttacks[ordinal]
inline fun Square.blackPawnAttacks() = Pawn.blackAttacks[ordinal]