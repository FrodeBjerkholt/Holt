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
import no.bjerkholt.frode.holt.core.Color
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.Square

internal class HistoryHeuristicTest :
    FunSpec({
        val move = Move(Square.g1, Square.f3)
        val other = Move(Square.b1, Square.c3)

        test("a move that has not been tried scores nothing") {
            HistoryHeuristic().score(Color.WHITE, move) shouldEqual 0
        }

        test("a cutoff raises the move and a failure lowers it") {
            val history = HistoryHeuristic()

            history.reward(Color.WHITE, move, Depth(6))
            history.score(Color.WHITE, move) shouldBeGreaterThan 0

            history.penalize(Color.WHITE, other, Depth(6))
            history.score(Color.WHITE, other) shouldBeLessThan 0
        }

        test("a lesser occasion at its full weight teaches what a cutoff does, and at half weight half as much") {
            val cutoff = HistoryHeuristic()
            val full = HistoryHeuristic()
            val half = HistoryHeuristic()

            cutoff.reward(Color.WHITE, move, Depth(6))
            full.reward(Color.WHITE, move, Depth(6), HistoryWeight(HistoryWeight.FULL_PERCENT))
            half.reward(Color.WHITE, move, Depth(6), HistoryWeight(50))

            full.score(Color.WHITE, move) shouldEqual cutoff.score(Color.WHITE, move)
            half.score(Color.WHITE, move) shouldEqual HistoryHeuristic.bonusFor(Depth(6)) / 2
        }

        test("the continuation table takes a weighted malus as far down as the bonus goes up") {
            val table = ContinuationHistory()
            val previous = MoveContext.of(Piece(0), Square.e4)
            val piece = Piece(3)

            table.penalize(previous, piece, move, Depth(5), HistoryWeight(HistoryWeight.FULL_PERCENT))

            table.score(previous, piece, move) shouldEqual -HistoryHeuristic.bonusFor(Depth(5))
        }

        test("a move context knows the piece that made it") {
            MoveContext.of(Piece(7), Square.f3).piece shouldEqual Piece(7)
            MoveContext.NONE.piece shouldEqual Piece.NONE
        }

        test("a deeper cutoff counts for more than a shallow one") {
            val history = HistoryHeuristic()

            history.reward(Color.WHITE, move, Depth(8))
            history.reward(Color.WHITE, other, Depth(2))

            history.score(Color.WHITE, move) shouldBeGreaterThan history.score(Color.WHITE, other)
        }

        test("a cutoff moves a score by a fixed amount a ply up to a cap, or by the square of the depth as before") {
            HistoryHeuristic.bonusFor(Depth(1)) shouldEqual HistoryHeuristic.BONUS_PER_PLY
            HistoryHeuristic.bonusFor(Depth(4)) shouldEqual 4 * HistoryHeuristic.BONUS_PER_PLY
            HistoryHeuristic.bonusFor(Depth(100)) shouldEqual HistoryHeuristic.BONUS_CAP

            HistoryHeuristic.bonusFor(Depth(4), linear = false) shouldEqual 16
            HistoryHeuristic.bonusFor(Depth(1000), linear = false) shouldEqual HistoryHeuristic.MAX_SCORE
        }

        test("a table told to move its scores as before does so") {
            val linear = HistoryHeuristic(linear = true).also { it.reward(Color.WHITE, move, Depth(4)) }
            val squared = HistoryHeuristic(linear = false).also { it.reward(Color.WHITE, move, Depth(4)) }

            linear.score(Color.WHITE, move) shouldEqual 4 * HistoryHeuristic.BONUS_PER_PLY
            squared.score(Color.WHITE, move) shouldEqual 16
        }

        test("scores stay inside their limit however often a move is rewarded") {
            val history = HistoryHeuristic()

            repeat(1000) { history.reward(Color.WHITE, move, Depth(64)) }
            history.score(Color.WHITE, move) shouldBeInRange 1..HistoryHeuristic.MAX_SCORE

            repeat(1000) { history.penalize(Color.WHITE, move, Depth(64)) }
            history.score(Color.WHITE, move) shouldBeInRange -HistoryHeuristic.MAX_SCORE..-1
        }

        test("a lesser occasion at the heaviest weight a run may set never moves a score past its limit") {
            // This table keeps its scores in ints, so nothing comes round, but three times a bonus
            // at the limit is three times past it, and the next update would carry the score away
            // from the limit rather than towards it.
            val history = HistoryHeuristic(linear = false)

            history.reward(Color.WHITE, move, Depth(127), HistoryWeight(300))
            history.score(Color.WHITE, move) shouldBeInRange 1..HistoryHeuristic.MAX_SCORE
        }

        test("the two sides are kept apart") {
            val history = HistoryHeuristic()

            history.reward(Color.WHITE, move, Depth(6))

            history.score(Color.BLACK, move) shouldEqual 0
        }

        test("from and to squares both matter") {
            val history = HistoryHeuristic()

            history.reward(Color.WHITE, Move(Square.g1, Square.f3), Depth(6))

            history.score(Color.WHITE, Move(Square.g1, Square.h3)) shouldEqual 0
            history.score(Color.WHITE, Move(Square.b1, Square.f3)) shouldEqual 0
        }

        test("clearing forgets everything") {
            val history = HistoryHeuristic()

            history.reward(Color.WHITE, move, Depth(6))
            history.clear()

            history.score(Color.WHITE, move) shouldEqual 0
        }
    })
