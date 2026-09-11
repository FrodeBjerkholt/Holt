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
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.equals.shouldEqual

internal class SearchScoreTest :
    FunSpec({
        test("an ordinary score passes through the table untouched") {
            listOf(0, 1, -1, 250, -4000).forEach { score ->
                Search.scoreToTable(score, 7) shouldEqual score
                Search.scoreFromTable(score, 7) shouldEqual score
            }
        }

        test("a mate score is stored as a distance from the position and read back as one from the root") {
            listOf(Search.MATE - 1, Search.MATE - 30, -Search.MATE + 1, -Search.MATE + 30).forEach { score ->
                Search.isMate(score) shouldEqual true
                Search.scoreFromTable(Search.scoreToTable(score, 9), 9) shouldEqual score
            }
        }

        test("mate distance is counted in plies") {
            Search.matePlies(Search.MATE - 1) shouldEqual 1
            Search.matePlies(Search.MATE - 6) shouldEqual 6
            Search.matePlies(-Search.MATE + 3) shouldEqual -3
        }
    })

internal class SearchTest :
    FunSpec({
        fun search(fen: String, depth: Int, nodes: Long = Long.MAX_VALUE): SearchResult {
            val chess = DefaultChess()
            chess.load(FEN(fen))
            return Search(chess).search(depth, nodes)
        }

        // The rook is far enough away that the mating move cannot simply be taken.
        val whiteMatesInOne = "6k1/5ppp/8/8/8/8/8/R6K w - -"
        val blackMatesInOne = "r6k/8/8/8/8/8/5PPP/6K1 b - -"

        withTests(
            nameFn = { "mate in one is found at depth ${it.second} from ${it.first}" },
            listOf(
                whiteMatesInOne to 1,
                whiteMatesInOne to 2,
                whiteMatesInOne to 4,
                blackMatesInOne to 1,
                blackMatesInOne to 3,
            ),
        ) { (fen, depth) ->
            val result = search(fen, depth)

            // Searching deeper must not change either the move or how far off the mate is reported
            // to be.
            result.bestMove.toString() shouldEqual if (fen == whiteMatesInOne) "a1a8" else "a8a1"
            result.score shouldEqual Search.MATE - 1
            Search.matePlies(result.score) shouldEqual 1
        }

        test("a position that is already mate scores as lost with no move to make") {
            // The rook has already arrived on a8, so black is mated where it stands.
            val result = search("R5k1/5ppp/8/8/8/8/8/6K1 b - -", 4)

            result.bestMove shouldEqual Move.NONE
            result.score shouldEqual -Search.MATE
        }

        test("a stalemate is a draw") {
            val result = search("7k/5Q2/6K1/8/8/8/8/8 b - -", 4)

            result.bestMove shouldEqual Move.NONE
            result.score shouldEqual Search.DRAW
        }

        test("a free queen is taken") {
            // With a pawn still on, so that winning the queen does not leave a drawn king and
            // bishop ending.
            val result = search("4k3/8/8/3q4/4B3/8/4P3/4K3 w - -", 4)

            // The score is what is left on the board afterwards, a bishop and a pawn against a bare
            // king.
            result.bestMove.toString() shouldEqual "e4d5"
            result.score shouldBeGreaterThan 300
        }

        test("quiescence keeps the search from grabbing a defended pawn") {
            // Rxd5 wins a pawn and loses a rook to the recapture. Only a search that plays the
            // exchange out sees it.
            val result = search("3rk3/8/8/3p4/8/8/8/3RK3 w - -", 1)

            (result.bestMove.toString() == "d1d5") shouldEqual false
            result.score shouldBeLessThan 100
        }

        test("the node budget is respected") {
            val result = search("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -", 64, nodes = 2000)

            result.nodes shouldBeLessThan 10_000
        }

        test("the same position searched twice gives the same answer") {
            val fen = "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"

            val first = search(fen, 4)
            val second = search(fen, 4)

            first.bestMove shouldEqual second.bestMove
            first.score shouldEqual second.score
        }

        test("a search leaves the position exactly as it found it") {
            val chess = DefaultChess()
            chess.load(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))

            val key = chess.zobristKey
            val moves = chess.legalMoves.map { it }

            Search(chess).search(4)

            chess.zobristKey shouldEqual key
            chess.legalMoves.map { it } shouldEqual moves
        }

        test("searching deeper returns a legal move and visits more nodes") {
            val fen = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"

            val chess = DefaultChess()
            chess.load(FEN(fen))
            val legal = chess.legalMoves.map { it }

            val shallow = search(fen, 2)
            val deep = search(fen, 5)

            legal.contains(shallow.bestMove) shouldEqual true
            legal.contains(deep.bestMove) shouldEqual true
            deep.nodes shouldBeGreaterThan shallow.nodes
        }
    })
