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
package no.bjerkholt.frode.holt.search

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.ints.shouldBeInRange
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.Square

internal class ContinuationHistoryTest :
    FunSpec({
        // Black's knight has just landed on f5, and white's knight and bishop moves are scored as
        // answers to it.
        val knightToF5 = MoveContext.of(Piece.BLACK_KNIGHT, Square.f5)
        val queenToF5 = MoveContext.of(Piece.BLACK_QUEEN, Square.f5)
        val answer = Move(Square.g3, Square.e2)
        val other = Move(Square.c1, Square.d2)

        test("an answer that has not been tried scores nothing") {
            ContinuationHistory().score(knightToF5, Piece.WHITE_KNIGHT, answer) shouldEqual 0
        }

        test("a cutoff raises the answer and a failure lowers it") {
            val continuation = ContinuationHistory()

            continuation.reward(knightToF5, Piece.WHITE_KNIGHT, answer, Depth(6))
            continuation.score(knightToF5, Piece.WHITE_KNIGHT, answer) shouldBeGreaterThan 0

            continuation.penalize(knightToF5, Piece.WHITE_BISHOP, other, Depth(6))
            continuation.score(knightToF5, Piece.WHITE_BISHOP, other) shouldBeLessThan 0
        }

        test("an answer is only known as the answer to the move it followed") {
            val continuation = ContinuationHistory()

            continuation.reward(knightToF5, Piece.WHITE_KNIGHT, answer, Depth(6))

            continuation.score(queenToF5, Piece.WHITE_KNIGHT, answer) shouldEqual 0
        }

        test("the piece making the answer matters as well as where it goes") {
            val continuation = ContinuationHistory()

            continuation.reward(knightToF5, Piece.WHITE_KNIGHT, answer, Depth(6))

            continuation.score(knightToF5, Piece.WHITE_BISHOP, answer) shouldEqual 0
            continuation.score(knightToF5, Piece.WHITE_KNIGHT, Move(Square.g3, Square.h5)) shouldEqual 0
        }

        test("scores stay inside their limit however often an answer is rewarded") {
            val continuation = ContinuationHistory()

            repeat(1000) { continuation.reward(knightToF5, Piece.WHITE_KNIGHT, answer, Depth(64)) }
            continuation.score(knightToF5, Piece.WHITE_KNIGHT, answer) shouldBeInRange 1..ContinuationHistory.MAX_SCORE

            repeat(1000) { continuation.penalize(knightToF5, Piece.WHITE_KNIGHT, answer, Depth(64)) }
            continuation.score(knightToF5, Piece.WHITE_KNIGHT, answer) shouldBeInRange
                -ContinuationHistory.MAX_SCORE..-1
        }

        test("a lesser occasion at the heaviest weight a run may set never carries a score out of its limit") {
            // Three times a bonus already at the limit is past what a short holds, and each score
            // came round to the other side of nought.
            val continuation = ContinuationHistory(linear = false)

            continuation.reward(knightToF5, Piece.WHITE_KNIGHT, answer, Depth(127), HistoryWeight(300))
            continuation.score(knightToF5, Piece.WHITE_KNIGHT, answer) shouldBeInRange 1..ContinuationHistory.MAX_SCORE

            continuation.penalize(queenToF5, Piece.WHITE_KNIGHT, answer, Depth(127), HistoryWeight(300))
            continuation.score(queenToF5, Piece.WHITE_KNIGHT, answer) shouldBeInRange
                -ContinuationHistory.MAX_SCORE..-1
        }

        test("without a move before it there is nothing to learn or to know") {
            val continuation = ContinuationHistory()

            continuation.reward(MoveContext.NONE, Piece.WHITE_KNIGHT, answer, Depth(6))

            continuation.score(MoveContext.NONE, Piece.WHITE_KNIGHT, answer) shouldEqual 0
            continuation.score(knightToF5, Piece.WHITE_KNIGHT, answer) shouldEqual 0
        }

        test("clearing forgets everything") {
            val continuation = ContinuationHistory()

            continuation.reward(knightToF5, Piece.WHITE_KNIGHT, answer, Depth(6))
            continuation.clear()

            continuation.score(knightToF5, Piece.WHITE_KNIGHT, answer) shouldEqual 0
        }
    })
