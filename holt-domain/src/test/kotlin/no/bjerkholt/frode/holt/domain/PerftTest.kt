/*
                                * This file is part of Holt, an UCI chess engine written in Kotlin.
                                *
                                * Copyright (c) 2026-2026. Frode Bjerkholt <frode.bjerkholt@gmail.com>.
                                *
                                * This program is free software: you can redistribute it and/or modify
                                * it under the terms of the GNU General Public License as published by
                                * the Free Software Foundation, either version 3 of the License, or
                                * (at your option) any later version.
                                *
                                * This program is distributed in the hope that it will be useful,
                                * but WITHOUT ANY WARRANTY; without even the implied warranty of
                                * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
                                * GNU General Public License for more details.
                                *
                                * You should have received a copy of the GNU General Public License
                                * along with this program.  If not, see <https://www.gnu.org/licenses/>.
                                */
package no.bjerkholt.frode.holt.domain

import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withTests
import io.kotest.matchers.equals.shouldEqual

internal class PerftTest :
    FunSpec({
        withTests(
            nameFn = { "Perft of ${it.first} at depth ${it.second} should generate ${it.third} moves" },
            listOf(
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 1, 20L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 2, 400L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 3, 8902L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 4, 197281L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 5, 4865609L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 6, 119060324L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 7, 3195901860L),
                Triple(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"), 1, 48L),
                Triple(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"), 2, 2039L),
                Triple(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"), 3, 97862L),
                Triple(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"), 4, 4085603L),
                Triple(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"), 5, 193690690L),
                Triple(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"), 6, 8031647685L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 1, 14L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 2, 191L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 3, 2812L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 4, 43238L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 5, 674624L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 6, 11030083L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 7, 178633661L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 8, 3009794393L),
                Triple(FEN("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -"), 1, 6L),
                Triple(FEN("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -"), 2, 264L),
                Triple(FEN("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -"), 3, 9467L),
                Triple(FEN("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -"), 4, 422333L),
                Triple(FEN("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -"), 5, 15833292L),
                Triple(FEN("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -"), 6, 706045033L),
                Triple(FEN("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -"), 1, 44L),
                Triple(FEN("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -"), 2, 1486L),
                Triple(FEN("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -"), 3, 62379L),
                Triple(FEN("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -"), 4, 2103487L),
                Triple(FEN("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -"), 5, 89941194L),
                Triple(FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"), 1, 46L),
                Triple(FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"), 2, 2079L),
                Triple(FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"), 3, 89890L),
                Triple(FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"), 4, 3894594L),
                Triple(FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"), 5, 164075551L),
                Triple(FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"), 6, 6923051137L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 7, 3195901860L),
            ),
        ) { (fen, depth, expectedNodes) ->
            val perft = Perft()
            perft.load(fen)
            perft.run(depth) shouldEqual expectedNodes
        }
    })

internal class ChesslibPerftTest :
    FunSpec({
        withTests(
            nameFn = { "Perft of ${it.first} at depth ${it.second} should generate ${it.third} moves" },
            listOf(
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 1, 20L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 2, 400L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 3, 8902L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 4, 197281L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 5, 4865609L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 6, 119060324L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 7, 3195901860L),
                Triple(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"), 1, 48L),
                Triple(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"), 2, 2039L),
                Triple(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"), 3, 97862L),
                Triple(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"), 4, 4085603L),
                Triple(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"), 5, 193690690L),
                Triple(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"), 6, 8031647685L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 1, 14L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 2, 191L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 3, 2812L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 4, 43238L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 5, 674624L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 6, 11030083L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 7, 178633661L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 8, 3009794393L),
                Triple(FEN("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -"), 1, 6L),
                Triple(FEN("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -"), 2, 264L),
                Triple(FEN("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -"), 3, 9467L),
                Triple(FEN("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -"), 4, 422333L),
                Triple(FEN("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -"), 5, 15833292L),
                Triple(FEN("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -"), 6, 706045033L),
                Triple(FEN("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -"), 1, 44L),
                Triple(FEN("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -"), 2, 1486L),
                Triple(FEN("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -"), 3, 62379L),
                Triple(FEN("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -"), 4, 2103487L),
                Triple(FEN("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -"), 5, 89941194L),
                Triple(FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"), 1, 46L),
                Triple(FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"), 2, 2079L),
                Triple(FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"), 3, 89890L),
                Triple(FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"), 4, 3894594L),
                Triple(FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"), 5, 164075551L),
                Triple(FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"), 6, 6923051137L),
                Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 7, 3195901860L),
            ),
        ) { (fen, depth, expectedNodes) ->
            val perft = ChesslibPerft()
            perft.load(fen)
            perft.run(depth) shouldEqual expectedNodes
        }
    })

internal class PerftWithChesslibTest :
    FunSpec({
        withTests(
            nameFn = { "Perft of ${it.first} at depth ${it.second} should generate ${it.third} moves" },
            listOf(
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 2, 191L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 3, 2812L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 4, 43238L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 5, 674624L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 6, 11030083L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 7, 178633661L),
                Triple(FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"), 8, 3009794393L),
            ),
        ) { (fen, depth, expectedNodes) ->
            val perft = PerftWithChesslib()
            perft.load(fen)
            perft.run(depth) shouldEqual expectedNodes
        }
    })
