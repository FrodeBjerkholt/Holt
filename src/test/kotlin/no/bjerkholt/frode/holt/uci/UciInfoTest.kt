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
package no.bjerkholt.frode.holt.uci

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.string.shouldContain
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.Ply
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.core.Square
import no.bjerkholt.frode.holt.search.Bound
import no.bjerkholt.frode.holt.search.RootLine
import no.bjerkholt.frode.holt.search.SearchResult
import no.bjerkholt.frode.holt.search.TranspositionTable
import no.bjerkholt.frode.holt.search.fillClusters

internal class UciInfoTest :
    FunSpec({
        val start = DefaultChess(FEN.STARTING_POSITION)

        fun result(
            score: Score,
            tablebaseHits: Long = 0,
            others: List<RootLine> = emptyList(),
            bound: Bound = Bound.EXACT,
        ) =
            SearchResult(
                start.moveFor("e2e4"),
                score,
                Depth(7),
                nodes = 5000,
                tablebaseHits,
                otherLines = others,
                selectiveDepth = Ply(12),
                bound = bound,
            )

        test(
            "a line is written with its depths, score, nodes, speed, table and time, and no tablebase hits without tables"
        ) {
            val info = UciInfo(start, TranspositionTable(1))

            info.lines(result(Score(35)), millis = 100, multiPv = 1, tablebases = false) shouldEqual
                listOf("info depth 7 seldepth 12 score cp 35 nodes 5000 nps 50000 hashfull 0 time 100 pv e2e4")
        }

        test("a score that is only a bound says which, after the score and on the first line alone") {
            val info = UciInfo(start, TranspositionTable(1))
            val others = listOf(RootLine(start.moveFor("d2d4"), Score(20)))

            info.lines(result(Score(35), bound = Bound.LOWER), 100, 1, false).single() shouldEqual
                "info depth 7 seldepth 12 score cp 35 lowerbound nodes 5000 nps 50000 hashfull 0 time 100 pv e2e4"
            info.lines(result(Score(-35), bound = Bound.UPPER, others = others), 100, 2, false) shouldEqual
                listOf(
                    "info depth 7 seldepth 12 multipv 1 score cp -35 upperbound nodes 5000 nps 50000 hashfull 0 time 100 pv e2e4",
                    "info depth 7 seldepth 12 multipv 2 score cp 20 nodes 5000 nps 50000 hashfull 0 time 100 pv d2d4",
                )
        }

        test("how full the table is is told in thousandths of its slots holding the search's own entries") {
            val table = TranspositionTable(1)
            val info = UciInfo(start, table)
            table.newSearch()

            // A key lands in the cluster its high half times the cluster count picks, so the keys
            // of the first thousand clusters are the multiples of two to the sixty four over that
            // count, rounded up; each is stored three times over with its check changed, filling
            // the cluster's three slots.
            table.fillClusters(500)

            info.lines(result(Score(0)), 100, 1, false).single() shouldContain " hashfull 500 "
        }

        test("the tablebase hits are told once there are tables") {
            val info = UciInfo(start, TranspositionTable(1))

            info.lines(result(Score(0), tablebaseHits = 12), millis = 100, multiPv = 1, tablebases = true) shouldEqual
                listOf(
                    "info depth 7 seldepth 12 score cp 0 nodes 5000 nps 50000 hashfull 0 tbhits 12 time 100 pv e2e4"
                )
        }

        test("a mate is told in moves, and negative for the side being mated") {
            val info = UciInfo(start, TranspositionTable(1))

            info.lines(result(Score(Score.MATE.cp - 5)), 100, 1, false).single() shouldEqual
                "info depth 7 seldepth 12 score mate 3 nodes 5000 nps 50000 hashfull 0 time 100 pv e2e4"
            info.lines(result(Score(-Score.MATE.cp + 4)), 100, 1, false).single() shouldEqual
                "info depth 7 seldepth 12 score mate -2 nodes 5000 nps 50000 hashfull 0 time 100 pv e2e4"
        }

        test("with several lines each is numbered, the first too, and written with a line of its own") {
            val info = UciInfo(start, TranspositionTable(1))
            val others = listOf(RootLine(start.moveFor("d2d4"), Score(20)))

            info.lines(result(Score(35), others = others), 100, multiPv = 2, tablebases = false) shouldEqual
                listOf(
                    "info depth 7 seldepth 12 multipv 1 score cp 35 nodes 5000 nps 50000 hashfull 0 time 100 pv e2e4",
                    "info depth 7 seldepth 12 multipv 2 score cp 20 nodes 5000 nps 50000 hashfull 0 time 100 pv d2d4",
                )
        }

        test("the line goes on through the replies the table holds, and the board is left as it was") {
            val table = TranspositionTable(1)
            val board = DefaultChess(FEN.STARTING_POSITION)

            board.make(board.moveFor("e2e4"))
            table.store(board.zobristKey, board.moveFor("e7e5"), Score(0), Depth(5), Bound.EXACT)
            board.unmake()

            val before = board.zobristKey
            val info = UciInfo(board, table)
            val line = info.lines(result(Score(10)), 100, 1, false).single()

            line.substringAfter(" pv ") shouldEqual "e2e4 e7e5"
            board.zobristKey shouldEqual before
        }

        test("the line stops at a move the table holds that is not legal there, as another position's would be") {
            val table = TranspositionTable(1)
            val board = DefaultChess(FEN.STARTING_POSITION)

            board.make(board.moveFor("e2e4"))
            table.store(board.zobristKey, Move(Square.e2, Square.e4), Score(0), Depth(5), Bound.EXACT)
            board.unmake()

            val before = board.zobristKey
            val line = UciInfo(board, table).lines(result(Score(10)), 100, 1, false).single()

            line.substringAfter(" pv ") shouldEqual "e2e4"
            board.zobristKey shouldEqual before
        }

        test("the line stops at a draw by the fifty move rule, though the table holds a reply") {
            val table = TranspositionTable(1)
            val board = DefaultChess(FEN("4k3/8/8/8/8/8/8/R3K3 w - - 99 100"))
            val quiet = board.moveFor("a1a2")

            board.make(quiet)
            table.store(board.zobristKey, board.moveFor("e8d8"), Score(0), Depth(5), Bound.EXACT)
            board.unmake()

            val info = UciInfo(board, table)
            val found = SearchResult(quiet, Score(0), Depth(7), nodes = 5000)

            info.lines(found, 100, 1, false).single().substringAfter(" pv ") shouldEqual "a1a2"
        }

        test("the line stops where it comes back to a position it has been in, by the rule the search was given") {
            // The kings shuffle between h1, g1 and h8, g8: after four plies the board is as it was
            // at the root, and after five as it was after the first move, which is the first
            // position the line itself has been in. Only the third time round counts by the rules
            // of the game, which the board has been in after eight.
            val table = TranspositionTable(1)
            val board = DefaultChess(FEN("r6k/8/8/8/8/8/8/R6K w - - 0 1"))
            val shuffle = listOf("h1g1", "h8g8", "g1h1", "g8h8")

            for (move in shuffle) {
                table.store(board.zobristKey, board.moveFor(move), Score(0), Depth(5), Bound.EXACT)
                board.make(board.moveFor(move))
            }
            repeat(shuffle.size) { board.unmake() }

            val found = SearchResult(board.moveFor("h1g1"), Score(0), Depth(20), nodes = 5000)

            UciInfo(board, table, twofoldDraws = true)
                .lines(found, 100, 1, false)
                .single()
                .substringAfter(" pv ") shouldEqual "h1g1 h8g8 g1h1 g8h8 h1g1"
            UciInfo(board, table, twofoldDraws = false)
                .lines(found, 100, 1, false)
                .single()
                .substringAfter(" pv ") shouldEqual "h1g1 h8g8 g1h1 g8h8 h1g1 h8g8 g1h1 g8h8"
        }

        test("castling is written as the king's two squares, or as the king onto its rook in Chess960") {
            val board = DefaultChess(FEN("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1"))
            val castling = board.moveFor("e1g1")
            val info = UciInfo(board, TranspositionTable(1))

            info.notation(castling) shouldEqual "e1g1"

            info.chess960 = true

            info.notation(castling) shouldEqual "e1h1"
        }
    })
