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
import io.kotest.matchers.equals.shouldEqual

internal class InsufficientMaterialTest :
    FunSpec({
        withTests(
            nameFn = { "${it.first} should be ${if (it.second) "a dead position" else "playable"}" },
            listOf(
                FEN("8/8/4k3/8/8/3K4/8/8 w - -") to true, // bare kings
                FEN("8/8/4k3/8/8/3K1N2/8/8 w - -") to true, // king and knight
                FEN("8/8/4k3/8/8/3K1B2/8/8 w - -") to true, // king and bishop
                FEN("8/8/4k1b1/8/8/3K1B2/8/8 w - -") to true, // bishops both on light squares
                FEN("8/8/4kb2/8/8/3K1B2/8/8 w - -") to false, // bishops on opposite colours
                FEN("8/8/4k3/8/8/3K1NN1/8/8 w - -") to false, // two knights can mate with help
                FEN("8/8/4k3/8/8/3K1P2/8/8 w - -") to false, // a pawn can promote
                FEN("8/8/4k3/8/8/3K1R2/8/8 w - -") to false, // a rook mates
            ),
        ) { (fen, insufficient) ->
            val chess = DefaultChess(fen)

            val expected = if (insufficient) GameEndReason.INSUFFICIENT_MATERIAL else null
            chess.gameState.endReason shouldEqual expected
        }
    })

internal class RepetitionTest :
    FunSpec({
        test("a position repeated three times is a draw") {
            val chess = DefaultChess(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"))

            // Shuffling both knights out and back returns to the starting position.
            val cycle = listOf("g1f3", "g8f6", "f3g1", "f6g8")

            cycle.forEach { chess.make(Move.parse(it)) }
            chess.gameState.endReason shouldEqual null // second occurrence

            cycle.forEach { chess.make(Move.parse(it)) }
            chess.gameState.endReason shouldEqual GameEndReason.REPETITION // third occurrence
        }

        test("taking the repetition back leaves the game ongoing") {
            val chess = DefaultChess(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"))

            val moves = listOf("g1f3", "g8f6", "f3g1", "f6g8", "g1f3", "g8f6", "f3g1", "f6g8")
            moves.forEach { chess.make(Move.parse(it)) }
            chess.gameState.endReason shouldEqual GameEndReason.REPETITION

            chess.unmake()
            chess.gameState.endReason shouldEqual null
        }
    })

internal class SquareColourTest :
    FunSpec({
        test("light and dark squares form a checkerboard") {
            listOf(Square.a1, Square.h8, Square.c1, Square.b2).forEach { square ->
                (Bitboard.darkSquares contains square) shouldEqual true
            }
            listOf(Square.h1, Square.a8, Square.b1, Square.a2).forEach { square ->
                (Bitboard.lightSquares contains square) shouldEqual true
            }
            (Bitboard.lightSquares and Bitboard.darkSquares) shouldEqual Bitboard()
            (Bitboard.lightSquares or Bitboard.darkSquares) shouldEqual Bitboard.full
        }
    })

internal class SearchRepetitionTest :
    FunSpec({
        val start = FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -")
        val out = listOf("g1f3", "g8f6")
        val back = listOf("f3g1", "f6g8")

        fun played(vararg moves: List<String>): DefaultChess {
            val chess = DefaultChess(start)
            moves.forEach { part -> part.forEach { chess.make(Move.parse(it)) } }

            return chess
        }

        test("a position the search has itself been through repeats at once") {
            // The knights are out at ply 2 and out again at ply 6.
            val chess = played(out, back, out)

            chess.repeats(ply = Ply(6)) shouldEqual true
            chess.repeats(ply = Ply(5)) shouldEqual true
            chess.gameState.endReason shouldEqual null
        }

        test("the root itself, or a position from the game before it, has to have come twice") {
            val chess = played(out, back, out)

            // The earlier occurrence is the root, and then the game before it.
            chess.repeats(ply = Ply(4)) shouldEqual false
            chess.repeats(ply = Ply(2)) shouldEqual false

            // Once more round, and the position has been there twice before whatever the root.
            back.forEach { chess.make(Move.parse(it)) }
            out.forEach { chess.make(Move.parse(it)) }

            chess.repeats(ply = Ply(2)) shouldEqual true
        }

        test("an ending asked without twofold draws waits for the rules' third time, as the game's state does") {
            // The knights are out at ply 2 and again at ply 6, below a root at the start.
            val once = played(out, back, out)

            once.ending(Ply(6), twofold = true) shouldEqual Ending.DRAWN
            once.ending(Ply(6), twofold = false) shouldEqual Ending.ONGOING
            once.gameState.endReason shouldEqual null

            val twice = played(out, back, out, back)

            twice.ending(Ply(8), twofold = false) shouldEqual Ending.DRAWN
            twice.gameState.endReason shouldEqual GameEndReason.REPETITION
        }

        test("a pass is a wall a repetition is not looked for behind, unless the search asks for it") {
            // The pawns' moves start the count. The white king goes round a triangle while the
            // black king steps out and back, and black then passes: white is to move on the board
            // it was to move on after the pawns, but only by way of the pass, which no game has.
            val chess = DefaultChess(FEN("4k3/7p/8/8/8/8/7P/4K3 w - - 0 1"))
            listOf("h2h3", "h7h6", "e1f1", "e8d8", "f1f2", "d8e8", "f2e1").forEach { chess.make(Move.parse(it)) }
            chess.makeNull()

            chess.repeats(ply = Ply(8)) shouldEqual false
            chess.repeats(ply = Ply(8), throughNull = true) shouldEqual true
            chess.ending(Ply(8), twofold = true) shouldEqual Ending.ONGOING
            chess.ending(Ply(8), twofold = true, throughNull = true) shouldEqual Ending.DRAWN

            // A position after the pass is still found: out and back again, and the board after the
            // pass has come round.
            listOf("e1f1", "e8d8", "f1e1", "d8e8").forEach { chess.make(Move.parse(it)) }
            chess.repeats(ply = Ply(12)) shouldEqual true

            // A pass taken back takes its wall with it, and the one before stands again.
            repeat(2) { chess.unmake() }
            chess.make(Move.parse("f1e1"))
            chess.makeNull()
            chess.unmakeNull()
            chess.make(Move.parse("d8e8"))
            chess.repeats(ply = Ply(12)) shouldEqual true
        }

        test("a position that has not been there before does not repeat") {
            played(out, back).also { it.make(Move.parse("e2e4")) }.repeats(ply = Ply(5)) shouldEqual false
            played(out).repeats(ply = Ply(2)) shouldEqual false
        }

        test("a game taken up with its clock already running is looked through no further back than it goes") {
            val chess = DefaultChess(FEN("8/8/4k3/8/8/3K1R2/8/8 w - - 60 80"))

            chess.repeats(ply = Ply(0)) shouldEqual false

            listOf("f3f4", "e6e7", "f4f3", "e7e6").forEach { chess.make(Move.parse(it)) }

            // Back where it was taken up, which is the root, or the game before it: once is not
            // enough.
            chess.repeats(ply = Ply(4)) shouldEqual false
            chess.repeats(ply = Ply(2)) shouldEqual false

            listOf("f3f4", "e6e7", "f4f3", "e7e6").forEach { chess.make(Move.parse(it)) }

            chess.repeats(ply = Ply(2)) shouldEqual true
        }

        test("a move on from a repeated position does not repeat, and taking it back does again") {
            val chess = played(out, back, out)

            chess.make(Move.parse("e2e4"))
            chess.repeats(ply = Ply(7)) shouldEqual false

            chess.unmake()
            chess.repeats(ply = Ply(6)) shouldEqual true
        }
    })
