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
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.longs.shouldBeLessThanOrEqual

/**
 * The search's techniques each have their own tests. These are about the frame round them: how the iterations are
 * reported, how a search is stopped and started again, when it stops of its own accord, what it counts, and where the
 * lines between an ordinary score, a tablebase win and a mate are drawn.
 */
internal class SearchLimitsTest :
    FunSpec({
        val kiwipete = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"

        fun chess(fen: String): DefaultChess {
            val chess = DefaultChess()
            chess.load(FEN(fen))

            return chess
        }

        test("each iteration is reported in turn, one deeper than the last, and the last one is the answer") {
            val chess = chess(kiwipete)
            val search = Search(chess)
            val reports = mutableListOf<SearchResult>()

            val result = search.search(5) { reports += it }

            reports.map { it.depth } shouldContainExactly listOf(1, 2, 3, 4, 5)
            reports.all { chess.legalMoves.contains(it.bestMove) } shouldEqual true
            reports.forEach { it.nodes shouldBeLessThanOrEqual result.nodes }
            result.depth shouldEqual 5
            result.bestMove shouldEqual reports.last().bestMove
            result.score shouldEqual reports.last().score
            result.nodes shouldEqual search.visited
        }

        test("a stop given during an iteration keeps the last whole one, and is cleared for the next search") {
            val chess = chess(kiwipete)
            // Asked to throw an interrupted iteration away whole, as every search once did. The
            // search's own rule for keeping one is the next test's.
            val search = Search(chess, partialIterations = false)
            val reports = mutableListOf<Int>()

            val stopped =
                search.search(8) {
                    reports += it.depth
                    if (it.depth == 5) search.stop()
                }

            // The sixth iteration was cut short, so the fifth is the honest answer and the only
            // ones
            // reported are the whole ones.
            stopped.depth shouldEqual 5
            reports shouldContainExactly listOf(1, 2, 3, 4, 5)
            chess.legalMoves.contains(stopped.bestMove) shouldEqual true

            // Still stopped, the next search can only give what it has before it looks at anything.
            search.search(6).depth shouldBeLessThan 6

            search.clearStop()

            search.search(6).depth shouldEqual 6
        }

        test("a stop given once an iteration has scored a move keeps that iteration where it is the better answer") {
            val chess = chess(kiwipete)
            val search = Search(chess)
            val reports = mutableListOf<Int>()

            val stopped =
                search.search(8) {
                    reports += it.depth
                    if (it.depth == 5) search.stop()
                }

            // The stop lands somewhere in the sixth iteration. Where it had scored its first move
            // by then, that move with its fresher score is the answer and the iteration is reported
            // like any other; where it had not, the fifth is. Either way nothing deeper is reported
            // than the answer, and the answer is a legal move. See [Search.worthKeeping].
            (stopped.depth == 5 || stopped.depth == 6) shouldEqual true
            reports shouldContainExactly (1..stopped.depth).toList()
            chess.legalMoves.contains(stopped.bestMove) shouldEqual true
        }

        test("a mate ends the iterations as soon as it is found") {
            val reports = mutableListOf<Int>()

            // A rook mate in one, and one that needs the king brought up first: 1. Kb6 Kb8 2. Rh8#.
            // The
            // second is three plies off, and is found at whatever depth the pruning lets it be.
            val inOne = Search(chess("6k1/5ppp/8/8/8/8/8/R6K w - -")).search(20) { reports += it.depth }

            inOne.depth shouldEqual 1
            reports shouldContainExactly listOf(1)
            Search.matePlies(inOne.score) shouldEqual 1

            reports.clear()

            val scores = mutableListOf<Int>()
            val inTwo =
                Search(chess("k7/8/2K5/8/8/8/8/7R w - -")).search(20) {
                    reports += it.depth
                    scores += it.score
                }

            inTwo.depth shouldBeLessThan 20
            reports shouldContainExactly (1..inTwo.depth).toList()
            // No iteration before the last had the mate, and the last one did: that is what ended
            // it.
            scores.dropLast(1).none { Search.isMate(it) } shouldEqual true
            Search.isMate(scores.last()) shouldEqual true
            Search.matePlies(inTwo.score) shouldEqual 3
        }

        test("what was visited is the last search's count, and nothing is probed without tables") {
            val search = Search(chess(kiwipete))

            search.search(3)
            val second = search.search(4)

            search.visited shouldEqual second.nodes
            search.probed shouldEqual 0L
            second.tablebaseHits shouldEqual 0L
        }

        test("a depth beyond the longest line there is, and a node budget, are both kept to") {
            val chess = chess(kiwipete)

            val result = Search(chess).search(10_000, maxNodes = 3_000)

            result.depth shouldBeLessThanOrEqual Search.MAX_PLY
            chess.legalMoves.contains(result.bestMove) shouldEqual true
            result.nodes shouldBeLessThanOrEqual 4_000L
        }

        test("a tablebase win is decisive but no mate, and the lines between the scores hold at their edges") {
            Search.isMate(Search.MATE) shouldEqual true
            Search.isMate(Search.LONGEST_MATE) shouldEqual true
            Search.isMate(Search.LONGEST_MATE - 1) shouldEqual false
            Search.isMate(-Search.LONGEST_MATE) shouldEqual true

            Search.isDecisive(Search.TABLEBASE_WIN) shouldEqual true
            Search.isMate(Search.TABLEBASE_WIN) shouldEqual false
            Search.isDecisive(Search.LONGEST_TABLEBASE_WIN) shouldEqual true
            Search.isDecisive(Search.LONGEST_TABLEBASE_WIN - 1) shouldEqual false
            Search.isDecisive(-Search.TABLEBASE_WIN) shouldEqual true
            Search.isDecisive(20_000) shouldEqual false

            Search.matePlies(Search.MATE) shouldEqual 0
            Search.matePlies(-Search.MATE) shouldEqual 0
        }

        test("a tablebase win is kept as a distance in the table the way a mate is, and an ordinary score is not") {
            Search.scoreToTable(Search.TABLEBASE_WIN, 5) shouldEqual Search.TABLEBASE_WIN + 5
            Search.scoreToTable(-Search.TABLEBASE_WIN, 5) shouldEqual -Search.TABLEBASE_WIN - 5
            Search.scoreFromTable(Search.scoreToTable(Search.TABLEBASE_WIN, 5), 5) shouldEqual Search.TABLEBASE_WIN
            Search.scoreToTable(Search.LONGEST_TABLEBASE_WIN - 1, 5) shouldEqual Search.LONGEST_TABLEBASE_WIN - 1
            Search.scoreToTable(20_000, 5) shouldEqual 20_000
            Search.scoreFromTable(-20_000, 5) shouldEqual -20_000
        }
    })
