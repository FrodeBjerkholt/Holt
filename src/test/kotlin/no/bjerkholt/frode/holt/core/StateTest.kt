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
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.core.Square.Companion.d6

/**
 * The mutable state is a thin front on a packed [StateValue], and every setter has to reach the same bits the value's
 * own operations do.
 */
internal class StateTest :
    FunSpec({
        test("a new state holds nothing: black to move, no castling, no en passant square and both clocks at nought") {
            val state = DefaultState()

            state.isWhiteToMove() shouldEqual false
            state.isBlackToMove() shouldEqual true
            state.colorToMove shouldEqual Color.BLACK
            state.castlingAbilities shouldEqual CastlingAbilities.NONE
            state.enPassantSquare shouldEqual Square.NONE
            state.halfMoveClock shouldEqual 0
            state.fullMoveCount shouldEqual 0
            state.toStateValue() shouldEqual StateValue()
        }

        test("each field set on the state is the field read back from its value") {
            val state = DefaultState()

            state.colorToMove = Color.WHITE
            state.castlingAbilities = CastlingAbilities.BLACK
            state.enPassantSquare = d6
            state.halfMoveClock = 42
            state.fullMoveCount = 77

            state.isWhiteToMove() shouldEqual true
            state.colorToMove shouldEqual Color.WHITE
            state.castlingAbilities shouldEqual CastlingAbilities.BLACK
            state.enPassantSquare shouldEqual d6
            state.halfMoveClock shouldEqual 42
            state.fullMoveCount shouldEqual 77
            state.toStateValue() shouldEqual
                StateValue()
                    .withColorToMove(Color.WHITE)
                    .withCastlingAbilities(CastlingAbilities.BLACK)
                    .withEnPassantSquare(d6)
                    .withHalfMoveClock(42)
                    .withFullMoveCount(77)
        }

        test("the counters move the way a game moves them") {
            val state = DefaultState()
            state.fullMoveCount = 10

            state.toggleColorToMove()
            state.incrementHalfMoveClock()
            state.incrementHalfMoveClock()
            state.incrementFullMoveCount()

            state.colorToMove shouldEqual Color.WHITE
            state.halfMoveClock shouldEqual 2
            state.fullMoveCount shouldEqual 11

            state.toggleColorToMove()
            state.resetHalfMoveClock()
            state.decrementFullMoveCount()

            state.colorToMove shouldEqual Color.BLACK
            state.halfMoveClock shouldEqual 0
            state.fullMoveCount shouldEqual 10
        }

        test("a value put into the state is the state, and the packed value is its own state") {
            val value = StateValue().withColorToMove(Color.WHITE).withFullMoveCount(5).withEnPassantSquare(d6)
            val state = DefaultState()

            state.fromStateValue(value)

            state.toStateValue() shouldEqual value
            state.fullMoveCount shouldEqual 5
            value.toStateValue() shouldEqual value
            value.plies shouldEqual 10
            value.toggleColorToMove().plies shouldEqual 11
        }
    })
