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
 * The positions the tactical list is checked in: the perft positions, with their castling, promotions and pins, a
 * capture en passant that is and one that is not allowed, a check, a double check, and promotions by pushing.
 */
private val POSITIONS =
    listOf(
        "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -",
        "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -",
        "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -",
        "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -",
        "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -",
        "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -",
        "rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6",
        "8/8/8/8/k2pP2R/8/8/4K3 b - e3",
        "8/8/8/KP1pP2r/8/8/8/4k3 w - d6",
        "4k3/8/8/8/8/8/8/R3K3 w - -",
        "r3k2r/8/8/8/8/8/8/R3K2R w KQkq -",
        "4k3/4q3/8/2p5/3pR3/8/8/6K1 w - -",
        "rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq -",
        "4k3/8/8/8/8/8/4r3/R3K2r w Q -",
        "7k/4P3/8/8/8/8/7P/4K3 w - -",
        "1n2k3/2P5/8/8/8/8/8/4K3 w - -",
        "4k3/8/8/8/8/5n2/4r3/4K3 w - -",
    )

/** Whether [move] changes the material on the board, as the search asks it; castling is the king onto its own rook. */
private fun Position.changesMaterial(move: Move): Boolean =
    move.type != MoveType.CASTLING &&
        (getPiece(move.to) != Piece.NONE || move.type == MoveType.EN_PASSANT || move.type == MoveType.PROMOTION)

/** The legal moves with the quiet ones left out, written as the list writes itself. */
private fun Position.legalMovesThatChangeMaterial(): String = legalMovesWhere { changesMaterial(it) }

/** The legal moves with the ones that change material left out, written as the list writes itself. */
private fun Position.legalMovesThatKeepMaterial(): String = legalMovesWhere { !changesMaterial(it) }

private fun Position.legalMovesWhere(kept: (Move) -> Boolean): String {
    val legal = legalMoves

    return (0 ..< legal.size).map { legal[it] }.filter(kept).joinToString(", ", "[", "]")
}

/** Checks the position and every position within [depth] plies of it, and counts them. */
private fun checkTree(chess: DefaultChess, depth: Int): Int {
    chess.tacticalMoves.toString() shouldEqual chess.legalMovesThatChangeMaterial()
    chess.quietMoves.toString() shouldEqual chess.legalMovesThatKeepMaterial()

    if (depth == 0) return 1

    val legal = chess.legalMoves
    val moves = (0 ..< legal.size).map { legal[it] }
    var checked = 1

    for (move in moves) {
        chess.make(move)
        checked += checkTree(chess, depth - 1)
        chess.unmake()
    }

    return checked
}

internal class TacticalMovesTest :
    FunSpec({
        withTests(
            nameFn = { "the tactical moves of $it are the legal moves that change material, in their order" },
            POSITIONS,
        ) { fen ->
            val chess = DefaultChess(FEN(fen))

            chess.tacticalMoves.toString() shouldEqual chess.legalMovesThatChangeMaterial()
        }

        withTests(
            nameFn = { "the quiet moves of $it are the legal moves that leave material alone, in their order" },
            POSITIONS,
        ) { fen ->
            val chess = DefaultChess(FEN(fen))

            chess.quietMoves.toString() shouldEqual chess.legalMovesThatKeepMaterial()
        }

        test("and so at every position three plies deep from the perft positions") {
            var checked = 0

            POSITIONS.take(6).forEach { fen -> checked += checkTree(DefaultChess(FEN(fen)), 3) }

            checked shouldBeGreaterThan 100_000
        }

        test("the lists are worked out once and kept, and again after a move") {
            val chess = DefaultChess(FEN(POSITIONS[1]))
            val before = chess.tacticalMoves.toString()
            val quietBefore = chess.quietMoves.toString()

            chess.tacticalMoves.toString() shouldEqual before
            chess.quietMoves.toString() shouldEqual quietBefore

            chess.make(chess.legalMoves[0])
            chess.tacticalMoves.toString() shouldEqual chess.legalMovesThatChangeMaterial()
            chess.quietMoves.toString() shouldEqual chess.legalMovesThatKeepMaterial()
            chess.unmake()

            chess.tacticalMoves.toString() shouldEqual before
            chess.quietMoves.toString() shouldEqual quietBefore
        }
    })
