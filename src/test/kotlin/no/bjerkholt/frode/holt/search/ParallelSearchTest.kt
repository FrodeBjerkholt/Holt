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

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.equals.shouldEqual
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.GameEndReason
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.Polyglot
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.core.follow
import no.bjerkholt.frode.holt.core.load
import no.bjerkholt.frode.holt.core.replica
import no.bjerkholt.frode.holt.core.toFEN
import no.bjerkholt.frode.holt.eval.Evaluators
import no.bjerkholt.frode.holt.eval.StaticEvaluator
import no.bjerkholt.frode.holt.uci.moveFor

/** The four knight moves that put the board back where it started. */
private val ROUND_TRIP = listOf("g1f3", "g8f6", "f3g1", "f6g8")

private fun DefaultChess.play(moves: List<String>) = moves.forEach { make(moveFor(it)) }

internal class ReplicaTest :
    FunSpec({
        test("a copy is the same position") {
            val board = DefaultChess(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))

            val copy = board.replica()

            copy.zobristKey shouldEqual board.zobristKey
            copy.toFEN() shouldEqual board.toFEN()
            copy.legalMoves.map { it.toString() } shouldEqual board.legalMoves.map { it.toString() }
        }

        test("a copy is the same game, and not merely the position the game arrived at") {
            val board = DefaultChess(FEN.STARTING_POSITION)

            // Twice now: once at the start and once after the knights have been out and back.
            board.play(ROUND_TRIP)

            val copy = board.replica()

            // A third time. A board that had been handed the position on its own, with nothing
            // behind it, would see one repetition here rather than two and call the game on.
            board.play(ROUND_TRIP)
            copy.play(ROUND_TRIP)

            board.gameState.endReason shouldEqual GameEndReason.REPETITION
            copy.gameState.endReason shouldEqual GameEndReason.REPETITION
        }

        test("taking a copy leaves the board exactly as it was found") {
            val board = DefaultChess(FEN.STARTING_POSITION)
            board.play(ROUND_TRIP)

            val key = board.zobristKey
            val fen = board.toFEN()
            val depth = board.pliesPlayed
            val moves = board.legalMoves.map { it.toString() }

            board.replica()

            board.zobristKey shouldEqual key
            board.toFEN() shouldEqual fen
            board.pliesPlayed shouldEqual depth
            board.legalMoves.map { it.toString() } shouldEqual moves
        }

        test("a board loaded again has forgotten the game it held") {
            val board = DefaultChess(FEN.STARTING_POSITION)

            // Fool's mate: the game is over, and the board knows it.
            board.play(listOf("f2f3", "e7e5", "g2g4", "d8h4"))
            board.gameState.finished shouldEqual true

            board.load(FEN.STARTING_POSITION)

            board.pliesPlayed shouldEqual 0
            board.gameState.finished shouldEqual false

            // And the four plies it had played count towards no repetition of the new game.
            board.play(ROUND_TRIP)
            board.gameState.finished shouldEqual false
        }

        test("a board can be made to follow another, whatever it held before") {
            val board = DefaultChess(FEN.STARTING_POSITION)
            board.play(ROUND_TRIP)

            val follower = DefaultChess(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))
            follower.play(listOf("e1g1", "e8g8"))

            follower.follow(board)

            follower.zobristKey shouldEqual board.zobristKey
            follower.toFEN() shouldEqual board.toFEN()
            follower.pliesPlayed shouldEqual board.pliesPlayed

            // The same game and not merely the same position: both see the third repetition.
            board.play(ROUND_TRIP)
            follower.play(ROUND_TRIP)

            follower.gameState.endReason shouldEqual GameEndReason.REPETITION
        }

        test("the two boards are no longer the same board") {
            val board = DefaultChess(FEN.STARTING_POSITION)

            val copy = board.replica()
            copy.make(copy.moveFor("e2e4"))

            // The whole point of the copy: a move played on one is not played on the other, which
            // is what lets two threads search at once.
            copy.isBlackToMove() shouldEqual true
            board.isWhiteToMove() shouldEqual true
            (copy.zobristKey == board.zobristKey) shouldEqual false
        }
    })

internal class ParallelSearchTest :
    FunSpec({
        fun board(fen: String): DefaultChess {
            val board = DefaultChess(FEN(fen))
            return board
        }

        // A free queen, so that a wrong answer is unmistakable rather than a matter of taste.
        val freeQueen = "4k3/8/8/3q4/4B3/8/4P3/4K3 w - -"
        val middlegame = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"

        test("one thread is the search it has always been, node for node") {
            val alone = Search(board(freeQueen), table = TranspositionTable(8)).search(Depth(6))
            val grouped = ParallelSearch(board(freeQueen), table = TranspositionTable(8), threads = 1).search(Depth(6))

            grouped.bestMove shouldEqual alone.bestMove
            grouped.score shouldEqual alone.score
            grouped.depth shouldEqual alone.depth
            grouped.nodes shouldEqual alone.nodes
        }

        test("a count of threads is brought into range rather than taken at its word") {
            ParallelSearch(board(freeQueen), threads = 0).threads shouldEqual 1
            ParallelSearch(board(freeQueen), threads = -4).threads shouldEqual 1
            ParallelSearch(board(freeQueen), threads = 3).threads shouldEqual 3
        }

        test("four threads answer the position") {
            val result = ParallelSearch(board(freeQueen), table = TranspositionTable(8), threads = 4).search(Depth(6))

            result.bestMove.toString() shouldEqual "e4d5"
            result.score.cp shouldBeGreaterThan 300
        }

        test("four threads find a mate in one") {
            val result =
                ParallelSearch(board("6k1/5ppp/8/8/8/8/8/R6K w - -"), table = TranspositionTable(8), threads = 4)
                    .search(Depth(4))

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }

        test("the budget is what each thread is given, so four of them do several searches' worth of work") {
            val budget = 200_000L

            val alone =
                ParallelSearch(board(middlegame), table = TranspositionTable(16), threads = 1)
                    .search(SearchBudget(Depth(64), nodes = budget))
            val four =
                ParallelSearch(board(middlegame), table = TranspositionTable(16), threads = 4)
                    .search(SearchBudget(Depth(64), nodes = budget))

            alone.nodes shouldBeLessThan budget * 2

            // Well short of four times the budget, since the first thread to run out stops the
            // others, and well past one thread's worth, which is the thing being asserted.
            four.nodes shouldBeGreaterThan budget * 3 / 2
        }

        test("a group of threads is one search as far as the table is concerned") {
            // The table stamps whatever it is told with the search it believes is current, so
            // storing something afterwards is a way of asking which search that is.
            fun generationAfter(threads: Int): Int {
                val table = TranspositionTable(8)

                ParallelSearch(board(middlegame), table = table, threads = threads).search(Depth(6))
                table.store(Polyglot(1L), Move.NONE, Score(0), Depth(1), Bound.EXACT)

                return table.probe(Polyglot(1L)).generation
            }

            // Four threads ageing it four times over would have each of them throwing away what
            // the other three had just written, on the grounds that it belonged to an older
            // search.
            generationAfter(threads = 1) shouldEqual 1
            generationAfter(threads = 4) shouldEqual 1
        }

        test("a search leaves the caller's own board exactly as it found it") {
            val chess = board(middlegame)

            val key = chess.zobristKey
            val moves = chess.legalMoves.map { it.toString() }

            ParallelSearch(chess, table = TranspositionTable(8), threads = 4).search(Depth(6))

            chess.zobristKey shouldEqual key
            chess.legalMoves.map { it.toString() } shouldEqual moves
        }

        test("a stop reaches every thread") {
            val group = ParallelSearch(board(middlegame), table = TranspositionTable(16), threads = 4)
            group.clearStop()

            var result: SearchResult? = null
            val searching = thread(isDaemon = true) { result = group.search(Search.MAX_DEPTH) }

            // Long enough to be well into a search that would otherwise run for the afternoon.
            Thread.sleep(300)
            group.stop()
            searching.join(30_000)

            searching.isAlive shouldEqual false
            (result?.bestMove != Move.NONE) shouldEqual true
        }

        test("a group searches again after being stopped") {
            val group = ParallelSearch(board(freeQueen), table = TranspositionTable(8), threads = 4)

            group.stop()
            group.clearStop()

            // Every thread has to have had its flag cleared, not only the one that reports.
            val result = group.search(Depth(6))

            result.bestMove.toString() shouldEqual "e4d5"
            result.nodes shouldBeGreaterThan 0
        }

        test("the iterations reported are the first thread's, counted across the whole group") {
            val reported = mutableListOf<SearchResult>()
            val group = ParallelSearch(board(middlegame), table = TranspositionTable(16), threads = 4)

            val result = group.search(Depth(7)) { reported.add(it) }

            reported.isNotEmpty() shouldEqual true
            reported.map { it.depth } shouldEqual reported.map { it.depth }.sorted()

            // The count quoted is the group's, so it runs ahead of what one thread has done.
            reported.last().nodes shouldBeGreaterThan 0
            result.nodes shouldBeGreaterThan 0
        }

        test(
            "a helper thread that falls over, with an error as with an exception, is reported and the search answers"
        ) {
            // The caller's board is given its two evaluators first, so the replica's are the ones
            // that fall over, at the helper's first evaluation. The first thread still has a move.
            var made = 0
            val failing = Evaluators { position, own, enemy ->
                made++
                if (made <= 2) Evaluators.DEFAULT.of(position, own, enemy)
                else
                    object : StaticEvaluator {
                        override fun evaluate(): Score = throw StackOverflowError("a helper's")
                    }
            }
            val group = ParallelSearch(board(freeQueen), failing, table = TranspositionTable(8), threads = 2)

            val result = group.search(Depth(4))

            (result.bestMove != Move.NONE) shouldEqual true
            (group.failure is StackOverflowError) shouldEqual true
        }

        test("a helper thread that falls over leaves the first thread searching to its own end") {
            var made = 0
            val failing = Evaluators { position, own, enemy ->
                made++
                if (made <= 2) Evaluators.DEFAULT.of(position, own, enemy)
                else
                    object : StaticEvaluator {
                        override fun evaluate(): Score = error("a helper's")
                    }
            }
            val group = ParallelSearch(board(middlegame), failing, table = TranspositionTable(16), threads = 2)

            val result = group.search(Depth(8))

            // A helper that falls over is a thread's worth of work lost, not a reason for the
            // others to give up: had it stopped the group, the first thread would have answered
            // from the iteration it was on when the helper fell, the first or the second.
            result.depth shouldEqual Depth(8)
            group.failure?.message shouldEqual "a helper's"
            group.broken shouldEqual true
        }

        test(
            "a first thread that falls over in the tree answers with the helpers' move and gets the caller's game back"
        ) {
            // The first thread's two evaluators are made first. They fall over some way into the
            // tree, and not before the helper has been searching long enough to have finished an
            // iteration or several, so that it has a move to give. A helper that never gets that
            // far fails the test rather than leaving it waiting for ever.
            val first = AtomicLong()
            val helper = AtomicLong()
            var made = 0
            val failing = Evaluators { position, own, enemy ->
                made++
                val real = Evaluators.DEFAULT.of(position, own, enemy)
                if (made <= 2)
                    object : StaticEvaluator {
                        override fun evaluate(): Score {
                            if (first.incrementAndGet() >= 2_000) {
                                val deadline = System.nanoTime() + 30_000_000_000L
                                while (helper.get() < 20_000) {
                                    check(System.nanoTime() < deadline) { "the helper never got going" }
                                    Thread.onSpinWait()
                                }
                                error("the first thread's")
                            }
                            return real.evaluate()
                        }
                    }
                else
                    object : StaticEvaluator {
                        override fun evaluate(): Score {
                            helper.incrementAndGet()
                            return real.evaluate()
                        }
                    }
            }
            // A game and not only a position: the starting position twice over, once at the start
            // and once after the knights have been out and back.
            val position = DefaultChess(FEN.STARTING_POSITION)
            position.play(ROUND_TRIP)
            val group = ParallelSearch(position, failing, table = TranspositionTable(16), threads = 2)

            val result = group.search(Depth(30))

            position.legalMoves.contains(result.bestMove) shouldEqual true
            group.failure?.message shouldEqual "the first thread's"
            group.broken shouldEqual true

            // The board is the caller's own, and it was left wherever in the tree the search fell.
            // It is the game again, the moves before it included: one more round trip is the third
            // time the position stands, and the game is drawn.
            position.pliesPlayed shouldEqual ROUND_TRIP.size
            position.toFEN() shouldEqual DefaultChess(FEN.STARTING_POSITION).apply { play(ROUND_TRIP) }.toFEN()
            position.play(ROUND_TRIP)
            position.gameState.endReason shouldEqual GameEndReason.REPETITION
        }

        test("a group whose every thread falls over throws the first thread's failure to the caller") {
            var made = 0
            val failing = Evaluators { _, _, _ ->
                made++
                val whose = if (made <= 2) "the first thread's" else "a helper's"
                object : StaticEvaluator {
                    override fun evaluate(): Score = error(whose)
                }
            }
            val position = board(middlegame)
            val group = ParallelSearch(position, failing, table = TranspositionTable(16), threads = 3)

            shouldThrow<IllegalStateException> { group.search(Depth(6)) }.message shouldEqual "the first thread's"
            group.broken shouldEqual true
        }

        test("a search that falls over on its only thread is thrown to the caller, and the group is broken") {
            val failing = Evaluators { _, _, _ ->
                object : StaticEvaluator {
                    override fun evaluate(): Score = error("the only thread's")
                }
            }
            val group = ParallelSearch(board(freeQueen), failing, table = TranspositionTable(8), threads = 1)

            shouldThrow<IllegalStateException> { group.search(Depth(4)) }.message shouldEqual "the only thread's"
            group.broken shouldEqual true
        }

        test("a group whose searches all answered is not broken") {
            val group = ParallelSearch(board(freeQueen), table = TranspositionTable(8), threads = 2)

            group.search(Depth(4))

            group.broken shouldEqual false
        }
    })
