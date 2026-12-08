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
@file:Suppress("NOTHING_TO_INLINE")

package no.bjerkholt.frode.holt.core.piece

import no.bjerkholt.frode.holt.core.Bitboard
import no.bjerkholt.frode.holt.core.BitboardArray
import no.bjerkholt.frode.holt.core.File
import no.bjerkholt.frode.holt.core.Rank
import no.bjerkholt.frode.holt.core.Square

object Rook {
    val moves = BitboardArray(LongArray(64) { index -> createMoveMask(Square[index]).toLong() })
    val attacks =
        Array(64) { index ->
            Magic.createMagicLookup(Square[index], relevantBlockers(Square[index]), Bitboard(Magics.ROOK[index])) {
                square: Square,
                blockers: Bitboard ->
                createAttack(square, blockers)
            }
        }

    private fun createMoveMask(square: Square): Bitboard {
        return square.trace(Square::up) or
            square.trace(Square::down) or
            square.trace(Square::left) or
            square.trace(Square::right)
    }

    private fun relevantBlockers(square: Square): Bitboard {
        return (square.traceUntilBlockerExclusive(Square::up, Rank.EIGHT.toBitboard()) or
            square.traceUntilBlockerExclusive(Square::down, Rank.ONE.toBitboard()) or
            square.traceUntilBlockerExclusive(Square::left, File.A.toBitboard()) or
            square.traceUntilBlockerExclusive(Square::right, File.H.toBitboard()))
    }

    private fun createAttack(square: Square, blockers: Bitboard): Bitboard {
        return (square.traceUntilBlockerInclusive(Square::up, blockers) or
            square.traceUntilBlockerInclusive(Square::down, blockers) or
            square.traceUntilBlockerInclusive(Square::left, blockers) or
            square.traceUntilBlockerInclusive(Square::right, blockers))
    }
}

inline fun Square.rookMoves() = Rook.moves[index]

inline fun Square.rookAttacks(blockers: Bitboard) = Rook.attacks[index].lookup(blockers)

inline fun Bitboard.rookAttacks(blockers: Bitboard) = Rook.attacks[index].lookup(blockers)
