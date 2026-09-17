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

        const val ROOK_OPEN_MIDDLEGAME = 38
        const val ROOK_OPEN_ENDGAME = 39
        const val ROOK_SEMI_OPEN_MIDDLEGAME = 40
        const val ROOK_SEMI_OPEN_ENDGAME = 41

        const val BISHOP_PAIR_MIDDLEGAME = 42
        const val BISHOP_PAIR_ENDGAME = 43

        const val CANDIDATE_MIDDLEGAME = 44
        const val CANDIDATE_ENDGAME = 45

        const val MAJORITY_MIDDLEGAME = 46
        const val MAJORITY_ENDGAME = 47

        const val THREAT_PAWN_MIDDLEGAME = 48
        const val THREAT_PAWN_ENDGAME = 49

        const val THREAT_MINOR_MIDDLEGAME = 50
        const val THREAT_MINOR_ENDGAME = 51

        const val THREAT_ROOK_MIDDLEGAME = 52
        const val THREAT_ROOK_ENDGAME = 53

        const val HANGING_MIDDLEGAME = 54
        const val HANGING_ENDGAME = 55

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
                "ROOK_OPEN_MIDDLEGAME",
                "ROOK_OPEN_ENDGAME",
                "ROOK_SEMI_OPEN_MIDDLEGAME",
                "ROOK_SEMI_OPEN_ENDGAME",
                "BISHOP_PAIR_MIDDLEGAME",
                "BISHOP_PAIR_ENDGAME",
                "CANDIDATE_MIDDLEGAME",
                "CANDIDATE_ENDGAME",
                "MAJORITY_MIDDLEGAME",
                "MAJORITY_ENDGAME",
                "THREAT_PAWN_MIDDLEGAME",
                "THREAT_PAWN_ENDGAME",
                "THREAT_MINOR_MIDDLEGAME",
                "THREAT_MINOR_ENDGAME",
                "THREAT_ROOK_MIDDLEGAME",
                "THREAT_ROOK_ENDGAME",
                "HANGING_MIDDLEGAME",
                "HANGING_ENDGAME",
            )

        /**
         * What the weights were before anything was fitted: chosen by hand, and the thing to improve on.
         *
         * Every term added since the first fit starts at nothing rather than at a guess: the king terms, the pawn
         * structure, the rooks on open files, the bishop pair and the threats. Starting them at zero is what makes the
         * fit's answer worth reading: whatever it moves them to, it moved them there because the games said so.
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
                0, // ROOK_OPEN_MIDDLEGAME
                0, // ROOK_OPEN_ENDGAME
                0, // ROOK_SEMI_OPEN_MIDDLEGAME
                0, // ROOK_SEMI_OPEN_ENDGAME
                0, // BISHOP_PAIR_MIDDLEGAME
                0, // BISHOP_PAIR_ENDGAME
                0, // CANDIDATE_MIDDLEGAME
                0, // CANDIDATE_ENDGAME
                0, // MAJORITY_MIDDLEGAME
                0, // MAJORITY_ENDGAME
                0, // THREAT_PAWN_MIDDLEGAME
                0, // THREAT_PAWN_ENDGAME
                0, // THREAT_MINOR_MIDDLEGAME
                0, // THREAT_MINOR_ENDGAME
                0, // THREAT_ROOK_MIDDLEGAME
                0, // THREAT_ROOK_ENDGAME
                0, // HANGING_MIDDLEGAME
                0, // HANGING_ENDGAME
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
                0..100, // ROOK_OPEN_MIDDLEGAME
                0..100, // ROOK_OPEN_ENDGAME
                0..100, // ROOK_SEMI_OPEN_MIDDLEGAME
                0..100, // ROOK_SEMI_OPEN_ENDGAME
                0..80, // BISHOP_PAIR_MIDDLEGAME
                0..80, // BISHOP_PAIR_ENDGAME
                0..40, // CANDIDATE_MIDDLEGAME
                0..40, // CANDIDATE_ENDGAME
                0..80, // MAJORITY_MIDDLEGAME
                0..80, // MAJORITY_ENDGAME
                0..100, // THREAT_PAWN_MIDDLEGAME
                0..100, // THREAT_PAWN_ENDGAME
                0..100, // THREAT_MINOR_MIDDLEGAME
                0..100, // THREAT_MINOR_ENDGAME
                0..100, // THREAT_ROOK_MIDDLEGAME
                0..100, // THREAT_ROOK_ENDGAME
                0..100, // HANGING_MIDDLEGAME
                0..100, // HANGING_ENDGAME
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
         *
         * Rooks on open files and the bishop pair came after the rest of the pawn structure: six weights, started at
         * nothing, and the second largest thing the fit has been given after the passed pawns. Fitted alone, with the
         * other thirty eight held exactly where they were, they took nearly half a percent off the held back error,
         * from 0.059582 to 0.059297. Fitted together with everything else, two thirds of one, to 0.059188. The open
         * file weight in the middlegame landed on forty, which was then the edge of what it was allowed, so the edge
         * was moved out to a hundred and the whole set fitted again from where it stood. Nothing moved: forty is where
         * it wants to be and not where it was stopped.
         *
         * The **bishop pair** came out at thirty in the middlegame and fifty one in the endgame, the textbook answer
         * arrived at from the games: two bishops are worth more the emptier the board, with less in their way.
         *
         * The **rooks** did not give the textbook answer. An open file is worth forty in the middlegame and nothing in
         * the endgame, while a semi-open one is worth seven and nineteen, so in an endgame a rook facing an enemy pawn
         * is paid and a rook facing nothing is not. The likeliest reading, and it is only a reading, is that mobility
         * has already paid the rook on the open file for every square it sees, leaving this term nothing to add in an
         * endgame except that the semi-open rook has a pawn to attack. Fitting again with the rook's endgame mobility
         * held at nothing would settle it, and has not been done.
         *
         * The joint fit also moved two of the things described above. The shelter is stronger than it has been, at two
         * pawns and six a pawn against one and three, and the bishop's and queen's mobility baselines are three and
         * two where they were nothing and five. The new terms touch neither; both are the fit settling an overlap
         * between older terms differently once it had more to work with.
         *
         * On the suites it is a step forward that the suites cannot confirm. The Strategic Test Suite went from 10106
         * points to 10156 and from 825 best moves to 837, which paired position by position is a t of 0.37. Its worst
         * theme, the advancement of the f, g and h pawns, gained the most of any, 483 to 563 of a thousand; that may
         * owe more to the stronger shelter than to either new term, and the two have not been separated. Win At Chess
         * at a million nodes went from 288 to 284 and ERET at twenty million from 11 to 12, and both of those move by
         * more than that when nothing at all has changed but a constant the search reads. The held back error is the
         * measurement here, and the suites are the check that nothing has gone badly wrong.
         *
         * Candidate passed pawns and pawn majorities came next: four weights, started at nothing, and the smallest
         * thing the fit has been given so far. Fitted alone they took a tenth of a percent off the held back error,
         * and fitted with everything else a ninth, from 0.059188 to 0.059124, with nothing landing on a bound.
         *
         * The **outside majority** is where all of that came from. It is worth sixteen in the endgame and nothing
         * before: a majority on the wing far from the enemy king, one able to make a passed pawn, pays once there is
         * little left to stop that pawn but the king. That is the endgame advice as it has always been written.
         *
         * The **candidate passed pawn** is worth one a rank in the middlegame and nothing in the endgame, which is to
         * say nothing. In case the majority had simply taken its value from it, it was fitted again with the majority
         * held at nothing, and it came to one a rank in both halves and a hundredth of a percent. So the games do not
         * pay a pawn for being on its way to passed, only for being passed. It stays in anyway, because the majority
         * needs it: a majority with no candidate in it cannot make a passer, and that test is what keeps a crippled
         * majority from being paid.
         *
         * The suites liked it more than the fit did. The Strategic Test Suite went from 10156 points to 10325 and from
         * 837 best moves to 854, a t of 1.36 paired position by position and the largest move on it yet, though still
         * short of what it can resolve. The gains were not where they were aimed: simplification, offering it, and
         * open files each gained forty odd points of a thousand, while the two pawn advancement themes and king
         * activity barely moved. Deciding whether to trade into an endgame is exactly where knowing which pawn endgame
         * is won would help, but that is a reading and has not been tested. Win At Chess went from 284 to 283.
         *
         * And ERET, the suite this was aimed at, went the wrong way: 13 of 111 at thirty million nodes before, 10
         * after, with its endgame positions going from 4 solved to 2. Eleven positions changed hands, nearly all at
         * the same depth, which is the same churn a change of search constant produces, so it is no evidence the terms
         * do harm. It is plain evidence they do not do what they were added for: the endgames ERET is missing are not
         * missed for want of knowing about majorities.
         *
         * Threats came next: eight weights, a middlegame and an endgame one each for a piece attacked by a pawn, a
         * rook or queen attacked by a knight or bishop, a queen attacked by a rook, and a piece attacked by anything
         * and defended by nothing, all read off the attacks the mobility walk had already worked out. See
         * [DefaultEvaluator.threatened]. They are the largest thing the fit has been given since the passed pawns.
         * Fitted alone, with everything else held, they took the held back error from 0.059123 to 0.058798, and fitted
         * with everything else to 0.058784, more than half a percent.
         *
         * What they came to is a middlegame term. A piece **attacked by a pawn** costs 53, a **queen attacked by a
         * rook** 42, and a **rook or queen attacked by a minor piece** 22, and all three are worth nothing in the
         * endgame, where their weights stayed at nothing even when they were allowed below it. A piece left
         * **hanging** costs 6 in the middlegame and 5 in the endgame, little next to the others. The likeliest
         * reading, and it is only a reading, is that a piece attacked by something worth less than itself is already
         * paid for, and that a piece nothing defends is as often attacked by nothing worth fearing.
         *
         * The joint fit moved the older weights by a point or two, apart from three: the pawn shelter went from 7 a
         * pawn to 10, the most king danger can come to from 210 to 220, and a doubled pawn in the middlegame from 1
         * to 5.
         *
         * The Strategic Test Suite agreed with the fit more clearly than it has with any term before: 11105 points to
         * 11267 at a million nodes, a t of 1.20 paired position by position, and 11241 given the same time, the
         * threats costing about 4 percent of the speed. The advancement of the a, b and c pawns gained most, and open
         * files after it. Win At Chess stayed at 291. ERET at twelve million nodes on four threads solved 16 against
         * 14 and 20 for two runs without them, which is inside what it swings by, and found its answers a little later
         * than both, a t of about one against each.
         *
         * The search noticed them too. The shortcuts that judge a node by its evaluation save less with the threats in
         * it: over the shortcut test positions and every twentieth one of Win At Chess, to depths seven to nine,
         * reverse futility pruning went from saving 58 percent of the nodes to 38, and late move pruning from 35
         * to 18. A piece attacked on one ply and moved away on the next swings the evaluation by fifty either way, and
         * nothing here asks whose move it is. Threats weighed by whose move it is are the obvious thing to try next.
         *
         * The same weights were then fitted to a different answer. Each of the 725 thousand positions was given the
         * expected score Stockfish 17.1 puts on it, its NNUE evaluation passed through its own win rate model, and
         * every weight was let loose against those instead of against how the games finished; see
         * [Positions.EXPECTED]. A result is one noisy sample of what a position was worth and a strong engine's
         * expected score is an estimate of the same thing, so the two fits ought to agree, and mostly they did. The
         * held back error against the expected scores came down by two thirds of a percent, from 0.028319 to 0.028138,
         * and the weights moved by a point or two, with the threats the exception: a queen attacked by a rook went
         * from 42 to 68, a rook or queen attacked by a minor piece from 22 to 36, a hanging piece from 6 and 5 to 18
         * and 11, and a piece attacked by a pawn gained 18 in the endgame. A doubled pawn in the middlegame went from
         * 5 to 13.
         *
         * Those weights are not the ones played. They predict the results themselves slightly worse on the held back
         * half, 0.058893 against 0.058783, and the suites could not tell the two sets apart: the Strategic Test Suite
         * 11267 to 11177, a t of minus 0.68, Win At Chess 291 to 290, and ERET 19 against 16 and 14 for two runs of
         * the weights played, with the answers found no sooner. What the second answer is for is the terms still to
         * come, small ones that a result is too noisy to weigh.
         */
        val DEFAULT =
            intArrayOf(
                0, // KNIGHT_MOVES
                3, // BISHOP_MOVES
                0, // ROOK_MOVES
                1, // QUEEN_MOVES
                6, // KNIGHT_MIDDLEGAME
                2, // KNIGHT_ENDGAME
                5, // BISHOP_MIDDLEGAME
                2, // BISHOP_ENDGAME
                3, // ROOK_MIDDLEGAME
                3, // ROOK_ENDGAME
                0, // QUEEN_MIDDLEGAME
                7, // QUEEN_ENDGAME
                2, // KNIGHT_ATTACK
                2, // BISHOP_ATTACK
                3, // ROOK_ATTACK
                5, // QUEEN_ATTACK
                2, // ATTACKERS_NEEDED
                7, // DANGER_SCALE
                220, // MAX_DANGER
                2, // SHELTER_PAWNS
                10, // SHELTER_PENALTY
                3, // KING_MOVES
                -3, // KING_MIDDLEGAME
                -1, // KING_ENDGAME
                0, // KING_TROPISM_MIDDLEGAME
                1, // KING_TROPISM_ENDGAME
                1, // PASSED_MIDDLEGAME
                10, // PASSED_ENDGAME
                7, // PASSED_OWN_KING
                3, // PASSED_ENEMY_KING
                6, // ISOLATED_MIDDLEGAME
                4, // ISOLATED_ENDGAME
                5, // DOUBLED_MIDDLEGAME
                27, // DOUBLED_ENDGAME
                5, // BACKWARD_MIDDLEGAME
                0, // BACKWARD_ENDGAME
                5, // CONNECTED_MIDDLEGAME
                0, // CONNECTED_ENDGAME
                43, // ROOK_OPEN_MIDDLEGAME
                0, // ROOK_OPEN_ENDGAME
                5, // ROOK_SEMI_OPEN_MIDDLEGAME
                24, // ROOK_SEMI_OPEN_ENDGAME
                30, // BISHOP_PAIR_MIDDLEGAME
                54, // BISHOP_PAIR_ENDGAME
                1, // CANDIDATE_MIDDLEGAME
                0, // CANDIDATE_ENDGAME
                0, // MAJORITY_MIDDLEGAME
                17, // MAJORITY_ENDGAME
                53, // THREAT_PAWN_MIDDLEGAME
                0, // THREAT_PAWN_ENDGAME
                22, // THREAT_MINOR_MIDDLEGAME
                0, // THREAT_MINOR_ENDGAME
                42, // THREAT_ROOK_MIDDLEGAME
                0, // THREAT_ROOK_ENDGAME
                6, // HANGING_MIDDLEGAME
                5, // HANGING_ENDGAME
            )
    }
}
