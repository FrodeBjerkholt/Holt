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
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.equals.shouldEqual

/**
 * Perft settles whether the move generator is right as a whole. These tests take its rules one at a time, each on a
 * board small enough to see, so that a wrong answer says which rule broke rather than only that one did.
 */
internal class LegalMoveGeneratorTest :
    FunSpec({
        fun position(fen: String): DefaultPosition {
            val position = DefaultPosition()
            position.load(FEN(fen))

            return position
        }

        /** The legal moves of [fen] as sorted names, so that a test is not tied to the order they come out in. */
        fun moves(fen: String): List<String> = position(fen).legalMoves.map { it.toString() }.sorted()

        fun movesFrom(fen: String, from: String): List<String> = moves(fen).filter { it.startsWith(from) }

        fun sorted(vararg moves: String): List<String> = moves.sorted()

        test("a pawn steps one square, or two from its first rank, and only into empty squares") {
            moves("4k3/8/8/8/8/4p3/3PP3/4K3 w - -").filter {
                it.startsWith("d2") || it.startsWith("e2")
            } shouldContainExactly sorted("d2d3", "d2d4", "d2e3")
            // A pawn with a piece in front of it goes nowhere, and cannot jump it either.
            moves("4k3/8/8/8/8/3p4/3P4/4K3 w - -").all { it.startsWith("e1") } shouldEqual true
            moves("4k3/8/8/8/8/3P4/3P4/4K3 w - -").filter { it.startsWith("d") } shouldContainExactly sorted("d3d4")
        }

        test("black's pawns step down the board the same way") {
            movesFrom("4k3/3pp3/4P3/8/8/8/8/4K3 b - -", "d7") shouldContainExactly sorted("d7d6", "d7d5", "d7e6")
            movesFrom("4k3/3pp3/4P3/8/8/8/8/4K3 b - -", "e7") shouldContainExactly listOf()
        }

        test("a pawn reaching the last rank comes out as four moves, by push and by capture alike") {
            movesFrom("1n2k3/2P5/8/8/8/8/8/4K3 w - -", "c7") shouldContainExactly
                sorted("c7c8q", "c7c8n", "c7c8r", "c7c8b", "c7b8q", "c7b8n", "c7b8r", "c7b8b")
            movesFrom("4k3/8/8/8/8/8/2p5/1N2K3 b - -", "c2") shouldContainExactly
                sorted("c2c1q", "c2c1n", "c2c1r", "c2c1b", "c2b1q", "c2b1n", "c2b1r", "c2b1b")
        }

        test("a pawn that just passed may be taken by either neighbour, and by nothing else") {
            val position = position("4k3/8/8/2PpP3/8/8/8/4K3 w - d6")
            val enPassant = position.legalMoves.filter { it.type == MoveType.EN_PASSANT }.map { it.toString() }

            enPassant.sorted() shouldContainExactly sorted("c5d6", "e5d6")
            moves("4k3/8/8/2PpP3/8/8/8/4K3 w - -").none { it.endsWith("d6") } shouldEqual true
        }

        test("taking in passing is refused when it would leave the king on an open rank") {
            // Both pawns leave the fifth rank at once, and the rook on h5 would then see the king.
            val position = position("4k3/8/8/KPp4r/8/8/8/8 w - c6")

            position.legalMoves.none { it.type == MoveType.EN_PASSANT } shouldEqual true
            position.legalMoves.map { it.toString() }.contains("b5b6") shouldEqual true
        }

        test("taking in passing is refused when the pawn taken shields the king on a diagonal") {
            // The bishop on a8 sees the king on h1 through d5 alone.
            val position = position("b3k3/8/8/3pP3/8/8/8/7K w - d6")

            position.legalMoves.none { it.type == MoveType.EN_PASSANT } shouldEqual true
            position.legalMoves.map { it.toString() }.contains("e5e6") shouldEqual true
        }

        test("taking in passing is the answer to a check the passing pawn gives") {
            val position = position("4k3/8/8/3pP3/4K3/8/8/8 w - d6")

            position.checkers shouldEqual Square.d5.toBitboard()
            position.legalMoves.filter { it.type == MoveType.EN_PASSANT }.map { it.toString() } shouldContainExactly
                listOf("e5d6")
        }

        test("in check, a piece may take the checker or step into its line, and nothing else") {
            // The rook on a1 checks along the first rank. The bishop can only block on c1, and the
            // king may not step back along the line to f1.
            moves("4k3/8/8/8/8/8/3B4/r3K3 w - -") shouldContainExactly sorted("d2c1", "e1e2", "e1f2")
        }

        test("in double check only the king moves") {
            moves("4k3/8/8/8/8/3n4/8/r3K3 w - -").all { it.startsWith("e1") } shouldEqual true
        }

        test("a pinned piece moves along its pin and no further") {
            movesFrom("4k3/8/8/8/8/2b5/3B4/4K3 w - -", "d2") shouldContainExactly listOf("d2c3")
            movesFrom("4k3/8/8/8/8/2b5/3Q4/4K3 w - -", "d2") shouldContainExactly listOf("d2c3")
            movesFrom("4k3/8/8/8/8/8/8/r2RK3 w - -", "d1") shouldContainExactly sorted("d1c1", "d1b1", "d1a1")
            movesFrom("4k3/8/8/8/8/8/8/r2QK3 w - -", "d1") shouldContainExactly sorted("d1c1", "d1b1", "d1a1")
        }

        test("a pinned knight cannot move at all, and a pinned pawn only along the pin") {
            movesFrom("4k3/8/8/8/8/8/8/r2NK3 w - -", "d1") shouldContainExactly listOf()
            // Pinned along the file: the push stays on the pin, the capture would leave it.
            movesFrom("4k3/4r3/8/8/8/3p4/4P3/4K3 w - -", "e2") shouldContainExactly sorted("e2e3", "e2e4")
            // Pinned along a diagonal: the capture of the pinner stays on it, the push does not.
            movesFrom("4k3/8/8/8/8/2b5/3P4/4K3 w - -", "d2") shouldContainExactly listOf("d2c3")
        }

        test("the king may not step next to the other king") {
            moves("8/8/3k4/8/3K4/8/8/8 w - -") shouldContainExactly sorted("d4c3", "d4d3", "d4e3", "d4c4", "d4e4")
        }

        test("the king may not step onto a square a pawn or a knight covers") {
            moves("4k3/8/8/8/8/8/2p5/4K3 w - -") shouldContainExactly sorted("e1d2", "e1e2", "e1f1", "e1f2")
            moves("4k3/8/8/8/8/8/8/2n1K3 w - -") shouldContainExactly sorted("e1d1", "e1d2", "e1f1", "e1f2")
        }

        test("the king may not castle out of check, though it may take the checker") {
            val position = position("r3k2r/8/8/8/8/8/4r3/R3K2R w KQkq -")

            position.legalMoves.none { it.type == MoveType.CASTLING } shouldEqual true
            position.legalMoves.map { it.toString() }.sorted() shouldContainExactly sorted("e1d1", "e1e2", "e1f1")
        }

        test("a castle is named as the king onto its rook and lands the king two files over") {
            val position = position("r3k2r/8/8/8/8/8/8/R3K2R w KQkq -")
            val castles = position.legalMoves.filter { it.type == MoveType.CASTLING }

            castles.map { it.toString() }.sorted() shouldContainExactly sorted("e1c1", "e1g1")
            castles.map { it.landing }.sorted() shouldContainExactly listOf(Square.c1, Square.g1)
            castles.all { it.from == Square.e1 } shouldEqual true
        }

        test("a castle is not offered while a piece stands in the way, even one of the other side's") {
            movesFrom("r3k2r/8/8/8/8/8/8/R3KN1R w KQkq -", "e1") shouldContainExactly
                sorted("e1c1", "e1d1", "e1d2", "e1e2", "e1f2")
            movesFrom("r3k2r/8/8/8/8/8/8/Rn2K2R w KQkq -", "e1") shouldContainExactly
                sorted("e1g1", "e1d1", "e1e2", "e1f1", "e1f2")
        }
    })
