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
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.equals.shouldEqual

/** The lines of the last iteration a search reported, by their `multipv` number, each as the words after `pv`. */
private fun List<String>.lastLines(): Map<Int, List<String>> {
    val depth = filter { it.startsWith("info depth ") }.maxOf { it.split(" ")[2].toInt() }

    return filter { it.startsWith("info depth $depth ") && " multipv " in it }
        .associate { line ->
            val words = line.split(" ")

            words[words.indexOf("multipv") + 1].toInt() to words.drop(words.indexOf("pv") + 1)
        }
}

internal class UciMultiPvTest :
    FunSpec({
        test("the engine offers MultiPV, one line by default") {
            val engine = TestEngine().send("uci")

            engine.lines shouldContain "option name MultiPV type spin default 1 min 1 max ${Uci.MAX_MULTI_PV}"
        }

        test("with one line the reports carry no multipv, as before") {
            val said = TestEngine().send("position startpos").think("go depth 5")

            said.any { it.startsWith("info depth") && " multipv " in it } shouldEqual false
        }

        test("each of the best moves is reported under its number, and the first line is the move played") {
            val engine =
                TestEngine().send("setoption name RandomizeRootMoves value false", "setoption name MultiPV value 3")
            val said = engine.send("position startpos").think("go depth 6")
            val lines = said.lastLines()

            lines.keys shouldEqual setOf(1, 2, 3)
            lines.values.map { it.first() }.toSet().size shouldEqual 3
            engine.bestMove shouldEqual lines.getValue(1).first()
        }

        test("the lines are reported best first, in every iteration") {
            val said = TestEngine().send("setoption name MultiPV value 5", "position startpos").think("go depth 7")
            val reports = said.filter { " multipv " in it && "score cp " in it }

            reports.size shouldEqual 5 * 7

            // Five lines to an iteration, each with a lower score than the one before or the same.
            reports.chunked(5).forEach { iteration ->
                val scores = iteration.map { it.substringAfter("score cp ").substringBefore(" ").toInt() }

                scores shouldEqual scores.sortedDescending()
                iteration.map { it.substringAfter("multipv ").substringBefore(" ").toInt() } shouldEqual
                    listOf(1, 2, 3, 4, 5)
            }
        }

        test("a position with fewer moves than lines asked for reports the moves it has") {
            // The black king has one move, to b8.
            val engine = TestEngine().send("setoption name MultiPV value 4")
            val said = engine.send("position fen k7/7R/1K6/8/8/8/8/8 b - - 0 1").think("go depth 4")

            said.lastLines().keys shouldEqual setOf(1)
            engine.bestMove shouldEqual "a8b8"
        }

        test("lines are found on several threads too, and a mate on the first line does not end the search early") {
            val engine = TestEngine().send("setoption name Threads value 2", "setoption name MultiPV value 2")
            val said = engine.send("position fen 6k1/5ppp/8/8/8/8/8/R6K w - -").think("go depth 6")
            val lines = said.lastLines()
            val linesAtDepth =
                said.filter { it.startsWith("info depth ") }.groupingBy { it.split(" ")[2].toInt() }.eachCount()

            lines.keys shouldEqual setOf(1, 2)
            lines.getValue(1).first() shouldEqual "a1a8"
            engine.bestMove shouldEqual "a1a8"

            // Both lines are said at every depth the search reaches, and it reaches well past
            // depth one, where a search for a single line stops on finding the mate. Not asked
            // is that it reaches depth 6: the first of the two threads to finish its iteration
            // to depth 6 stops the other, and which that is is a race, so the thread that
            // reports says depth 6 only in the runs it wins. Asked for as it was, the test
            // failed one run in thirty.
            linesAtDepth.values.toSet() shouldEqual setOf(2)
            linesAtDepth.keys.max() shouldBeGreaterThan 3
        }

        test("a search stopped in the middle of its lines still answers with a move") {
            val engine = TestEngine().send("setoption name MultiPV value 5", "position startpos")

            engine.uci.handle("go infinite")
            Thread.sleep(300)
            engine.uci.handle("stop")
            engine.uci.awaitSearch()

            engine.lines.last().startsWith(TestEngine.BEST_MOVE) shouldEqual true
            engine.bestMove.length shouldEqual 4
        }
    })
