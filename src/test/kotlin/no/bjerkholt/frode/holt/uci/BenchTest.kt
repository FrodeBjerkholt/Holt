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
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.string.shouldMatch
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN

internal class BenchTest :
    FunSpec({
        test("every position has a move to search") {
            Bench.POSITIONS.forEach { fen -> DefaultChess(FEN(fen)).hasLegalMove().shouldBeTrue() }
        }

        test("the same depth searches the same nodes every time") {
            Bench().run(Depth(3)).nodes shouldEqual Bench().run(Depth(3)).nodes
        }

        test("a deeper bench searches more") {
            Bench().run(Depth(3)).nodes shouldBeGreaterThan Bench().run(Depth(2)).nodes
        }

        test("a line is reported for every position, and the totals add them up") {
            val lines = mutableListOf<String>()
            val result = Bench().run(Depth(2)) { lines.add(it) }

            lines shouldHaveSize Bench.POSITIONS.size
            lines.sumOf { line -> line.split(" ")[4].toLong() } shouldEqual result.nodes
        }

        test("the speed is the nodes over the time, and the nodes alone where no time was read") {
            BenchResult(nodes = 3000, millis = 1500).nodesPerSecond shouldEqual 2000
            BenchResult(nodes = 3000, millis = 0).nodesPerSecond shouldEqual 3000
        }

        test("the engine answers bench with the nodes and the speed, at the depth asked for") {
            val engine = TestEngine().send("bench 2")

            engine.lines.last() shouldMatch Regex("bench depth 2: \\d+ nodes \\d+ nps")
        }
    })
