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
