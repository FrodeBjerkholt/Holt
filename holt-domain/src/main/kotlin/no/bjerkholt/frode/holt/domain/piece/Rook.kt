/*
                                * This file is part of Holt, an UCI chess engine written in Kotlin.
                                *
                                * Copyright (c) 2026-2026. Frode Bjerkholt <frode.bjerkholt@gmail.com>.
                                *
                                * This program is free software: you can redistribute it and/or modify
                                * it under the terms of the GNU General Public License as published by
                                * the Free Software Foundation, either version 3 of the License, or
                                * (at your option) any later version.
                                *
                                * This program is distributed in the hope that it will be useful,
                                * but WITHOUT ANY WARRANTY; without even the implied warranty of
                                * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
                                * GNU General Public License for more details.
                                *
                                * You should have received a copy of the GNU General Public License
                                * along with this program.  If not, see <https://www.gnu.org/licenses/>.
                                */
@file:Suppress("NOTHING_TO_INLINE")

package no.bjerkholt.frode.holt.domain.piece

import no.bjerkholt.frode.holt.domain.*
import no.bjerkholt.frode.holt.domain.index

object Rook {
    val moves = BitboardArray(LongArray(64) { index -> createMoveMask(Square[index]).toLong() })
    val moveCounts = IntArray(64) { index -> moves[index].countOneBits() }
    val attacks =
        Array(64) { index ->
            Magic.createMagicLookup(Square[index], relevantBlockers(Square[index])) {
                square: Square,
                blockers: Bitboard ->
                createAttack(square, blockers)
            }
        }
    val xrays =
        Array(64) { index ->
            Magic.createMagicLookup(Square[index], relevantBlockers(Square[index])) { square, blockers ->
                createXray(square, blockers)
            }
        }

    private fun createMoveMask(square: Square): Bitboard {
        return (square.trace(Square::up) or
            square.trace(Square::down) or
            square.trace(Square::left) or
            square.trace(Square::right))
    }

    private fun relevantBlockers(square: Square): Bitboard {
        return (square.traceUntilBlockerExclusive(Square::up, Rank.EIGHT.bitboard) or
            square.traceUntilBlockerExclusive(Square::down, Rank.ONE.bitboard) or
            square.traceUntilBlockerExclusive(Square::left, File.A.bitboard) or
            square.traceUntilBlockerExclusive(Square::right, File.H.bitboard))
    }

    private fun createAttack(square: Square, blockers: Bitboard): Bitboard {
        return (square.traceUntilBlockerInclusive(Square::up, blockers) or
            square.traceUntilBlockerInclusive(Square::down, blockers) or
            square.traceUntilBlockerInclusive(Square::left, blockers) or
            square.traceUntilBlockerInclusive(Square::right, blockers))
    }

    private fun createXray(square: Square, blockers: Bitboard): Bitboard {
        return (square.traceUntilSecondBlockerInclusive(Square::up, blockers) or
            square.traceUntilSecondBlockerInclusive(Square::down, blockers) or
            square.traceUntilSecondBlockerInclusive(Square::left, blockers) or
            square.traceUntilSecondBlockerInclusive(Square::right, blockers))
    }
}

inline fun Square.countRookMoves() = Rook.moveCounts[ordinal]

inline fun Square.rookMoves() = Rook.moves[ordinal]

inline fun Square.rookAttacks(blockers: Bitboard) = Rook.attacks[ordinal].lookup(blockers)

inline fun Bit.rookAttacks(blockers: Bitboard) = Rook.attacks[index].lookup(blockers)

inline fun Square.rookXRay(blockers: Bitboard) = Rook.xrays[ordinal].lookup(blockers)
