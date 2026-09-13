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

        const val KING_MOVES = 21
        const val KING_MIDDLEGAME = 22
        const val KING_ENDGAME = 23
        const val KING_TROPISM_MIDDLEGAME = 24
        const val KING_TROPISM_ENDGAME = 25

        const val PASSED_MIDDLEGAME = 26
        const val PASSED_ENDGAME = 27
        const val PASSED_OWN_KING = 28
        const val PASSED_ENEMY_KING = 29

        const val ISOLATED_MIDDLEGAME = 30
        const val ISOLATED_ENDGAME = 31
        const val DOUBLED_MIDDLEGAME = 32
        const val DOUBLED_ENDGAME = 33
        const val BACKWARD_MIDDLEGAME = 34
        const val BACKWARD_ENDGAME = 35
        const val CONNECTED_MIDDLEGAME = 36
        const val CONNECTED_ENDGAME = 37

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
                "KING_MOVES",
                "KING_MIDDLEGAME",
                "KING_ENDGAME",
                "KING_TROPISM_MIDDLEGAME",
                "KING_TROPISM_ENDGAME",
                "PASSED_MIDDLEGAME",
                "PASSED_ENDGAME",
                "PASSED_OWN_KING",
                "PASSED_ENEMY_KING",
                "ISOLATED_MIDDLEGAME",
                "ISOLATED_ENDGAME",
                "DOUBLED_MIDDLEGAME",
                "DOUBLED_ENDGAME",
                "BACKWARD_MIDDLEGAME",
                "BACKWARD_ENDGAME",
                "CONNECTED_MIDDLEGAME",
                "CONNECTED_ENDGAME",
            )

        /**
         * What the weights were before anything was fitted: chosen by hand, and the thing to improve on.
         *
         * The king terms start at nothing rather than at a guess. They were added to answer a suite that said the
         * engine does not understand where its king belongs, and starting them at zero is what makes the fit's answer
         * worth reading: whatever it moves them to, it moved them there because the games said so.
         */
        val HAND_SET =
            intArrayOf(
                4, // KNIGHT_MOVES
                6, // BISHOP_MOVES
                7, // ROOK_MOVES
                14, // QUEEN_MOVES
                4, // KNIGHT_MIDDLEGAME
                4, // KNIGHT_ENDGAME
                4, // BISHOP_MIDDLEGAME
                5, // BISHOP_ENDGAME
                2, // ROOK_MIDDLEGAME
                4, // ROOK_ENDGAME
                1, // QUEEN_MIDDLEGAME
                2, // QUEEN_ENDGAME
                2, // KNIGHT_ATTACK
                2, // BISHOP_ATTACK
                3, // ROOK_ATTACK
                5, // QUEEN_ATTACK
                2, // ATTACKERS_NEEDED
                8, // DANGER_SCALE
                200, // MAX_DANGER
                3, // SHELTER_PAWNS
                10, // SHELTER_PENALTY
                3, // KING_MOVES
                0, // KING_MIDDLEGAME
                0, // KING_ENDGAME
                0, // KING_TROPISM_MIDDLEGAME
                0, // KING_TROPISM_ENDGAME
                0, // PASSED_MIDDLEGAME
                0, // PASSED_ENDGAME
                0, // PASSED_OWN_KING
                0, // PASSED_ENEMY_KING
                0, // ISOLATED_MIDDLEGAME
                0, // ISOLATED_ENDGAME
                0, // DOUBLED_MIDDLEGAME
                0, // DOUBLED_ENDGAME
                0, // BACKWARD_MIDDLEGAME
                0, // BACKWARD_ENDGAME
                0, // CONNECTED_MIDDLEGAME
                0, // CONNECTED_ENDGAME
            )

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
                0..8, // KING_MOVES
                -16..16, // KING_MIDDLEGAME
                -16..16, // KING_ENDGAME
                -4..4, // KING_TROPISM_MIDDLEGAME
                -4..4, // KING_TROPISM_ENDGAME
                0..24, // PASSED_MIDDLEGAME
                0..48, // PASSED_ENDGAME
                0..12, // PASSED_OWN_KING
                0..12, // PASSED_ENEMY_KING
                0..40, // ISOLATED_MIDDLEGAME
                0..40, // ISOLATED_ENDGAME
                0..40, // DOUBLED_MIDDLEGAME
                0..40, // DOUBLED_ENDGAME
                0..40, // BACKWARD_MIDDLEGAME
                0..40, // BACKWARD_ENDGAME
                0..20, // CONNECTED_MIDDLEGAME
                0..20, // CONNECTED_ENDGAME
            )

        /**
         * What the engine plays with.
         *
         * Fitted by [Tuner] from three hundred and sixty two thousand quiet positions, each labelled with how the game
         * it came from finished, with as many again held back to check the fit on. Both halves came down by about a
         * quarter of a percent when the mobility and king safety terms were first fitted, and by a further sixth of
         * one when the king activity terms were added on top, which is what says the weights learned the game rather
         * than the sample.
         *
         * What the first fit had to say, where it disagreed with the hand-set numbers: a knight's freedom is worth
         * nothing at all in an endgame, where it is too short a piece for the count to mean much, while a queen's is
         * worth three times what was guessed once the board opens and nothing before it does.
         *
         * The king terms were added afterwards to answer the Strategic Test Suite, which had the engine worst of all
         * at knowing where its king belongs, and what came back was not what was expected of them.
         *
         * Let loose on both halves, the fit made a king's **freedom** worth minus four in the middlegame and nothing
         * in the endgame: squares around a king are not somewhere to go but somewhere to be got at, which is a second
         * king safety term found by accident. It duplicated the one already there, dragging the shelter weights from
         * two pawns and nine a pawn down to one and five, and on the suite it was worth almost nothing while costing
         * sixteen best moves across the fifteen hundred. So freedom is held at nothing and not played.
         *
         * **Nearness to the pawns** is the half that works, at one a square in both halves. It takes the king activity
         * theme from 474 of a thousand to 546 and the whole suite from 794 best moves to 785, which is the shape of
         * the thing: a term that helps a great deal where it was aimed and costs a little everywhere else. Win At
         * Chess goes from 279 of 300 to 281 and the Eigenmann suite from seven of a hundred and eleven to five, which
         * on a suite that has swung between five and nine all week is no evidence of anything.
         *
         * A version with nearness in the endgame alone, at two a square and with every other weight held exactly where
         * it was, was also measured. It is the cleaner change and the better one on the games, a single weight moved
         * for the same eighteen hundredths of a percent off the held back error. It is not the one played, because on
         * the suite it costs three times as much: 9713 points of the fifteen thousand against 9804. Worth revisiting
         * against a match, which is the only judge that settles a disagreement like that one.
         *
         * Passed pawns came next, and are the largest thing the fit has been given to say yet: with every other weight
         * held exactly where it was, the held back error came down by nearly two thirds of a percent, against a sixth
         * of one for the king terms and a quarter for mobility and king safety together. The suite had been saying as
         * much for a while. Its weakest themes were the ones about pawn majorities and where they were going, and
         * nothing in the evaluation had ever looked at a pawn except to ask whether one was still standing beside its
         * king.
         *
         * Two of its four numbers are worth reading. A passed pawn is worth **nothing at all** in the middlegame and
         * seven a rank in the endgame, which is the fit arriving unprompted at the oldest piece of endgame advice
         * there is: a passer is a promise about a game with few pieces left, and while the board is full it is as
         * often a weakness as an asset. And a king of its own beside it is worth more than the other king being far
         * away, five against two, which is the same thing said from the other end: seeing a passer home is worth more
         * than chasing one down.
         *
         * Then everything was fitted together, which is the first time the whole set has been let loose at once since
         * the tables and the shelter were the only things in it. Another quarter of a percent off the held back error,
         * and — for the first time in any of this — the suites agreed rather than argued: Win At Chess 283 to 286, the
         * Strategic Test Suite 9829 to 9928, the Eigenmann five to seven.
         *
         * It moved two things that are worth knowing about rather than merely recording.
         *
         * The mobility baselines went to nothing. They were there so that a piece with ordinary freedom scored nothing
         * either way and only the trapped and the rampant were paid; at nought, every piece is paid for every square
         * it can see, which is a count that rises with the material still on the board. Some of what mobility now says
         * is therefore a second and quieter way of saying how many pieces there are. It measured better and it is
         * played, but it is not the term it was written to be, and a set of positions filtered to be quiet is exactly
         * the place where that difference would fail to show.
         *
         * The pawn shelter was switched off. [SHELTER_PAWNS] at nought leaves nothing for [SHELTER_PENALTY] to
         * multiply, and [KING_MIDDLEGAME] at minus five has taken the work over: a king with room around it is a king
         * without cover, which is the same observation reached by counting squares instead of pawns. That weight was
         * held at nought once before, when it cost the suite sixteen best moves; with the passed pawns in place it
         * pays. Terms that overlap are settled by whichever the fit can make most of, and that answer moves as the
         * terms around it move.
         */
        val DEFAULT =
            intArrayOf(
                0, // KNIGHT_MOVES
                0, // BISHOP_MOVES
                0, // ROOK_MOVES
                5, // QUEEN_MOVES
                4, // KNIGHT_MIDDLEGAME
                1, // KNIGHT_ENDGAME
                4, // BISHOP_MIDDLEGAME
                2, // BISHOP_ENDGAME
                4, // ROOK_MIDDLEGAME
                3, // ROOK_ENDGAME
                0, // QUEEN_MIDDLEGAME
                7, // QUEEN_ENDGAME
                3, // KNIGHT_ATTACK
                2, // BISHOP_ATTACK
                3, // ROOK_ATTACK
                5, // QUEEN_ATTACK
                2, // ATTACKERS_NEEDED
                8, // DANGER_SCALE
                207, // MAX_DANGER
                1, // SHELTER_PAWNS
                3, // SHELTER_PENALTY
                3, // KING_MOVES
                -5, // KING_MIDDLEGAME
                -1, // KING_ENDGAME
                1, // KING_TROPISM_MIDDLEGAME
                1, // KING_TROPISM_ENDGAME
                0, // PASSED_MIDDLEGAME
                11, // PASSED_ENDGAME
                7, // PASSED_OWN_KING
                3, // PASSED_ENEMY_KING
                5, // ISOLATED_MIDDLEGAME
                4, // ISOLATED_ENDGAME
                0, // DOUBLED_MIDDLEGAME
                26, // DOUBLED_ENDGAME
                6, // BACKWARD_MIDDLEGAME
                1, // BACKWARD_ENDGAME
                4, // CONNECTED_MIDDLEGAME
                0, // CONNECTED_ENDGAME
            )
    }
}
