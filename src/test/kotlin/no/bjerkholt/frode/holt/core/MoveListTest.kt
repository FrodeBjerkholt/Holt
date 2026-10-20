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
@file:OptIn(ExperimentalUnsignedTypes::class)

package no.bjerkholt.frode.holt.core

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.core.Square.Companion.d2
import no.bjerkholt.frode.holt.core.Square.Companion.d4
import no.bjerkholt.frode.holt.core.Square.Companion.e2
import no.bjerkholt.frode.holt.core.Square.Companion.e4
import no.bjerkholt.frode.holt.core.Square.Companion.f3
import no.bjerkholt.frode.holt.core.Square.Companion.g1

/**
 * A move list is a fixed array that is filled again at every node, so what it holds is the moves up to its size and
 * not whatever an earlier, longer generation left behind in the array.
 */
internal class MoveListTest :
    FunSpec({
        val e2e4 = Move(e2, e4)
        val d2d4 = Move(d2, d4)
        val g1f3 = Move(g1, f3)

        test("a new list is empty and holds room for the most moves a position can have") {
            val moves = MoveList()

            moves.isEmpty() shouldEqual true
            moves.size shouldEqual 0
            moves.storage.size shouldEqual MoveList.MAX_MOVES
        }

        test("moves come back in the order they were added") {
            val moves = MoveList()

            moves.add(e2e4)
            moves.add(d2d4)
            moves.add(g1f3)

            moves.size shouldEqual 3
            moves[0] shouldEqual e2e4
            moves[2] shouldEqual g1f3
            moves.toList() shouldContainExactly listOf(e2e4, d2d4, g1f3)
            moves.toString() shouldEqual "[e2e4, d2d4, g1f3]"
        }

        test("a move can be put in another's place") {
            val moves = MoveList()
            moves.add(e2e4)
            moves.add(d2d4)

            moves[0] = g1f3

            moves.toList() shouldContainExactly listOf(g1f3, d2d4)
        }

        test("clearing forgets the moves though the array still holds them") {
            val moves = MoveList()
            moves.add(e2e4)
            moves.add(d2d4)
            moves.add(g1f3)

            moves.clear()

            moves.isEmpty() shouldEqual true
            moves.size shouldEqual 0
            (d2d4 in moves) shouldEqual false
            moves.iterator().hasNext() shouldEqual false

            // A shorter list after a longer one sees only its own moves.
            moves.add(e2e4)

            (e2e4 in moves) shouldEqual true
            (d2d4 in moves) shouldEqual false
            (g1f3 in moves) shouldEqual false
            moves.containsAll(listOf(e2e4)) shouldEqual true
            moves.containsAll(listOf(e2e4, g1f3)) shouldEqual false
        }

        test("a list may be made smaller than the most moves a position can have") {
            val moves = MoveList(2)

            moves.add(e2e4)
            moves.add(d2d4)

            moves.size shouldEqual 2
            shouldThrow<IndexOutOfBoundsException> { moves.add(g1f3) }
        }

        test("a move found by its algebraic name is the one the board says it is") {
            val position = DefaultPosition()
            position.load(FEN.STARTING_POSITION)

            position.legalMoves.get(SAN("e4"), position) shouldEqual e2e4
            position.legalMoves.get(SAN("Nf3"), position) shouldEqual g1f3
        }

        test("a name no legal move answers to is refused, naming the moves there are") {
            val position = DefaultPosition()
            position.load(FEN.STARTING_POSITION)

            val error = shouldThrow<IllegalArgumentException> { position.legalMoves.get(SAN("Nf6"), position) }

            error.message shouldEqual "No legal move found for Nf6. Legal moves are ${position.legalMoves}"
        }
    })
