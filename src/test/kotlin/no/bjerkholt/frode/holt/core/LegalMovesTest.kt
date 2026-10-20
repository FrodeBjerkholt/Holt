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

internal class LegalMovesTest :
    FunSpec({
        withTests(
            nameFn = { "Legal moves of ${it.first} should be ${it.second}" },
            listOf(
                Pair(
                    FEN("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -"),
                    "[a2a4, b2b4, g2g4, h2h4, a2a3, b2b3, c2c3, g2g3, h2h3, d7c8q, d7c8n, d7c8r, d7c8b, b1d2, b1a3, b1c3, e2g1, e2c3, e2g3, e2d4, e2f4, c1d2, c1e3, c1f4, c1g5, c1h6, c4b3, c4d3, c4b5, c4d5, c4a6, c4e6, c4f7, h1f1, h1g1, d1d2, d1d3, d1d4, d1d5, d1d6, e1f1, e1d2, e1f2, e1g1]",
                ),
                Pair(
                    FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"),
                    "[a2a4, g2g4, a2a3, b2b3, g2g3, d5d6, g2h3, d5e6, c3b1, c3d1, c3a4, c3b5, e5d3, e5c4, e5g4, e5c6, e5g6, e5d7, e5f7, d2c1, d2e3, d2f4, d2g5, d2h6, e2d1, e2f1, e2d3, e2c4, e2b5, e2a6, a1b1, a1c1, a1d1, h1f1, h1g1, f3d3, f3e3, f3g3, f3h3, f3f4, f3g4, f3f5, f3h5, f3f6, e1d1, e1f1, e1c1, e1g1]",
                ),
                Pair(
                    FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"),
                    "[e2e4, g2g4, e2e3, g2g3, b4b1, b4b2, b4b3, b4a4, b4c4, b4d4, b4e4, b4f4, a5a4, a5a6]",
                ),
                Pair(
                    FEN("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -"),
                    "[d2d4, c4c5, f3d4, b4c5, f1f2, g1h1]",
                ),
                Pair(
                    FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"),
                    "[b2b4, h2h4, b2b3, g2g3, h2h3, a3a4, d3d4, c3b1, c3d1, c3a2, c3a4, c3b5, c3d5, f3e1, f3d2, f3d4, f3h4, f3e5, c4a2, c4b3, c4b5, c4d5, c4a6, c4e6, c4f7, g5c1, g5d2, g5e3, g5f4, g5h4, g5f6, g5h6, a1b1, a1c1, a1d1, a1e1, a1a2, f1b1, f1c1, f1d1, f1e1, e2d1, e2e1, e2d2, e2e3, g1h1]",
                ),
            ),
        ) { (fen, moves) ->
            val position = DefaultPosition()
            position.load(fen)
            position.legalMoves.toString() shouldEqual moves
        }
    })
