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
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.equals.shouldNotEqual
import io.kotest.matchers.longs.shouldBeLessThan
import io.kotest.matchers.string.shouldMatch
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.load
import no.bjerkholt.frode.holt.core.moveFor

/** Waits up to [millis] for [condition], which another thread is expected to bring about. */
private fun waitUntil(millis: Long = 10_000, condition: () -> Boolean): Boolean {
    val until = System.nanoTime() + millis * 1_000_000

    while (System.nanoTime() < until) {
        if (condition()) return true

        Thread.sleep(10)
    }

    return condition()
}

private fun TestEngine.said(prefix: String): Boolean = synchronized(lines) { lines.any { it.startsWith(prefix) } }

/**
 * Pondering is thinking about the move the opponent is expected to play while they think about it. The protocol has
 * the engine hold its answer back until the GUI says how that went, however soon it has finished, and start the clock
 * only when the expected move has been played.
 */
internal class UciPonderTest :
    FunSpec({
        val startpos = "position startpos moves e2e4 e7e5"

        test("the engine says it can ponder, and a go can ask for it") {
            TestEngine().send("uci").lines shouldContain "option name Ponder type check default false"

            Limits.parse("ponder wtime 1000 btime 1000".split(" ")).ponder shouldEqual true
            Limits.parse("wtime 1000 btime 1000".split(" ")).ponder shouldEqual false
        }

        test("a search that is pondering does not answer when it has run out of depth, only when the GUI says") {
            val engine = TestEngine().send(startpos, "go ponder depth 3")

            waitUntil { engine.said("info depth 3") } shouldEqual true

            // Long enough for a search of three plies to have long finished and answered, had it
            // been allowed to.
            Thread.sleep(500)
            engine.said("bestmove") shouldEqual false

            engine.send("ponderhit")
            engine.uci.awaitSearch()

            engine.said("bestmove") shouldEqual true
        }

        test("a stop while pondering is answered with a move, as every stop is") {
            val engine = TestEngine().send(startpos, "go ponder wtime 60000 btime 60000")

            waitUntil { engine.said("info depth 2") } shouldEqual true
            engine.said("bestmove") shouldEqual false

            engine.send("stop")

            engine.said("bestmove") shouldEqual true
        }

        test("the clock does not run while pondering, and runs from the ponderhit") {
            val engine = TestEngine().send(startpos, "go ponder movetime 300")

            // Three times the time the move is allowed, and still searching.
            waitUntil { engine.said("info depth 4") } shouldEqual true
            Thread.sleep(900)
            engine.said("bestmove") shouldEqual false

            val hit = System.nanoTime()
            engine.send("ponderhit")
            engine.uci.awaitSearch()
            val took = (System.nanoTime() - hit) / 1_000_000

            engine.said("bestmove") shouldEqual true
            took shouldBeLessThan 3_000L
        }

        test("a ponderhit sent straight after the go is not lost to a search that has not begun") {
            val engine = TestEngine().send(startpos)

            repeat(20) {
                synchronized(engine.lines) { engine.lines.clear() }

                // No pause between the two, as a GUI sends them, so the ponderhit may be handled
                // before the search
                // thread has run at all.
                engine.send("go ponder movetime 100", "ponderhit")

                val answered = waitUntil(3_000) { engine.said("bestmove") }

                if (!answered) engine.send("stop")

                answered shouldEqual true
            }
        }

        test("a ponderhit with nothing being pondered is taken and ignored") {
            val engine = TestEngine().send(startpos, "ponderhit")

            engine.lines.size shouldEqual 0

            engine.think("go depth 3").any { it.startsWith("bestmove") } shouldEqual true
        }

        test("a search that was stopped while pondering leaves the engine ready for the next go") {
            val engine = TestEngine().send(startpos, "go ponder")

            waitUntil { engine.said("info depth 2") } shouldEqual true
            engine.send("stop")

            engine.think("go depth 3").any { it.startsWith("bestmove") } shouldEqual true
        }

        test("the reply the search expects is named after the move when the GUI has said it will ponder") {
            val engine = TestEngine().send("setoption name Ponder value true", "position startpos")
            val answer = engine.think("go depth 8").last { it.startsWith("bestmove") }

            val match = Regex("bestmove (\\S+) ponder (\\S+)").matchEntire(answer)
            match shouldNotEqual null

            val game = DefaultChess().apply { load(FEN.STARTING_POSITION) }
            val first = game.moveFor(match!!.groupValues[1])

            first shouldNotEqual Move.NONE
            game.make(first)
            game.moveFor(match.groupValues[2]) shouldNotEqual Move.NONE
        }

        test("without the option the answer is the move alone") {
            val engine = TestEngine().send("position startpos")
            val answer = engine.think("go depth 8").last { it.startsWith("bestmove") }

            answer shouldMatch Regex("bestmove [a-h][1-8][a-h][1-8][nbrq]?")
        }

        test("the book is no reason to answer early while pondering either") {
            val engine = TestEngine().send(startpos)

            // No book is loaded, so the position is searched; the point is that nothing is said
            // early.
            engine.send("setoption name OwnBook value true", "go ponder depth 2")
            waitUntil { engine.said("info depth 2") } shouldEqual true
            engine.said("bestmove") shouldEqual false

            engine.send("stop")

            engine.said("bestmove") shouldEqual true
        }
    })
