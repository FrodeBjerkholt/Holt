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
package no.bjerkholt.frode.holt.core

import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withTests
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.core.Square.Companion.d5
import no.bjerkholt.frode.holt.core.Square.Companion.e4
import no.bjerkholt.frode.holt.core.Square.Companion.e7
import no.bjerkholt.frode.holt.core.Square.Companion.e8

/**
 * A history element packs the state before a move, the move and what it took into one long, so that unmake can put
 * everything back from a single array read. Every field has to survive the packing whatever the others hold.
 */
internal class HistoryTest :
    FunSpec({
        val state =
            StateValue()
                .withColorToMove(Color.BLACK)
                .withCastlingAbilities(CastlingAbilities.ALL)
                .withEnPassantSquare(Square.e3)
                .withHalfMoveClock(StateValue.HALF_MOVE_CLOCK_MAX)
                .withFullMoveCount(4321)

        withTests(
            nameFn = { "a captured ${it} comes back as itself, with the state and the move beside it" },
            (0..Piece.NONE.index).map { Piece[it] },
        ) { captured ->
            val element = HistoryElement(state, Move(e4, d5), captured)

            element.capturedPiece shouldEqual captured
            element.move shouldEqual Move(e4, d5)
            element.stateValue shouldEqual state
            element.reversible shouldEqual false
        }

        test("a promotion keeps its piece through the packing") {
            val element = HistoryElement(state, Move(e7, e8, PieceType.KNIGHT), Piece.NONE)

            element.move shouldEqual Move(e7, e8, PieceType.KNIGHT)
            element.move.promoteTo shouldEqual PieceType.KNIGHT
        }

        test("the reversible bit is set on its own and leaves the rest alone") {
            val element = HistoryElement(state, Move(e4, d5), Piece.BLACK_PAWN)

            val reversible = element.makeReversible()

            reversible.reversible shouldEqual true
            reversible.stateValue shouldEqual state
            reversible.move shouldEqual Move(e4, d5)
            reversible.capturedPiece shouldEqual Piece.BLACK_PAWN
            reversible.makeReversible() shouldEqual reversible
            (reversible.toLong() and HistoryElement.REVERSIBLE_BIT.inv()) shouldEqual element.toLong()
        }

        test("elements compare by their packed value") {
            val earlier = HistoryElement(StateValue(), Move(e4, d5), Piece.NONE)
            val later = HistoryElement(StateValue(), Move(e7, e8), Piece.NONE)

            (earlier < later) shouldEqual true
            earlier.compareTo(earlier) shouldEqual 0
        }

        test("a history is read and written by ply") {
            val history = History(4)
            val first = HistoryElement(state, Move(e4, d5), Piece.BLACK_PAWN)
            val second = HistoryElement(StateValue(), Move(e7, e8), Piece.NONE).makeReversible()

            history[0] = first
            history[1] = second

            history[0] shouldEqual first
            history[1] shouldEqual second
            history.size shouldEqual 4
            history.isEmpty() shouldEqual false
            (first in history) shouldEqual true
            (HistoryElement(state, Move(e4, d5), Piece.WHITE_PAWN) in history) shouldEqual false
            history.containsAll(listOf(first, second)) shouldEqual true
            history.toList() shouldContainExactly listOf(first, second, HistoryElement(0L), HistoryElement(0L))
            History(0).isEmpty() shouldEqual true
        }
    })
