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

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual

internal class CandidatePassedPawnTest :
    FunSpec({
        /**
         * What the candidate passed pawn term alone makes of a position, from white's point of view.
         *
         * The difference between an evaluator playing the term and one whose weights for it are nothing. Every
         * position here has kings and pawns only, which leaves the evaluation entirely to its endgame half, so the
         * answer is the weight times how far each candidate has come with nothing rounded away.
         */
        fun candidates(fen: String, worth: Int): Int {
            val position = DefaultChess().apply { load(FEN(fen)) }

            fun evaluator(worth: Int): DefaultEvaluator {
                val weights = Weights()
                weights[Weights.CANDIDATE_MIDDLEGAME] = worth
                weights[Weights.CANDIDATE_ENDGAME] = worth

                return DefaultEvaluator(position, position.whiteSide, position.blackSide, weights)
            }

            return evaluator(worth).evaluate() - evaluator(0).evaluate()
        }

        test("a term whose weights are nothing is worth nothing") {
            candidates("4k3/8/2p5/8/1PP5/8/8/4K3 w - -", worth = 0) shouldEqual 0
        }

        test("a pawn with nothing ahead on its file and a friend beside it for every enemy ahead is a candidate") {
            // b4 and c4 against c6. The b pawn has the c6 pawn ahead of it on a file beside it and
            // the c4 pawn beside it to trade that one off, so b4 is a candidate three ranks up.
            candidates("4k3/8/2p5/8/1PP5/8/8/4K3 w - -", worth = 10) shouldEqual 30
        }

        test("the further it has come the more it is worth") {
            // The same pawns one rank on: b5 and c5 against c7.
            candidates("4k3/2p5/8/1PP5/8/8/8/4K3 w - -", worth = 10) shouldEqual 40
        }

        test("a pawn with an enemy pawn in front of it on its own file is never a candidate") {
            // c4 against c6, both of them blocked by the other.
            candidates("4k3/8/2p5/8/2P5/8/8/4K3 w - -", worth = 10) shouldEqual 0
        }

        test("a pawn outnumbered on the files beside it is not a candidate") {
            // b4 against a6 and c6: two pawns to get past and nobody to help.
            candidates("4k3/8/p1p5/8/1P6/8/8/4K3 w - -", worth = 10) shouldEqual 0
        }

        test("a passed pawn is paid as a passed pawn and not as a candidate as well") {
            candidates("4k3/7p/8/8/1P6/8/8/4K3 w - -", worth = 10) shouldEqual 0
        }

        test("only the front pawn of a doubled pair is a candidate, since the one behind cannot get past it") {
            // b2 and b3 with a2 against a6. The b3 pawn is the candidate, two ranks up; the b2 pawn
            // behind it is going nowhere the b3 pawn does not go first.
            candidates("4k3/8/p7/8/8/1P6/PP6/4K3 w - -", worth = 10) shouldEqual 20
        }

        test("the enemy candidate is taken away rather than added") {
            // The first position turned round: b5 and c5 against c3, three ranks up for black.
            candidates("4k3/8/8/1pp5/8/2P5/8/4K3 w - -", worth = 10) shouldEqual -30
        }
    })

internal class PawnMajorityTest :
    FunSpec({
        /** What the outside majority term alone makes of a position, from white's point of view. */
        fun majority(fen: String, worth: Int): Int {
            val position = DefaultChess().apply { load(FEN(fen)) }

            fun evaluator(worth: Int): DefaultEvaluator {
                val weights = Weights()
                weights[Weights.MAJORITY_MIDDLEGAME] = worth
                weights[Weights.MAJORITY_ENDGAME] = worth

                return DefaultEvaluator(position, position.whiteSide, position.blackSide, weights)
            }

            return evaluator(worth).evaluate() - evaluator(0).evaluate()
        }

        test("a term whose weights are nothing is worth nothing") {
            majority("6k1/p7/8/8/8/8/PP6/6K1 w - -", worth = 0) shouldEqual 0
        }

        test("a majority on the wing away from the enemy king that can make a passed pawn is paid") {
            // a2 and b2 against a7 with black castled short. The b pawn is a candidate, so the
            // majority can make a passer, and the king that would have to stop it is on g8.
            majority("6k1/p7/8/8/8/8/PP6/6K1 w - -", worth = 40) shouldEqual 40
        }

        test("the same majority with the enemy king standing beside it is not paid") {
            majority("1k6/p7/8/8/8/8/PP6/6K1 w - -", worth = 40) shouldEqual 0
        }

        test("a majority that cannot make a passed pawn is not paid, however many pawns are in it") {
            // a2 and a3 against a7: more pawns, but doubled and blocked, so no candidate.
            majority("6k1/p7/8/8/8/P7/P7/6K1 w - -", worth = 40) shouldEqual 0
        }

        test("a king on the d file is on the queenside and one on the e file is on the kingside") {
            majority("3k4/p7/8/8/8/8/PP6/6K1 w - -", worth = 40) shouldEqual 0
            majority("4k3/p7/8/8/8/8/PP6/6K1 w - -", worth = 40) shouldEqual 40
        }

        test("the enemy outside majority is taken away rather than added") {
            majority("6k1/pp6/8/8/8/8/P7/6K1 w - -", worth = 40) shouldEqual -40
        }

        test("an outside majority each cancels out") {
            // White's f and g pawns against g7 with black's king on b8, and black's a and b pawns
            // against a2 with white's king on g1: each majority is on the far wing from the king
            // that would have to stop it.
            majority("1k6/pp4p1/8/8/8/8/P4PP1/6K1 w - -", worth = 40) shouldEqual 0
        }
    })
