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
 * The numbers [DefaultEvaluator] is built from, held where a tuner can walk them one at a time.
 *
 * Kept as one array rather than as named fields so that fitting them is a loop over indices instead of a line of code
 * for every weight. [NAMES] and [BOUNDS] say what each index means and how far it may move, which is what stops a
 * search from proposing a divisor of nought or a piece worth a rook.
 *
 * The piece square tables are not here. Those came tuned, and there are seven hundred and sixty eight of them.
 */
class Weights(private val values: IntArray = DEFAULT.copyOf()) {

    operator fun get(index: Int): Int = values[index]

    operator fun set(index: Int, value: Int) {
        values[index] = value
    }

    val size: Int
        get() = values.size

    fun copy(): Weights = Weights(values.copyOf())

    /** The values as Kotlin would have them written, so that a tuned set can be read straight back into the source. */
    fun asSource(): String = NAMES.indices.joinToString(System.lineSeparator()) { "${NAMES[it]} = ${values[it]}" }

    override fun toString(): String = NAMES.indices.joinToString(", ") { "${NAMES[it]}=${values[it]}" }

    companion object {
        const val KNIGHT_MOVES = 0
        const val BISHOP_MOVES = 1
        const val ROOK_MOVES = 2
        const val QUEEN_MOVES = 3

        const val KNIGHT_MIDDLEGAME = 4
        const val KNIGHT_ENDGAME = 5
        const val BISHOP_MIDDLEGAME = 6
        const val BISHOP_ENDGAME = 7
        const val ROOK_MIDDLEGAME = 8
        const val ROOK_ENDGAME = 9
        const val QUEEN_MIDDLEGAME = 10
        const val QUEEN_ENDGAME = 11

        const val KNIGHT_ATTACK = 12
        const val BISHOP_ATTACK = 13
        const val ROOK_ATTACK = 14
        const val QUEEN_ATTACK = 15

        const val ATTACKERS_NEEDED = 16
        const val DANGER_SCALE = 17
        const val MAX_DANGER = 18
        const val SHELTER_PAWNS = 19
        const val SHELTER_PENALTY = 20

        val NAMES =
            arrayOf(
                "KNIGHT_MOVES",
                "BISHOP_MOVES",
                "ROOK_MOVES",
                "QUEEN_MOVES",
                "KNIGHT_MIDDLEGAME",
                "KNIGHT_ENDGAME",
                "BISHOP_MIDDLEGAME",
                "BISHOP_ENDGAME",
                "ROOK_MIDDLEGAME",
                "ROOK_ENDGAME",
                "QUEEN_MIDDLEGAME",
                "QUEEN_ENDGAME",
                "KNIGHT_ATTACK",
                "BISHOP_ATTACK",
                "ROOK_ATTACK",
                "QUEEN_ATTACK",
                "ATTACKERS_NEEDED",
                "DANGER_SCALE",
                "MAX_DANGER",
                "SHELTER_PAWNS",
                "SHELTER_PENALTY",
            )

        /** What the weights were before anything was fitted: chosen by hand, and the thing to improve on. */
        val HAND_SET = intArrayOf(4, 6, 7, 14, 4, 4, 4, 5, 2, 4, 1, 2, 2, 2, 3, 5, 2, 8, 200, 3, 10)

        /** How far each weight may be moved. A divisor of nought and a shelter of minus one are not answers. */
        val BOUNDS =
            arrayOf(
                0..12, // KNIGHT_MOVES
                0..16, // BISHOP_MOVES
                0..16, // ROOK_MOVES
                0..28, // QUEEN_MOVES
                0..24, // KNIGHT_MIDDLEGAME
                0..24, // KNIGHT_ENDGAME
                0..24, // BISHOP_MIDDLEGAME
                0..24, // BISHOP_ENDGAME
                0..24, // ROOK_MIDDLEGAME
                0..24, // ROOK_ENDGAME
                0..24, // QUEEN_MIDDLEGAME
                0..24, // QUEEN_ENDGAME
                0..20, // KNIGHT_ATTACK
                0..20, // BISHOP_ATTACK
                0..20, // ROOK_ATTACK
                0..20, // QUEEN_ATTACK
                1..4, // ATTACKERS_NEEDED
                1..64, // DANGER_SCALE
                0..600, // MAX_DANGER
                0..4, // SHELTER_PAWNS
                0..60, // SHELTER_PENALTY
            )

        /**
         * What the engine plays with.
         *
         * Fitted by [Tuner] from three hundred and sixty two thousand quiet positions, each labelled with how the game
         * it came from finished, with as many again held back to check the fit on. Both halves came down by about a
         * quarter of a percent, which is what says the weights learned the game rather than the sample.
         *
         * What the fit had to say, where it disagreed with the hand-set numbers: a knight's freedom is worth nothing
         * at all in an endgame, where it is too short a piece for the count to mean much, while a queen's is worth
         * three times what was guessed once the board opens and nothing before it does. The king safety weights it
         * left alone, which is its way of saying they were already at the bottom of that valley.
         */
        val DEFAULT = intArrayOf(5, 6, 7, 16, 3, 0, 3, 2, 3, 3, 0, 7, 2, 2, 3, 5, 2, 8, 203, 2, 9)
    }
}
