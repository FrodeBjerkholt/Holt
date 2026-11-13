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
import no.bjerkholt.frode.holt.core.Square.Companion.c3
import no.bjerkholt.frode.holt.core.Square.Companion.d4
import no.bjerkholt.frode.holt.core.Square.Companion.e1
import no.bjerkholt.frode.holt.core.Square.Companion.e4

/**
 * The minor-piece key moves with the knights, the bishops and the kings of both colours and with nothing else, and the
 * board keeps it by an exclusive or as the pieces come and go. What the board keeps must be what the pieces on it come
 * to, after every kind of move there is and after it is taken back, or the correction filed under it is filed under a
 * position that is not on the board. The pawn and non-pawn keys are held to the same here, since they are kept the
 * same way.
 */
internal class MinorKeyTest :
    FunSpec({
        test("a knight, a bishop and a king each move the key, and coming and going again leaves it as it was") {
            listOf(Piece.WHITE_KNIGHT, Piece.BLACK_BISHOP, Piece.WHITE_KING, Piece.BLACK_KING).forEach { piece ->
                val key = MinorKey().toggle(piece, d4)

                (key == MinorKey()) shouldEqual false
                key.toggle(piece, d4) shouldEqual MinorKey()
                key.key shouldEqual Polyglot().togglePiece(d4, piece).key
            }
        }

        test("a pawn, a rook and a queen leave the key alone") {
            val key = MinorKey().toggle(Piece.WHITE_KNIGHT, c3).toggle(Piece.BLACK_KING, e1)

            listOf(Piece.WHITE_PAWN, Piece.BLACK_PAWN, Piece.WHITE_ROOK, Piece.BLACK_ROOK, Piece.WHITE_QUEEN).forEach {
                key.toggle(it, e4) shouldEqual key
            }
        }

        /** Every key the board keeps, worked out afresh from the pieces on it. */
        fun Position.keysFromScratch(): List<Long> {
            var pawns = PawnKey()
            var minors = MinorKey()
            var white = NonPawnKey()
            var black = NonPawnKey()

            for (index in 0 ..< 64) {
                val square = Square[index]
                val piece = getPiece(square)
                if (piece == Piece.NONE) continue

                pawns = pawns.toggle(piece, square)
                minors = minors.toggle(piece, square)
                if (piece.color == Color.WHITE) white = white.toggle(piece, square)
                else black = black.toggle(piece, square)
            }

            return listOf(pawns.key, minors.key, white.key, black.key)
        }

        fun Position.keysKept(): List<Long> =
            listOf(pawnKey.key, minorKey.key, whiteNonPawnKey.key, blackNonPawnKey.key)

        /**
         * Every line [depth] moves deep from [fen], with a null move tried wherever the side to move is not in check,
         * holding the keys kept to the keys from scratch after every move made and every move taken back. Returns how
         * many moves of each kind it saw, so the test can tell that the kinds it is about were there to be seen.
         */
        fun walk(fen: String, depth: Int): Map<String, Int> {
            val position = DefaultChess(FEN(fen))
            val seen = mutableMapOf<String, Int>()

            fun kindOf(move: Move): String =
                when {
                    move.type == MoveType.PROMOTION && move.promoteTo in listOf(PieceType.KNIGHT, PieceType.BISHOP) ->
                        "promotion to a minor piece"
                    move.type == MoveType.PROMOTION -> "promotion"
                    move.type == MoveType.CASTLING -> "castling"
                    position.getPiece(move.to) != Piece.NONE &&
                        position.getPiece(move.to).type in listOf(PieceType.KNIGHT, PieceType.BISHOP) ->
                        "capture of a minor piece"
                    position.getPiece(move.to) != Piece.NONE -> "capture"
                    else -> "other"
                }

            fun visit(depth: Int) {
                position.keysKept() shouldEqual position.keysFromScratch()
                if (depth == 0) return

                if (position.checkers.isEmpty()) {
                    position.makeNull()
                    seen.merge("null move", 1, Int::plus)
                    position.keysKept() shouldEqual position.keysFromScratch()
                    position.unmakeNull()
                }

                for (move in position.legalMoves.toList()) {
                    seen.merge(kindOf(move), 1, Int::plus)
                    position.make(move)
                    visit(depth - 1)
                    position.unmake()
                    position.keysKept() shouldEqual position.keysFromScratch()
                }
            }

            visit(depth)

            return seen
        }

        test("the keys the board keeps are the pieces on it through castling, captures and null moves") {
            val seen = walk("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -", 3)

            listOf("castling", "capture", "capture of a minor piece", "null move")
                .map { (seen[it] ?: 0) > 0 }
                .shouldEqual(listOf(true, true, true, true))
        }

        test("the keys the board keeps are the pieces on it through promotions, to minor pieces and onto them") {
            // Black's pawns promote on f1, g1 and h1, taking a knight where they can, and white's
            // do
            // the same on a8, b8 and c8.
            val seen = walk("n1n5/PPPk4/8/8/8/8/4Kppp/5N1N b - -", 3)

            listOf("promotion", "promotion to a minor piece", "capture of a minor piece")
                .map { (seen[it] ?: 0) > 0 }
                .shouldEqual(listOf(true, true, true))
        }

        test("the keys the board keeps are the pieces on it through castling in Chess960") {
            val seen = walk("1r2k1r1/8/2n5/8/8/5B2/8/1R2K1R1 w GBgb -", 2)

            ((seen["castling"] ?: 0) > 0) shouldEqual true
        }
    })
