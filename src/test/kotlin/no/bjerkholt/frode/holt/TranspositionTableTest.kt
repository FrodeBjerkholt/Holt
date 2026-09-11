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
import io.kotest.matchers.equals.shouldEqual

internal class TranspositionEntryTest :
    FunSpec({
        withTests(
            nameFn = { "an entry holding ${it.first} at depth ${it.second} reads back unchanged" },
            listOf(
                Triple(0, 0, Bound.EXACT),
                Triple(1, 1, Bound.LOWER),
                Triple(-1, 7, Bound.UPPER),
                Triple(31999, 255, Bound.EXACT), // a mate score at the deepest storable depth
                Triple(-31999, 64, Bound.LOWER),
                Triple(Short.MAX_VALUE.toInt(), 3, Bound.UPPER),
                Triple(Short.MIN_VALUE.toInt(), 3, Bound.EXACT),
            ),
        ) { (score, depth, bound) ->
            val move = Move(Square.g1, Square.f3)
            val entry = TranspositionEntry.of(move, score, depth, bound, 42)

            entry.move shouldEqual move
            entry.score shouldEqual score
            entry.depth shouldEqual depth
            entry.bound shouldEqual bound
            entry.generation shouldEqual 42
            entry.present shouldEqual true
        }

        test("an empty entry is a miss") {
            TranspositionEntry.NONE.present shouldEqual false
            TranspositionEntry.NONE.bound shouldEqual Bound.NONE
            TranspositionEntry.NONE.move shouldEqual Move.NONE
        }

        test("a promotion keeps its flags") {
            val move = Move(Square.e7, Square.e8, PieceType.QUEEN)
            val entry = TranspositionEntry.of(move, 900, 5, Bound.EXACT, 1)

            entry.move shouldEqual move
            entry.move.type shouldEqual MoveType.PROMOTION
            entry.move.promoteTo shouldEqual PieceType.QUEEN
        }
    })

internal class TranspositionTableTest :
    FunSpec({
        val move = Move(Square.g1, Square.f3)

        test("a key that was never stored is a miss") {
            TranspositionTable(1).probe(0x1234L).present shouldEqual false
        }

        test("what was stored comes back") {
            val table = TranspositionTable(1)
            table.store(0x1234L, move, -250, 7, Bound.UPPER)

            val entry = table.probe(0x1234L)

            entry.present shouldEqual true
            entry.move shouldEqual move
            entry.score shouldEqual -250
            entry.depth shouldEqual 7
            entry.bound shouldEqual Bound.UPPER
        }

        test("a position sharing a slot with another never reads back its entry") {
            val table = TranspositionTable(1)
            val key = 0x1234L
            val colliding = key + table.slots // same slot, different position

            table.store(key, move, 100, 4, Bound.EXACT)
            table.store(colliding, move, 200, 8, Bound.EXACT)

            table.probe(colliding).score shouldEqual 200
            table.probe(key).present shouldEqual false // evicted, and reported as such
        }

        test("a deeper result displaces a shallower one from another position") {
            val table = TranspositionTable(1)
            val key = 0x20L
            val colliding = key + table.slots

            table.store(key, move, 100, 4, Bound.EXACT)
            table.store(colliding, move, 200, 2, Bound.EXACT) // shallower, so it is turned away

            table.probe(key).score shouldEqual 100
            table.probe(colliding).present shouldEqual false
        }

        test("a deeper search of the same position replaces the earlier one") {
            val table = TranspositionTable(1)

            table.store(0x30L, move, 100, 4, Bound.LOWER)
            table.store(0x30L, move, 150, 9, Bound.EXACT)

            table.probe(0x30L).score shouldEqual 150
            table.probe(0x30L).depth shouldEqual 9
        }

        test("a shallower search of the same position is kept out unless it is exact") {
            val table = TranspositionTable(1)

            table.store(0x40L, move, 100, 9, Bound.LOWER)
            table.store(0x40L, move, 150, 2, Bound.LOWER)
            table.probe(0x40L).score shouldEqual 100

            table.store(0x40L, move, 175, 2, Bound.EXACT)
            table.probe(0x40L).score shouldEqual 175
        }

        test("an entry from an earlier search gives way whatever its depth") {
            val table = TranspositionTable(1)

            table.store(0x50L, move, 100, 20, Bound.EXACT)
            table.newSearch()
            table.store(0x50L, move, 150, 1, Bound.LOWER)

            table.probe(0x50L).score shouldEqual 150
            table.probe(0x50L).depth shouldEqual 1
        }

        test("storing without a move keeps the one already known for that position") {
            val table = TranspositionTable(1)

            table.store(0x60L, move, 100, 4, Bound.EXACT)
            table.store(0x60L, Move.NONE, 120, 6, Bound.EXACT)

            table.probe(0x60L).move shouldEqual move
            table.probe(0x60L).score shouldEqual 120
        }

        test("clearing empties the table") {
            val table = TranspositionTable(1)

            table.store(0x70L, move, 100, 4, Bound.EXACT)
            table.clear()

            table.probe(0x70L).present shouldEqual false
        }

        test("the table is sized to a power of two") {
            TranspositionTable(1).slots shouldEqual 65536 // 1 MB of 16 byte slots
            TranspositionTable(16).slots shouldEqual 1048576
            TranspositionTable(3).slots shouldEqual 131072 // rounded down from 196608
            TranspositionTable(0).slots shouldEqual 65536 // clamped to at least a megabyte
        }

        test("a position reached again is recognised by its Zobrist key") {
            val chess = DefaultChess()
            chess.load(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"))

            val table = TranspositionTable(1)
            table.store(chess.zobristKey, chess.legalMoves.first(), 42, 5, Bound.EXACT)

            // Nf3 Nf6 Ng1 Ng8 comes back to the same position by a different route.
            listOf("g1f3", "g8f6", "f3g1", "f6g8").forEach { chess.make(Move.parse(it)) }

            val entry = table.probe(chess.zobristKey)

            entry.present shouldEqual true
            entry.score shouldEqual 42
        }
    })
