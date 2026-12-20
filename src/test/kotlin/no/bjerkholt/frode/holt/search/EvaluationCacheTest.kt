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
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.Polyglot
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.eval.Evaluators
import no.bjerkholt.frode.holt.eval.StaticEvaluator

internal class EvaluationCacheTest :
    FunSpec({
        val key = Polyglot(0x1234_5678_9ABC_DEF0L)
        val middlegame = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R"
        val positions =
            listOf(
                "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
                "$middlegame w KQkq - 0 1",
                "$middlegame b KQkq - 0 1",
                "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1",
            )

        test("an evaluation written down is read back") {
            val cache = EvaluationCache()

            for (cp in listOf(0, 1, -1, 250, -250, Score.MAX_EVAL.cp, -Score.MAX_EVAL.cp)) {
                cache.put(key, Score(cp))
                cache.get(key) shouldEqual Score(cp)
            }
        }

        test("nothing is read back where nothing was written down, not even for a key of nought") {
            val cache = EvaluationCache()

            for (unknown in listOf(0L, 1L, 0xFFFFL, Long.MIN_VALUE, key.key)) {
                cache.get(Polyglot(unknown)) shouldEqual Score.NONE
            }
        }

        test("a key a single bit away is another position") {
            val cache = EvaluationCache()
            cache.put(key, Score(42))

            for (bit in 0 ..< 64) {
                cache.get(Polyglot(key.key xor (1L shl bit))) shouldEqual Score.NONE
            }
        }

        test("the last of two positions that share an entry is the one kept") {
            val cache = EvaluationCache()
            val sharing = Polyglot(key.key xor Long.MIN_VALUE)
            cache.put(key, Score(42))
            cache.put(sharing, Score(-7))

            cache.get(key) shouldEqual Score.NONE
            cache.get(sharing) shouldEqual Score(-7)
        }

        test("a search evaluates a position it has seen as the network does") {
            for (fen in positions) {
                val asked = Evaluators.DEFAULT.of(DefaultChess(FEN(fen))).evaluate()
                val search = Search(DefaultChess(FEN(fen)))

                search.evaluate() shouldEqual asked
                search.search(Depth(6))
                search.evaluate() shouldEqual asked
                search.evaluate() shouldEqual asked
            }
        }

        test("a search that keeps its evaluations is the same search, and asks the network less") {
            for (fen in positions) {
                var asked = 0L
                val counting = Evaluators { position ->
                    val real = Evaluators.DEFAULT.of(position)
                    StaticEvaluator {
                        asked++
                        real.evaluate()
                    }
                }

                fun searched(cached: Boolean): Pair<SearchResult, Long> {
                    asked = 0
                    val options = SearchOptions(evaluationCache = cached)
                    return Search(DefaultChess(FEN(fen)), counting, options = options).search(Depth(8)) to asked
                }

                val (with, askedWith) = searched(cached = true)
                val (without, askedWithout) = searched(cached = false)

                with shouldEqual without
                askedWith shouldBeLessThan askedWithout
            }
        }
    })
