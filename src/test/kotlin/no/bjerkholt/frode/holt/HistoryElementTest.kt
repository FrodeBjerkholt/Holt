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
import io.kotest.matchers.shouldBe

class HistoryElementTest :
    FunSpec({
        test("HistoryElement should correctly pack and unpack values") {
            val stateValue = StateValue(12345)
            val move = Move(Square["e2"], Square["e4"])
            val capturedPiece = Piece.BLACK_PAWN

            val historyElement = HistoryElement(stateValue, move, capturedPiece)

            historyElement.stateValue shouldBe stateValue
            historyElement.move shouldBe move
            historyElement.capturedPiece shouldBe capturedPiece
        }

        test("HistoryElement should handle null captured piece") {
            val stateValue = StateValue(54321)
            val move = Move(Square["g1"], Square["f3"])
            val capturedPiece = Piece.NO_PIECE

            val historyElement = HistoryElement(stateValue, move, capturedPiece)

            historyElement.stateValue shouldBe stateValue
            historyElement.move shouldBe move
            historyElement.capturedPiece shouldBe Piece.NO_PIECE
        }

        test("HistoryElement reversable property") {
            val stateValue = StateValue(1)
            val move = Move(Square["a1"], Square["a2"])
            val historyElement = HistoryElement(stateValue, move, Piece.NO_PIECE)

            historyElement.reversable shouldBe false

            val reversibleElement = historyElement.makeReverable()
            reversibleElement.reversable shouldBe true

            // Ensure other values are preserved
            reversibleElement.stateValue shouldBe stateValue
            reversibleElement.move shouldBe move
            reversibleElement.capturedPiece shouldBe Piece.NO_PIECE
        }

        test("HistoryElement should correctly extract different captured pieces") {
            val stateValue = StateValue(0)
            val move = Move(Square["b1"], Square["c3"])

            for(i in 0 until 11) {
                val piece = Piece[i]
                val element = HistoryElement(stateValue, move, piece)
                element.capturedPiece shouldBe piece
            }
        }
    })
