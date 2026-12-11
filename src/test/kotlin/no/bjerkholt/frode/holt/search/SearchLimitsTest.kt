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
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.longs.shouldBeGreaterThanOrEqual
import io.kotest.matchers.longs.shouldBeLessThan
import io.kotest.matchers.longs.shouldBeLessThanOrEqual
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.MAX_PLY
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.Ply
import no.bjerkholt.frode.holt.core.Score

/**
 * The search's techniques each have their own tests. These are about the frame round them: how the iterations are
 * reported, how a search is stopped and started again, when it stops of its own accord, what it counts, and where the
 * lines between an ordinary score, a tablebase win and a mate are drawn.
 */
internal class SearchLimitsTest :
    FunSpec({
        val kiwipete = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"

        fun chess(fen: String): DefaultChess {
            val chess = DefaultChess(FEN(fen))

            return chess
        }

        test("each iteration is reported in turn, one deeper than the last, and the last one is the answer") {
            val chess = chess(kiwipete)
            val search = Search(chess)
            val reports = mutableListOf<SearchResult>()

            val result = search.search(Depth(5)) { reports += it }

            reports.map { it.depth } shouldContainExactly listOf(Depth(1), Depth(2), Depth(3), Depth(4), Depth(5))
            reports.all { chess.legalMoves.contains(it.bestMove) } shouldEqual true
            reports.forEach { it.nodes shouldBeLessThanOrEqual result.nodes }
            result.depth shouldEqual Depth(5)
            result.bestMove shouldEqual reports.last().bestMove
            result.score shouldEqual reports.last().score
            result.nodes shouldEqual search.visited
        }

        test("past a soft mark in nodes the iteration under way is finished whole and no other is begun") {
            val soft = 20_000L
            val reports = mutableListOf<SearchResult>()

            val result = Search(chess(kiwipete)).search(SearchBudget(softNodes = soft)) { reports += it }

            // It stopped on the first iteration to end past the mark, not before and not after.
            result.nodes shouldBeGreaterThanOrEqual soft
            reports[reports.size - 2].nodes shouldBeLessThan soft
            // And that iteration was whole: a search to the same depth visits as many nodes.
            Search(chess(kiwipete)).search(result.depth).nodes shouldEqual result.nodes
        }

        test("a helper thread's budget has no soft mark in nodes either") {
            SearchBudget(softNodes = 5_000, nodes = 50_000).withoutSoftLimit() shouldEqual SearchBudget(nodes = 50_000)
        }

        test("a stop given during an iteration keeps the last whole one, and is cleared for the next search") {
            val chess = chess(kiwipete)
            // Asked to throw an interrupted iteration away whole, as every search once did. The
            // search's own rule for keeping one is the next test's.
            val search = Search(chess, options = SearchOptions(partialIterations = false))
            val reports = mutableListOf<Int>()

            val stopped =
                search.search(Depth(8)) {
                    reports += it.depth.plies
                    if (it.depth.plies == 5) search.stop()
                }

            // The sixth iteration was cut short, so the fifth is the honest answer and the only
            // ones
            // reported are the whole ones.
            stopped.depth shouldEqual Depth(5)
            reports shouldContainExactly listOf(1, 2, 3, 4, 5)
            chess.legalMoves.contains(stopped.bestMove) shouldEqual true

            // Still stopped, the next search can only give what it has before it looks at anything.
            search.search(Depth(6)).depth.plies shouldBeLessThan 6

            search.clearStop()

            search.search(Depth(6)).depth shouldEqual Depth(6)
        }

        test("a stop given once an iteration has scored a move keeps that iteration where it is the better answer") {
            val chess = chess(kiwipete)
            val search = Search(chess)
            val reports = mutableListOf<Int>()

            val stopped =
                search.search(Depth(8)) {
                    reports += it.depth.plies
                    if (it.depth.plies == 5) search.stop()
                }

            // The stop lands somewhere in the sixth iteration. Where it had scored its first move
            // by then, that move with its fresher score is the answer and the iteration is reported
            // like any other; where it had not, the fifth is. Either way nothing deeper is reported
            // than the answer, and the answer is a legal move. See [TimePolicy.worthKeeping].
            (stopped.depth.plies == 5 || stopped.depth.plies == 6) shouldEqual true
            reports shouldContainExactly (1..stopped.depth.plies).toList()
            chess.legalMoves.contains(stopped.bestMove) shouldEqual true
        }

        test("a mate against the side to move does not end the iterations, unless the search asks for it") {
            // White has two pawn moves, and after either Qb2 mates: the second iteration finds it.
            // A deeper search may still find the way out that the pruning hid from the shallow one,
            // and only a mate the side to move gives is a finding no depth can better.
            val fen = "8/8/8/8/8/1q6/2k4P/K7 w - -"
            val reports = mutableListOf<Int>()

            val mated = Search(chess(fen)).search(Depth(6)) { reports += it.depth.plies }

            reports shouldContainExactly (1..6).toList()
            mated.score.matePlies shouldEqual -2

            reports.clear()

            val before =
                Search(chess(fen), options = SearchOptions(searchOnWhenMated = false)).search(Depth(6)) {
                    reports += it.depth.plies
                }

            reports shouldContainExactly listOf(1, 2)
            before.score shouldEqual mated.score
        }

        test("a root the rules call drawn is searched all the same where it has a move to play") {
            // The clock stands at a hundred plies, which an arbiter calls a draw once it is
            // claimed,
            // and nobody has claimed it: the engine is asked to move. Taking the rook sets the
            // clock
            // back and wins, and every other move leaves the draw standing.
            val clocked = chess("4k3/8/8/8/8/8/r7/R3K3 w - - 100 80")
            val taken = Search(clocked).search(Depth(4))

            taken.bestMove.toString() shouldEqual "a1a2"
            (taken.score > Score.DRAW) shouldEqual true

            // Bare kings: no move wins, and one of them is played. Every move leaves the draw
            // standing, so no node is visited and one iteration is the whole of the search.
            val bare = chess("8/8/8/8/8/2k5/8/K7 w - -")
            val reports = mutableListOf<Int>()
            val played = Search(bare).search(Depth(6)) { reports += it.depth.plies }

            bare.legalMoves.contains(played.bestMove) shouldEqual true
            played.score shouldEqual Score.DRAW
            reports shouldContainExactly listOf(1)
        }

        test("a root with no move to play is answered once, with no move, and not once for every depth") {
            val reports = mutableListOf<Int>()

            // Mated: the queen on g7 is held by the king.
            val mated = Search(chess("7k/6Q1/6K1/8/8/8/8/8 b - -")).search(Depth(6)) { reports += it.depth.plies }

            mated.bestMove shouldEqual Move.NONE
            mated.score shouldEqual -Score.MATE
            reports shouldContainExactly listOf(1)

            reports.clear()

            // Stalemated, and the clock past a hundred beside it: still the end, and a draw.
            val stalemated =
                Search(chess("7k/5Q2/6K1/8/8/8/8/8 b - - 100 80")).search(Depth(6)) { reports += it.depth.plies }

            stalemated.bestMove shouldEqual Move.NONE
            stalemated.score shouldEqual Score.DRAW
            reports shouldContainExactly listOf(1)
        }

        test("a mate ends the iterations as soon as it is found") {
            val reports = mutableListOf<Int>()

            // A rook mate in one, and one that needs the king brought up first: 1. Kb6 Kb8 2. Rh8#.
            // The
            // second is three plies off, and is found at whatever depth the pruning lets it be.
            val inOne = Search(chess("6k1/5ppp/8/8/8/8/8/R6K w - -")).search(Depth(20)) { reports += it.depth.plies }

            inOne.depth shouldEqual Depth(1)
            reports shouldContainExactly listOf(1)
            inOne.score.matePlies shouldEqual 1

            reports.clear()

            val scores = mutableListOf<Score>()
            val inTwo =
                Search(chess("k7/8/2K5/8/8/8/8/7R w - -")).search(Depth(20)) {
                    reports += it.depth.plies
                    scores += it.score
                }

            inTwo.depth.plies shouldBeLessThan 20
            reports shouldContainExactly (1..inTwo.depth.plies).toList()
            // No iteration before the last had the mate, and the last one did: that is what ended
            // it.
            scores.dropLast(1).none { it.isMate } shouldEqual true
            scores.last().isMate shouldEqual true
            inTwo.score.matePlies shouldEqual 3
        }

        test("what was visited is the last search's count, and nothing is probed without tables") {
            val search = Search(chess(kiwipete))

            search.search(Depth(3))
            val second = search.search(Depth(4))

            search.visited shouldEqual second.nodes
            search.probed shouldEqual 0L
            second.tablebaseHits shouldEqual 0L
        }

        test("a depth beyond the longest line there is, and a node budget, are both kept to") {
            val chess = chess(kiwipete)

            val result = Search(chess).search(SearchBudget(Depth(10_000), nodes = 3_000))

            result.depth.plies shouldBeLessThanOrEqual MAX_PLY
            chess.legalMoves.contains(result.bestMove) shouldEqual true
            result.nodes shouldBeLessThanOrEqual 4_000L
        }

        test("a tablebase win is decisive but no mate, and the lines between the scores hold at their edges") {
            Score.MATE.isMate shouldEqual true
            Score.LONGEST_MATE.isMate shouldEqual true
            (Score.LONGEST_MATE - 1).isMate shouldEqual false
            (-Score.LONGEST_MATE).isMate shouldEqual true

            Score.TABLEBASE_WIN.isDecisive shouldEqual true
            Score.TABLEBASE_WIN.isMate shouldEqual false
            Score.LONGEST_TABLEBASE_WIN.isDecisive shouldEqual true
            (Score.LONGEST_TABLEBASE_WIN - 1).isDecisive shouldEqual false
            (-Score.TABLEBASE_WIN).isDecisive shouldEqual true
            Score(20_000).isDecisive shouldEqual false

            Score.MATE.matePlies shouldEqual 0
            (-Score.MATE).matePlies shouldEqual 0
        }

        test("a tablebase win is kept as a distance in the table the way a mate is, and an ordinary score is not") {
            Score.TABLEBASE_WIN.toTable(Ply(5)) shouldEqual Score.TABLEBASE_WIN + 5
            (-Score.TABLEBASE_WIN).toTable(Ply(5)) shouldEqual -Score.TABLEBASE_WIN - 5
            Score.TABLEBASE_WIN.toTable(Ply(5)).fromTable(Ply(5)) shouldEqual Score.TABLEBASE_WIN
            (Score.LONGEST_TABLEBASE_WIN - 1).toTable(Ply(5)) shouldEqual Score.LONGEST_TABLEBASE_WIN - 1
            Score(20_000).toTable(Ply(5)) shouldEqual Score(20_000)
            Score(-20_000).fromTable(Ply(5)) shouldEqual Score(-20_000)
        }
    })
