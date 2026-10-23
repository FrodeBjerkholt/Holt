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
package no.bjerkholt.frode.holt.eval

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual
import kotlin.random.Random
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.search.Search

internal class AccumulatorTest :
    FunSpec({
        val kiwipete = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"

        /** Checks the sums the board keeps against sums built from nothing for the board as it stands. */
        fun checkSums(chess: DefaultChess, network: Network) {
            val kept = chess.accumulator!!
            kept.freshen(chess)
            val fresh = Accumulator(network, refreshCache = false, stacked = false).also { it.refresh(chess) }

            kept.white.toList() shouldEqual fresh.white.toList()
            kept.black.toList() shouldEqual fresh.black.toList()
        }

        listOf(1, 4, 8).forEach { buckets ->
            test(
                "sums kept by ply and worked out only when asked for are the sums built from nothing, $buckets buckets"
            ) {
                val network = randomBucketNetwork(kingBuckets = buckets)
                val chess = DefaultChess(FEN(kiwipete))
                Evaluators.of(network).of(chess, chess.whiteSide, chess.blackSide)
                val random = Random(17)
                val nulls = ArrayDeque<Boolean>()

                chess.accumulator!!.stacked shouldEqual true

                repeat(2000) {
                    if (chess.gameState.finished || (nulls.isNotEmpty() && random.nextInt(3) == 0)) {
                        if (nulls.removeLast()) chess.unmakeNull() else chess.unmake()
                    } else if (chess.checkers.isEmpty() && random.nextInt(10) == 0) {
                        chess.makeNull()
                        nulls.addLast(true)
                    } else {
                        val moves = chess.legalMoves
                        // Kings are moved more often than chance would, since a king crossing into
                        // another bucket is what makes a ply to be built again.
                        val kingMoves = moves.toList().filter { chess.getPiece(it.from).type == PieceType.KING }
                        val move =
                            if (kingMoves.isNotEmpty() && random.nextInt(3) == 0)
                                kingMoves[random.nextInt(kingMoves.size)]
                            else moves[random.nextInt(moves.size)]
                        chess.make(move)
                        nulls.addLast(false)
                    }

                    // Asked for now and then, as a search asks, so that plies are left waiting and
                    // worked out several at a time, or not at all.
                    if (random.nextInt(4) == 0) checkSums(chess, network)
                }
            }
        }

        test("a move taken back from before the sums were set up has them built again from the board") {
            val network = randomBucketNetwork()
            val chess = DefaultChess(FEN(kiwipete))
            val plies = 6

            // King moves where there are any, castling among them, so that the plies taken back
            // cross from one bucket to another.
            repeat(plies) {
                val moves = chess.legalMoves.toList()
                chess.make(moves.firstOrNull { chess.getPiece(it.from).type == PieceType.KING } ?: moves.first())
            }
            Evaluators.of(network).of(chess, chess.whiteSide, chess.blackSide)

            repeat(plies) {
                chess.unmake()
                checkSums(chess, network)
            }
        }

        listOf(1, 4).forEach { buckets ->
            test(
                "a search keeping the sums by ply visits the very nodes it visits keeping them move by move, $buckets"
            ) {
                val network = randomBucketNetwork(kingBuckets = buckets)

                fun nodes(stacked: Boolean): Long =
                    Search(DefaultChess(FEN(kiwipete)), Evaluators.of(network, stacked = stacked))
                        .search(Depth(7))
                        .nodes

                nodes(stacked = true) shouldEqual nodes(stacked = false)
            }
        }
    })
