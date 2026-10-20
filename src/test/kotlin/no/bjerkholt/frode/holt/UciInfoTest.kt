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
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.core.load
import no.bjerkholt.frode.holt.core.moveFor
import no.bjerkholt.frode.holt.search.Bound
import no.bjerkholt.frode.holt.search.RootLine
import no.bjerkholt.frode.holt.search.SearchResult
import no.bjerkholt.frode.holt.search.TranspositionTable

private fun chessFrom(fen: FEN): DefaultChess = DefaultChess().also { it.load(fen) }

internal class UciInfoTest :
    FunSpec({
        val start = chessFrom(FEN.STARTING_POSITION)

        fun result(score: Score, tablebaseHits: Long = 0, others: List<RootLine> = emptyList()) =
            SearchResult(start.moveFor("e2e4"), score, Depth(7), nodes = 5000, tablebaseHits, otherLines = others)

        test("a line is written with its depth, score, nodes, speed and time, and no tablebase hits without tables") {
            val info = UciInfo(start, TranspositionTable(1))

            info.lines(result(Score(35)), millis = 100, multiPv = 1, tablebases = false) shouldEqual
                listOf("info depth 7 score cp 35 nodes 5000 nps 50000 time 100 pv e2e4")
        }

        test("the tablebase hits are told once there are tables") {
            val info = UciInfo(start, TranspositionTable(1))

            info.lines(result(Score(0), tablebaseHits = 12), millis = 100, multiPv = 1, tablebases = true) shouldEqual
                listOf("info depth 7 score cp 0 nodes 5000 nps 50000 time 100 tbhits 12 pv e2e4")
        }

        test("a mate is told in moves, and negative for the side being mated") {
            val info = UciInfo(start, TranspositionTable(1))

            info.lines(result(Score(Score.MATE.cp - 5)), 100, 1, false).single() shouldEqual
                "info depth 7 score mate 3 nodes 5000 nps 50000 time 100 pv e2e4"
            info.lines(result(Score(-Score.MATE.cp + 4)), 100, 1, false).single() shouldEqual
                "info depth 7 score mate -2 nodes 5000 nps 50000 time 100 pv e2e4"
        }

        test("with several lines each is numbered, the first too, and written with a line of its own") {
            val info = UciInfo(start, TranspositionTable(1))
            val others = listOf(RootLine(start.moveFor("d2d4"), Score(20)))

            info.lines(result(Score(35), others = others), 100, multiPv = 2, tablebases = false) shouldEqual
                listOf(
                    "info depth 7 multipv 1 score cp 35 nodes 5000 nps 50000 time 100 pv e2e4",
                    "info depth 7 multipv 2 score cp 20 nodes 5000 nps 50000 time 100 pv d2d4",
                )
        }

        test("the line goes on through the replies the table holds, and the board is left as it was") {
            val table = TranspositionTable(1)
            val board = chessFrom(FEN.STARTING_POSITION)

            board.make(board.moveFor("e2e4"))
            table.store(board.zobristKey, board.moveFor("e7e5"), Score(0), Depth(5), Bound.EXACT)
            board.unmake()

            val before = board.zobristKey
            val info = UciInfo(board, table)
            val line = info.lines(result(Score(10)), 100, 1, false).single()

            line.substringAfter(" pv ") shouldEqual "e2e4 e7e5"
            board.zobristKey shouldEqual before
        }

        test("castling is written as the king's two squares, or as the king onto its rook in Chess960") {
            val board = chessFrom(FEN("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1"))
            val castling = board.moveFor("e1g1")
            val info = UciInfo(board, TranspositionTable(1))

            info.notation(castling) shouldEqual "e1g1"

            info.chess960 = true

            info.notation(castling) shouldEqual "e1h1"
        }
    })
