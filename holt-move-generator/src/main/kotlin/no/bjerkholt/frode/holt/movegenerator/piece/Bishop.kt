@file:Suppress("NOTHING_TO_INLINE")

package no.bjerkholt.frode.holt.movegenerator.piece

import no.bjerkholt.frode.holt.domain.*
import no.bjerkholt.frode.holt.movegenerator.Magic
import no.bjerkholt.frode.holt.movegenerator.index
import no.bjerkholt.frode.holt.movegenerator.piece.Bishop.moveCounts
import no.bjerkholt.frode.holt.movegenerator.piece.Bishop.xrays

object Bishop {
    val moves = BitboardArray(LongArray(64) { index -> createMoveMask(Square[index]).toLong() })
    val moveCounts = IntArray(64) { index -> moves[index].countOneBits() }
    val attacks = Array(64) { index ->
        Magic.createMagicLookup(Square[index], relevantBlockers(Square[index]))
        { square: Square, blockers: Bitboard -> createAttack(square, blockers) }
    }
    val xrays = Array(64) { index ->
        Magic.createMagicLookup(Square[index], relevantBlockers(Square[index]))
        { square, blockers -> createXray(square, blockers) }
    }

    private fun createMoveMask(square: Square): Bitboard {
        return (square.trace(Square::leftUp)
                or square.trace(Square::leftDown)
                or square.trace(Square::rightUp)
                or square.trace(Square::rightDown))
    }

    private fun relevantBlockers(square: Square): Bitboard {
        return (square.traceUntilBlockerExclusive(Square::leftUp, Rank.EIGHT.bitboard or File.A.bitboard)
                or square.traceUntilBlockerExclusive(Square::leftDown, Rank.ONE.bitboard or File.A.bitboard)
                or square.traceUntilBlockerExclusive(Square::rightUp, Rank.EIGHT.bitboard or File.H.bitboard)
                or square.traceUntilBlockerExclusive(Square::rightDown, Rank.ONE.bitboard or File.H.bitboard))
    }

    private fun createAttack(square: Square, blockers: Bitboard): Bitboard {
        return (square.traceUntilBlockerInclusive(Square::leftUp, blockers)
                or square.traceUntilBlockerInclusive(Square::leftDown, blockers)
                or square.traceUntilBlockerInclusive(Square::rightUp, blockers)
                or square.traceUntilBlockerInclusive(Square::rightDown, blockers))
    }

    private fun createXray(square: Square, blockers: Bitboard): Bitboard {
        return (square.traceUntilSecondBlockerInclusive(Square::leftUp, blockers)
                or square.traceUntilSecondBlockerInclusive(Square::leftDown, blockers)
                or square.traceUntilSecondBlockerInclusive(Square::rightUp, blockers)
                or square.traceUntilSecondBlockerInclusive(Square::rightDown, blockers))
    }
}


inline fun Square.countBishopMoves() = moveCounts[ordinal]
inline fun Square.bishopMoves() = Bishop.moves[ordinal]
inline fun Bit.bishopAttacks(blockers: Bitboard) = Bishop.attacks[index].lookup(blockers)
inline fun Square.bishopAttacks(blockers: Bitboard) = Bishop.attacks[ordinal].lookup(blockers)
inline fun Square.bishopXRay(blockers: Bitboard) = xrays[ordinal].lookup(blockers)
