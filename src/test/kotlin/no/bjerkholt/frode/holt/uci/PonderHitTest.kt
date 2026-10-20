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
import io.kotest.matchers.longs.shouldBeLessThan
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.load
import no.bjerkholt.frode.holt.search.ParallelSearch
import no.bjerkholt.frode.holt.search.Search

/**
 * A search begun with no clock, which is how one ponders, runs on until it is handed one, and the clock it is handed
 * counts from the moment it is handed it.
 */
internal class PonderHitTest :
    FunSpec({
        val kiwipete = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"

        fun chess(fen: String): DefaultChess = DefaultChess().apply { load(FEN(fen)) }

        test("a search with no clock runs on until it is given one, and ends within it") {
            val search = Search(chess(kiwipete))
            val finished = AtomicBoolean(false)
            val worker =
                thread(isDaemon = true) {
                    search.search(Search.MAX_DEPTH)
                    finished.set(true)
                }

            Thread.sleep(500)
            finished.get() shouldEqual false

            val hit = System.nanoTime()
            search.ponderHit(maxMillis = 200, softMillis = Long.MAX_VALUE)
            worker.join(5_000)

            finished.get() shouldEqual true
            ((System.nanoTime() - hit) / 1_000_000) shouldBeLessThan 3_000L
        }

        test("a group of threads is given the clock together, and ends within it") {
            val group = ParallelSearch(chess(kiwipete), threads = 2)
            val finished = AtomicBoolean(false)
            val worker =
                thread(isDaemon = true) {
                    group.search(Search.MAX_DEPTH)
                    finished.set(true)
                }

            Thread.sleep(500)
            finished.get() shouldEqual false

            val hit = System.nanoTime()
            group.ponderHit(maxMillis = 200, softMillis = Long.MAX_VALUE)
            worker.join(5_000)

            finished.get() shouldEqual true
            ((System.nanoTime() - hit) / 1_000_000) shouldBeLessThan 3_000L
        }

        test("a ponderhit that arrives before the search has begun is not lost") {
            val search = Search(chess(kiwipete))
            val finished = AtomicBoolean(false)

            search.ponderHit(maxMillis = 200, softMillis = Long.MAX_VALUE)

            val worker =
                thread(isDaemon = true) {
                    search.search(Search.MAX_DEPTH)
                    finished.set(true)
                }

            worker.join(5_000)

            finished.get() shouldEqual true
        }

        test("the same for a group, whose helpers begin on threads of their own") {
            val group = ParallelSearch(chess(kiwipete), threads = 2)
            val finished = AtomicBoolean(false)

            group.ponderHit(maxMillis = 200, softMillis = Long.MAX_VALUE)

            val worker =
                thread(isDaemon = true) {
                    group.search(Search.MAX_DEPTH)
                    finished.set(true)
                }

            worker.join(5_000)

            finished.get() shouldEqual true
        }

        test("a clock handed over and then cleared does not carry into the next search") {
            val search = Search(chess(kiwipete))
            val finished = AtomicBoolean(false)

            search.ponderHit(maxMillis = 100, softMillis = Long.MAX_VALUE)
            search.clearPonderHit()

            val worker =
                thread(isDaemon = true) {
                    search.search(Search.MAX_DEPTH)
                    finished.set(true)
                }

            Thread.sleep(700)
            finished.get() shouldEqual false

            search.stop()
            worker.join(5_000)

            finished.get() shouldEqual true
        }

        test("the mark to aim at is handed over with the clock, and ends the search at the next iteration") {
            val search = Search(chess(kiwipete))
            val finished = AtomicBoolean(false)
            val worker =
                thread(isDaemon = true) {
                    search.search(Search.MAX_DEPTH)
                    finished.set(true)
                }

            Thread.sleep(500)
            finished.get() shouldEqual false

            search.ponderHit(maxMillis = Long.MAX_VALUE, softMillis = 100)
            worker.join(10_000)

            finished.get() shouldEqual true
        }
    })
