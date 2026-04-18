@file:Suppress("NOTHING_TO_INLINE")
package no.bjerkholt.frode.holt.movegenerator.piece

import no.bjerkholt.frode.holt.domain.Bit
import no.bjerkholt.frode.holt.domain.Bitboard
import no.bjerkholt.frode.holt.domain.BitboardArray
import no.bjerkholt.frode.holt.domain.Square
import no.bjerkholt.frode.holt.movegenerator.index

object King {
    val moves = BitboardArray(LongArray(64) { index ->
        createMoveMask(Square[index]).toLong()
    })
    val moveCounts = IntArray(64) { index ->
        moves[index].countOneBits()
    }
    val pinBetween =
        BitboardArray(LongArray(64 * 64) { index ->
            createPinBetween(
                Square[index / 64],
                Square[index % 64]
            ).toLong()
        })
    val checkBetween: BitboardArray =
        BitboardArray(LongArray(64 * 64) { index ->
            createCheckBetween(
                Square[index / 64],
                Square[index % 64]
            ).toLong()
        })

    private fun createMoveMask(square: Square): Bitboard {
        return square.merge(
            Square::left,
            Square::leftUp,
            Square::up,
            Square::rightUp,
            Square::right,
            Square::rightDown,
            Square::down,
            Square::leftDown
        )
    }

    private fun createPinBetween(king: Square, enemy: Square): Bitboard {
        val moveDirection: (Square) -> Square? = king.getMoveDirection(enemy) ?: return Bitboard.empty
        return king.traceUntilBlockerInclusive(moveDirection, enemy.bitboard)
    }

    private fun createCheckBetween(king: Square, enemy: Square): Bitboard {
        val moveDirection: (Square) -> Square? = enemy.getMoveDirection(king) ?: return Bitboard.empty
        val mask = enemy.traceUntilBlockerInclusive(moveDirection, king.bitboard)
        val behindKing = moveDirection(king)
        return if (behindKing != null) mask xor behindKing.bitboard else mask
    }
}

inline fun Square.countKingMoves() = King.moveCounts[ordinal]

inline fun Square.kingMoves() = King.moves[ordinal]

///Path between King and Enemy including the Enemy. Zero if not a slider
inline fun Square.pinMask(enemy: Square) = King.pinBetween[ordinal * 64 + enemy.ordinal]

///Path between King and Enemy including the Enemy. Zero if not a slider
inline fun Square.pinMask(enemy: Bit) = King.pinBetween[ordinal * 64 + enemy.index]

/// Path from Enemy to including King + square behind king + excluding enemy
inline fun Square.checkMask(enemy: Square) = King.checkBetween[ordinal * 64 + enemy.ordinal]

/// Path from Enemy to including King + square behind king + excluding enemy
inline fun Square.checkMask(enemy: Bit) = King.checkBetween[ordinal * 64 + enemy.index]
