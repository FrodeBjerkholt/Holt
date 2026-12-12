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
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveArray
import no.bjerkholt.frode.holt.core.MoveList
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.core.Square

internal class RootEffortTest :
    FunSpec({
        val e4 = Move(Square.e2, Square.e4)
        val d4 = Move(Square.d2, Square.d4)

        test("a move's share is the nodes put down to it, in parts of the iteration's nodes") {
            val effort = RootEffort()

            effort.begin(nodes = 1_000)
            effort.credit(e4, 600)
            effort.credit(d4, 200)

            effort.shareOf(e4, nodes = 2_000) shouldEqual 600
            effort.shareOf(d4, nodes = 2_000) shouldEqual 200
        }

        test("nodes put down to a move more than once are added, as after a window that failed") {
            val effort = RootEffort()

            effort.begin(nodes = 0)
            effort.credit(e4, 300)
            effort.credit(e4, 200)

            effort.shareOf(e4, nodes = 1_000) shouldEqual 500
        }

        test("a move the iteration has not reached has no share, and nor has an iteration with no nodes") {
            val effort = RootEffort()

            effort.begin(nodes = 100)
            effort.credit(e4, 50)

            effort.shareOf(d4, nodes = 1_000) shouldEqual RootEffort.UNKNOWN_SHARE
            effort.shareOf(e4, nodes = 100) shouldEqual RootEffort.UNKNOWN_SHARE
        }

        test("a new iteration starts the count over") {
            val effort = RootEffort()

            effort.begin(nodes = 0)
            effort.credit(e4, 500)
            effort.begin(nodes = 1_000)

            effort.shareOf(e4, nodes = 2_000) shouldEqual RootEffort.UNKNOWN_SHARE
        }

        val c4 = Move(Square.c2, Square.c4)
        val nf3 = Move(Square.g1, Square.f3)

        fun movesOf(moves: List<Move>): MoveArray {
            val array = MoveArray(MoveList.MAX_MOVES)
            moves.forEachIndexed { i, move -> array[i] = move }

            return array
        }

        fun MoveArray.first(count: Int): List<Move> = (0 ..< count).map { this[it] }

        test("the iteration before is kept when a new one begins, and nothing is known of it in the first") {
            val effort = RootEffort()

            effort.begin(nodes = 0)
            effort.knowsLastIteration shouldEqual false
            effort.credit(e4, 500)
            effort.credit(e4, 100)
            effort.begin(nodes = 1_000)

            effort.knowsLastIteration shouldEqual true
            effort.lastNodesOf(e4) shouldEqual 600
            effort.lastNodesOf(d4) shouldEqual 0
        }

        test("a new search forgets the iterations of the last") {
            val effort = RootEffort()

            effort.begin(nodes = 0)
            effort.credit(e4, 500)
            effort.reset()
            effort.begin(nodes = 0)

            effort.knowsLastIteration shouldEqual false
        }

        test("the root moves are put in the order of the nodes they took, the most first") {
            val effort = RootEffort()

            effort.begin(nodes = 0)
            effort.credit(e4, 100)
            effort.credit(d4, 900)
            effort.credit(c4, 400)
            effort.begin(nodes = 1_400)

            val moves = movesOf(listOf(e4, d4, c4))
            effort.orderByLastIteration(moves, 3)

            moves.first(3) shouldEqual listOf(d4, c4, e4)
        }

        test("moves that took the same, or that the iteration before never reached, keep the order they came in") {
            val effort = RootEffort()

            effort.begin(nodes = 0)
            effort.credit(e4, 300)
            effort.credit(c4, 300)
            effort.credit(d4, 700)
            effort.begin(nodes = 1_300)

            val moves = movesOf(listOf(nf3, c4, Move(Square.b1, Square.c3), e4, d4))
            effort.orderByLastIteration(moves, 5)

            moves.first(5) shouldEqual listOf(d4, c4, e4, nf3, Move(Square.b1, Square.c3))
        }
    })

internal class FailsHighTest :
    FunSpec({
        test("with no fail high a pass is searched to the iteration's depth") {
            FailsHigh.NONE.depthFor(Depth(10), plies = 1) shouldEqual Depth(10)
        }

        test("each fail high takes the plies off the next pass") {
            FailsHigh.NONE.more().depthFor(Depth(10), plies = 1) shouldEqual Depth(9)
            FailsHigh.NONE.more().more().more().depthFor(Depth(10), plies = 1) shouldEqual Depth(7)
            FailsHigh.NONE.more().more().depthFor(Depth(10), plies = 2) shouldEqual Depth(6)
        }

        test("never below a ply, however often the window fails high") {
            FailsHigh(12).depthFor(Depth(5), plies = 1) shouldEqual Depth(1)
        }
    })

internal class TimePolicyTest :
    FunSpec({
        val plain = TimePolicy(scoreStabilityTiming = false, effortTiming = false, overtakingKept = true)

        test("a best move that has just changed is given more of the soft limit, and one that has held less") {
            val changed = plain.allowance(1_000, Steadiness(move = 0), Depth(5), RootEffort.UNKNOWN_SHARE)
            val held = plain.allowance(1_000, Steadiness(move = 4), Depth(5), RootEffort.UNKNOWN_SHARE)

            changed shouldBeGreaterThan 1_000L
            held shouldBeLessThan 1_000L
        }

        test("a move that has held longer than the table goes on counts as the longest") {
            val longest = plain.allowance(1_000, Steadiness(move = 4), Depth(5), RootEffort.UNKNOWN_SHARE)

            plain.allowance(1_000, Steadiness(move = 40), Depth(5), RootEffort.UNKNOWN_SHARE) shouldEqual longest
        }

        test("the score's stability counts only where it is turned on") {
            val timed = TimePolicy(scoreStabilityTiming = true, effortTiming = false, overtakingKept = true)

            val off = plain.allowance(1_000, Steadiness(move = 2), Depth(5), RootEffort.UNKNOWN_SHARE)
            val on = timed.allowance(1_000, Steadiness(move = 2), Depth(5), RootEffort.UNKNOWN_SHARE)

            on shouldBeGreaterThan off
        }

        test("the effort counts only where it is turned on, deep enough, and with the best move's share known") {
            val timed = TimePolicy(scoreStabilityTiming = false, effortTiming = true, overtakingKept = true)
            val share = 900
            val off = plain.allowance(1_000, Steadiness(move = 2), Depth(10), share)

            timed.allowance(1_000, Steadiness(move = 2), Depth(10), share) shouldBeLessThan off
            timed.allowance(1_000, Steadiness(move = 2), Depth(3), share) shouldEqual off
            timed.allowance(1_000, Steadiness(move = 2), Depth(10), RootEffort.UNKNOWN_SHARE) shouldEqual off
        }

        test(
            "the steadiness counts the iterations that keep the best move and the score, and starts over at a change"
        ) {
            fun result(move: Move, cp: Int) = SearchResult(move, Score(cp), Depth(5), 0)
            val e4 = Move(Square.e2, Square.e4)
            val d4 = Move(Square.d2, Square.d4)
            val steady = Steadiness()

            steady.note(result(e4, 20), result(e4, 10))
            steady.note(result(e4, 20 + TimePolicy.SCORE_STABILITY_MARGIN), result(e4, 20))

            steady.move shouldEqual 2
            steady.score shouldEqual 2

            steady.note(result(d4, 100), result(e4, 37))

            steady.move shouldEqual 0
            steady.score shouldEqual 0
        }
    })

internal class SearchClockTest :
    FunSpec({
        test("a clock started with a limit expires after it, and one with none never does") {
            val limited = SearchClock()
            limited.start(maxMillis = 20, softMillis = 10)

            limited.softMillis shouldEqual 10L
            limited.expired() shouldEqual false

            Thread.sleep(40)

            limited.expired() shouldEqual true

            val free = SearchClock()
            free.start(maxMillis = Long.MAX_VALUE, softMillis = Long.MAX_VALUE)

            free.deadlineNanos shouldEqual Long.MAX_VALUE
            free.expired() shouldEqual false
        }

        test("a limit longer than the clock can count is a deadline far off, not one already gone") {
            // Ten thousand million seconds in nanoseconds is past the largest reading of the clock,
            // and came round to a moment long gone: `go movetime 10000000000000` answered at once.
            val started = SearchClock()
            started.start(maxMillis = 10_000_000_000_000, softMillis = Long.MAX_VALUE)

            started.deadlineNanos shouldEqual Long.MAX_VALUE
            started.expired() shouldEqual false

            val handed = SearchClock()
            handed.ponderHit(maxMillis = Long.MAX_VALUE - 1, softMillis = Long.MAX_VALUE)

            handed.deadlineNanos shouldEqual Long.MAX_VALUE
            handed.expired() shouldEqual false
        }

        test("a ponderhit that comes before the search starts is the clock it starts with") {
            val clock = SearchClock()
            val before = System.nanoTime()

            clock.ponderHit(maxMillis = 500, softMillis = 100)

            val handed = clock.startedNanos

            handed shouldBeGreaterThan before - 1
            clock.start(maxMillis = Long.MAX_VALUE, softMillis = Long.MAX_VALUE)

            clock.startedNanos shouldEqual handed
            clock.softMillis shouldEqual 100L
        }

        test("a ponderhit that is cleared is not the clock the next search starts with") {
            val clock = SearchClock()

            clock.ponderHit(maxMillis = 500, softMillis = 100)
            clock.clearPonderHit()
            clock.start(maxMillis = Long.MAX_VALUE, softMillis = 7)

            clock.softMillis shouldEqual 7L
            clock.deadlineNanos shouldEqual Long.MAX_VALUE
        }
    })
