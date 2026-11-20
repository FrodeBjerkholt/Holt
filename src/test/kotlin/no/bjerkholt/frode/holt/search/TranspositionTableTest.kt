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
import io.kotest.datatest.withTests
import io.kotest.matchers.equals.shouldEqual
import kotlin.concurrent.thread
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveType
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.core.Polyglot
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.core.Square

internal class TranspositionEntryTest :
    FunSpec({
        withTests(
            nameFn = { "an entry holding ${it.first} at depth ${it.second} reads back unchanged" },
            listOf(
                Triple(0, 0, Bound.EXACT),
                Triple(1, 1, Bound.LOWER),
                Triple(-1, 7, Bound.UPPER),
                Triple(31999, 255, Bound.EXACT), // a mate score at the deepest storable depth
                Triple(-31999, 64, Bound.LOWER),
                Triple(Short.MAX_VALUE.toInt(), 3, Bound.UPPER),
                Triple(Short.MIN_VALUE.toInt(), 3, Bound.EXACT),
            ),
        ) { (score, depth, bound) ->
            val move = Move(Square.g1, Square.f3)
            val entry = TranspositionEntry.of(move, Score(score), Depth(depth), bound, 42)

            entry.move shouldEqual move
            entry.score shouldEqual Score(score)
            entry.depth shouldEqual Depth(depth)
            entry.bound shouldEqual bound
            entry.generation shouldEqual 42
            entry.present shouldEqual true
        }

        test("an entry carries the static evaluation it was given, or says it has none") {
            val move = Move(Square.e2, Square.e4)

            TranspositionEntry.of(move, Score(250), Depth(9), Bound.EXACT, 3).staticEval shouldEqual
                TranspositionEntry.NO_EVAL
            TranspositionEntry.of(move, Score(250), Depth(9), Bound.EXACT, 3, staticEval = Score(0))
                .staticEval shouldEqual Score(0)
            TranspositionEntry.of(move, Score(250), Depth(9), Bound.EXACT, 3, staticEval = Score(137))
                .staticEval shouldEqual Score(137)
            TranspositionEntry.of(move, Score(250), Depth(9), Bound.EXACT, 3, staticEval = Score(-4000))
                .staticEval shouldEqual Score(-4000)
            TranspositionEntry.of(
                    move,
                    Score(-31999),
                    Depth(255),
                    Bound.LOWER,
                    63,
                    principal = true,
                    staticEval = Score(16383),
                )
                .staticEval shouldEqual Score(16383)

            // The field holds fifteen bits either way of nought; anything wilder is held at the
            // edge.
            TranspositionEntry.of(move, Score(0), Depth(1), Bound.EXACT, 1, staticEval = Score(30000))
                .staticEval shouldEqual Score(16383)
            TranspositionEntry.of(move, Score(0), Depth(1), Bound.EXACT, 1, staticEval = Score(-30000))
                .staticEval shouldEqual Score(-16383)
        }

        test("a later entry for the same position with no evaluation keeps the one already known") {
            val table = TranspositionTable(1)
            val move = Move(Square.e2, Square.e4)

            table.store(Polyglot(0x1234L), move, Score(50), Depth(3), Bound.EXACT, staticEval = Score(77))
            table.store(Polyglot(0x1234L), move, Score(60), Depth(4), Bound.EXACT)

            table.probe(Polyglot(0x1234L)).staticEval shouldEqual Score(77)
            table.probe(Polyglot(0x1234L)).score shouldEqual Score(60)
        }

        test("an empty entry is a miss") {
            TranspositionEntry.NONE.present shouldEqual false
            TranspositionEntry.NONE.bound shouldEqual Bound.NONE
            TranspositionEntry.NONE.move shouldEqual Move.NONE
        }

        test("an entry remembers whether it stood on the principal variation") {
            val move = Move(Square.g1, Square.f3)

            TranspositionEntry.of(move, Score(250), Depth(9), Bound.EXACT, 3, principal = true).principal shouldEqual
                true
            TranspositionEntry.of(move, Score(250), Depth(9), Bound.EXACT, 3).principal shouldEqual false

            // The mark sits above everything else, so setting it leaves the rest of the entry
            // alone.
            val marked = TranspositionEntry.of(move, Score(-31999), Depth(255), Bound.LOWER, 63, principal = true)

            marked.move shouldEqual move
            marked.score shouldEqual Score(-31999)
            marked.depth shouldEqual Depth(255)
            marked.bound shouldEqual Bound.LOWER
            marked.generation shouldEqual 63
        }

        test("a promotion keeps its flags") {
            val move = Move(Square.e7, Square.e8, PieceType.QUEEN)
            val entry = TranspositionEntry.of(move, Score(900), Depth(5), Bound.EXACT, 1)

            entry.move shouldEqual move
            entry.move.type shouldEqual MoveType.PROMOTION
            entry.move.promoteTo shouldEqual PieceType.QUEEN
        }
    })

internal class TranspositionTableTest :
    FunSpec({
        val move = Move(Square.g1, Square.f3)

        test("a key that was never stored is a miss") {
            TranspositionTable(1).probe(Polyglot(0x1234L)).present shouldEqual false
        }

        test("what was stored comes back") {
            val table = TranspositionTable(1)
            table.store(Polyglot(0x1234L), move, Score(-250), Depth(7), Bound.UPPER)

            val entry = table.probe(Polyglot(0x1234L))

            entry.present shouldEqual true
            entry.move shouldEqual move
            entry.score shouldEqual Score(-250)
            entry.depth shouldEqual Depth(7)
            entry.bound shouldEqual Bound.UPPER
        }

        // Keys a whole number of clusters apart land in the same one.
        fun TranspositionTable.sharingACluster(key: Long, count: Int): List<Long> =
            (0 ..< count).map { key + it.toLong() * clusters }

        test("positions sharing a cluster are all held at once") {
            val table = TranspositionTable(1)
            val keys = table.sharingACluster(0x1234L, TranspositionTable.CLUSTER_SIZE)

            keys.forEachIndexed { index, key ->
                table.store(Polyglot(key), move, Score(100 + index), Depth(4), Bound.EXACT)
            }

            keys.forEachIndexed { index, key ->
                table.probe(Polyglot(key)).present shouldEqual true
                table.probe(Polyglot(key)).score shouldEqual Score(100) + index
            }
        }

        test("a position finding its cluster full takes the slot worth least") {
            val table = TranspositionTable(1)
            val keys = table.sharingACluster(0x20L, TranspositionTable.CLUSTER_SIZE + 1)
            val depths = listOf(9, 2, 7)

            keys.take(TranspositionTable.CLUSTER_SIZE).forEachIndexed { index, key ->
                table.store(Polyglot(key), move, Score(100), Depth(depths[index]), Bound.EXACT)
            }

            table.store(Polyglot(keys.last()), move, Score(200), Depth(4), Bound.EXACT)

            // The shallowest of the three gave way, and it alone.
            table.probe(Polyglot(keys[1])).present shouldEqual false
            table.probe(Polyglot(keys[0])).depth shouldEqual Depth(9)
            table.probe(Polyglot(keys[2])).depth shouldEqual Depth(7)
            table.probe(Polyglot(keys.last())).score shouldEqual Score(200)
        }

        test("a position sharing a cluster never reads back its neighbour's entry") {
            val table = TranspositionTable(1)
            val keys = table.sharingACluster(0x1234L, TranspositionTable.CLUSTER_SIZE)

            table.store(Polyglot(keys.first()), move, Score(100), Depth(4), Bound.EXACT)

            keys.drop(1).forEach { table.probe(Polyglot(it)).present shouldEqual false }
        }

        test("a cluster is looked through however deep the entry sits in it") {
            val table = TranspositionTable(1)
            val keys = table.sharingACluster(0x99L, TranspositionTable.CLUSTER_SIZE)

            // Filling from the front puts the last key in the last slot, which a probe still has to
            // reach.
            keys.forEach { table.store(Polyglot(it), move, Score(42), Depth(4), Bound.EXACT) }

            table.probe(Polyglot(keys.last())).score shouldEqual Score(42)
        }

        test("a deeper search of the same position replaces the earlier one") {
            val table = TranspositionTable(1)

            table.store(Polyglot(0x30L), move, Score(100), Depth(4), Bound.LOWER)
            table.store(Polyglot(0x30L), move, Score(150), Depth(9), Bound.EXACT)

            table.probe(Polyglot(0x30L)).score shouldEqual Score(150)
            table.probe(Polyglot(0x30L)).depth shouldEqual Depth(9)
        }

        test("a shallower search of the same position is kept out unless it is exact") {
            val table = TranspositionTable(1)

            table.store(Polyglot(0x40L), move, Score(100), Depth(9), Bound.LOWER)
            table.store(Polyglot(0x40L), move, Score(150), Depth(2), Bound.LOWER)
            table.probe(Polyglot(0x40L)).score shouldEqual Score(100)

            table.store(Polyglot(0x40L), move, Score(175), Depth(2), Bound.EXACT)
            table.probe(Polyglot(0x40L)).score shouldEqual Score(175)
        }

        test("an entry from an earlier search gives way whatever its depth") {
            val table = TranspositionTable(1)

            table.store(Polyglot(0x50L), move, Score(100), Depth(20), Bound.EXACT)
            table.newSearch()
            table.store(Polyglot(0x50L), move, Score(150), Depth(1), Bound.LOWER)

            table.probe(Polyglot(0x50L)).score shouldEqual Score(150)
            table.probe(Polyglot(0x50L)).depth shouldEqual Depth(1)
        }

        test("storing without a move keeps the one already known for that position") {
            val table = TranspositionTable(1)

            table.store(Polyglot(0x60L), move, Score(100), Depth(4), Bound.EXACT)
            table.store(Polyglot(0x60L), Move.NONE, Score(120), Depth(6), Bound.EXACT)

            table.probe(Polyglot(0x60L)).move shouldEqual move
            table.probe(Polyglot(0x60L)).score shouldEqual Score(120)
        }

        test("clearing empties the table") {
            val table = TranspositionTable(1)

            table.store(Polyglot(0x70L), move, Score(100), Depth(4), Bound.EXACT)
            table.clear()

            table.probe(Polyglot(0x70L)).present shouldEqual false
        }

        test("the table holds a power of two clusters, three slots each") {
            listOf(1, 3, 16, 0).forEach { megabytes ->
                val table = TranspositionTable(megabytes)

                table.clusters shouldEqual table.clusters.takeHighestOneBit()
                table.slots shouldEqual table.clusters * TranspositionTable.CLUSTER_SIZE
            }

            TranspositionTable(1).slots shouldEqual 49152 // 16384 clusters, three quarters of the megabyte asked for
            TranspositionTable(16).slots shouldEqual 786432
            TranspositionTable(3).slots shouldEqual 196608 // three times a power of two, so all of it is used
            TranspositionTable(0).slots shouldEqual 49152 // clamped to at least a megabyte
        }

        test("a position on the principal variation keeps its slot while the deeper ones around it do not") {
            val table = TranspositionTable(1)
            val keys = table.sharingACluster(0x80L, TranspositionTable.CLUSTER_SIZE + 1)

            // The line is worth keeping whatever it was searched to, so it is the shallowest here
            // by a wide margin.
            table.store(Polyglot(keys[0]), move, Score(100), Depth(1), Bound.EXACT, principal = true)
            table.store(Polyglot(keys[1]), move, Score(100), Depth(20), Bound.EXACT)
            table.store(Polyglot(keys[2]), move, Score(100), Depth(18), Bound.EXACT)

            table.store(Polyglot(keys[3]), move, Score(200), Depth(4), Bound.EXACT)

            table.probe(Polyglot(keys[0])).present shouldEqual true // passed over despite being the shallowest
            table.probe(Polyglot(keys[2])).present shouldEqual false // the shallower of the two that were up for it
            table.probe(Polyglot(keys[3])).score shouldEqual Score(200)
        }

        test("a cluster holding nothing but the principal variation still gives a slot up") {
            val table = TranspositionTable(1)
            val keys = table.sharingACluster(0x90L, TranspositionTable.CLUSTER_SIZE + 1)
            val depths = listOf(9, 2, 7)

            keys.take(TranspositionTable.CLUSTER_SIZE).forEachIndexed { index, key ->
                table.store(Polyglot(key), move, Score(100), Depth(depths[index]), Bound.EXACT, principal = true)
            }

            table.store(Polyglot(keys.last()), move, Score(200), Depth(4), Bound.EXACT)

            // Protection cannot mean refusing to store, so the least valuable of them gives way
            // after all.
            table.probe(Polyglot(keys.last())).score shouldEqual Score(200)
            table.probe(Polyglot(keys[1])).present shouldEqual false
            table.probe(Polyglot(keys[0])).present shouldEqual true
            table.probe(Polyglot(keys[2])).present shouldEqual true
        }

        test("the principal variation of an earlier search is not protected") {
            val table = TranspositionTable(1)
            val keys = table.sharingACluster(0xA0L, TranspositionTable.CLUSTER_SIZE + 1)

            table.store(Polyglot(keys[0]), move, Score(100), Depth(1), Bound.EXACT, principal = true)
            table.newSearch()
            table.store(Polyglot(keys[1]), move, Score(100), Depth(20), Bound.EXACT)
            table.store(Polyglot(keys[2]), move, Score(100), Depth(18), Bound.EXACT)

            table.store(Polyglot(keys[3]), move, Score(200), Depth(4), Bound.EXACT)

            // It describes the line the search before this one was following, which is nothing to
            // this one.
            table.probe(Polyglot(keys[0])).present shouldEqual false
            table.probe(Polyglot(keys[3])).score shouldEqual Score(200)
        }

        test("a position stays marked when it is reached again away from the principal variation") {
            val table = TranspositionTable(1)
            val keys = table.sharingACluster(0xB0L, TranspositionTable.CLUSTER_SIZE + 1)

            table.store(Polyglot(keys[0]), move, Score(100), Depth(4), Bound.EXACT, principal = true)
            table.store(
                Polyglot(keys[0]),
                move,
                Score(120),
                Depth(6),
                Bound.LOWER,
            ) // the same position, down some other line
            table.store(Polyglot(keys[1]), move, Score(100), Depth(20), Bound.EXACT)
            table.store(Polyglot(keys[2]), move, Score(100), Depth(18), Bound.EXACT)

            table.store(Polyglot(keys[3]), move, Score(200), Depth(9), Bound.EXACT)

            table.probe(Polyglot(keys[0])).present shouldEqual true
            table.probe(Polyglot(keys[0])).score shouldEqual Score(120)
        }

        test("a mark does not outlive the search that made it") {
            val table = TranspositionTable(1)
            val key = 0xC0L

            table.store(Polyglot(key), move, Score(100), Depth(4), Bound.EXACT, principal = true)
            table.newSearch()
            table.store(Polyglot(key), move, Score(120), Depth(4), Bound.EXACT)

            table.probe(Polyglot(key)).principal shouldEqual false
        }

        test("a position reached again is recognised by its Zobrist key") {
            val chess = DefaultChess(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"))

            val table = TranspositionTable(1)
            table.store(chess.zobristKey, chess.legalMoves.first(), Score(42), Depth(5), Bound.EXACT)

            // Nf3 Nf6 Ng1 Ng8 comes back to the same position by a different route.
            listOf("g1f3", "g8f6", "f3g1", "f6g8").forEach { chess.make(Move.parse(it)) }

            val entry = table.probe(chess.zobristKey)

            entry.present shouldEqual true
            entry.score shouldEqual Score(42)
        }
    })

internal class TranspositionTableThreadTest :
    FunSpec({
        // A score and a move worked out from the key, so that any entry can be checked against the
        // key it came back for. Nothing but a slot read halfway through somebody else's write can
        // break the arithmetic.
        fun scoreFor(key: Long): Int = (key % 30_011L).toInt()

        fun moveFor(key: Long): Move = Move(((key shr 13) and 0xFFFFL).toUShort())

        test("a table written by several threads at once never answers with another position's entry") {
            // Small, so that the keys are forever landing in each other's clusters, which is where
            // two threads writing at once have to meet.
            val table = TranspositionTable(1)
            val keys = 1L..40_000L
            val wrong = java.util.concurrent.atomic.AtomicLong(0)

            val threads =
                (0 ..< 4).map { index ->
                    thread(isDaemon = true) {
                        repeat(60_000) { round ->
                            val key = keys.first + (round * 7 + index * 13) % (keys.last - keys.first)

                            table.store(
                                Polyglot(key),
                                moveFor(key),
                                Score(scoreFor(key)),
                                Depth(round and 0xFF),
                                Bound.EXACT,
                            )

                            val other = keys.first + (round * 11 + index) % (keys.last - keys.first)
                            val entry = table.probe(Polyglot(other))

                            if (entry.present && (entry.score.cp != scoreFor(other) || entry.move != moveFor(other))) {
                                wrong.incrementAndGet()
                            }
                        }
                    }
                }

            threads.forEach { it.join() }

            // This can only ever fail, never prove: a race that is not caught in a few hundred
            // thousand tries has not been shown to be absent. What it does do is fail loudly for
            // anyone who takes the key and the entry apart again.
            wrong.get() shouldEqual 0L
        }

        test("what one thread stores another thread can read") {
            val table = TranspositionTable(1)
            val key = 0x0123456789ABCDEFL

            thread(isDaemon = true) { table.store(Polyglot(key), Move.NONE, Score(42), Depth(7), Bound.EXACT) }.join()

            val entry = table.probe(Polyglot(key))

            entry.present shouldEqual true
            entry.score shouldEqual Score(42)
            entry.depth shouldEqual Depth(7)
        }
    })

/** The bounds' order, the generation counter going round, the sizes a table comes in, and the key nought. */
internal class TranspositionTableEdgeTest :
    FunSpec({
        val move = Move(Square.g1, Square.f3)

        fun TranspositionTable.sharingACluster(key: Long, count: Int): List<Long> =
            (0 ..< count).map { key + it.toLong() * clusters }

        test("an exact bound holds either of the others, and neither of them holds the other") {
            (Bound.EXACT holds Bound.LOWER) shouldEqual true
            (Bound.EXACT holds Bound.UPPER) shouldEqual true
            (Bound.EXACT holds Bound.EXACT) shouldEqual true
            (Bound.LOWER holds Bound.LOWER) shouldEqual true
            (Bound.LOWER holds Bound.UPPER) shouldEqual false
            (Bound.LOWER holds Bound.EXACT) shouldEqual false
            (Bound.UPPER holds Bound.LOWER) shouldEqual false
            (Bound.NONE holds Bound.LOWER) shouldEqual false
            listOf(Bound.NONE, Bound.UPPER, Bound.LOWER, Bound.EXACT).all { it holds Bound.NONE } shouldEqual true
        }

        test("the generation counts searches and comes round again after sixty four") {
            val table = TranspositionTable(1)

            fun generationNow(): Int {
                table.store(Polyglot(0x99L), move, Score(0), Depth(1), Bound.EXACT)
                return table.probe(Polyglot(0x99L)).generation
            }

            generationNow() shouldEqual 0
            repeat(63) { table.newSearch() }
            generationNow() shouldEqual 63
            table.newSearch()
            generationNow() shouldEqual 0
        }

        test("an entry's age is counted round the wrap, so one from the search before last is not the oldest") {
            val table = TranspositionTable(1)
            val keys = table.sharingACluster(0x40L, TranspositionTable.CLUSTER_SIZE + 1)

            repeat(62) { table.newSearch() }
            table.store(Polyglot(keys[0]), move, Score(0), Depth(30), Bound.EXACT) // two searches ago, worth 30 - 16
            table.newSearch()
            table.store(Polyglot(keys[1]), move, Score(0), Depth(18), Bound.EXACT) // last search, worth 18 - 8
            table.newSearch() // round to nought
            table.store(Polyglot(keys[2]), move, Score(0), Depth(12), Bound.EXACT) // this search, worth 12

            table.store(Polyglot(keys[3]), move, Score(0), Depth(1), Bound.EXACT)

            table.probe(Polyglot(keys[1])).present shouldEqual false
            table.probe(Polyglot(keys[0])).depth shouldEqual Depth(30)
            table.probe(Polyglot(keys[2])).depth shouldEqual Depth(12)
            table.probe(Polyglot(keys[3])).depth shouldEqual Depth(1)
        }

        test("a table is sized to the largest power of two clusters that fit, and to at least one megabyte") {
            TranspositionTable(1).let {
                it.clusters shouldEqual 16384
                it.slots shouldEqual 16384 * TranspositionTable.CLUSTER_SIZE
            }
            // Three megabytes is exactly 65536 clusters of 48 bytes, so none of it goes to waste.
            TranspositionTable(3).clusters shouldEqual 65536
            TranspositionTable(0).clusters shouldEqual 16384
            TranspositionTable(-5).clusters shouldEqual 16384
        }

        test("the largest table asked for is the most clusters one array holds, and more gives no more") {
            TranspositionTable.clustersFor(TranspositionTable.MAX_MEGABYTES) shouldEqual
                TranspositionTable.MAX_CLUSTERS
            TranspositionTable.clustersFor(Int.MAX_VALUE) shouldEqual TranspositionTable.MAX_CLUSTERS
            // Half of it is still short of the cap: 8 GB asked for is 6 GB of table.
            TranspositionTable.clustersFor(TranspositionTable.MAX_MEGABYTES / 2) shouldEqual
                TranspositionTable.MAX_CLUSTERS / 2
        }

        test("resizing throws everything away and starts the generations again") {
            val table = TranspositionTable(1)
            table.newSearch()
            table.store(Polyglot(0x1234L), move, Score(50), Depth(5), Bound.EXACT)

            table.resize(2)

            table.clusters shouldEqual 32768
            table.probe(Polyglot(0x1234L)).present shouldEqual false

            table.store(Polyglot(0x1234L), move, Score(50), Depth(5), Bound.EXACT)

            table.probe(Polyglot(0x1234L)).generation shouldEqual 0
        }

        test("an entry outlives the search that stored it until something better wants its slot") {
            val table = TranspositionTable(1)
            table.store(Polyglot(0x1234L), move, Score(50), Depth(5), Bound.EXACT)

            table.newSearch()
            table.newSearch()

            table.probe(Polyglot(0x1234L)).score shouldEqual Score(50)
            table.probe(Polyglot(0x1234L)).generation shouldEqual 0
        }

        test("the same position searched to the same depth again takes the newer result") {
            val table = TranspositionTable(1)
            table.store(Polyglot(0x1234L), move, Score(50), Depth(5), Bound.LOWER)

            table.store(Polyglot(0x1234L), Move(Square.e2, Square.e4), Score(-20), Depth(5), Bound.UPPER)

            table.probe(Polyglot(0x1234L)).score shouldEqual Score(-20)
            table.probe(Polyglot(0x1234L)).bound shouldEqual Bound.UPPER
            table.probe(Polyglot(0x1234L)).move shouldEqual Move(Square.e2, Square.e4)
        }

        test("the key nought is a position like any other, and an empty slot is not mistaken for it") {
            val table = TranspositionTable(1)

            table.probe(Polyglot(0L)).present shouldEqual false

            table.store(Polyglot(0L), move, Score(7), Depth(3), Bound.EXACT)

            table.probe(Polyglot(0L)).present shouldEqual true
            table.probe(Polyglot(0L)).score shouldEqual Score(7)
            table.probe(Polyglot(table.clusters.toLong())).present shouldEqual false
        }
    })
