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

/** The halfmove clock resets on pawn moves and captures, and counts up on everything else. */
internal class HalfMoveClockTest :
    FunSpec({
        fun DefaultPosition.moveFor(uci: String): Move =
            legalMoves.first { it.toString() == uci } // picks up the castling and promotion flags too

        withTests(
            nameFn = { "${it.second} from ${it.first} should leave the halfmove clock at ${it.third}" },
            listOf(
                // Quiet moves of every piece type keep the clock running. Bishops and rooks used to
                // be missed.
                Triple(FEN("4k3/8/8/8/8/8/4B3/4K3 w - - 10 20"), "e2d3", 11),
                Triple(FEN("4k3/8/8/8/8/8/4N3/4K3 w - - 10 20"), "e2g3", 11),
                Triple(FEN("3k4/8/8/8/8/8/4Q3/4K3 w - - 10 20"), "e2e7", 11),
                Triple(FEN("r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQkq - 10 20"), "a1b1", 11),
                Triple(FEN("r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQkq - 10 20"), "e1f1", 11),
                // Castling moves no pawn and captures nothing.
                Triple(FEN("r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQkq - 10 20"), "e1g1", 11),
                Triple(FEN("r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQkq - 10 20"), "e1c1", 11),
                // Pawn moves and captures reset it.
                Triple(FEN("r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQkq - 10 20"), "a2a3", 0),
                Triple(FEN("4k3/8/8/3p4/4B3/8/8/4K3 w - - 10 20"), "e4d5", 0),
                Triple(FEN("7k/4P3/8/8/8/8/8/4K3 w - - 10 20"), "e7e8q", 0),
            ),
        ) { (fen, uci, expected) ->
            val position = DefaultPosition()
            position.load(fen)

            position.make(position.moveFor(uci))
            position.halfMoveClock shouldEqual expected

            position.unmake()
            position.halfMoveClock shouldEqual 10
        }

        test(
            "a clock at the top of its field stays there through a quiet move and a pass, and the move number counts on"
        ) {
            val chess = DefaultChess(FEN("4k3/8/8/8/8/8/4R3/4K3 b - - 255 60"))

            chess.make(chess.legalMoves.first { it.toString() == "e8d8" })

            chess.halfMoveClock shouldEqual 255
            chess.fullMoveCount shouldEqual 61

            chess.makeNull()

            chess.halfMoveClock shouldEqual 255
            chess.fullMoveCount shouldEqual 61

            chess.unmakeNull()
            chess.unmake()

            chess.halfMoveClock shouldEqual 255
            chess.fullMoveCount shouldEqual 60
        }

        test("reaching a hundred halfmoves is a draw") {
            // A rook, so the game is not already drawn by insufficient material; the king it does
            // not check, since a position with the other king in check is refused.
            val chess = DefaultChess(FEN("3k4/8/8/8/8/8/4R3/4K3 w - - 99 60"))

            chess.gameState.endReason shouldEqual null

            chess.make(chess.legalMoves.first { it.toString() == "e2d2" })

            chess.halfMoveClock shouldEqual 100
            chess.gameState.endReason shouldEqual GameEndReason.MOVE_CLOCK_RULE
        }
    })
