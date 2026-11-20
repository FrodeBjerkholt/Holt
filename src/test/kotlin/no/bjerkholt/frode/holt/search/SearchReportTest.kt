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
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN

/** What a search tells along the way besides its iterations' answers: how far it reached, and the passes that fail. */
internal class SearchReportTest :
    FunSpec({
        // Middlegames with tactics in them, whose scores move enough from one depth to the next for
        // the aspiration window to fail now and then.
        val positions =
            listOf(
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1",
                "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - - 0 10",
                "2r3k1/pp3ppp/2n1b3/3p4/3P4/2PB1N2/P4PPP/R5K1 b - - 0 20",
                "r1b2rk1/2q1bppp/p2p1n2/np2p3/3PP3/5N1P/PPBN1PP1/R1BQR1K1 b - - 0 13",
            )

        /** Everything a search to [depth] tells, bounds and iterations in the order told, and what it answered. */
        fun told(fen: String, depth: Int, boundReportMillis: Long): Pair<List<SearchResult>, SearchResult> {
            val search = Search(DefaultChess(FEN(fen)), table = TranspositionTable(16))
            search.boundReportMillis = boundReportMillis

            val events = mutableListOf<SearchResult>()
            val answer = search.search(SearchBudget(Depth(depth)), onBound = { events += it }) { events += it }

            return events to answer
        }

        test("a pass that fails is told as a bound, and an exact answer for the same depth always follows it") {
            val told = positions.map { told(it, 11, boundReportMillis = 0) }
            val bounds = told.flatMap { (events, _) -> events.filter { it.bound != Bound.EXACT } }

            bounds.shouldNotBeEmpty()

            for ((events, answer) in told) {
                events.last().bound shouldEqual Bound.EXACT
                events.last().bestMove shouldEqual answer.bestMove

                events.forEachIndexed { index, event ->
                    if (event.bound != Bound.EXACT) {
                        val after = events.drop(index + 1).first { it.bound == Bound.EXACT }
                        after.depth shouldEqual event.depth
                    }
                }
            }
        }

        test("the bounds are told only once the search has run a while, and telling them changes nothing searched") {
            for (fen in positions) {
                val (quiet, quietAnswer) = told(fen, 11, boundReportMillis = RootSearch.BOUND_REPORT_MILLIS)
                val (_, toldAnswer) = told(fen, 11, boundReportMillis = 0)

                quiet.all { it.bound == Bound.EXACT } shouldEqual true
                toldAnswer.nodes shouldEqual quietAnswer.nodes
                toldAnswer.bestMove shouldEqual quietAnswer.bestMove
            }
        }

        test("each iteration says how far from the root it reached, which captures and checks take past its depth") {
            for (fen in positions) {
                val (events, answer) = told(fen, 8, boundReportMillis = RootSearch.BOUND_REPORT_MILLIS)

                events.forEach { it.selectiveDepth.index shouldBeGreaterThan 0 }
                answer.selectiveDepth.index shouldBeGreaterThan answer.depth.plies
            }
        }
    })
