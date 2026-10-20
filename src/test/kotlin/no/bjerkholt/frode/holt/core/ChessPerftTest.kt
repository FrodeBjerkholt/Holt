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

/**
 * Perft over [DefaultChess], which adds incremental Polyglot hashing on top of the move generation exercised by
 * [PerftTest]. Node counts must match, and the hash must return to its starting value once the tree has been walked
 * and unwound.
 */
internal class ChessPerftTest :
    FunSpec({
        withTests(
            nameFn = { "Chess perft of ${it.first} at depth ${it.second} should generate ${it.third} moves" },
            listOf(
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 1, 20L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 2, 400L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 3, 8902L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 4, 197281L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 5, 4865609L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 6, 119060324L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 7, 3195901860L),
                Triple(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"), 1, 48L),
                Triple(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"), 3, 97862L),
                Triple(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"), 4, 4085603L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 4, 43238L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 6, 11030083L),
                Triple(FEN("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -"), 4, 422333L),
                Triple(FEN("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -"), 4, 2103487L),
                Triple(FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"), 4, 3894594L),
            ),
        ) { (fen, depth, expectedNodes) ->
            val perft = ChessPerft()
            perft.load(fen)
            val keyBeforeSearch = perft.zobristKey

            perft.run(depth) shouldEqual expectedNodes

            perft.zobristKey shouldEqual keyBeforeSearch
        }
    })
