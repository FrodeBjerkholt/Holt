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
package no.bjerkholt.frode.holt.search

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeGreaterThanOrEqualTo
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN

/** The search asked which root moves are nearly as good as the best, so that the engine can vary its play. */
internal class NearBestTest :
    FunSpec({
        fun search(
            fen: String,
            depth: Int,
            nearBest: Boolean = true,
            delta: Int = RootSearch.NEAR_BEST_DELTA,
        ): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(nearBest = nearBest, nearBestDelta = delta))
                .search(Depth(depth))
        }

        val opening = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"
        val kiwipete = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"
        val freeQueen = "4k3/8/8/3q4/4B3/8/4P3/4K3 w - -"
        val mateInOne = "6k1/5ppp/8/8/8/8/8/R6K w - -"

        test("asked for them, the search names the moves nearly as good as the best, the best among them") {
            // A hundred rather than the ten the engine plays with: at this depth the search's own
            // view of the second-best move moves about by tens from one table state to the next,
            // and the reductions that tell the kinds of node apart sit it further under the first
            // still, so ten or thirty often name the best alone here while a hundred names several.
            val result = search(opening, 6, delta = 100)
            val moves = result.nearBest.map { it.move }

            moves.size shouldBeGreaterThan 1
            moves.contains(result.bestMove) shouldEqual true
            moves.toSet().size shouldEqual moves.size
        }

        test(
            "each move named comes with its own score, the best's the search's and none further below it than asked"
        ) {
            val result = search(opening, 6, delta = 100)

            result.nearBest.single { it.move == result.bestMove }.score shouldEqual result.score
            result.nearBest.forEach { (it.score.cp >= result.score.cp - 100) shouldEqual true }
        }

        test("given room for every move, every move is named") {
            // A delta no score can fall outside, at a depth too shallow for a window, so that every
            // root move is searched again to an exact score and none is left out.
            val chess = DefaultChess(FEN(opening))
            val result =
                Search(chess, options = SearchOptions(nearBest = true, nearBestDelta = 10_000)).search(Depth(3))

            result.nearBest.map { it.move }.toSet() shouldEqual chess.legalMoves.toList().toSet()
        }

        test("a move that stands alone is named alone, and is still the move") {
            val result = search(freeQueen, 4)

            result.bestMove.toString() shouldEqual "e4d5"
            result.nearBest.map { it.move } shouldEqual listOf(result.bestMove)
        }

        test("not asked, the search names none, and is the search it always was") {
            val result = search(kiwipete, 6, nearBest = false)

            result.nearBest shouldEqual emptyList()

            val chess = DefaultChess(FEN(kiwipete))
            Search(chess).search(Depth(6)).nodes shouldEqual result.nodes
        }

        test("a mate is played as found, whatever else might be nearly as good") {
            val result = search(mateInOne, 3)

            result.score.isMate shouldEqual true
            result.nearBest shouldEqual emptyList()
        }

        test("a wider delta names at least as many moves") {
            // Not quite guaranteed, since scouting from a different place changes what the table
            // holds for the moves after, but it would take a very odd position to go the other way.
            val none = search(kiwipete, 6, delta = 0)
            val ten = search(kiwipete, 6, delta = 10)
            val wide = search(kiwipete, 6, delta = 100)

            none.nearBest.any { it.move == none.bestMove } shouldEqual true
            ten.nearBest.size shouldBeGreaterThanOrEqualTo none.nearBest.size
            wide.nearBest.size shouldBeGreaterThanOrEqualTo ten.nearBest.size
        }

        test("the best move and its score are the search's own, whatever else is named") {
            // Asking for the nearly-as-good moves scouts the others from a different place, which
            // can change what the table holds and with it a close call; it must not change one
            // that is not close.
            for (fen in listOf(freeQueen, mateInOne)) {
                val asked = search(fen, 4)
                val plain = search(fen, 4, nearBest = false)

                asked.bestMove shouldEqual plain.bestMove
                asked.score shouldEqual plain.score
            }
        }
    })
