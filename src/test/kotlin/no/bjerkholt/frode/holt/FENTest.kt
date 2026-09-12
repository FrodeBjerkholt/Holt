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

internal class FENTest :
    FunSpec({
        withTests(
            nameFn = {
                "Loading a position from FEN = $it and then converting back to FEM should be equal to the input"
            },
            listOf(
                FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"),
                FEN("rnbqkbnr/ppp1pppp/8/8/3pP3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 2"),
                FEN("rnbqkbnr/pp1ppppp/8/2p5/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 1 2"),
                FEN("8/PR4p1/5k2/7p/4p3/7P/r4PP1/5K2 w - - 0 42"),
                FEN("6k1/1pp3pp/p4p2/8/8/Pb2B3/1P3PPP/6K1 w - - 0 1"),
                FEN("8/5k2/6R1/4r2p/8/6KP/6P1/8 w - - 5 49"),
                FEN("8/pp4pp/2pn1k2/3p1p2/3P1K2/6PP/PPP1B1P1/8 w - - 0 24"),
                FEN("4n3/p3k3/1p4P1/2pK4/P2p4/1P6/2P1B3/8 w - - 0 49"),
                FEN("r7/pp5k/7p/3P1Np1/8/PP5P/1B5K/8 w - - 0 36"),
                FEN("8/8/1Q5p/5p1k/P7/5PP1/b6K/q7 w - - 0 45"),
                FEN("8/p5k1/6p1/n1p5/4B3/8/P5PP/5K2 w - - 0 1"),
                FEN("8/1p4p1/5p1p/1k3P2/6PP/3KP3/8/8 w - - 0 50"),
                FEN("8/8/1p1k4/5ppp/PPK1p3/6P1/5PP1/8 b - - 0 0"),
                FEN("8/5k2/4p2p/4P3/B1np1KP1/3b4/8/2B5 b - - 0 1"),
            ),
        ) { fen ->
            val position = DefaultPosition()
            position.load(fen)
            position.toFEN() shouldEqual fen
        }

        test("a board can be loaded over and over") {
            // Loading used to clear the squares a FEN says are empty but not the ones it says are
            // occupied, so a
            // second position landed on top of the first and the board held both at once.
            val position = DefaultPosition()

            val fens =
                listOf(
                    FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"),
                    FEN("r1bqk1r1/1p1p1n2/p1n2pN1/2p1b2Q/2P1Pp2/1PN5/PB4PP/R4RK1 w q - 0 1"),
                    FEN("8/5k2/4p2p/4P3/B1np1KP1/3b4/8/2B5 b - - 0 1"),
                    FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"),
                )

            fens.forEach { fen ->
                position.load(fen)

                position.toFEN() shouldEqual fen
                position.occupied.countOneBits() shouldEqual
                    (position.white.countOneBits() + position.black.countOneBits())
            }
        }

        test("a game reloaded is the game it was the first time") {
            // The Zobrist key is built up piece by piece as the board is filled, so a leftover
            // would show there
            // even where the piece counts happened to agree.
            val chess = DefaultChess()
            val fen = FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1")

            chess.load(fen)
            val first = chess.zobristKey
            val moves = chess.legalMoves.map { it.toString() }

            chess.load(FEN("8/5k2/4p2p/4P3/B1np1KP1/3b4/8/2B5 b - - 0 1"))
            chess.load(fen)

            chess.zobristKey shouldEqual first
            chess.legalMoves.map { it.toString() } shouldEqual moves
        }
    })
