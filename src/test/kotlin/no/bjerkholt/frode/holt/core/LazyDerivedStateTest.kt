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

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withTests
import io.kotest.matchers.equals.shouldEqual
import kotlin.random.Random

/**
 * What a position works out of itself, its checkers, check mask and pins when it arrives and its moves and the squares
 * they give check from only when asked, has to be what it would have worked out from nothing, however the search came
 * to the position and whatever it asked on the way.
 *
 * A random walk of makes, unmakes and null moves from positions full of captures, promotions, castling in chess and in
 * Chess960, en passant, checks, pins and discovered checks asks some of the lazy values at some plies and not at
 * others, so that a value comes back from an earlier visit to the ply where one was asked there, and is worked out
 * afresh where none was. At every step it is checked against a position set up from the FEN of the one on the board,
 * which has worked nothing out before it is asked, and every unmake has to leave the board as it was before its make,
 * field by field.
 */
internal class LazyDerivedStateTest :
    FunSpec({
        /** Everything a board holds that a make and its unmake must leave as it was, none of it worked out lazily. */
        fun fieldsOf(position: DefaultChess): List<Any> =
            listOf(
                FEN(position).string,
                position.zobristKey.key,
                position.pawnKey.key,
                position.whiteNonPawnKey.key,
                position.blackNonPawnKey.key,
                position.minorKey.key,
                position.toStateValue().data,
                position.pliesPlayed,
                position.checkers,
                position.white,
                position.black,
                position.whitePawns,
                position.whiteKnights,
                position.whiteBishops,
                position.whiteRooks,
                position.whiteQueens,
                position.whiteKing,
                position.blackPawns,
                position.blackKnights,
                position.blackBishops,
                position.blackRooks,
                position.blackQueens,
                position.blackKing,
                position.occupied,
                position.empty,
                position.whiteKingSquare,
                position.blackKingSquare,
                position.bishopsAndQueens,
                position.whiteBishopsAndQueens,
                position.blackBishopsAndQueens,
                position.rooksAndQueens,
                position.whiteRooksAndQueens,
                position.blackRooksAndQueens,
                position.whiteSliders,
                position.blackSliders,
                (0 ..< 64).map { position.getPiece(Square(it)) },
            )

        /** What the position works out of itself, the pins asked before the move list or after it at random. */
        fun derivedOf(position: DefaultPosition, random: Random): List<Any> {
            val pinsFirst = random.nextBoolean()
            val pins =
                if (pinsFirst)
                    listOf(
                        position.checkMask,
                        position.straightPins,
                        position.straightPinsInv,
                        position.diagonalPins,
                        position.diagonalPinsInv,
                    )
                else emptyList()
            val hasMove = position.hasLegalMove()
            val moves = position.legalMoves.toList()
            val checks = moves.map { position.givesCheck(it) }
            val tactical = position.tacticalMoves.toList()
            val quiet = position.quietMoves.toList()

            return listOf(
                position.checkers,
                if (pinsFirst) pins
                else
                    listOf(
                        position.checkMask,
                        position.straightPins,
                        position.straightPinsInv,
                        position.diagonalPins,
                        position.diagonalPinsInv,
                    ),
                hasMove,
                moves,
                checks,
                tactical,
                quiet,
            )
        }

        /** Asks some of the lazy values of the position now, so that they are kept for a later visit to the ply. */
        fun askSome(position: DefaultPosition, random: Random) {
            when (random.nextInt(6)) {
                0 -> position.straightPins
                1 -> position.hasLegalMove()
                2 -> position.legalMoves.firstOrNull()?.let { position.givesCheck(it) }
                3 -> position.tacticalMoves.size
                4 -> position.quietMoves.size
                else -> {}
            }
        }

        withTests(
            nameFn = {
                "a random walk from ${it.first} finds the lazy values and the unmade boards as they should be"
            },
            listOf(
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -" to 1,
                "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -" to 2,
                "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -" to 3,
                "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ -" to 4,
                "rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6" to 5,
                "8/7k/8/4Pp2/8/8/8/1B2K3 w - f6" to 6,
                "4k3/8/8/8/4N3/8/8/4R1K1 w - -" to 7,
                "8/R1P1k3/8/8/8/8/8/6K1 w - -" to 8,
                FEN.chess960(0).string to 9,
                FEN.chess960(518).string to 10,
                FEN.chess960(959).string to 11,
                FEN.chess960(321).string to 12,
            ),
        ) { (fen, seed) ->
            val random = Random(seed)
            val position = DefaultChess(FEN(fen))
            val before = ArrayDeque<List<Any>>()
            val nulls = ArrayDeque<Boolean>()

            repeat(3000) { step ->
                if (random.nextInt(3) == 0) askSome(position, random)

                val fresh = DefaultChess(FEN(position))
                withClue("step $step at $position") {
                    derivedOf(position, random) shouldEqual derivedOf(fresh, Random(step))
                }

                val moves = position.legalMoves.toList()
                val choice = random.nextInt(10)

                if (before.isNotEmpty() && (moves.isEmpty() || before.size >= 14 || choice < 3)) {
                    if (nulls.removeLast()) position.unmakeNull() else position.unmake()
                    withClue("unmade at step $step to $position") {
                        fieldsOf(position) shouldEqual before.removeLast()
                    }
                } else if (moves.isNotEmpty()) {
                    before.addLast(fieldsOf(position))
                    if (choice == 3 && position.checkers.isEmpty()) {
                        nulls.addLast(true)
                        position.makeNull()
                    } else {
                        nulls.addLast(false)
                        position.make(moves[random.nextInt(moves.size)])
                    }
                }
            }
        }

        test("givesCheck agrees with making the move for every legal move along a random walk") {
            listOf(
                    "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -",
                    "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq -",
                    "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -",
                    FEN.chess960(77).string,
                )
                .forEachIndexed { seed, fen ->
                    val random = Random(100 + seed)
                    val position = DefaultChess(FEN(fen))
                    var made = 0

                    repeat(2000) {
                        val moves = position.legalMoves.toList()

                        moves.forEach { move ->
                            val predicted = position.givesCheck(move)
                            val fromScratch = position.givesCheckFromScratch(move)
                            position.make(move)
                            val actual = position.checkers.isNotEmpty()
                            position.unmake()

                            withClue("$move at $position") {
                                predicted shouldEqual actual
                                fromScratch shouldEqual actual
                            }
                        }

                        if (moves.isEmpty() || made >= 30 || (made > 0 && random.nextInt(4) == 0)) {
                            position.unmake()
                            made--
                        } else {
                            position.make(moves[random.nextInt(moves.size)])
                            made++
                        }
                    }
                }
        }

        withTests(
            nameFn = { "givesCheck agrees with the resulting position for every move of ${it}" },
            listOf(
                // A king, a knight and a pawn uncovering a rook or not, a knight uncovering a queen
                // along a diagonal and a bishop uncovering a rook along the rank.
                "8/8/8/8/k7/8/K7/R7 w - -",
                "4k3/8/8/8/4N3/8/8/4R1K1 w - -",
                "4k3/8/8/8/8/4P3/8/4R1K1 w - -",
                "7k/8/8/8/3N4/8/8/Q5K1 w - -",
                "R3B2k/8/8/8/8/8/8/6K1 w - -",
                // A promotion that uncovers a rook along the rank, and one whose queen checks
                // through the square the pawn left.
                "8/R1P1k3/8/8/8/8/8/6K1 w - -",
                "8/2P5/2k5/8/8/8/8/6K1 w - -",
                // Promotions with check, by capture and by push.
                "1n2k3/P7/8/8/8/8/8/4K3 w - -",
                // En passant that uncovers a rook along the rank and a bishop along the diagonal.
                "8/8/8/R2Pp2k/8/8/8/K7 w - e6",
                "8/7k/8/4Pp2/8/8/8/1B2K3 w - f6",
                // Castling with check, in chess and in Chess960.
                "5k2/8/8/8/8/8/8/4K2R w K -",
                "3k4/8/8/8/8/8/8/R3K3 w Q -",
                "8/8/8/8/8/8/8/R4K1k w A -",
            ),
        ) { fen ->
            val position = DefaultChess(FEN(fen))

            position.legalMoves.toList().forEach { move ->
                val predicted = position.givesCheck(move)
                position.make(move)
                val actual = position.checkers.isNotEmpty()
                position.unmake()

                withClue("$move at $fen") { predicted shouldEqual actual }
            }
        }
    })
