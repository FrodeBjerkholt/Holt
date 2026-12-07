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

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual

/**
 * What a position vouches for without generating its moves has to be legal every time, and it has to be most of what
 * is legal, or the staged picker would seldom get to skip the list.
 */
internal class VouchingTest :
    FunSpec({
        val positions =
            listOf(
                "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -",
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -",
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R b KQkq -",
                "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -",
                "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -",
                "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -",
                "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -",
                // In check, in double check, pinned pieces, an en passant capture on offer,
                // promotions.
                "4k3/8/8/8/8/8/4r3/4K3 w - -",
                "4k3/8/8/8/8/2b5/4n3/4K3 w - -",
                "4k3/4r3/8/8/8/8/4B3/4K3 w - -",
                "rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6",
                "4k3/1P4P1/8/8/8/8/8/4K3 w - -",
                "4k3/8/8/8/8/8/p5p1/1N2K2N b - -",
                // Two pins of one kind, so that the other's line is in the mask too. See below.
                "4r2k/8/8/8/8/4Q3/8/r2NK3 w - -",
                "k7/8/7b/2b3Q1/3N4/4K3/8/8 w - -",
                "7k/8/1b6/2N5/8/4K3/3P4/2b5 w - -",
                "7k/8/8/8/8/2b5/3P4/4K3 w - -",
                "4r2k/8/8/8/8/8/4N3/r2BK3 w - -",
                "4r2k/8/8/8/8/4B3/8/r2NK3 w - -",
            )

        fun load(fen: String): DefaultPosition = DefaultPosition().also { it.load(FEN(fen)) }

        test("every move the position vouches for is legal") {
            positions.forEach { fen ->
                val position = load(fen)
                val legal = position.legalMoves.toList()

                // Every legal move of every other position, and every move of this one, is a
                // candidate; only this position's own legal moves may be vouched for.
                val candidates = positions.flatMap { load(it).legalMoves.toList() }.distinct()

                candidates.forEach { move ->
                    if (position.vouchesFor(move)) {
                        (move in legal) shouldEqual true
                    }
                }
            }
        }

        test("every legal move but castling and a capture en passant is vouched for") {
            positions.forEach { fen ->
                val position = load(fen)

                position.legalMoves.forEach { move ->
                    val expected = move.type != MoveType.CASTLING && move.type != MoveType.EN_PASSANT

                    withClue("$fen $move") { position.vouchesFor(move) shouldEqual expected }
                }
            }
        }

        test("a pinned piece is vouched for along its own pin only, not onto another of the same kind") {
            // The queen on e3 is pinned along the file by the rook on e8, the knight on d1 along
            // the rank by the rook on a1, so both lines are in the straight pins. The queen may go
            // along its file, onto its pinner too, and not onto the rank through c1.
            val queenOnFile = load("4r2k/8/8/8/8/4Q3/8/r2NK3 w - -")
            queenOnFile.vouchesFor(Move(Square.e3, Square.e2)) shouldEqual true
            queenOnFile.vouchesFor(Move(Square.e3, Square.e8)) shouldEqual true
            queenOnFile.vouchesFor(Move(Square.e3, Square.c1)) shouldEqual false
            queenOnFile.vouchesFor(Move(Square.d1, Square.c3)) shouldEqual false

            // A queen pinned along a diagonal, by the bishop on h6, going along the rank to take
            // the bishop on c5 that pins the knight on d4: the line from the king to that bishop
            // is in the diagonal pins, and the queen has left its own.
            val queenOnDiagonal = load("k7/8/7b/2b3Q1/3N4/4K3/8/8 w - -")
            queenOnDiagonal.vouchesFor(Move(Square.g5, Square.f4)) shouldEqual true
            queenOnDiagonal.vouchesFor(Move(Square.g5, Square.h6)) shouldEqual true
            queenOnDiagonal.vouchesFor(Move(Square.g5, Square.c5)) shouldEqual false

            // A pawn pinned along a diagonal, by the bishop on c1, pushing two squares onto the
            // diagonal the knight on c5 is pinned along. A pawn pinned from ahead may take its
            // pinner, and may not push.
            load("7k/8/1b6/2N5/8/4K3/3P4/2b5 w - -").vouchesFor(Move(Square.d2, Square.d4)) shouldEqual false
            val pawnFromAhead = load("7k/8/8/8/8/2b5/3P4/4K3 w - -")
            pawnFromAhead.vouchesFor(Move(Square.d2, Square.c3)) shouldEqual true
            pawnFromAhead.vouchesFor(Move(Square.d2, Square.d3)) shouldEqual false
            pawnFromAhead.vouchesFor(Move(Square.d2, Square.d4)) shouldEqual false

            // A knight pinned along the file jumping onto the rank the bishop on d1 is pinned
            // along, and a bishop pinned along the file stepping onto that rank.
            load("4r2k/8/8/8/8/8/4N3/r2BK3 w - -").vouchesFor(Move(Square.e2, Square.c1)) shouldEqual false
            load("4r2k/8/8/8/8/4B3/8/r2NK3 w - -").vouchesFor(Move(Square.e3, Square.c1)) shouldEqual false
        }

        test("a move the pieces could never make is not vouched for") {
            val position = load("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -")

            position.vouchesFor(Move(Square.e2, Square.e5)) shouldEqual false
            position.vouchesFor(Move(Square.e1, Square.e2)) shouldEqual false
            position.vouchesFor(Move(Square.g1, Square.e2)) shouldEqual false
            position.vouchesFor(Move(Square.e7, Square.e5)) shouldEqual false
            position.vouchesFor(Move(Square.a1, Square.a2)) shouldEqual false
            position.vouchesFor(Move(Square.e2, Square.e4)) shouldEqual true
            position.vouchesFor(Move(Square.g1, Square.f3)) shouldEqual true
        }
    })
