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

class PolyglotTest :
    FunSpec({
        withTests(
            nameFn = { "Polyglot of ${it.first} should be ${it.second}" },
            Pair(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"), 0x463b96181691fc9c),
            Pair(FEN("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1"), -9062197578030825066),
            Pair(FEN("rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR w KQkq d6 0 2"), 0x0756b94461c50fb0),
            Pair(FEN("rnbqkbnr/ppp1pppp/8/3pP3/8/8/PPPP1PPP/RNBQKBNR b KQkq - 0 2"), 0x662fafb965db29d4),
            Pair(FEN("rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6 0 3"), 0x22a48b5a8e47ff78),
            Pair(FEN("rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPPKPPP/RNBQ1BNR b kq - 0 3"), 0x652a607ca3f242c1),
            Pair(FEN("rnbq1bnr/ppp1pkpp/8/3pPp2/8/8/PPPPKPPP/RNBQ1BNR w - - 0 4"), 0x00fdd303c946bdd9),
            Pair(FEN("rnbqkbnr/p1pppppp/8/8/PpP4P/8/1P1PPPP1/RNBQKBNR b KQkq c3 0 3"), 0x3c8123ea7b067637),
            Pair(FEN("rnbqkbnr/p1pppppp/8/8/P6P/R1p5/1P1PPPP1/1NBQKBNR b Kkq - 0 4"), 0x5c3f9b829b279560),
        ) { (fen, key) ->
            val game = DefaultChess(fen)
            game.zobristKey.key shouldEqual key
        }

        test("the format's own line keeps the key move by move, a king move taking two rights at once") {
            val game = DefaultChess(FEN.STARTING_POSITION)
            val keys = mutableListOf<Long>()

            for (uci in listOf("e2e4", "d7d5", "e4e5", "f7f5", "e1e2", "e8f7")) {
                game.make(game.legalMoves.first { it.toString() == uci })
                keys += game.zobristKey.key
            }

            keys shouldEqual
                listOf(
                    -9062197578030825066,
                    0x0756b94461c50fb0,
                    0x662fafb965db29d4,
                    0x22a48b5a8e47ff78,
                    0x652a607ca3f242c1,
                    0x00fdd303c946bdd9,
                )
        }
    })
