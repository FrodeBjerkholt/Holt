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
import io.kotest.datatest.withTests
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.equals.shouldEqual

/**
 * That the cheap answer and the honest one always agree.
 *
 * [DefaultPosition.hasLegalMove] settles most positions without generating anything, which is only safe while it never
 * says yes to a position that has no moves: a wrong yes turns a mate or a stalemate into an ordinary position and the
 * search scores it as though the game went on.
 *
 * Every test here asks the cheap question **before** touching the move list. Asking the other way round would fill the
 * list first, and the cheap path would never run.
 */
internal class HasLegalMoveTest :
    FunSpec({
        fun board(fen: String): DefaultChess = DefaultChess().apply { load(FEN(fen)) }

        /** The cheap answer first and the list afterwards, which is the only order that tests anything. */
        fun agreesOn(position: DefaultChess): Boolean {
            val cheap = position.hasLegalMove()

            return cheap == position.legalMoves.isNotEmpty()
        }

        fun walk(position: DefaultChess, depth: Int): Int {
            if (depth == 0) return 1

            var visited = 0

            position.legalMoves
                .map { it }
                .forEach { move ->
                    position.make(move)

                    agreesOn(position) shouldEqual true
                    visited += walk(position, depth - 1)

                    position.unmake()
                }

            return visited
        }

        withTests(
            nameFn = { "the cheap answer and the move list agree at every position reachable from ${it.first}" },
            listOf(
                FEN.STARTING_POSITION.string to 4,
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -" to 3,
                "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -" to 4,
                "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -" to 3,
                "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -" to 3,
                // Endgames, where positions with few moves and none at all actually turn up.
                "8/8/8/4k3/8/8/4P3/4K3 w - -" to 5,
                "8/k7/8/8/8/8/8/K6R w - -" to 5,
            ),
        ) { (fen, depth) ->
            val position = board(fen)

            agreesOn(position) shouldEqual true
            walk(position, depth) shouldBeGreaterThan 0
        }

        withTests(
            nameFn = { "a position with no move at all is not talked into one: ${it.first}" },
            listOf(
                // Stalemates. The cheap path must fall through to the list and come back empty
                // rather than finding a move that is not there.
                "7k/5Q2/6K1/8/8/8/8/8 b - -" to "stalemate, queen and king",
                "k7/8/1Q6/8/8/8/8/7K b - -" to "stalemate, boxed in the corner",
                "5bnr/4p1pq/4Qpkr/7p/2P4P/8/PP1PPPP1/RNB1KBNR b KQ -" to "stalemate with pieces on",
                // The king has d1 and f1 taken from it by a pawn rather than by a piece, which is
                // the shape the cheap tests are least equipped to see and so most need to miss.
                "8/8/8/8/8/4k3/4p3/4K3 w - -" to "stalemate, the king hemmed in by a pawn",
                // Mates, where the answer is also no and the reason is different.
                "R5k1/5ppp/8/8/8/8/8/6K1 b - -" to "back rank mate",
                "rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq -" to "fool's mate",
            ),
        ) { (fen, _) ->
            val position = board(fen)

            position.hasLegalMove() shouldEqual false
            position.legalMoves.isEmpty() shouldEqual true
            position.gameState.finished shouldEqual true
        }

        test("a position whose only move is en passant is not called a stalemate") {
            // Black's king has nowhere to go, its pawn on b4 is blocked by the one on b3 and has
            // nothing to capture on a3. The single move on the board is b4 takes c4 in passing.
            // The cheap tests know nothing about en passant, so this position can only come back
            // right by falling through to the list, which is exactly what is being checked.
            val position = board("8/8/8/8/1pP5/1P6/7R/k1K5 b - c3")

            position.hasLegalMove() shouldEqual true
            position.legalMoves.map { it.toString() } shouldEqual listOf("b4c3")
        }

        test("a position whose only move is a king move is not called a stalemate") {
            // The cheap path deliberately does not look at king moves, since knowing where a king
            // may go means working out what the other side attacks. So this too has to fall
            // through to the list.
            val position = board("7k/8/8/8/8/8/5QP1/6K1 b - -")

            position.hasLegalMove() shouldEqual true
            position.legalMoves.isNotEmpty() shouldEqual true
        }

        test("a position in check is settled by the list rather than guessed at") {
            // In check the cheap tests are skipped outright: a piece that is free to move in an
            // ordinary position may be quite unable to move while its king is attacked.
            val position = board("rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq -")

            position.checkers.isNotEmpty() shouldEqual true
            position.hasLegalMove() shouldEqual false
        }
    })
