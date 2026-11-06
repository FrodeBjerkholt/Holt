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

/**
 * [Position.givesCheck] predicts, without playing the move, what the position after it would report. Walking a small
 * tree and comparing the two covers direct, discovered, promotion, en passant and castling checks without having to
 * enumerate them by hand.
 */
internal class GivesCheckTest :
    FunSpec({
        fun verify(position: DefaultPosition, depth: Int) {
            position.legalMoves
                .map { it }
                .forEach { move ->
                    val predicted = position.givesCheck(move)

                    position.make(move)
                    val actual = position.checkers.isNotEmpty()

                    if (predicted != actual) {
                        val where = position.toString()
                        position.unmake()
                        throw AssertionError(
                            "givesCheck($move) said $predicted but the position after it says $actual: $where"
                        )
                    }

                    if (depth > 1) verify(position, depth - 1)

                    position.unmake()
                }
        }

        withTests(
            nameFn = { "givesCheck agrees with the resulting position for ${it.first} to depth ${it.second}" },
            listOf(
                // Castling, pins and plenty of discovered checks.
                FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -") to 3,
                // Promotions, including capture promotions.
                FEN("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -") to 3,
                // En passant, and an endgame where discovered checks along the rank matter.
                FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -") to 4,
                FEN("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -") to 3,
                FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -") to 4,
                // En passant uncovering a bishop through the square the pawn is taken from, and a
                // rook through the square the capturer leaves.
                FEN("8/7k/8/4Pp2/8/8/8/1B2K3 w - f6") to 2,
                FEN("4k3/8/8/4Pp2/8/8/8/4RK2 w - f6") to 2,
                // Castling that checks with the rook, in chess and in Chess960 from the f file.
                FEN("3k4/8/8/8/8/8/8/R3K3 w Q -") to 2,
                FEN("8/8/8/8/8/8/8/R4K1k w A -") to 2,
            ),
        ) { (fen, depth) ->
            val position = DefaultPosition()
            position.load(fen)
            verify(position, depth)
        }
    })
