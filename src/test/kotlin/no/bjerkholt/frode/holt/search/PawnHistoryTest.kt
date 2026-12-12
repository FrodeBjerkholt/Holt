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
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.equals.shouldNotEqual
import io.kotest.matchers.ints.shouldBeInRange
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.PawnKey
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.Square

internal class PawnHistoryTest :
    FunSpec({
        // Two structures that differ by one white pawn, on e4 or on e3, and a knight that wants d5:
        // a hole with the pawn on e4 not guarding it either way, but the point is only that the two
        // are told apart.
        val e4 = PawnHistory.bucketOf(PawnKey().toggle(Piece.WHITE_PAWN, Square.e4))
        val e3 = PawnHistory.bucketOf(PawnKey().toggle(Piece.WHITE_PAWN, Square.e3))
        val knightToD5 = Move(Square.f4, Square.d5)
        val bishopToD3 = Move(Square.e2, Square.d3)

        test("a move that has not been tried scores nothing") {
            PawnHistory().score(e4, Piece.WHITE_KNIGHT, knightToD5) shouldEqual 0
        }

        test(
            "a cutoff raises the move and a failure lowers it, each by the bonus the other quiet tables are moved by"
        ) {
            val pawns = PawnHistory()

            pawns.reward(e4, Piece.WHITE_KNIGHT, knightToD5, Depth(6))
            pawns.score(e4, Piece.WHITE_KNIGHT, knightToD5) shouldEqual PawnHistory.bonusFor(Depth(6))

            pawns.penalize(e4, Piece.WHITE_BISHOP, bishopToD3, Depth(6))
            pawns.score(e4, Piece.WHITE_BISHOP, bishopToD3) shouldEqual -PawnHistory.bonusFor(Depth(6))

            // At the unit scale the tables are written with, the bonus is the other tables' own.
            if (PawnHistory.BONUS_SCALE == PawnHistory.UNIT_WEIGHT) {
                PawnHistory.bonusFor(Depth(6)) shouldEqual HistoryHeuristic.bonusFor(Depth(6))
            }
        }

        test("a second cutoff moves a score less than the first, as the score nears its limit") {
            val pawns = PawnHistory()

            pawns.reward(e4, Piece.WHITE_KNIGHT, knightToD5, Depth(8))
            val first = pawns.score(e4, Piece.WHITE_KNIGHT, knightToD5)
            pawns.reward(e4, Piece.WHITE_KNIGHT, knightToD5, Depth(8))
            val second = pawns.score(e4, Piece.WHITE_KNIGHT, knightToD5) - first

            second shouldBeGreaterThan 0
            second shouldBeLessThan first
        }

        test("two pawn structures are filed apart, and what is learnt under one is not seen under the other") {
            e4 shouldNotEqual e3

            val pawns = PawnHistory()

            pawns.reward(e4, Piece.WHITE_KNIGHT, knightToD5, Depth(6))

            pawns.score(e3, Piece.WHITE_KNIGHT, knightToD5) shouldEqual 0
        }

        test("the piece making the move matters as well as where it goes") {
            val pawns = PawnHistory()

            pawns.reward(e4, Piece.WHITE_KNIGHT, knightToD5, Depth(6))

            pawns.score(e4, Piece.WHITE_BISHOP, knightToD5) shouldEqual 0
            pawns.score(e4, Piece.WHITE_KNIGHT, Move(Square.f4, Square.e6)) shouldEqual 0
        }

        test("scores stay inside their limit however often a move is rewarded or held against") {
            val pawns = PawnHistory()

            repeat(1000) { pawns.reward(e4, Piece.WHITE_KNIGHT, knightToD5, Depth(64)) }
            pawns.score(e4, Piece.WHITE_KNIGHT, knightToD5) shouldBeInRange 1..PawnHistory.MAX_SCORE

            repeat(1000) { pawns.penalize(e4, Piece.WHITE_KNIGHT, knightToD5, Depth(64)) }
            pawns.score(e4, Piece.WHITE_KNIGHT, knightToD5) shouldBeInRange -PawnHistory.MAX_SCORE..-1
        }

        test("the squared bonus of old, however deep, never carries a score out of its limit") {
            val pawns = PawnHistory(linear = false)

            pawns.reward(e4, Piece.WHITE_KNIGHT, knightToD5, Depth(127))
            pawns.score(e4, Piece.WHITE_KNIGHT, knightToD5) shouldBeInRange 1..PawnHistory.MAX_SCORE
        }

        test("a lesser occasion at the heaviest weight a run may set never carries a score out of its limit") {
            // Three times a bonus already at the limit is past what a short holds, and the score
            // came round to below nought: a move that did well was held against.
            val pawns = PawnHistory(linear = false)

            pawns.reward(e4, Piece.WHITE_KNIGHT, knightToD5, Depth(127), HistoryWeight(300))
            pawns.score(e4, Piece.WHITE_KNIGHT, knightToD5) shouldBeInRange 1..PawnHistory.MAX_SCORE
        }

        test("a table is empty until it learns something, and again once cleared") {
            val pawns = PawnHistory()

            pawns.isEmpty().shouldBeTrue()
            pawns.reward(e4, Piece.WHITE_KNIGHT, knightToD5, Depth(6))
            pawns.isEmpty().shouldBeFalse()
            pawns.clear()
            pawns.isEmpty().shouldBeTrue()
        }
    })
