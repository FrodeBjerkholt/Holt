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
    val whiteMoves = BitboardArray(LongArray(64) { index -> createWhiteMoves(Square[index]).toLong() })
    val blackMoves = BitboardArray(LongArray(64) { index -> createBlackMoves(Square[index]).toLong() })
    val whiteAttacks = BitboardArray(LongArray(64) { index -> createWhiteAttacks(Square[index]).toLong() })
    val blackAttacks = BitboardArray(LongArray(64) { index -> createBlackAttacks(Square[index]).toLong() })
    val whiteMoveCounts = IntArray(64) { index -> whiteMoves[index].countOneBits() }
    val blackMoveCounts = IntArray(64) { index -> blackMoves[index].countOneBits() }

    private fun createWhiteMoves(square: Square): Bitboard {
        return if (square.rank == Rank.TWO)
            square.merge(Square::leftUp, Square::up, Square::rightUp, { sq: Square -> sq.moveUp(2) })
        else square.merge(Square::leftUp, Square::up, Square::rightUp)
    }

    private fun createBlackMoves(square: Square): Bitboard {
        return if (square.rank == Rank.SEVEN)
            square.merge(Square::leftDown, Square::down, Square::rightDown, { sq: Square -> sq.moveDown(2) })
        else square.merge(Square::leftDown, Square::down, Square::rightDown)
    }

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

/**
 * How far this pawn has come, counted from its own side: one where it started and six a step from queening.
 *
 * Counted from one rather than from nought so that a passed pawn that has not moved is still worth something. It is
 * passed whatever rank it stands on, and a term that paid nothing for it until it moved would be saying otherwise.
 */
inline fun Square.pawnAdvance(white: Boolean): Int = if (white) rank.index else 7 - rank.index

/** The squares that must be clear of enemy pawns for a pawn here to be passed. See [Pawn.whitePassed]. */
inline fun Square.passedMask(white: Boolean): Bitboard =
    if (white) Pawn.whitePassed[index] else Pawn.blackPassed[index]

/** The two files beside this one. A pawn with none of its own here is isolated. See [Pawn.adjacentFiles]. */
inline fun Square.adjacentFiles(): Bitboard = Pawn.adjacentFiles[index]

/** This pawn's own file ahead of it, where another of its own would make the pair doubled. See [Pawn.whiteAhead]. */
inline fun Square.aheadMask(white: Boolean): Bitboard = if (white) Pawn.whiteAhead[index] else Pawn.blackAhead[index]

/** Where a friendly pawn could still come to this one's defence. See [Pawn.whiteSupport]. */
inline fun Square.supportMask(white: Boolean): Bitboard =
    if (white) Pawn.whiteSupport[index] else Pawn.blackSupport[index]

inline fun Square.countPawns(colorToMove: Color) =
    if (colorToMove == Color.WHITE) countWhitePawnMoves() else countBlackPawnMoves()

inline fun Square.countWhitePawnMoves() = Pawn.whiteMoveCounts[index]

inline fun Square.countBlackPawnMoves() = Pawn.blackMoveCounts[index]

inline fun Square.pawnMoves(colorToMove: Color) =
    if (colorToMove == Color.WHITE) whitePawnMoves() else blackPawnMoves()

inline fun Square.whitePawnMoves() = Pawn.whiteMoves[index]

inline fun Square.blackPawnMoves() = Pawn.blackMoves[index]

inline fun Square.pawnAttacks(colorToMove: Color) =
    if (colorToMove == Color.WHITE) whitePawnAttacks() else blackPawnAttacks()

inline fun Square.whitePawnAttacks() = Pawn.whiteAttacks[index]

inline fun Square.blackPawnAttacks() = Pawn.blackAttacks[index]
