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
import io.kotest.datatest.withTests
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.equals.shouldEqual

internal class PieceSquaresTest :
    FunSpec({
        fun board(fen: String): DefaultChess = DefaultChess().apply { load(FEN(fen)) }

        /**
         * Walks every move to [depth] and checks the carried totals against the board at each one.
         *
         * A perft in all but the counting. What is being tested is not one move but the invariant: that after any
         * sequence of moves and any sequence of taking them back, what the board says it holds and what it has been
         * keeping track of are still the same thing.
         */
        fun walk(position: DefaultChess, depth: Int): Int {
            if (depth == 0) return 1

            var visited = 0

            position.legalMoves
                .map { it }
                .forEach { move ->
                    position.make(move)

                    position.verifyPieceSquares() shouldEqual true
                    visited += walk(position, depth - 1)

                    position.unmake()
                    position.verifyPieceSquares() shouldEqual true
                }

            return visited
        }

        withTests(
            nameFn = { "the totals survive every move and every taking back of one, from ${it.first}" },
            listOf(
                // The starting position, and then the four that perft uses because between them
                // they cover castling, en passant, promotion and capture into promotion. If the
                // totals can be made to drift, they drift here.
                FEN.STARTING_POSITION.string to 3,
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -" to 3,
                "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -" to 4,
                "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -" to 3,
                "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -" to 3,
            ),
        ) { (fen, depth) ->
            val position = board(fen)

            position.verifyPieceSquares() shouldEqual true
            walk(position, depth) shouldBeGreaterThan 0
            position.verifyPieceSquares() shouldEqual true
        }

        test("a null move leaves the totals alone, since nothing was placed or taken") {
            val position = board("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -")

            val middlegame = position.pieceSquares.middlegame
            val endgame = position.pieceSquares.endgame
            val phase = position.pieceSquares.phase

            position.makeNull()
            position.verifyPieceSquares() shouldEqual true
            position.pieceSquares.middlegame shouldEqual middlegame

            position.unmakeNull()
            position.pieceSquares.middlegame shouldEqual middlegame
            position.pieceSquares.endgame shouldEqual endgame
            position.pieceSquares.phase shouldEqual phase
        }

        test("loading a position over another leaves the totals belonging to the second") {
            // The board the tuner uses is loaded over and over. Totals left behind by the position
            // before would be added to every score from then on and never noticed.
            val position = DefaultChess()

            position.load(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))
            position.load(FEN("4k3/8/8/8/8/8/4P3/4K3 w - -"))

            position.verifyPieceSquares() shouldEqual true
            position.pieceSquares shouldEqualTotals board("4k3/8/8/8/8/8/4P3/4K3 w - -").countPieceSquares()
        }

        test("an empty board is worth nothing at all") {
            val counted = DefaultChess().countPieceSquares()

            counted.middlegame shouldEqual 0
            counted.endgame shouldEqual 0
            counted.phase shouldEqual 0
        }

        test("the phase counts the material that holds a game open") {
            // Queens and rooks and minor pieces, and nothing for the pawns or the kings. The
            // opening has more of it than anything a search will reach.
            val opening = board(FEN.STARTING_POSITION.string).pieceSquares.phase
            val bare = board("4k3/8/8/8/8/8/8/4K3 w - -").pieceSquares.phase

            opening shouldEqual PestoEvaluator.TOTAL_PHASE
            bare shouldEqual 0
        }
    })

/** Both halves and the phase, since a drift in one of the three is a drift. */
private infix fun PieceSquares.shouldEqualTotals(other: PieceSquares) {
    middlegame shouldEqual other.middlegame
    endgame shouldEqual other.endgame
    phase shouldEqual other.phase
}
