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

import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.eval.Evaluators
import no.bjerkholt.frode.holt.search.Deadline
import no.bjerkholt.frode.holt.search.ParallelSearch
import no.bjerkholt.frode.holt.search.SearchBudget
import no.bjerkholt.frode.holt.search.TranspositionTable
import no.bjerkholt.frode.holt.search.millisSince

/**
 * `bench [depth]`: searches a fixed set of positions to a fixed depth, each on one thread from an emptied table, and
 * reports what it took.
 *
 * The node count is a signature of the build: the same on every machine for one search, and different as soon as the
 * search changes, so a commit message can carry it and a reader can tell at once whether a change was meant to alter
 * the search or only to speed it up. The speed is the machine's and the afternoon's, and is for setting two builds run
 * one after the other on the same machine against each other. The positions run from the opening to the pawn ending,
 * most of them ones the tests already search, since a bench ought to run the engine through everything it does and not
 * only through middlegames.
 */
class Bench(
    private val evaluators: Evaluators = Evaluators.DEFAULT,
    /** The size of the table searched in. The signature is the count with [HASH_MEGABYTES]; warming up wants less. */
    private val megabytes: Int = HASH_MEGABYTES,
) {

    /**
     * Searches every position to [depth], handing a line about each to [report] as it finishes, and answers the
     * totals. With a [deadline] a position is left where the moment comes and those after it are not begun, which is
     * for warming up; the signature is the count of a run without one.
     */
    fun run(
        depth: Depth = DEFAULT_DEPTH,
        deadline: Deadline = Deadline.NEVER,
        report: (String) -> Unit = {},
    ): BenchResult {
        val table = TranspositionTable(megabytes)
        var nodes = 0L
        val started = System.nanoTime()

        POSITIONS.forEachIndexed { index, fen ->
            if (deadline.hasPassed()) return@forEachIndexed

            // Each position starts from nothing, or the count would depend on the order they come
            // in.
            table.clear()

            val result =
                ParallelSearch(DefaultChess(FEN(fen)), evaluators, table, threads = 1)
                    .search(SearchBudget(depth, maxMillis = deadline.millisLeft()))
            nodes += result.nodes

            report("info string bench ${index + 1}/${POSITIONS.size} ${result.nodes} nodes ${result.bestMove} $fen")
        }

        return BenchResult(nodes, millisSince(started))
    }

    companion object {
        /**
         * Deep enough that the positions take five or six seconds together on the laptop the engine is developed on,
         * which is what a check between two builds wants: the first positions pay for the virtual machine's compiling,
         * and a run over in two seconds would be measuring mostly that.
         */
        val DEFAULT_DEPTH = Depth(14)

        /** The table a match gives the engine, so that the count is the one the games are played with. */
        const val HASH_MEGABYTES = 64

        /**
         * The positions, from the starting position through the perft positions, three middlegames and a tactic to
         * five endings, with castling rights and promotions among them.
         */
        val POSITIONS =
            listOf(
                "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -",
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -",
                "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -",
                "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -",
                "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -",
                "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -",
                "r4rk1/pp2qpp1/2pRb2p/4P3/2p5/2Q1PN2/PP3PPP/4K2R w K -",
                "r1bqk1r1/1p1p1n2/p1n2pN1/2p1b2Q/2P1Pp2/1PN5/PB4PP/R4RK1 w q -",
                "rnb1kbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -",
                "6k1/6p1/8/7Q/8/2q5/rr4PP/7K w - -",
                "4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -",
                "8/5k2/4p2p/4P3/B1np1KP1/3b4/8/2B5 b - -",
                "4k3/8/2n5/3b4/4P3/2N5/8/4K3 w - -",
                "r3k2r/8/8/8/8/8/8/R3K2R w KQkq -",
                "1n2k3/2P5/8/8/8/8/8/4K3 w - -",
                "7k/4P3/8/8/8/8/7P/4K3 w - -",
            )
    }
}

/** What a bench came to: the nodes searched in all and the milliseconds they took. */
data class BenchResult(val nodes: Long, val millis: Long) {

    /** Nodes a second over the whole run, or the nodes themselves where the clock read nothing. */
    val nodesPerSecond: Long
        get() = if (millis <= 0) nodes else nodes * 1000 / millis

    /** The line the engine answers `bench` with, in the shape other engines' benches use, `N nodes M nps`. */
    override fun toString(): String = "$nodes nodes $nodesPerSecond nps"
}
