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
import io.kotest.matchers.shouldBe

class StateValueTest :
    FunSpec({
        test("StateValue default constructor should initialize with 0") {
            val stateValue = StateValue()
            stateValue.data shouldBe 0
            stateValue.colorToMove shouldBe Color.BLACK
            stateValue.castlingAbilities shouldBe CastlingAbilities.NONE
            stateValue.enPassantSquare shouldBe Square.NONE
            stateValue.halfMoveClock shouldBe 0
            stateValue.fullMoveCount shouldBe 0
        }

        test("StateValue withColorToMove should correctly update color") {
            val white = StateValue().withColorToMove(Color.WHITE)
            white.colorToMove shouldBe Color.WHITE
            white.isWhiteToMove() shouldBe true
            white.isBlackToMove() shouldBe false

            val black = white.withColorToMove(Color.BLACK)
            black.colorToMove shouldBe Color.BLACK
            black.isWhiteToMove() shouldBe false
            black.isBlackToMove() shouldBe true
        }

        test("StateValue withCastlingAbilities should correctly update castling abilities") {
            val abilities = CastlingAbilities.ALL
            val stateValue = StateValue().withCastlingAbilities(abilities)
            stateValue.castlingAbilities shouldBe abilities

            val none = stateValue.withCastlingAbilities(CastlingAbilities.NONE)
            none.castlingAbilities shouldBe CastlingAbilities.NONE
        }

        test("StateValue withEnPassantSquare should correctly update en passant square") {
            val square = Square.e3
            val stateValue = StateValue().withEnPassantSquare(square)
            stateValue.enPassantSquare shouldBe square

            val none = stateValue.withEnPassantSquare(Square.NONE)
            none.enPassantSquare shouldBe Square.NONE
        }

        test("StateValue withHalfMoveClock should correctly update half-move clock") {
            val clockValue = 50
            val stateValue = StateValue().withHalfMoveClock(clockValue)
            stateValue.halfMoveClock shouldBe clockValue
        }

        test("StateValue withFullMoveCount should correctly update full-move count") {
            val countValue = 100
            val stateValue = StateValue().withFullMoveCount(countValue)
            stateValue.fullMoveCount shouldBe countValue
        }

        test("StateValue toggleColorToMove should flip color") {
            val white = StateValue().withColorToMove(Color.WHITE)
            white.toggleColorToMove().colorToMove shouldBe Color.BLACK
            white.toggleColorToMove().toggleColorToMove().colorToMove shouldBe Color.WHITE
        }

        test("StateValue increment and reset halfMoveClock") {
            var stateValue = StateValue().withHalfMoveClock(10)
            stateValue.halfMoveClock shouldBe 10

            stateValue = stateValue.incrementHalfMoveClock()
            stateValue.halfMoveClock shouldBe 11

            stateValue = stateValue.resetHalfMoveClock()
            stateValue.halfMoveClock shouldBe 0
        }

        test("StateValue increment and decrement fullMoveCount") {
            var stateValue = StateValue().withFullMoveCount(10)
            stateValue.fullMoveCount shouldBe 10

            stateValue = stateValue.incrementFullMoveCount()
            stateValue.fullMoveCount shouldBe 11

            stateValue = stateValue.decrementFullMoveCount()
            stateValue.fullMoveCount shouldBe 10
        }

        test("StateValue should preserve other fields when updating one") {
            val initial =
                StateValue()
                    .withColorToMove(Color.WHITE)
                    .withCastlingAbilities(CastlingAbilities.WHITE)
                    .withEnPassantSquare(Square.a3)
                    .withHalfMoveClock(5)
                    .withFullMoveCount(10)

            val updated = initial.withEnPassantSquare(Square.b6)

            updated.enPassantSquare shouldBe Square.b6
            updated.colorToMove shouldBe Color.WHITE
            updated.castlingAbilities shouldBe CastlingAbilities.WHITE
            updated.halfMoveClock shouldBe 5
            updated.fullMoveCount shouldBe 10
        }

        test("StateValue compareTo should compare underlying data") {
            val s1 = StateValue(100)
            val s2 = StateValue(200)
            val s3 = StateValue(100)

            (s1 < s2) shouldBe true
            (s2 > s1) shouldBe true
            (s1 == s3) shouldBe true
            s1.compareTo(s3) shouldBe 0
        }

        test("StateValue halfMoveClock holds the whole widened range without disturbing fullMoveCount") {
            listOf(0, 1, 100, 150, StateValue.HALF_MOVE_CLOCK_MAX).forEach { clock ->
                val stateValue = StateValue().withFullMoveCount(4321).withHalfMoveClock(clock)

                stateValue.halfMoveClock shouldBe clock
                stateValue.fullMoveCount shouldBe 4321
            }
        }

        test("StateValue halfMoveClock stays at the top of its field, and the move count beside it is left alone") {
            val atTheTop = StateValue().withFullMoveCount(77).withHalfMoveClock(StateValue.HALF_MOVE_CLOCK_MAX)

            val incremented = atTheTop.incrementHalfMoveClock()

            incremented.halfMoveClock shouldBe StateValue.HALF_MOVE_CLOCK_MAX
            incremented.fullMoveCount shouldBe 77
            incremented shouldBe atTheTop

            // And one short of the top still counts.
            atTheTop
                .withHalfMoveClock(StateValue.HALF_MOVE_CLOCK_MAX - 1)
                .incrementHalfMoveClock()
                .halfMoveClock shouldBe StateValue.HALF_MOVE_CLOCK_MAX
        }

        test("StateValue fullMoveCount survives a value that reaches the top bit") {
            val stateValue = StateValue().withHalfMoveClock(77).withFullMoveCount(8191)

            stateValue.fullMoveCount shouldBe 8191
            stateValue.halfMoveClock shouldBe 77
        }

        test("HistoryElement keeps the move when the state value reaches the top bit") {
            // A full move count this high sets bit 31, which sign extends unless the packing masks
            // it off.
            val stateValue = StateValue().withFullMoveCount(8191).withHalfMoveClock(42)
            val move = Move(Square.e2, Square.e4)
            val element = HistoryElement(stateValue, move, Piece.BLACK_ROOK)

            element.stateValue shouldBe stateValue
            element.move shouldBe move
            element.capturedPiece shouldBe Piece.BLACK_ROOK
            element.reversible shouldBe false
            element.makeReversible().reversible shouldBe true
        }

        test("StateValue State-based constructor should pack fields correctly") {
            val mockState =
                object : State {
                    override val colorToMove: Color = Color.WHITE
                    override val castlingAbilities: CastlingAbilities = CastlingAbilities.BLACK
                    override val enPassantSquare = Square.c6
                    override val halfMoveClock: Int = 12
                    override val fullMoveCount: Int = 42

                    override fun isWhiteToMove(): Boolean = true

                    override fun isBlackToMove(): Boolean = false

                    override fun toStateValue(): StateValue = StateValue(this)
                }

            val stateValue = StateValue(mockState)

            stateValue.colorToMove shouldBe mockState.colorToMove
            stateValue.castlingAbilities shouldBe mockState.castlingAbilities
            stateValue.enPassantSquare shouldBe mockState.enPassantSquare
            stateValue.halfMoveClock shouldBe mockState.halfMoveClock
            stateValue.fullMoveCount shouldBe mockState.fullMoveCount
        }
    })
