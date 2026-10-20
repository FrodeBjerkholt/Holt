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
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.core.Square

internal class CaptureHistoryTest :
    FunSpec({
        test("a capture that has not been tried scores nothing") {
            CaptureHistory().score(Piece.WHITE_KNIGHT, Square.e5, PieceType.PAWN) shouldEqual 0
        }

        test("a cutoff raises the capture and a failure lowers it") {
            val captures = CaptureHistory()

            captures.reward(Piece.WHITE_KNIGHT, Square.e5, PieceType.PAWN, Depth(6))
            captures.score(Piece.WHITE_KNIGHT, Square.e5, PieceType.PAWN) shouldBeGreaterThan 0

            captures.penalize(Piece.WHITE_BISHOP, Square.e5, PieceType.PAWN, Depth(6))
            captures.score(Piece.WHITE_BISHOP, Square.e5, PieceType.PAWN) shouldBeLessThan 0
        }

        test("a deeper cutoff counts for more than a shallow one") {
            val captures = CaptureHistory()

            captures.reward(Piece.WHITE_KNIGHT, Square.e5, PieceType.PAWN, Depth(8))
            captures.reward(Piece.WHITE_BISHOP, Square.e5, PieceType.PAWN, Depth(2))

            captures.score(Piece.WHITE_KNIGHT, Square.e5, PieceType.PAWN) shouldBeGreaterThan
                captures.score(Piece.WHITE_BISHOP, Square.e5, PieceType.PAWN)
        }

        test("scores stay inside their limit however often a capture is rewarded") {
            val captures = CaptureHistory()

            repeat(1000) { captures.reward(Piece.WHITE_KNIGHT, Square.e5, PieceType.PAWN, Depth(64)) }
            captures.score(Piece.WHITE_KNIGHT, Square.e5, PieceType.PAWN) shouldBeInRange 1..CaptureHistory.MAX_SCORE

            repeat(1000) { captures.penalize(Piece.WHITE_KNIGHT, Square.e5, PieceType.PAWN, Depth(64)) }
            captures.score(Piece.WHITE_KNIGHT, Square.e5, PieceType.PAWN) shouldBeInRange -CaptureHistory.MAX_SCORE..-1
        }

        test("the piece taking, the square and the piece taken all matter, and the two sides are kept apart") {
            val captures = CaptureHistory()

            captures.reward(Piece.WHITE_KNIGHT, Square.e5, PieceType.PAWN, Depth(6))

            captures.score(Piece.WHITE_BISHOP, Square.e5, PieceType.PAWN) shouldEqual 0
            captures.score(Piece.WHITE_KNIGHT, Square.d5, PieceType.PAWN) shouldEqual 0
            captures.score(Piece.WHITE_KNIGHT, Square.e5, PieceType.KNIGHT) shouldEqual 0
            captures.score(Piece.BLACK_KNIGHT, Square.e5, PieceType.PAWN) shouldEqual 0
        }

        test("a promotion that takes nothing has a place of its own, apart from every capture") {
            val captures = CaptureHistory()

            captures.reward(Piece.WHITE_PAWN, Square.e8, PieceType.NONE, Depth(6))

            captures.score(Piece.WHITE_PAWN, Square.e8, PieceType.NONE) shouldBeGreaterThan 0
            captures.score(Piece.WHITE_PAWN, Square.e8, PieceType.KING) shouldEqual 0
            captures.score(Piece.WHITE_PAWN, Square.e8, PieceType.PAWN) shouldEqual 0
        }

        test("clearing forgets everything") {
            val captures = CaptureHistory()

            captures.reward(Piece.WHITE_KNIGHT, Square.e5, PieceType.PAWN, Depth(6))
            captures.clear()

            captures.score(Piece.WHITE_KNIGHT, Square.e5, PieceType.PAWN) shouldEqual 0
        }
    })
