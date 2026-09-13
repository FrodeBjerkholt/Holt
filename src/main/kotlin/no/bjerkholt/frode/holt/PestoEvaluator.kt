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
package no.bjerkholt.frode.holt

/**
 * PeSTO, an evaluation built entirely from material and piece square tables.
 *
 * Every piece type has one table for the middlegame and another for the endgame. Both are summed as the board is
 * walked, and the two totals are blended according to how much material is still on: a king that wants to hide behind
 * its pawns while the queens are on wants to walk to the centre once they come off, and the blend moves it there
 * gradually rather than at some cliff edge.
 *
 * Tables from Ronald Friederich's PeSTO, which arrived at them by tuning rather than by hand. Each is written the way
 * the board is read, a8 first, from white's point of view.
 */
class PestoEvaluator(private val position: Position, ownSide: Side, @Suppress("unused") enemySide: Side) :
    StaticEvaluator {

    /**
     * Whether this evaluator answers for white.
     *
     * The tables are written from white's side and read upside down for black, so the sum of them is white's score
     * however it is going to be reported. Which way round that has to be turned is settled once, here, rather than
     * asked of the board at every leaf.
     */
    private val ownIsWhite = ownSide.color == Color.WHITE

    override fun evaluate(): Int {
        var middlegame = 0
        var endgame = 0
        var phase = 0

        position.occupied.forEachSquare { square ->
            val offset = (position.getPiece(square).index shl 6) or square.index

            middlegame += MIDDLEGAME[offset]
            endgame += ENDGAME[offset]
            phase += PHASE_WEIGHTS[offset ushr 6]
        }

        // Promotions can put more material on the board than the opening had, so the blend has to
        // be clamped.
        val opening = phase.coerceAtMost(TOTAL_PHASE)
        val score = (middlegame * opening + endgame * (TOTAL_PHASE - opening)) / TOTAL_PHASE

        return if (ownIsWhite) score else -score
    }

    /** Open to the module because [DefaultEvaluator] builds on the same tables rather than keeping a second copy. */
    internal companion object {
        const val TOTAL_PHASE = 24

        val MIDDLEGAME_VALUES = intArrayOf(82, 337, 365, 477, 1025, 0)
        val ENDGAME_VALUES = intArrayOf(94, 281, 297, 512, 936, 0)

        /** How much each piece type holds the game open, by [PieceType.index]. */
        val PHASE_BY_TYPE = intArrayOf(0, 1, 1, 2, 4, 0)

        /** Joins eight ranks, written a8 first, into one table of 64 squares. */
        fun squares(vararg ranks: IntArray): IntArray {
            val table = IntArray(64)
            ranks.forEachIndexed { rank, values -> values.copyInto(table, rank * 8) }
            return table
        }

        val MIDDLEGAME_PAWN =
            squares(
                intArrayOf(0, 0, 0, 0, 0, 0, 0, 0),
                intArrayOf(98, 134, 61, 95, 68, 126, 34, -11),
                intArrayOf(-6, 7, 26, 31, 65, 56, 25, -20),
                intArrayOf(-14, 13, 6, 21, 23, 12, 17, -23),
                intArrayOf(-27, -2, -5, 12, 17, 6, 10, -25),
                intArrayOf(-26, -4, -4, -10, 3, 3, 33, -12),
                intArrayOf(-35, -1, -20, -23, -15, 24, 38, -22),
                intArrayOf(0, 0, 0, 0, 0, 0, 0, 0),
            )

        val ENDGAME_PAWN =
            squares(
                intArrayOf(0, 0, 0, 0, 0, 0, 0, 0),
                intArrayOf(178, 173, 158, 134, 147, 132, 165, 187),
                intArrayOf(94, 100, 85, 67, 56, 53, 82, 84),
                intArrayOf(32, 24, 13, 5, -2, 4, 17, 17),
                intArrayOf(13, 9, -3, -7, -7, -8, 3, -1),
                intArrayOf(4, 7, -6, 1, 0, -5, -1, -8),
                intArrayOf(13, 8, 8, 10, 13, 0, 2, -7),
                intArrayOf(0, 0, 0, 0, 0, 0, 0, 0),
            )

        val MIDDLEGAME_KNIGHT =
            squares(
                intArrayOf(-167, -89, -34, -49, 61, -97, -15, -107),
                intArrayOf(-73, -41, 72, 36, 23, 62, 7, -17),
                intArrayOf(-47, 60, 37, 65, 84, 129, 73, 44),
                intArrayOf(-9, 17, 19, 53, 37, 69, 18, 22),
                intArrayOf(-13, 4, 16, 13, 28, 19, 21, -8),
                intArrayOf(-23, -9, 12, 10, 19, 17, 25, -16),
                intArrayOf(-29, -53, -12, -3, -1, 18, -14, -19),
                intArrayOf(-105, -21, -58, -33, -17, -28, -19, -23),
            )

        val ENDGAME_KNIGHT =
            squares(
                intArrayOf(-58, -38, -13, -28, -31, -27, -63, -99),
                intArrayOf(-25, -8, -25, -2, -9, -25, -24, -52),
                intArrayOf(-24, -20, 10, 9, -1, -9, -19, -41),
                intArrayOf(-17, 3, 22, 22, 22, 11, 8, -18),
                intArrayOf(-18, -6, 16, 25, 16, 17, 4, -18),
                intArrayOf(-23, -3, -1, 15, 10, -3, -20, -22),
                intArrayOf(-42, -20, -10, -5, -2, -20, -23, -44),
                intArrayOf(-29, -51, -23, -15, -22, -18, -50, -64),
            )

        val MIDDLEGAME_BISHOP =
            squares(
                intArrayOf(-29, 4, -82, -37, -25, -42, 7, -8),
                intArrayOf(-26, 16, -18, -13, 30, 59, 18, -47),
                intArrayOf(-16, 37, 43, 40, 35, 50, 37, -2),
                intArrayOf(-4, 5, 19, 50, 37, 37, 7, -2),
                intArrayOf(-6, 13, 13, 26, 34, 12, 10, 4),
                intArrayOf(0, 15, 15, 15, 14, 27, 18, 10),
                intArrayOf(4, 15, 16, 0, 7, 21, 33, 1),
                intArrayOf(-33, -3, -14, -21, -13, -12, -39, -21),
            )

        val ENDGAME_BISHOP =
            squares(
                intArrayOf(-14, -21, -11, -8, -7, -9, -17, -24),
                intArrayOf(-8, -4, 7, -12, -3, -13, -4, -14),
                intArrayOf(2, -8, 0, -1, -2, 6, 0, 4),
                intArrayOf(-3, 9, 12, 9, 14, 10, 3, 2),
                intArrayOf(-6, 3, 13, 19, 7, 10, -3, -9),
                intArrayOf(-12, -3, 8, 10, 13, 3, -7, -15),
                intArrayOf(-14, -18, -7, -1, 4, -9, -15, -27),
                intArrayOf(-23, -9, -23, -5, -9, -16, -5, -17),
            )

        val MIDDLEGAME_ROOK =
            squares(
                intArrayOf(32, 42, 32, 51, 63, 9, 31, 43),
                intArrayOf(27, 32, 58, 62, 80, 67, 26, 44),
                intArrayOf(-5, 19, 26, 36, 17, 45, 61, 16),
                intArrayOf(-24, -11, 7, 26, 24, 35, -8, -20),
                intArrayOf(-36, -26, -12, -1, 9, -7, 6, -23),
                intArrayOf(-45, -25, -16, -17, 3, 0, -5, -33),
                intArrayOf(-44, -16, -20, -9, -1, 11, -6, -71),
                intArrayOf(-19, -13, 1, 17, 16, 7, -37, -26),
            )

        val ENDGAME_ROOK =
            squares(
                intArrayOf(13, 10, 18, 15, 12, 12, 8, 5),
                intArrayOf(11, 13, 13, 11, -3, 3, 8, 3),
                intArrayOf(7, 7, 7, 5, 4, -3, -5, -3),
                intArrayOf(4, 3, 13, 1, 2, 1, -1, 2),
                intArrayOf(3, 5, 8, 4, -5, -6, -8, -11),
                intArrayOf(-4, 0, -5, -1, -7, -12, -8, -16),
                intArrayOf(-6, -6, 0, 2, -9, -9, -11, -3),
                intArrayOf(-9, 2, 3, -1, -5, -13, 4, -20),
            )

        val MIDDLEGAME_QUEEN =
            squares(
                intArrayOf(-28, 0, 29, 12, 59, 44, 43, 45),
                intArrayOf(-24, -39, -5, 1, -16, 57, 28, 54),
                intArrayOf(-13, -17, 7, 8, 29, 56, 47, 57),
                intArrayOf(-27, -27, -16, -16, -1, 17, -2, 1),
                intArrayOf(-9, -26, -9, -10, -2, -4, 3, -3),
                intArrayOf(-14, 2, -11, -2, -5, 2, 14, 5),
                intArrayOf(-35, -8, 11, 2, 8, 15, -3, 1),
                intArrayOf(-1, -18, -9, 10, -15, -25, -31, -50),
            )

        val ENDGAME_QUEEN =
            squares(
                intArrayOf(-9, 22, 22, 27, 27, 19, 10, 20),
                intArrayOf(-17, 20, 32, 41, 58, 25, 30, 0),
                intArrayOf(-20, 6, 9, 49, 47, 35, 19, 9),
                intArrayOf(3, 22, 24, 45, 57, 40, 57, 36),
                intArrayOf(-18, 28, 19, 47, 31, 34, 39, 23),
                intArrayOf(-16, -27, 15, 6, 9, 17, 10, 5),
                intArrayOf(-22, -23, -30, -16, -16, -23, -36, -32),
                intArrayOf(-33, -28, -22, -43, -5, -32, -20, -41),
            )

        val MIDDLEGAME_KING =
            squares(
                intArrayOf(-65, 23, 16, -15, -56, -34, 2, 13),
                intArrayOf(29, -1, -20, -7, -8, -4, -38, -29),
                intArrayOf(-9, 24, 2, -16, -20, 6, 22, -22),
                intArrayOf(-17, -20, -12, -27, -30, -25, -14, -36),
                intArrayOf(-49, -1, -27, -39, -46, -44, -33, -51),
                intArrayOf(-14, -14, -22, -46, -44, -30, -15, -27),
                intArrayOf(1, 7, -8, -64, -43, -16, 9, 8),
                intArrayOf(-15, 36, 12, -54, 8, -28, 24, 14),
            )

        val ENDGAME_KING =
            squares(
                intArrayOf(-74, -35, -18, -18, -11, 15, 4, -17),
                intArrayOf(-12, 17, 14, 17, 17, 38, 23, 11),
                intArrayOf(10, 17, 23, 15, 20, 45, 44, 13),
                intArrayOf(-8, 22, 24, 27, 26, 33, 26, 3),
                intArrayOf(-18, -4, 21, 24, 27, 23, 9, -11),
                intArrayOf(-19, -3, 11, 21, 23, 16, 7, -9),
                intArrayOf(-27, -11, 4, 13, 14, 4, -5, -17),
                intArrayOf(-53, -34, -21, -11, -28, -14, -24, -43),
            )

        val MIDDLEGAME_SQUARES =
            arrayOf(
                MIDDLEGAME_PAWN,
                MIDDLEGAME_KNIGHT,
                MIDDLEGAME_BISHOP,
                MIDDLEGAME_ROOK,
                MIDDLEGAME_QUEEN,
                MIDDLEGAME_KING,
            )

        val ENDGAME_SQUARES =
            arrayOf(ENDGAME_PAWN, ENDGAME_KNIGHT, ENDGAME_BISHOP, ENDGAME_ROOK, ENDGAME_QUEEN, ENDGAME_KING)

        /** Material and square value combined, by [Piece.index] and square, already negated for black. */
        val MIDDLEGAME = IntArray(12 * 64)
        val ENDGAME = IntArray(12 * 64)
        val PHASE_WEIGHTS = IntArray(12)

        init {
            for (type in MIDDLEGAME_VALUES.indices) {
                val white = PieceType[type].toWhitePiece().index
                val black = PieceType[type].toBlackPiece().index

                PHASE_WEIGHTS[white] = PHASE_BY_TYPE[type]
                PHASE_WEIGHTS[black] = PHASE_BY_TYPE[type]

                for (square in 0 ..< 64) {
                    // The tables read a8 first, so white looks its square up flipped, and black
                    // mirrors that again.
                    val flipped = square xor 56

                    MIDDLEGAME[(white shl 6) or square] = MIDDLEGAME_VALUES[type] + MIDDLEGAME_SQUARES[type][flipped]
                    MIDDLEGAME[(black shl 6) or square] = -(MIDDLEGAME_VALUES[type] + MIDDLEGAME_SQUARES[type][square])

                    ENDGAME[(white shl 6) or square] = ENDGAME_VALUES[type] + ENDGAME_SQUARES[type][flipped]
                    ENDGAME[(black shl 6) or square] = -(ENDGAME_VALUES[type] + ENDGAME_SQUARES[type][square])
                }
            }
        }
    }
}
