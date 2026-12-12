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

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withTests
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.equals.shouldEqual
import kotlin.math.sign
import kotlin.random.Random
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.DefaultGameState
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.MAX_PLY
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.core.toFEN
import no.bjerkholt.frode.holt.syzygy.SYZYGY_PATH
import no.bjerkholt.frode.holt.syzygy.SyzygyProbe
import no.bjerkholt.frode.holt.syzygy.TWO_KNIGHTS_ROUND_TRIP
import no.bjerkholt.frode.holt.syzygy.TWO_KNIGHTS_WON
import no.bjerkholt.frode.holt.syzygy.Tablebases
import no.bjerkholt.frode.holt.syzygy.randomPosition
import no.bjerkholt.frode.holt.syzygy.tablebasesPresent

/**
 * Six pieces, one capture from five: the king takes the loose rook, and every position after that is in the tables.
 * The only thing of white's attacked is the d pawn, by that same rook, so there is no better move to find first.
 */
internal const val INTO_THE_TABLES = "8/8/4k3/7p/2R5/3P4/3r4/4K3 w - - 0 1"

internal class SyzygySearchTest :
    FunSpec({
        val tablebases = if (tablebasesPresent) Tablebases.open(SYZYGY_PATH) else null

        afterSpec { tablebases?.close() }

        withTests(
            nameFn = { "a search from a root in the tables plays a move keeping the result, in $it positions" },
            listOf("KQvKR", "KRPvKR", "KPPvKP", "KBNvK", "KNPvKB"),
        ) { material ->
            if (!tablebasesPresent) return@withTests

            val random = Random(material.hashCode() + 2)
            var checked = 0

            while (checked < 10) {
                val chess = randomPosition(material, random) ?: continue
                if (chess.gameState.finished) continue

                val probe = SyzygyProbe(tablebases!!, chess)
                val result = probe.probeWdl()

                // A budget far too small to work these out by searching, so that a move keeping the
                // result can only have come from the tables.
                val played = Search(chess, tablebases = tablebases).search(SearchBudget(nodes = 2_000)).bestMove

                chess.make(played)
                val after =
                    if (chess.legalMoves.isEmpty()) {
                        if (chess.checkers.isNotEmpty()) -1 else 0
                    } else {
                        probe.probeWdl().sign
                    }
                chess.unmake()

                withClue("${chess.toFEN()} played $played") { -after shouldEqual result.sign }
                checked++
            }
        }

        test("a search capturing its way into the tables looks positions up in them").config(
            enabled = tablebasesPresent
        ) {
            val chess = DefaultChess(FEN(INTO_THE_TABLES))

            val result = ParallelSearch(chess, tablebases = tablebases, threads = 2).search(Depth(6))

            // The king takes the rook at once, or the rook checks first and the king takes it
            // a move later; either wins it, and the search has the tables to tell it so.
            setOf("e1d2", "c4e4") shouldContain result.bestMove.toString()
            result.tablebaseHits shouldBeGreaterThan 0L
        }

        test("a win in the tables is not let go by a third repetition").config(enabled = tablebasesPresent) {
            // Two knights against a pawn, won, and the board standing for the second time. Every
            // move the tables call won used to rank alike here, and the search took the knight to
            // d5 and home again, where the king coming back to f6 brought the board up for the
            // third time: a draw, with a tablebase win on the score line to the last. Ranked by
            // distance once anything has repeated, the game is played out to mate, each side
            // searching two thousand nodes a move with the tables.
            val chess = DefaultChess(FEN(TWO_KNIGHTS_WON))
            TWO_KNIGHTS_ROUND_TRIP.forEach { uci -> chess.make(chess.legalMoves.first { it.toString() == uci }) }

            val search = Search(chess, tablebases = tablebases)
            var plies = 0

            while (!chess.gameState.finished && plies++ < 400) {
                chess.make(search.search(SearchBudget(nodes = 2_000)).bestMove)
            }

            withClue("after $plies plies at ${chess.toFEN()}") {
                chess.gameState shouldEqual DefaultGameState.WHITE_WIN
            }
        }

        test("a search given no tables looks nothing up") {
            val chess = DefaultChess(FEN(INTO_THE_TABLES))

            Search(chess).search(Depth(6)).tablebaseHits shouldEqual 0L
        }

        test("a win found in the tables scores below every mate and is not itself a mate") {
            Score.TABLEBASE_WIN.isMate shouldEqual false
            (Score.TABLEBASE_WIN - MAX_PLY + 1).isDecisive shouldEqual true
            // The slowest mate the search reports still outranks the fastest tablebase win.
            Score.LONGEST_MATE shouldBeGreaterThan Score.TABLEBASE_WIN
        }
    })
