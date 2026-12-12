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
package no.bjerkholt.frode.holt.core

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual

/** [Move.toSAN] writes what [MoveList.get] reads, and writes it the way the notation is written. */
internal class SANWritingTest :
    FunSpec({
        fun Position.move(text: String): Move = legalMoves.first { it.toString() == text }

        fun Position.san(text: String): String = move(text).toSAN(this).toString()

        /** Every move of the tree under [position] reads back as itself, and as nothing else. */
        fun roundTrip(position: DefaultChess, depth: Int) {
            position.legalMoves
                .map { it }
                .forEach { move ->
                    val san = move.toSAN(position)
                    val info = san.toInfo()

                    position.legalMoves.count { it.matches(info, position) } shouldEqual 1
                    position.legalMoves.get(san, position) shouldEqual move

                    if (depth > 1) {
                        position.make(move)
                        roundTrip(position, depth - 1)
                        position.unmake()
                    }
                }
        }

        test("a pawn move is its square, a piece move its letter and its square, and a king move the same") {
            val start = DefaultChess(FEN.STARTING_POSITION)

            start.san("e2e4") shouldEqual "e4"
            start.san("g1f3") shouldEqual "Nf3"
            DefaultChess(FEN("4k3/8/8/8/8/8/8/4K3 w - - 0 1")).san("e1e2") shouldEqual "Ke2"
        }

        test("a capture has an x, a pawn's with the file it comes from, and en passant is a capture too") {
            val knight = DefaultChess(FEN("rnbqkb1r/pppp1ppp/5n2/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3"))
            val pawn = DefaultChess(FEN("rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR w KQkq d6 0 2"))
            val enPassant = DefaultChess(FEN("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1"))

            knight.san("f3e5") shouldEqual "Nxe5"
            pawn.san("e4d5") shouldEqual "exd5"
            enPassant.san("e5d6") shouldEqual "exd6"
        }

        test("two pieces that could go to the same square are told apart by file, then by rank, then by both") {
            val knights = DefaultChess(FEN("4k3/8/8/8/8/5N2/8/1N2K3 w - - 0 1"))
            val rooks = DefaultChess(FEN("4k3/8/8/R7/8/8/8/R3K3 w - - 0 1"))
            val queens = DefaultChess(FEN("1k6/8/8/8/4Q2Q/8/8/K6Q w - - 0 1"))

            knights.san("b1d2") shouldEqual "Nbd2"
            knights.san("f3d2") shouldEqual "Nfd2"
            rooks.san("a1a3") shouldEqual "R1a3"
            rooks.san("a5a3") shouldEqual "R5a3"
            queens.san("e4e1") shouldEqual "Qee1"
            queens.san("h1e1") shouldEqual "Q1e1"
            queens.san("h4e1") shouldEqual "Qh4e1"
        }

        test("a promotion names its piece after an equals sign, and a check or a mate is marked") {
            val promotion = DefaultChess(FEN("4k3/P7/8/8/8/8/8/4K3 w - - 0 1"))
            val check = DefaultChess(FEN("4k3/8/8/8/8/8/8/R3K3 w - - 0 1"))
            val mate = DefaultChess(FEN("6k1/5ppp/8/8/8/8/8/R5K1 w - - 0 1"))

            promotion.san("a7a8q") shouldEqual "a8=Q+"
            promotion.san("a7a8n") shouldEqual "a8=N"
            check.san("a1a8") shouldEqual "Ra8+"
            mate.san("a1a8") shouldEqual "Ra8#"
        }

        test("castling is written with the letter O, to either side") {
            val both = DefaultChess(FEN("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1"))

            both.san("e1g1") shouldEqual "O-O"
            both.san("e1c1") shouldEqual "O-O-O"
        }

        test("a castle that gives check or mate is marked as any move is") {
            // The rook lands on the f file, open up to the king on f8.
            val check = DefaultChess(FEN("5k2/8/8/8/8/8/8/4K2R w K - 0 1"))
            // The rook lands on d1 and the king on c1, which takes c2, the one square the black
            // king had left.
            val mate = DefaultChess(FEN("8/8/8/8/2p5/2pkp1N1/8/R3K3 w Q - 0 1"))

            check.san("e1g1") shouldEqual "O-O+"
            mate.san("e1c1") shouldEqual "O-O-O#"
        }

        test("every move of a tree reads back as itself and as no other move, and the board is left as it was") {
            listOf(
                    FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -") to 2,
                    FEN("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -") to 2,
                    FEN("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -") to 3,
                    FEN("1k6/8/8/8/4Q2Q/8/8/K6Q w - - 0 1") to 1,
                    FEN("5k2/8/8/8/8/8/8/4K2R w K - 0 1") to 1,
                    FEN("8/8/8/8/2p5/2pkp1N1/8/R3K3 w Q - 0 1") to 1,
                )
                .forEach { (fen, depth) ->
                    val position = DefaultChess(fen)
                    val before = position.zobristKey

                    roundTrip(position, depth)

                    position.zobristKey shouldEqual before
                }
        }
    })
