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
package no.bjerkholt.frode.holt.syzygy

import kotlin.math.abs
import no.bjerkholt.frode.holt.core.Color
import no.bjerkholt.frode.holt.core.Piece

/**
 * The fixed tables every Syzygy index is built from.
 *
 * A table does not store positions by square: that would be 64 to the power of the number of pieces, nearly all of it
 * illegal or a mirror image of something else. It stores them by an index that folds the symmetries away first, and
 * these are the numbers that folding is made of. They are the same for every table and are worked out once.
 */
internal object SyzygyIndex {
    /** The most pieces a Syzygy table holds. */
    const val PIECES = 7

    /**
     * A piece as the tables number it is its type, pawn 1 to king 6, with this bit set when it is black. See
     * [pieceCode].
     */
    const val BLACK = 8

    /** A square xor this is its mirror image across the middle of the board, the first rank for the eighth. */
    const val MIRROR_RANKS = 56

    /** A square xor this is its mirror image across the middle of the board, the a file for the h file. */
    const val MIRROR_FILES = 7

    /** The squares a pawn can stand on, a2 to h7, which is what a pawn's square is counted among. */
    const val PAWN_SQUARES = 48

    /** The legal placings of the two kings once the first is mirrored into the a1-d1-d4 triangle: [MAP_KK]'s codes. */
    const val KING_PAIR_PLACINGS = 462L

    /**
     * The placings of three unique pieces once the first is mirrored into the triangle, which is what the lead group
     * of a pawnless table with such pieces is numbered in.
     */
    const val UNIQUE_TRIPLE_PLACINGS = 31332L

    /** A square below the a1-h8 diagonal, numbered 0 to 27. */
    val MAP_B1H1H7 = IntArray(64)

    /** A square in the a1-d1-d4 triangle, numbered 0 to 9 with the diagonal last. */
    val MAP_A1D1D4 = IntArray(64)

    /** The 462 legal placings of two kings with the first in the a1-d1-d4 triangle. */
    val MAP_KK = Array(10) { IntArray(64) }

    /** `BINOMIAL[k][n]`: the ways of choosing k things from n. */
    val BINOMIAL = Array(6) { LongArray(64) }

    /** A pawn square, a2 to h7, numbered so that the pawn with the highest number is the one the table leads with. */
    val MAP_PAWNS = IntArray(64)

    val LEAD_PAWN_INDEX = Array(6) { LongArray(64) }
    val LEAD_PAWNS_SIZE = Array(6) { LongArray(4) }

    fun rank(square: Int): Int = square ushr 3

    fun file(square: Int): Int = square and 7

    /** Above the a1-h8 diagonal when positive, below it when negative, on it when nought. */
    fun offA1H8(square: Int): Int = rank(square) - file(square)

    /** [square] mirrored in the a1-h8 diagonal: its rank and file swapped. */
    fun transposed(square: Int): Int = ((square ushr 3) or (square shl 3)) and 63

    /** [piece] as the tables number it: pawn 1 to king 6, with [BLACK] added for black. */
    fun pieceCode(piece: Piece): Int = (piece.type.index + 1) or (if (piece.color == Color.BLACK) BLACK else 0)

    private fun touching(first: Int, second: Int): Boolean =
        abs(rank(first) - rank(second)) <= 1 && abs(file(first) - file(second)) <= 1

    init {
        var code = 0
        for (square in 0..63) if (offA1H8(square) < 0) MAP_B1H1H7[square] = code++

        code = 0
        val diagonal = mutableListOf<Int>()
        for (square in 0..27) {
            if (offA1H8(square) < 0 && file(square) <= 3) MAP_A1D1D4[square] = code++
            else if (offA1H8(square) == 0 && file(square) <= 3) diagonal.add(square)
        }
        for (square in diagonal) MAP_A1D1D4[square] = code++

        code = 0
        val bothOnDiagonal = mutableListOf<Pair<Int, Int>>()
        for (index in 0 ..< 10) {
            for (first in 0..27) {
                // Every square outside the triangle also reads as nought, so code nought is b1's.
                if (MAP_A1D1D4[first] != index || (index == 0 && first != 1)) continue

                for (second in 0..63) {
                    when {
                        touching(first, second) -> continue
                        offA1H8(first) == 0 && offA1H8(second) > 0 -> continue
                        offA1H8(first) == 0 && offA1H8(second) == 0 -> bothOnDiagonal.add(index to second)
                        else -> MAP_KK[index][second] = code++
                    }
                }
            }
        }
        for ((index, second) in bothOnDiagonal) MAP_KK[index][second] = code++

        BINOMIAL[0][0] = 1
        for (n in 1 ..< 64) {
            for (k in 0..minOf(5, n)) {
                BINOMIAL[k][n] = (if (k > 0) BINOMIAL[k - 1][n - 1] else 0) + (if (k < n) BINOMIAL[k][n - 1] else 0)
            }
        }

        var available = PAWN_SQUARES - 1
        for (leadPawns in 1..5) {
            for (file in 0..3) {
                var index = 0L

                for (rank in 1..6) {
                    val square = rank * 8 + file

                    if (leadPawns == 1) {
                        MAP_PAWNS[square] = available--
                        MAP_PAWNS[square xor MIRROR_FILES] = available--
                    }

                    LEAD_PAWN_INDEX[leadPawns][square] = index
                    index += BINOMIAL[leadPawns - 1][MAP_PAWNS[square]]
                }

                LEAD_PAWNS_SIZE[leadPawns][file] = index
            }
        }
    }
}
