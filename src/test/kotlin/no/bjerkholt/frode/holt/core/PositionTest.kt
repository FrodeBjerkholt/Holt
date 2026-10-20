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
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.core.CastlingAbility.Companion.BLACK_KING_SIDE
import no.bjerkholt.frode.holt.core.CastlingAbility.Companion.BLACK_QUEEN_SIDE
import no.bjerkholt.frode.holt.core.CastlingAbility.Companion.WHITE_KING_SIDE
import no.bjerkholt.frode.holt.core.CastlingAbility.Companion.WHITE_QUEEN_SIDE
import no.bjerkholt.frode.holt.core.Square.Companion.a1
import no.bjerkholt.frode.holt.core.Square.Companion.a8
import no.bjerkholt.frode.holt.core.Square.Companion.b1
import no.bjerkholt.frode.holt.core.Square.Companion.c1
import no.bjerkholt.frode.holt.core.Square.Companion.c3
import no.bjerkholt.frode.holt.core.Square.Companion.d1
import no.bjerkholt.frode.holt.core.Square.Companion.d2
import no.bjerkholt.frode.holt.core.Square.Companion.d3
import no.bjerkholt.frode.holt.core.Square.Companion.d5
import no.bjerkholt.frode.holt.core.Square.Companion.d6
import no.bjerkholt.frode.holt.core.Square.Companion.d8
import no.bjerkholt.frode.holt.core.Square.Companion.e1
import no.bjerkholt.frode.holt.core.Square.Companion.e3
import no.bjerkholt.frode.holt.core.Square.Companion.e5
import no.bjerkholt.frode.holt.core.Square.Companion.e7
import no.bjerkholt.frode.holt.core.Square.Companion.e8
import no.bjerkholt.frode.holt.core.Square.Companion.f1
import no.bjerkholt.frode.holt.core.Square.Companion.g1
import no.bjerkholt.frode.holt.core.Square.Companion.h1

/**
 * The position is the board with a side to move, the rights and clocks, and what the move generator wants worked out
 * at every node: who gives check, where a piece may be put in the way, and what is pinned. Making a move and taking it
 * back has to leave all of it exactly as it was.
 */
internal class PositionTest :
    FunSpec({
        fun bits(squares: List<Square>): Bitboard =
            squares.fold(Bitboard.empty) { acc, square -> acc or square.toBitboard() }

        fun position(fen: String): DefaultPosition {
            val position = DefaultPosition()
            position.load(FEN(fen))

            return position
        }

        fun DefaultPosition.play(vararg moves: String) {
            for (uci in moves) {
                make(legalMoves.firstOrNull { it.toString() == uci } ?: error("$uci is not legal in ${FEN(this)}"))
            }
        }

        /** Everything a move touches, so that a make and unmake pair can be shown to have left no trace. */
        fun DefaultPosition.snapshot(): List<Any> =
            listOf(
                FEN(this).string,
                (0 ..< 12).map { Piece[it] }.map { piece -> (0 ..< 64).filter { getPiece(Square[it]) == piece } },
                white,
                black,
                occupied,
                pawnKey,
                toStateValue(),
                pliesPlayed,
                checkers,
                checkMask,
                straightPins,
                diagonalPins,
                ownSide == whiteSide,
                legalMoves.toList(),
            )

        test("the side to move is the side the position answers for") {
            val position = position(FEN.STARTING_POSITION.string)

            (position.ownSide === position.whiteSide) shouldEqual true
            (position.enemySide === position.blackSide) shouldEqual true

            position.play("e2e4")

            (position.ownSide === position.blackSide) shouldEqual true
            (position.enemySide === position.whiteSide) shouldEqual true

            position.unmake()

            (position.ownSide === position.whiteSide) shouldEqual true
        }

        test("out of check, any square will do for the check mask and nothing gives check") {
            val position = position(FEN.STARTING_POSITION.string)

            position.checkers shouldEqual Bitboard.empty
            position.checkMask shouldEqual Bitboard.full
        }

        test("a slider's check is the checker and the squares a piece may be put between") {
            val position = position("4k3/8/8/8/8/8/8/r3K3 w - -")

            position.checkers shouldEqual bits(listOf(a1))
            position.checkMask shouldEqual bits(listOf(a1, b1, c1, d1))
        }

        test("a knight's or a pawn's check leaves only the checker to take") {
            position("4k3/8/8/8/8/3n4/8/4K3 w - -").let {
                it.checkers shouldEqual bits(listOf(d3))
                it.checkMask shouldEqual bits(listOf(d3))
            }
            position("4k3/8/8/8/8/8/3p4/4K3 w - -").let {
                it.checkers shouldEqual bits(listOf(d2))
                it.checkMask shouldEqual bits(listOf(d2))
            }
        }

        test("a double check names both checkers and the mask follows the slider") {
            val position = position("4k3/8/8/8/8/3n4/8/r3K3 w - -")

            position.checkers shouldEqual bits(listOf(a1, d3))
            position.checkMask shouldEqual bits(listOf(a1, b1, c1, d1))
            // Nothing can answer both, so only the king moves.
            position.legalMoves.all { it.from == e1 } shouldEqual true
        }

        test("a piece between the king and an enemy slider is pinned along the ray") {
            position("4k3/8/8/8/8/2b5/3P4/4K3 w - -").let {
                it.diagonalPins shouldEqual bits(listOf(d2, c3))
                it.diagonalPinsInv shouldEqual bits(listOf(d2, c3)).inv()
                it.straightPins shouldEqual Bitboard.empty
                // The pawn may still take the bishop, as that is along the pin; the push is not.
                it.legalMoves.filter { move -> move.from == d2 }.map { move -> move.toString() } shouldContainExactly
                    listOf("d2c3")
            }
            position("4k3/8/8/8/8/8/8/r1N1K3 w - -").let {
                it.straightPins shouldEqual bits(listOf(a1, b1, c1, d1))
                it.straightPinsInv shouldEqual bits(listOf(a1, b1, c1, d1)).inv()
                it.diagonalPins shouldEqual Bitboard.empty
                it.legalMoves.none { move -> move.from == c1 } shouldEqual true
            }
        }

        test("two pieces in the way, or an enemy piece in the way, pin nothing") {
            position("4k3/8/8/8/8/8/8/rNN1K3 w - -").straightPins shouldEqual Bitboard.empty
            position("4k3/8/8/8/8/8/8/r2nK3 w - -").straightPins shouldEqual Bitboard.empty
        }

        test("a pin is worked out for the side to move") {
            // The same board with black to move: black's king is on no line with a white slider.
            position("4k3/8/8/8/8/8/8/r1N1K3 b - -").straightPins shouldEqual Bitboard.empty
        }

        test("a double push offers en passant only when an enemy pawn stands ready to take it") {
            val alone = position(FEN.STARTING_POSITION.string)

            alone.play("e2e4")

            alone.enPassantSquare shouldEqual Square.NONE

            val beside = position("4k3/8/8/8/3p4/8/4P3/4K3 w - -")

            beside.play("e2e4")

            beside.enPassantSquare shouldEqual e3
            beside.legalMoves.filter { it.type == MoveType.EN_PASSANT }.map { it.toString() } shouldContainExactly
                listOf("d4e3")

            beside.unmake()

            beside.enPassantSquare shouldEqual Square.NONE
        }

        test("an en passant square given in a FEN that no pawn can use is dropped") {
            position("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3").enPassantSquare shouldEqual Square.NONE
            position("rnbqkbnr/ppp1pppp/8/8/3pP3/8/PPPP1PPP/RNBQKBNR b KQkq e3").enPassantSquare shouldEqual e3
        }

        test("an en passant capture takes the pawn beside, and taking it back puts it there again") {
            val position = position("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 30")

            position.play("e5d6")

            position.getPiece(d6) shouldEqual Piece.WHITE_PAWN
            position.getPiece(d5) shouldEqual Piece.NONE
            position.getPiece(e5) shouldEqual Piece.NONE
            position.blackPawns shouldEqual Bitboard.empty
            position.halfMoveClock shouldEqual 0
            position.enPassantSquare shouldEqual Square.NONE

            position.unmake()

            position.getPiece(d5) shouldEqual Piece.BLACK_PAWN
            position.getPiece(e5) shouldEqual Piece.WHITE_PAWN
            position.getPiece(d6) shouldEqual Piece.NONE
            position.enPassantSquare shouldEqual d6
        }

        test("castling moves the rook too and spends both rights, which come back when it is taken back") {
            val position = position("r3k2r/8/8/8/8/8/8/R3K2R w KQkq -")
            val before = position.snapshot()

            position.play("e1g1")

            position.getPiece(g1) shouldEqual Piece.WHITE_KING
            position.getPiece(f1) shouldEqual Piece.WHITE_ROOK
            position.getPiece(e1) shouldEqual Piece.NONE
            position.getPiece(h1) shouldEqual Piece.NONE
            position.castlingAbilities shouldEqual CastlingAbilities.BLACK

            position.unmake()

            position.snapshot() shouldEqual before

            position.play("e1c1")

            position.getPiece(c1) shouldEqual Piece.WHITE_KING
            position.getPiece(d1) shouldEqual Piece.WHITE_ROOK
            position.getPiece(a1) shouldEqual Piece.NONE
            position.castlingAbilities shouldEqual CastlingAbilities.BLACK

            position.unmake()

            position.snapshot() shouldEqual before
        }

        test("a rook leaving its corner, or the king leaving home, takes the right with it") {
            val position = position("r3k2r/8/8/8/8/8/8/R3K2R w KQkq -")

            position.play("h1h2")
            position.castlingAbilities shouldEqual CastlingAbilities.ALL - WHITE_KING_SIDE
            position.unmake()
            position.castlingAbilities shouldEqual CastlingAbilities.ALL

            position.play("a1a2")
            position.castlingAbilities shouldEqual CastlingAbilities.ALL - WHITE_QUEEN_SIDE
            position.unmake()

            position.play("e1e2")
            position.castlingAbilities shouldEqual CastlingAbilities.BLACK
            position.unmake()
            position.castlingAbilities shouldEqual CastlingAbilities.ALL
        }

        test("a rook captured in its corner loses its side that right, along with the captor's own") {
            val position = position("r3k2r/8/8/8/8/8/8/R3K2R w KQkq -")

            position.play("a1a8")

            position.castlingAbilities shouldEqual CastlingAbilities.NONE + WHITE_KING_SIDE + BLACK_KING_SIDE
            position.getPiece(a8) shouldEqual Piece.WHITE_ROOK
            position.halfMoveClock shouldEqual 0

            position.unmake()

            position.castlingAbilities shouldEqual CastlingAbilities.ALL
            position.getPiece(a8) shouldEqual Piece.BLACK_ROOK
            position.getPiece(a1) shouldEqual Piece.WHITE_ROOK
        }

        test("a promotion puts the new piece on the board and the pawn back when it is taken back") {
            val position = position("3r3k/4P3/8/8/8/8/8/4K3 w - -")
            val before = position.snapshot()

            position.play("e7d8q")

            position.getPiece(d8) shouldEqual Piece.WHITE_QUEEN
            position.getPiece(e7) shouldEqual Piece.NONE
            position.whitePawns shouldEqual Bitboard.empty
            position.blackRooks shouldEqual Bitboard.empty
            position.pawnKey shouldEqual PawnKey()

            position.unmake()

            position.snapshot() shouldEqual before

            position.play("e7e8n")

            position.getPiece(e8) shouldEqual Piece.WHITE_KNIGHT
            position.getPiece(d8) shouldEqual Piece.BLACK_ROOK

            position.unmake()

            position.snapshot() shouldEqual before
        }

        test("a pawn promoting onto a rook in its corner takes that right too") {
            val position = position("r3k3/1P6/8/8/8/8/8/4K3 w q -")

            position.play("b7a8q")

            position.castlingAbilities shouldEqual CastlingAbilities.NONE

            position.unmake()

            position.castlingAbilities shouldEqual CastlingAbilities.NONE + BLACK_QUEEN_SIDE
        }

        test("a null move passes the turn with the clocks running, and is taken back whole") {
            val position = position("4k3/8/8/3pP3/8/8/8/4K3 w - d6 5 12")
            val before = position.snapshot()

            position.makeNull()

            position.colorToMove shouldEqual Color.BLACK
            (position.ownSide === position.blackSide) shouldEqual true
            position.enPassantSquare shouldEqual Square.NONE
            position.halfMoveClock shouldEqual 6
            position.fullMoveCount shouldEqual 12
            position.pliesPlayed shouldEqual 1

            position.makeNull()

            position.colorToMove shouldEqual Color.WHITE
            position.halfMoveClock shouldEqual 7
            position.fullMoveCount shouldEqual 13
            position.pliesPlayed shouldEqual 2

            position.unmakeNull()
            position.unmakeNull()

            position.snapshot() shouldEqual before
            position.enPassantSquare shouldEqual d6
        }

        test("the move count goes up after black has moved and not after white") {
            val position = position(FEN.STARTING_POSITION.string)

            position.play("e2e4")
            position.fullMoveCount shouldEqual 1

            position.play("e7e5")
            position.fullMoveCount shouldEqual 2

            position.unmake()
            position.fullMoveCount shouldEqual 1
        }

        test("a board set up afresh starts its history over, whatever was played before") {
            val position = position(FEN.STARTING_POSITION.string)
            position.play("e2e4", "e7e5")

            position.pliesPlayed shouldEqual 2

            position.load(FEN("4k3/8/8/8/8/8/8/4K3 w - -"))

            position.pliesPlayed shouldEqual 0
            position.legalMoves.size shouldEqual 5
        }

        test("the legal moves are worked out once and kept until the position changes") {
            val position = position(FEN.STARTING_POSITION.string)
            val first = position.legalMoves

            (position.legalMoves === first) shouldEqual true
            first.size shouldEqual 20

            position.play("g1f3")

            position.legalMoves.size shouldEqual 20
            position.legalMoves.map { it.toString() }.contains("g8f6") shouldEqual true

            position.unmake()

            position.legalMoves.toList() shouldContainExactly first.toList()
        }

        test("a line of every kind of move taken back leaves the position exactly as it was") {
            // Kiwipete, where a short line has both castles, captures by every piece, a promotion
            // with check and a king recapture.
            val position = position("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1")
            val before = position.snapshot()
            val line =
                listOf("e1g1", "b4c3", "d2c3", "e8c8", "d5e6", "a6e2", "f3e2", "h3g2", "e6f7", "g2f1q", "g1f1", "e7e5")
            val snapshots = mutableListOf<List<Any>>()

            for (move in line) {
                snapshots += position.snapshot()
                position.play(move)
            }

            position.pliesPlayed shouldEqual line.size
            position.getPiece(e5) shouldEqual Piece.BLACK_QUEEN
            position.getPiece(f1) shouldEqual Piece.WHITE_KING
            position.castlingAbilities shouldEqual CastlingAbilities.NONE

            for (index in line.indices.reversed()) {
                position.unmake()
                position.snapshot() shouldEqual snapshots[index]
            }

            position.snapshot() shouldEqual before
        }
    })
