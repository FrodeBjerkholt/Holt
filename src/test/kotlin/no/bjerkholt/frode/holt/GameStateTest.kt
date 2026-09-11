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
            val chess = DefaultChess()
            chess.load(fen)

            val expected = if (insufficient) GameEndReason.INSUFFICIENT_MATERIAL else null
            chess.gameState.endReason shouldEqual expected
        }
    })

internal class RepetitionTest :
    FunSpec({
        test("a position repeated three times is a draw") {
            val chess = DefaultChess()
            chess.load(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"))

            // Shuffling both knights out and back returns to the starting position.
            val cycle = listOf("g1f3", "g8f6", "f3g1", "f6g8")

            cycle.forEach { chess.make(Move.parse(it)) }
            chess.gameState.endReason shouldEqual null // second occurrence

            cycle.forEach { chess.make(Move.parse(it)) }
            chess.gameState.endReason shouldEqual GameEndReason.REPETITION // third occurrence
        }

        test("taking the repetition back leaves the game ongoing") {
            val chess = DefaultChess()
            chess.load(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"))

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
