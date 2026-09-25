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

internal class MovePickerTest :
    FunSpec({
        fun DefaultPosition.pickAll(threshold: Int = 0): List<Move> {
            val picker = MovePicker(this)
            picker.reset(threshold)

            val picked = mutableListOf<Move>()

            while (true) {
                val move = picker.next()
                if (move == Move.NONE) break
                picked.add(move)
            }

            return picked
        }

        fun DefaultPosition.moveFor(uci: String): Move = legalMoves.first { it.toString() == uci }

        // The engine's own definition, kept here so that the ordering is checked against what the
        // test says a capture is: castling, held as the king onto its own rook, is not one.
        fun DefaultPosition.isTactical(move: Move): Boolean =
            move.type != MoveType.CASTLING &&
                (getPiece(move.to) != Piece.NONE ||
                    move.type == MoveType.EN_PASSANT ||
                    move.type == MoveType.PROMOTION)

        // Winning captures first, then quiet moves, then captures that lose material.
        fun DefaultPosition.rank(move: Move): Int =
            when {
                !isTactical(move) -> 1
                See(this, ownSide, enemySide).greaterOrEqual(move, 0) -> 2
                else -> 0
            }

        val positions =
            listOf(
                FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"),
                FEN("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -"),
                FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"),
                FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"),
                FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"),
            )

        withTests(nameFn = { "every legal move of $it is handed out exactly once" }, positions) { fen ->
            val position = DefaultPosition()
            position.load(fen)

            val expected = position.legalMoves.map { it }.sortedBy { it.data }
            position.pickAll().sortedBy { it.data } shouldEqual expected
        }

        withTests(nameFn = { "$it is ordered winning captures, quiet moves, then losing captures" }, positions) { fen
            ->
            val position = DefaultPosition()
            position.load(fen)

            val ranks = position.pickAll().map { position.rank(it) }
            ranks shouldEqual ranks.sortedDescending()
        }

        test("a winning capture comes first and a losing one comes last") {
            val position = DefaultPosition()
            // Rxe7 wins the queen for the rook even after Kxe7; Rxd4 grabs a pawn defended by c5.
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val picked = position.pickAll()

            picked.first().toString() shouldEqual "e4e7"
            picked.last().toString() shouldEqual "e4d4"
            picked.drop(1).dropLast(1).none { position.isTactical(it) } shouldEqual true
        }

        test("raising the threshold pushes a capture behind the quiet moves") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            // Rxe7 nets 400 centipawns, so demanding a whole rook reclassifies it as losing.
            val picked = position.pickAll(threshold = 500)

            position.isTactical(picked.first()) shouldEqual false
            picked.takeLast(2).map { it.toString() } shouldEqual listOf("e4e7", "e4d4")
        }

        test("the transposition move is tried first even when it loses material") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val picker = MovePicker(position)
            picker.reset(transpositionMove = position.moveFor("e4d4"))

            picker.next().toString() shouldEqual "e4d4"
            picker.next().toString() shouldEqual "e4e7"
        }

        test("a transposition move from another position is ignored") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val picker = MovePicker(position)
            picker.reset(transpositionMove = Move.parse("a1a2")) // not legal here

            val picked = generateSequence { picker.next().takeIf { it != Move.NONE } }.toList()

            picked.first().toString() shouldEqual "e4e7"
            picked.size shouldEqual position.legalMoves.size
        }

        test("killers are tried after the winning captures but before the other quiet moves") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val picker = MovePicker(position)
            picker.addKiller(position.moveFor("e4h4")) // pushed down to second by the next one
            picker.addKiller(position.moveFor("e4g4"))
            picker.reset()

            picker.next().toString() shouldEqual "e4e7" // a winning capture still leads
            picker.next().toString() shouldEqual "e4g4"
            picker.next().toString() shouldEqual "e4h4"
            position.isTactical(picker.next()) shouldEqual false
        }

        test("killers outlive a reset, since they belong to the ply") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val picker = MovePicker(position)
            picker.addKiller(position.moveFor("e4g4"))

            repeat(2) {
                picker.reset()
                picker.next().toString() shouldEqual "e4e7"
                picker.next().toString() shouldEqual "e4g4"
            }
        }

        test("re-adding the leading killer keeps the other one") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val picker = MovePicker(position)
            picker.addKiller(position.moveFor("e4h4"))
            picker.addKiller(position.moveFor("e4g4"))
            picker.addKiller(position.moveFor("e4g4")) // already leading, so nothing shifts
            picker.reset()

            picker.next().toString() shouldEqual "e4e7"
            picker.next().toString() shouldEqual "e4g4"
            picker.next().toString() shouldEqual "e4h4"
        }

        withTests(
            nameFn = { "a transposition move and killers still hand out every legal move of $it once" },
            positions,
        ) { fen ->
            val position = DefaultPosition()
            position.load(fen)

            val expected = position.legalMoves.map { it }.sortedBy { it.data }

            val picker = MovePicker(position)
            picker.addKiller(expected.last())
            picker.reset(transpositionMove = expected.first())

            val picked = generateSequence { picker.next().takeIf { it != Move.NONE } }.toList()

            picked.first() shouldEqual expected.first()
            picked.sortedBy { it.data } shouldEqual expected
        }

        test("a quiet move that has been cutting off elsewhere is tried before the other quiet moves") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val history = HistoryHeuristic()
            history.reward(Color.WHITE, position.moveFor("e4h4"), 8)

            val picker = MovePicker(position, history)
            picker.reset()

            picker.next().toString() shouldEqual "e4e7" // the winning capture still leads
            picker.next().toString() shouldEqual "e4h4"
        }

        test("a quiet move that keeps failing sinks below the others but stays ahead of a losing capture") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val history = HistoryHeuristic()
            history.penalize(Color.WHITE, position.moveFor("e4h4"), 8)

            val picker = MovePicker(position, history)
            picker.reset()

            val picked = generateSequence { picker.next().takeIf { it != Move.NONE } }.map { it.toString() }.toList()

            picked.indexOf("e4h4") shouldEqual picked.size - 2
            picked.last() shouldEqual "e4d4" // the losing capture is still last
        }

        test("killers outrank a quiet move with the best possible history") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val history = HistoryHeuristic()
            repeat(200) { history.reward(Color.WHITE, position.moveFor("e4h4"), 64) }

            val picker = MovePicker(position, history)
            picker.addKiller(position.moveFor("e4g4"))
            picker.reset()

            picker.next().toString() shouldEqual "e4e7"
            picker.next().toString() shouldEqual "e4g4"
            picker.next().toString() shouldEqual "e4h4"
        }

        test("a quiet move that has answered the move just played is tried before the other quiet moves") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val queenToE7 = ContinuationHistory.contextOf(Piece.BLACK_QUEEN, Square.e7)
            val continuation = ContinuationHistory()
            continuation.reward(queenToE7, Piece.WHITE_ROOK, position.moveFor("e4h4"), 8)

            val picker = MovePicker(position, HistoryHeuristic(), continuation)
            picker.reset(previous = queenToE7)

            picker.next().toString() shouldEqual "e4e7" // the winning capture still leads
            picker.next().toString() shouldEqual "e4h4"
        }

        test("the side to move's own move before that counts too") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val rookToE4 = ContinuationHistory.contextOf(Piece.WHITE_ROOK, Square.e4)
            val continuation = ContinuationHistory()
            continuation.reward(rookToE4, Piece.WHITE_ROOK, position.moveFor("e4h4"), 8)

            val picker = MovePicker(position, HistoryHeuristic(), continuation)
            picker.reset(beforeThat = rookToE4)

            picker.next().toString() shouldEqual "e4e7"
            picker.next().toString() shouldEqual "e4h4"
        }

        test("an answer to some other move leaves the order as it was") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val baseline = position.pickAll().map { it.toString() }

            val continuation = ContinuationHistory()
            continuation.reward(
                ContinuationHistory.contextOf(Piece.BLACK_KING, Square.d8),
                Piece.WHITE_ROOK,
                position.moveFor("e4h4"),
                8,
            )

            val picker = MovePicker(position, HistoryHeuristic(), continuation)
            picker.reset(previous = ContinuationHistory.contextOf(Piece.BLACK_QUEEN, Square.e7))

            generateSequence { picker.next().takeIf { move -> move != Move.NONE } }
                .map { it.toString() }
                .toList() shouldEqual baseline
        }

        test("history is read for the side to move") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val baseline = position.pickAll().map { it.toString() }

            // The same from and to squares, but credited to black, must leave white's order
            // untouched.
            val history = HistoryHeuristic()
            history.reward(Color.BLACK, position.moveFor("e4h4"), 8)

            val picker = MovePicker(position, history)
            picker.reset()

            generateSequence { picker.next().takeIf { move -> move != Move.NONE } }
                .map { it.toString() }
                .toList() shouldEqual baseline
        }

        test("the picker reports what is left and stops at Move.NONE") {
            val position = DefaultPosition()
            position.load(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"))

            val picker = MovePicker(position)
            picker.reset()

            picker.remaining shouldEqual 20
            picker.next()
            picker.remaining shouldEqual 19

            repeat(19) { picker.next() }

            picker.remaining shouldEqual 0
            picker.next() shouldEqual Move.NONE
            picker.next() shouldEqual Move.NONE
        }
    })
