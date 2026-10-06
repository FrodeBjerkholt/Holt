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

package no.bjerkholt.frode.holt.piece

import no.bjerkholt.frode.holt.*

object Pawn {
    val whiteAttacks = BitboardArray(LongArray(64) { index -> createWhiteAttacks(Square[index]).toLong() })
    val blackAttacks = BitboardArray(LongArray(64) { index -> createBlackAttacks(Square[index]).toLong() })

    private fun createWhiteAttacks(square: Square): Bitboard {
        return square.merge(Square::leftUp, Square::rightUp)
    }

    private fun createBlackAttacks(square: Square): Bitboard {
        return square.merge(Square::leftDown, Square::rightDown)
    }

    /**
     * The squares that must hold no enemy pawn for the pawn on this square to be a passed one.
     *
     * Its own file ahead of it, so that nothing stands in its way, and the two files beside it, so that nothing can
     * step across and take it. A pawn with all three clear will queen unless a piece stops it, which is what makes the
     * whole idea worth a term of its own.
     */
    val whitePassed = BitboardArray(LongArray(64) { createPassed(Square[it], ahead = true).toLong() })
    val blackPassed = BitboardArray(LongArray(64) { createPassed(Square[it], ahead = false).toLong() })

    /** The two files beside this one, all the way up and down. A pawn with none of its own here is isolated. */
    val adjacentFiles = BitboardArray(LongArray(64) { createAdjacent(Square[it]).toLong() })

    /** This pawn's own file ahead of it, which is where a friend of its own would make the pair a doubled one. */
    val whiteAhead = BitboardArray(LongArray(64) { createAhead(Square[it], white = true).toLong() })
    val blackAhead = BitboardArray(LongArray(64) { createAhead(Square[it], white = false).toLong() })

    /**
     * The squares a friendly pawn could stand on and still come to this one's defence: beside it, level with it or
     * behind it.
     *
     * A pawn only defends forwards, so a neighbour ahead of this one can never come back to help. A pawn with none of
     * its own anywhere in here can never be defended by a pawn at all, which is half of what makes one backward.
     */
    val whiteSupport = BitboardArray(LongArray(64) { createSupport(Square[it], white = true).toLong() })
    val blackSupport = BitboardArray(LongArray(64) { createSupport(Square[it], white = false).toLong() })

    private fun createAdjacent(square: Square): Bitboard {
        var mask = Bitboard()

        for (file in square.file.index - 1..square.file.index + 1 step 2) {
            if (file !in 0..7) continue

            for (rank in 0..7) mask = mask or Square.from(file, rank).toBitboard()
        }

        return mask
    }

    private fun createAhead(square: Square, white: Boolean): Bitboard {
        var mask = Bitboard()

        for (rank in 0..7) {
            if (if (white) rank <= square.rank.index else rank >= square.rank.index) continue

            mask = mask or Square.from(square.file.index, rank).toBitboard()
        }

        return mask
    }

    private fun createSupport(square: Square, white: Boolean): Bitboard {
        var mask = Bitboard()

        for (file in square.file.index - 1..square.file.index + 1 step 2) {
            if (file !in 0..7) continue

            for (rank in 0..7) {
                if (if (white) rank > square.rank.index else rank < square.rank.index) continue

                mask = mask or Square.from(file, rank).toBitboard()
            }
        }

        return mask
    }

    private fun createPassed(square: Square, ahead: Boolean): Bitboard {
        var mask = Bitboard()

        for (file in square.file.index - 1..square.file.index + 1) {
            if (file !in 0..7) continue

            for (rank in 0..7) {
                if (if (ahead) rank <= square.rank.index else rank >= square.rank.index) continue

                mask = mask or Square.from(file, rank).toBitboard()
            }
        }

        return mask
    }
}

/** The squares that must be clear of black pawns for a white pawn here to be passed. See [Pawn.whitePassed]. */
inline fun Square.whitePassedMask(): Bitboard = Pawn.whitePassed[index]

/** The squares that must be clear of white pawns for a black pawn here to be passed. See [Pawn.blackPassed]. */
inline fun Square.blackPassedMask(): Bitboard = Pawn.blackPassed[index]

/** The two files beside this one. A pawn with none of its own here is isolated. See [Pawn.adjacentFiles]. */
inline fun Square.adjacentFiles(): Bitboard = Pawn.adjacentFiles[index]

/**
 * A white pawn's own file ahead of it, where another of its own would make the pair doubled. See [Pawn.whiteAhead].
 */
inline fun Square.whiteAheadMask(): Bitboard = Pawn.whiteAhead[index]

/** A black pawn's own file ahead of it. See [Pawn.blackAhead]. */
inline fun Square.blackAheadMask(): Bitboard = Pawn.blackAhead[index]

/** Where a friendly pawn could still come to a white pawn's defence here. See [Pawn.whiteSupport]. */
inline fun Square.whiteSupportMask(): Bitboard = Pawn.whiteSupport[index]

/** Where a friendly pawn could still come to a black pawn's defence here. See [Pawn.blackSupport]. */
inline fun Square.blackSupportMask(): Bitboard = Pawn.blackSupport[index]

inline fun Square.whitePawnAttacks() = Pawn.whiteAttacks[index]

inline fun Square.blackPawnAttacks() = Pawn.blackAttacks[index]
