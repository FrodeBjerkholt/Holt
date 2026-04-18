@file:Suppress("NOTHING_TO_INLINE")
package no.bjerkholt.frode.holt.movegenerator.piece

import no.bjerkholt.frode.holt.domain.Bit
import no.bjerkholt.frode.holt.domain.Bitboard
import no.bjerkholt.frode.holt.domain.BitboardArray
import no.bjerkholt.frode.holt.domain.Square
import no.bjerkholt.frode.holt.movegenerator.index

object Knight {
    val moves = BitboardArray(LongArray(64) { index -> createMoveMask(Square[index]).toLong() })
    val moveCounts = IntArray(64) { index -> moves[index].countOneBits() }

    private fun createMoveMask(square: Square): Bitboard {
        return square.merge(
            { p -> p.move(2, 1) },
            { p -> p.move(2, -1) },
            { p -> p.move(1, -2) },
            { p -> p.move(-1, -2) },
            { p -> p.move(-2, -1) },
            { p -> p.move(-2, 1) },
            { p -> p.move(-1, 2) },
            { p -> p.move(1, 2) }
        )
    }
}

inline fun Square.countKnightMoves() = Knight.moveCounts[ordinal]
inline fun Bit.knightMoves() = Knight.moves[index]
inline fun Square.knightMoves() = Knight.moves[ordinal]
