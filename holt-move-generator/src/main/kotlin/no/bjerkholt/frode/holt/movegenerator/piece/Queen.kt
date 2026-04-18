@file:Suppress("NOTHING_TO_INLINE")
package no.bjerkholt.frode.holt.movegenerator.piece

import no.bjerkholt.frode.holt.domain.Bit
import no.bjerkholt.frode.holt.domain.Bitboard
import no.bjerkholt.frode.holt.domain.BitboardArray
import no.bjerkholt.frode.holt.domain.Square
import no.bjerkholt.frode.holt.movegenerator.piece.Queen.moveCounts
import no.bjerkholt.frode.holt.movegenerator.piece.Queen.moves

object Queen {
    val moves = BitboardArray(LongArray(64) { index -> createMoveMask(Square[index]).toLong() })
    val moveCounts = IntArray(64) { index ->
        moves[index].countOneBits()
    }

    private fun createMoveMask(square: Square): Bitboard {
        return (square.trace(Square::up)
                or square.trace(Square::rightUp)
                or square.trace(Square::right)
                or square.trace(Square::rightDown)
                or square.trace(Square::down)
                or square.trace(Square::leftDown)
                or square.trace(Square::left)
                or square.trace(Square::leftUp))
    }
}

inline fun Square.countQueenMoves(): Int = moveCounts[ordinal]
inline fun Square.queenMoves(): Bitboard = moves[ordinal]
inline fun Bit.queenAttacks(blockers: Bitboard): Bitboard = rookAttacks(blockers) or bishopAttacks(blockers)
inline fun Square.queenAttacks(blockers: Bitboard): Bitboard = rookAttacks(blockers) or bishopAttacks(blockers)

