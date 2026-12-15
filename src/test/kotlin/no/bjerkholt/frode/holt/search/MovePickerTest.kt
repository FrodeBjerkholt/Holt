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

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withTests
import io.kotest.matchers.equals.shouldEqual
import kotlin.random.Random
import no.bjerkholt.frode.holt.core.Color
import no.bjerkholt.frode.holt.core.DefaultPosition
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveList
import no.bjerkholt.frode.holt.core.MoveType
import no.bjerkholt.frode.holt.core.PawnKey
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.core.See
import no.bjerkholt.frode.holt.core.Square
import no.bjerkholt.frode.holt.core.load
import no.bjerkholt.frode.holt.core.parse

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
                move.type == MoveType.PROMOTION && move.promoteTo in listOf(PieceType.ROOK, PieceType.BISHOP) -> 0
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

        test("dropping the late quiet moves leaves the checks among them, and then the losing capture") {
            val position = DefaultPosition()
            position.load(FEN("7k/8/8/2p5/3pR3/8/8/6K1 w - -"))

            val picker = MovePicker(position)
            picker.addKiller(position.moveFor("e4g4"))
            picker.reset()

            picker.next().toString() shouldEqual "e4g4"
            val first = picker.next()
            position.isTactical(first) shouldEqual false
            position.givesCheck(first) shouldEqual false
            picker.dropLateQuiets()

            val left = generateSequence { picker.next().takeIf { it != Move.NONE } }.map { it.toString() }.toList()

            left.dropLast(1).sorted() shouldEqual listOf("e4e8", "e4h4")
            left.last() shouldEqual "e4d4"
        }

        test("before the quiet moves are reached, or with the list generated at once, nothing is dropped") {
            val position = DefaultPosition()
            position.load(FEN("7k/8/8/2p5/3pR3/8/8/6K1 w - -"))
            val legal = position.legalMoves.toList().toSet()

            listOf(true, false).forEach { late ->
                val picker = MovePicker(position, late = late)
                picker.reset()
                picker.dropLateQuiets()

                generateSequence { picker.next().takeIf { it != Move.NONE } }.toSet() shouldEqual legal
            }
        }

        withTests(
            nameFn = {
                "dropped at the first quiet move as the search drops them, $it keeps the moves it would search"
            },
            positions,
        ) { fen ->
            val position = DefaultPosition()
            position.load(fen)

            val quiets = position.legalMoves.toList().filter { !position.isTactical(it) }
            val killers = listOf(quiets.first(), quiets.last())

            fun picker() =
                MovePicker(position).apply {
                    killers.forEach { addKiller(it) }
                    reset()
                }

            fun MovePicker.drain() = generateSequence { next().takeIf { it != Move.NONE } }.toList()

            val dropping = picker()
            val passing = picker()
            val before = mutableListOf<Move>()

            // Hands out what the search would search before its first quiet move past the limit:
            // the captures that win, the killers, and the first quiet move that is neither.
            while (true) {
                val move = dropping.next()
                passing.next() shouldEqual move
                before.add(move)
                if (!position.isTactical(move) && move !in killers) break
            }
            dropping.dropLateQuiets()

            val kept = passing.drain().filter { position.isTactical(it) || it in killers || position.givesCheck(it) }
            dropping.drain().sortedBy { it.data } shouldEqual kept.sortedBy { it.data }
        }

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

        context("a promotion to a rook or a bishop goes after the quiet moves") {
            withTests(nameFn = { if (it) "late" else "at once" }, true, false) { late ->
                val position = DefaultPosition()
                position.load(FEN("8/P5k1/8/8/8/8/8/K7 w - -"))

                val picker = MovePicker(position, late = late)
                picker.reset()

                val picked =
                    generateSequence { picker.next().takeIf { it != Move.NONE } }.map { it.toString() }.toList()

                picked.take(2) shouldEqual listOf("a7a8q", "a7a8n")
                picked.takeLast(2).toSet() shouldEqual setOf("a7a8r", "a7a8b")
                picked.size shouldEqual position.legalMoves.size
            }
        }

        context("the tactical list leaves a promotion to a rook or a bishop out") {
            withTests(nameFn = { if (it) "with the rule" else "without it" }, true, false) { last ->
                val position = DefaultPosition()
                position.load(FEN("8/P5k1/8/8/8/8/8/K7 w - -"))

                val picker = MovePicker(position, slightPromotionsLast = last)
                picker.resetTactical()

                val picked =
                    generateSequence { picker.next().takeIf { it != Move.NONE } }.map { it.toString() }.toSet()

                picked shouldEqual if (last) setOf("a7a8q", "a7a8n") else setOf("a7a8q", "a7a8n", "a7a8r", "a7a8b")
            }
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
            history.reward(Color.WHITE, position.moveFor("e4h4"), Depth(8))

            val picker = MovePicker(position, history)
            picker.reset()

            picker.next().toString() shouldEqual "e4e7" // the winning capture still leads
            picker.next().toString() shouldEqual "e4h4"
        }

        test("a capture that has been cutting off elsewhere is tried before another that takes the same piece") {
            // The rook can take either pawn for nothing, and the two captures are alike in every
            // way the material can tell apart; so whichever has been cutting off is tried first.
            val fen = "k7/8/8/8/3pRp2/8/8/6K1 w - -"

            for (first in listOf("e4d4", "e4f4")) {
                val position = DefaultPosition()
                position.load(FEN(fen))

                val captures = CaptureHistory()
                captures.reward(Piece.WHITE_ROOK, position.moveFor(first).to, PieceType.PAWN, Depth(8))

                val picker = MovePicker(position, captures = captures)
                picker.reset()

                picker.next().toString() shouldEqual first
            }
        }

        test("a capture's history never carries it past one that takes a better piece") {
            // The rook can take a pawn or a knight; however the pawn capture has done, the knight
            // is taken first.
            val position = DefaultPosition()
            position.load(FEN("k7/8/8/8/3pRn2/8/8/6K1 w - -"))

            val captures = CaptureHistory()
            repeat(200) { captures.reward(Piece.WHITE_ROOK, Square.d4, PieceType.PAWN, Depth(64)) }

            val picker = MovePicker(position, captures = captures)
            picker.reset()

            picker.next().toString() shouldEqual "e4f4"
            picker.next().toString() shouldEqual "e4d4"
        }

        test("handed out before the list or out of it, the table's move and the rest come in the same order") {
            val fens =
                listOf(
                    "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -",
                    "4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -",
                    "4k3/8/8/8/8/8/4r3/4K3 w - -",
                )

            fens.forEach { fen ->
                val position = DefaultPosition()
                position.load(FEN(fen))

                position.legalMoves.toList().forEach { tableMove ->
                    fun order(staged: Boolean): List<Move> {
                        val history = HistoryHeuristic()
                        history.reward(Color.WHITE, position.legalMoves[0], Depth(6))

                        val picker = MovePicker(position, history, staged = staged, late = false)
                        picker.addKiller(position.legalMoves[position.legalMoves.size - 1])
                        picker.reset(transpositionMove = tableMove)

                        return generateSequence { picker.next().takeIf { it != Move.NONE } }.toList()
                    }

                    withClue(" ") { order(staged = true) shouldEqual order(staged = false) }
                }
            }
        }

        test("generated late, the same moves come out once each and in the same bands as generated at once") {
            // The bands: the table's move, the captures that clear the threshold, the killers, the
            // quiet moves and the captures that do not. Within a band, moves that tie may change
            // places. The last quiet move of the first position is a castle, which the position
            // cannot vouch for, so that killer comes out of the quiet list rather than on its own;
            // the tactical list is checked against three thresholds, as ProbCut passes its own.
            val fens =
                listOf(
                    "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -",
                    "4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -",
                    "4k3/8/8/8/8/8/4r3/4K3 w - -",
                    "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -",
                )

            fens.forEach { fen ->
                val position = DefaultPosition()
                position.load(FEN(fen))
                val legal = position.legalMoves.toList()
                val killers = listOf(legal.first { !position.isTactical(it) }, legal.last { !position.isTactical(it) })

                (legal + Move.NONE + Move.parse("a1a2")).forEach { tableMove ->
                    fun order(late: Boolean): List<Move> {
                        val history = HistoryHeuristic()
                        history.reward(Color.WHITE, legal[0], Depth(6))

                        val picker = MovePicker(position, history, late = late)
                        killers.forEach { picker.addKiller(it) }
                        picker.reset(transpositionMove = tableMove)

                        return generateSequence { picker.next().takeIf { it != Move.NONE } }.toList()
                    }

                    fun tacticalOrder(late: Boolean, threshold: Int): List<Move> {
                        val picker = MovePicker(position, late = late)
                        picker.resetTactical(threshold, tableMove)

                        return generateSequence { picker.next().takeIf { it != Move.NONE } }.toList()
                    }

                    val before = order(late = false)
                    val after = order(late = true)
                    val firstQuiet = before.indexOfFirst { it != tableMove && !position.isTactical(it) }

                    fun band(move: Move): Int =
                        when {
                            move == tableMove -> 0
                            move in killers -> 2
                            !position.isTactical(move) -> 3
                            firstQuiet < 0 || before.indexOf(move) < firstQuiet -> 1
                            else -> 4
                        }

                    withClue("$fen, table's move $tableMove") {
                        after.size shouldEqual legal.size
                        after.toSet() shouldEqual legal.toSet()
                        after.map(::band) shouldEqual before.map(::band)

                        listOf(-100, 0, 100).forEach { threshold ->
                            val tacticalBefore = tacticalOrder(late = false, threshold)
                            val tacticalAfter = tacticalOrder(late = true, threshold)

                            tacticalAfter.size shouldEqual tacticalBefore.size
                            tacticalAfter.toSet() shouldEqual tacticalBefore.toSet()
                        }
                    }
                }
            }
        }

        withTests(
            nameFn = { "a killer that is not a quiet move here, ${it.second}, is handed out once or not at all" },
            listOf(
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -" to "a3a4 from an empty square",
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -" to "a1a3 through a pawn",
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -" to "g7h6 of the other side",
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -" to "d5e6 a capture",
                "4k3/4r3/8/8/8/8/4N3/4K3 w - -" to "e2c3 off its pin",
                "4k3/8/8/8/8/8/4r3/R3K3 w - -" to "a1a2 not out of check",
            ),
        ) { (fen, killer) ->
            val position = DefaultPosition()
            position.load(FEN(fen))
            val legal = position.legalMoves.toList()

            val picker = MovePicker(position)
            picker.addKiller(Move.parse(killer.substringBefore(' ')))
            picker.reset()
            val picked = generateSequence { picker.next().takeIf { it != Move.NONE } }.toList()

            picked.size shouldEqual legal.size
            picked.toSet() shouldEqual legal.toSet()
        }

        test("a castle as a killer comes out once, straight after the captures that win") {
            val position = DefaultPosition()
            position.load(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))
            val legal = position.legalMoves.toList()
            val castle = legal.first { it.type == MoveType.CASTLING }

            val picker = MovePicker(position)
            picker.addKiller(castle)
            picker.reset()
            val picked = generateSequence { picker.next().takeIf { it != Move.NONE } }.toList()

            picked.size shouldEqual legal.size
            picked.toSet() shouldEqual legal.toSet()
            picked.indexOf(castle) shouldEqual picked.indexOfFirst { !position.isTactical(it) }
        }

        test("a quiet move that keeps failing sinks below the others but stays ahead of a losing capture") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val history = HistoryHeuristic()
            history.penalize(Color.WHITE, position.moveFor("e4h4"), Depth(8))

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
            repeat(200) { history.reward(Color.WHITE, position.moveFor("e4h4"), Depth(64)) }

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

            val queenToE7 = MoveContext.of(Piece.BLACK_QUEEN, Square.e7)
            val continuation = ContinuationHistory()
            continuation.reward(queenToE7, Piece.WHITE_ROOK, position.moveFor("e4h4"), Depth(8))

            val picker = MovePicker(position, HistoryHeuristic(), continuation)
            picker.reset(previous = queenToE7)

            picker.next().toString() shouldEqual "e4e7" // the winning capture still leads
            picker.next().toString() shouldEqual "e4h4"
        }

        test("the side to move's own move before that counts too") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val rookToE4 = MoveContext.of(Piece.WHITE_ROOK, Square.e4)
            val continuation = ContinuationHistory()
            continuation.reward(rookToE4, Piece.WHITE_ROOK, position.moveFor("e4h4"), Depth(8))

            val picker = MovePicker(position, HistoryHeuristic(), continuation)
            picker.reset(beforeThat = rookToE4)

            picker.next().toString() shouldEqual "e4e7"
            picker.next().toString() shouldEqual "e4h4"
        }

        test("a quiet move that has done well with these pawns comes first among the quiet moves") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val pawns = PawnHistory()
            pawns.reward(PawnHistory.bucketOf(position.pawnKey), Piece.WHITE_ROOK, position.moveFor("e4h4"), Depth(8))

            val picker = MovePicker(position, HistoryHeuristic(), pawns = pawns)
            picker.reset()

            picker.next().toString() shouldEqual "e4e7" // the winning capture still leads
            picker.next().toString() shouldEqual "e4h4"
        }

        test("what was learnt with other pawns leaves the order as it was") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val baseline = position.pickAll().map { it.toString() }

            val elsewhere = PawnKey(position.pawnKey.key + 1)
            val pawns = PawnHistory()
            pawns.reward(PawnHistory.bucketOf(elsewhere), Piece.WHITE_ROOK, position.moveFor("e4h4"), Depth(8))

            val picker = MovePicker(position, HistoryHeuristic(), pawns = pawns)
            picker.reset()

            generateSequence { picker.next().takeIf { move -> move != Move.NONE } }
                .map { it.toString() }
                .toList() shouldEqual baseline
        }

        test("an answer to some other move leaves the order as it was") {
            val position = DefaultPosition()
            position.load(FEN("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -"))

            val baseline = position.pickAll().map { it.toString() }

            val continuation = ContinuationHistory()
            continuation.reward(
                MoveContext.of(Piece.BLACK_KING, Square.d8),
                Piece.WHITE_ROOK,
                position.moveFor("e4h4"),
                Depth(8),
            )

            val picker = MovePicker(position, HistoryHeuristic(), continuation)
            picker.reset(previous = MoveContext.of(Piece.BLACK_QUEEN, Square.e7))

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
            history.reward(Color.BLACK, position.moveFor("e4h4"), Depth(8))

            val picker = MovePicker(position, history)
            picker.reset()

            generateSequence { picker.next().takeIf { move -> move != Move.NONE } }
                .map { it.toString() }
                .toList() shouldEqual baseline
        }

        test("the picker hands out every move once and then stops at Move.NONE") {
            val position = DefaultPosition()
            position.load(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"))

            val picker = MovePicker(position)
            picker.reset()

            List(20) { picker.next() }.filter { it != Move.NONE }.toSet().size shouldEqual 20
            picker.next() shouldEqual Move.NONE
            picker.next() shouldEqual Move.NONE
        }
    })

/**
 * What the picker calls tactical, how it orders the captures among themselves, and the shorter list quiescence asks
 * for.
 */
internal class MovePickerTacticalTest :
    FunSpec({
        fun position(fen: String): DefaultPosition {
            val position = DefaultPosition()
            position.load(FEN(fen))

            return position
        }

        fun DefaultPosition.moveFor(uci: String): Move = legalMoves.first { it.toString() == uci }

        fun MovePicker.drain(): List<String> =
            generateSequence { next().takeIf { it != Move.NONE } }.map { it.toString() }.toList()

        fun DefaultPosition.pickAll(): List<String> = MovePicker(this).also { it.reset() }.drain()

        fun DefaultPosition.pickTactical(threshold: Int = 0, transpositionMove: Move = Move.NONE): List<String> =
            MovePicker(this).also { it.resetTactical(threshold, transpositionMove) }.drain()

        // A pawn and a rook can both take the queen on d5, and the pawn can take the pawn on b5
        // too.
        val queenEnPrise = "4k3/8/8/1p1q4/2P5/8/8/3RK3 w - -"

        test("a capture, a promotion and an en passant capture are tactical, and a castle or a quiet move is not") {
            val position = position("r3k2r/8/8/3pP3/8/8/8/R3K2R w KQkq d6")

            position.isTactical(position.moveFor("e5d6")) shouldEqual true // en passant
            position.isTactical(position.moveFor("a1a8")) shouldEqual true // a capture
            position.isTactical(position.moveFor("e1g1")) shouldEqual false // a castle, held as king onto rook
            position.isTactical(position.moveFor("e5e6")) shouldEqual false
            position.isTactical(position.moveFor("a1a4")) shouldEqual false

            val promoting = position("1n2k3/2P5/8/8/8/8/8/4K3 w - -")

            promoting.isTactical(promoting.moveFor("c7c8q")) shouldEqual true
            promoting.isTactical(promoting.moveFor("c7b8n")) shouldEqual true
        }

        test("among the winning captures the biggest victim comes first, and the cheapest attacker takes it") {
            position(queenEnPrise).pickAll().take(3) shouldEqual listOf("c4d5", "d1d5", "c4b5")
        }

        test(
            "a promotion to a queen comes before one to a knight, and a promotion that captures before one that does not"
        ) {
            position("4k3/1P6/8/8/8/8/8/4K3 w - -").pickAll().take(2) shouldEqual listOf("b7b8q", "b7b8n")
            position("1n2k3/2P5/8/8/8/8/8/4K3 w - -").pickAll().take(4) shouldEqual
                listOf("c7b8q", "c7b8n", "c7c8q", "c7c8n")
        }

        test("the tactical list holds the captures that do not lose material, in the same order, and nothing else") {
            position(queenEnPrise).pickTactical() shouldEqual listOf("c4d5", "d1d5", "c4b5")

            // Rxe7 wins the queen; Rxd4 loses the rook to the pawn on c5 and is left out.
            val position = position("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -")
            val picker = MovePicker(position)

            picker.resetTactical()

            picker.next().toString() shouldEqual "e4e7"
            picker.next() shouldEqual Move.NONE
        }

        test("a threshold the capture cannot reach leaves it out of the tactical list") {
            position("4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -").pickTactical(threshold = 500) shouldEqual listOf()
            position(queenEnPrise).pickTactical(threshold = 500) shouldEqual listOf("c4d5", "d1d5")
        }

        test("the transposition move leads the tactical list, but only if it is a capture worth making") {
            val position = position(queenEnPrise)

            position.pickTactical(transpositionMove = position.moveFor("d1d5")) shouldEqual
                listOf("d1d5", "c4d5", "c4b5")
            // A quiet transposition move has no place in a list of captures.
            position.pickTactical(transpositionMove = position.moveFor("e1e2")) shouldEqual
                listOf("c4d5", "d1d5", "c4b5")
        }

        test("promotions and an en passant capture are in the tactical list, ordered by what they win") {
            position("4k3/1P6/8/3pP3/8/8/8/4K3 w - d6").pickTactical() shouldEqual listOf("e5d6", "b7b8q", "b7b8n")
        }

        test("the killers are the last two moves added, and a third pushes the oldest out") {
            val position = position(queenEnPrise)
            val picker = MovePicker(position)
            val first = position.moveFor("e1e2")
            val second = position.moveFor("e1f1")
            val third = position.moveFor("d1d2")

            picker.isKiller(first) shouldEqual false

            picker.addKiller(first)
            picker.addKiller(second)

            picker.isKiller(first) shouldEqual true
            picker.isKiller(second) shouldEqual true
            picker.isKiller(third) shouldEqual false

            picker.addKiller(third)

            picker.isKiller(first) shouldEqual false
            picker.isKiller(second) shouldEqual true
            picker.isKiller(third) shouldEqual true
        }

        test("the scan for the highest score hands the moves out as comparing the scores one by one handed them out") {
            // The selection the picker made before the scores and places were packed into longs:
            // the first place of the highest score, swapped to the front of what is left.
            fun firstHighestByComparing(scores: IntArray, from: Int, until: Int): Int {
                var best = from
                for (i in from + 1 ..< until) if (scores[i] > scores[best]) best = i
                return best
            }

            // The places picked, in turn, and where every move stands at the end.
            fun handedOut(scores: IntArray, pick: (IntArray, Int, Int) -> Int): List<Int> {
                val left = scores.copyOf()
                val places = IntArray(left.size) { it }
                val order = mutableListOf<Int>()

                for (index in left.indices) {
                    val best = pick(left, index, left.size)
                    order.add(best)
                    left[index] = left[best].also { left[best] = left[index] }
                    places[index] = places[best].also { places[best] = places[index] }
                }

                return order + places.toList()
            }

            val random = Random(29)
            val extremes = intArrayOf(Int.MIN_VALUE, Int.MAX_VALUE, -(1 shl 20), 1 shl 24, -1, 0, 1)

            repeat(5000) {
                val size = 1 + random.nextInt(MoveList.MAX_MOVES)
                // Few distinct values, so that most scores share theirs with others.
                val spread = 1 + random.nextInt(8)
                val scores =
                    IntArray(size) {
                        if (random.nextInt(10) == 0) extremes[random.nextInt(extremes.size)]
                        else random.nextInt(spread) - spread / 2
                    }

                withClue(scores.toList()) {
                    handedOut(scores) { s, from, until -> s.firstHighest(from, until) } shouldEqual
                        handedOut(scores, ::firstHighestByComparing)
                }
            }
        }
    })
