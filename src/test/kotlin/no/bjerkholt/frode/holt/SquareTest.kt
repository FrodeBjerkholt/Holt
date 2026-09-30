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
import io.kotest.datatest.withTests
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.Square.Companion.NONE
import no.bjerkholt.frode.holt.Square.Companion.a1
import no.bjerkholt.frode.holt.Square.Companion.a4
import no.bjerkholt.frode.holt.Square.Companion.a8
import no.bjerkholt.frode.holt.Square.Companion.b1
import no.bjerkholt.frode.holt.Square.Companion.b2
import no.bjerkholt.frode.holt.Square.Companion.b7
import no.bjerkholt.frode.holt.Square.Companion.c2
import no.bjerkholt.frode.holt.Square.Companion.c6
import no.bjerkholt.frode.holt.Square.Companion.c7
import no.bjerkholt.frode.holt.Square.Companion.d3
import no.bjerkholt.frode.holt.Square.Companion.d4
import no.bjerkholt.frode.holt.Square.Companion.d5
import no.bjerkholt.frode.holt.Square.Companion.e3
import no.bjerkholt.frode.holt.Square.Companion.e4
import no.bjerkholt.frode.holt.Square.Companion.e5
import no.bjerkholt.frode.holt.Square.Companion.e6
import no.bjerkholt.frode.holt.Square.Companion.e7
import no.bjerkholt.frode.holt.Square.Companion.e8
import no.bjerkholt.frode.holt.Square.Companion.f3
import no.bjerkholt.frode.holt.Square.Companion.f4
import no.bjerkholt.frode.holt.Square.Companion.f5
import no.bjerkholt.frode.holt.Square.Companion.g2
import no.bjerkholt.frode.holt.Square.Companion.g6
import no.bjerkholt.frode.holt.Square.Companion.h1
import no.bjerkholt.frode.holt.Square.Companion.h4
import no.bjerkholt.frode.holt.Square.Companion.h7
import no.bjerkholt.frode.holt.Square.Companion.h8

/**
 * A square is an index from a1 up the ranks to h8, and the steps off it are what the attack tables and the pin rays
 * are traced with. The edge cases are the point: a step off the board has to come back as [Square.NONE] and not as a
 * square on the far side.
 */
internal class SquareTest :
    FunSpec({
        fun bits(squares: List<Square>): Bitboard =
            squares.fold(Bitboard.empty) { acc, square -> acc or square.toBitboard() }

        test("a square is named by its file and its rank and reads back the same") {
            Square["e4"] shouldEqual e4
            Square["a1"] shouldEqual a1
            Square["h8"] shouldEqual h8
            Square.from(File.E, Rank.FOUR) shouldEqual e4
            Square.from(4, 3) shouldEqual e4
            Square[28] shouldEqual e4
            e4.file shouldEqual File.E
            e4.rank shouldEqual Rank.FOUR
            e4.toString() shouldEqual "e4"
            NONE.toString() shouldEqual "-"
        }

        test("the distance between squares is the king's move count") {
            a1.distanceTo(h8) shouldEqual 7
            e4.distanceTo(e4) shouldEqual 0
            e4.distanceTo(f5) shouldEqual 1
            e4.distanceTo(e8) shouldEqual 4
            e4.distanceTo(a4) shouldEqual 4
            h1.distanceTo(a1) shouldEqual 7
        }

        test("the pawn offsets are a rank and a capture apart") {
            e4.whitePawnForward shouldEqual e5
            e4.blackPawnForward shouldEqual e3
            e4.whitePawnPush shouldEqual e6
            e4.blackPawnPush shouldEqual Square["e2"]
            e4.whitePawnCapturesLeft shouldEqual d5
            e4.whitePawnCapturesRight shouldEqual f5
            e4.blackPawnCapturesLeft shouldEqual d3
            e4.blackPawnCapturesRight shouldEqual f3
            (e4 + 1) shouldEqual f4
        }

        withTests(
            nameFn = { "${it.first} from the middle of the board lands where it should" },
            listOf(
                Triple("up", { s: Square -> s.up() }, e5),
                Triple("down", { s: Square -> s.down() }, e3),
                Triple("left", { s: Square -> s.left() }, d4),
                Triple("right", { s: Square -> s.right() }, f4),
                Triple("leftUp", { s: Square -> s.leftUp() }, d5),
                Triple("rightUp", { s: Square -> s.rightUp() }, f5),
                Triple("leftDown", { s: Square -> s.leftDown() }, d3),
                Triple("rightDown", { s: Square -> s.rightDown() }, f3),
            ),
        ) { (_, step, expected) ->
            step(e4) shouldEqual expected
        }

        test("a step off the edge of the board is no square rather than one on the far side") {
            a4.left() shouldEqual NONE
            h4.right() shouldEqual NONE
            e8.up() shouldEqual NONE
            Square["e1"].down() shouldEqual NONE
            a1.leftDown() shouldEqual NONE
            a8.leftUp() shouldEqual NONE
            h1.rightDown() shouldEqual NONE
            h8.rightUp() shouldEqual NONE
            // The wrap that a plain index step would make: a4 one to the left is not h3.
            a4.leftDown() shouldEqual NONE
            h4.rightUp() shouldEqual NONE
        }

        test("a step of several squares is checked against the edge as a whole") {
            e4.moveRight(3) shouldEqual h4
            e4.moveRight(4) shouldEqual NONE
            e4.moveRight(-4) shouldEqual a4
            e4.moveRight(-5) shouldEqual NONE
            e4.moveUp(4) shouldEqual e8
            e4.moveUp(5) shouldEqual NONE
            e4.moveDown(3) shouldEqual Square["e1"]
            e4.moveDown(4) shouldEqual NONE
            e4.move(2, 1) shouldEqual g6.down()
            e4.move(-4, 4) shouldEqual a8
            e4.move(-5, 4) shouldEqual NONE
            e4.move(1, -4) shouldEqual NONE
            e4.move(0, 0) shouldEqual e4
        }

        test("a trace follows a direction to the edge of the board") {
            e4.trace(Square::up) shouldEqual bits(listOf(e5, e6, e7, e8))
            e4.trace(Square::leftDown) shouldEqual bits(listOf(d3, c2, b1))
            h8.trace(Square::rightUp) shouldEqual Bitboard.empty
        }

        test("a trace to a blocker either takes the blocker in or stops short of it") {
            val blockers = bits(listOf(e6, b7))

            e4.traceUntilBlockerInclusive(Square::up, blockers) shouldEqual bits(listOf(e5, e6))
            e4.traceUntilBlockerExclusive(Square::up, blockers) shouldEqual bits(listOf(e5))
            e4.traceUntilBlockerInclusive(Square::leftUp, blockers) shouldEqual bits(listOf(d5, c6, b7))
            e4.traceUntilBlockerExclusive(Square::leftUp, blockers) shouldEqual bits(listOf(d5, c6))
            // Nothing in the way, and the trace runs to the edge either way.
            e4.traceUntilBlockerInclusive(Square::down, blockers) shouldEqual
                bits(listOf(e3, Square["e2"], Square["e1"]))
            e4.traceUntilBlockerExclusive(Square::down, blockers) shouldEqual
                bits(listOf(e3, Square["e2"], Square["e1"]))
        }

        test("merge takes one step in each direction and leaves out the ones off the board") {
            e4.merge(Square::up, Square::down, Square::left, Square::right) shouldEqual bits(listOf(e5, e3, d4, f4))
            a1.merge(Square::up, Square::down, Square::left, Square::right) shouldEqual bits(listOf(Square["a2"], b1))
            h8.merge(Square::rightUp) shouldEqual Bitboard.empty
        }

        withTests(
            nameFn = { "the direction from e4 to ${it.first} steps to ${it.second}" },
            listOf(
                e8 to e5,
                Square["e1"] to e3,
                a4 to d4,
                h4 to f4,
                h7 to f5,
                b1 to d3,
                a8 to d5,
                g2 to f3,
                // Not on a line at all, and the same square: the direction stays put.
                c7 to e4,
                e4 to e4,
            ),
        ) { (target, firstStep) ->
            e4.getMoveDirection(target)(e4) shouldEqual firstStep
        }

        test("an array of squares is read and written by index") {
            val array = SquareArray(3) { Square[it * 9] }

            array[0] shouldEqual a1
            array[1] shouldEqual b2
            array[2].toString() shouldEqual "c3"
            array.size shouldEqual 3
            array.isEmpty() shouldEqual false
            (b2 in array) shouldEqual true
            (h8 in array) shouldEqual false
            array.containsAll(listOf(a1, b2)) shouldEqual true

            array[2] = h8

            array.toList() shouldContainExactly listOf(a1, b2, h8)
            SquareArray(0).isEmpty() shouldEqual true
        }
    })
