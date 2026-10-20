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
import no.bjerkholt.frode.holt.core.Square.Companion.d4
import no.bjerkholt.frode.holt.core.Square.Companion.e4
import no.bjerkholt.frode.holt.core.Square.Companion.e5
import no.bjerkholt.frode.holt.uci.moveFor

/**
 * The pawn key is what the correction history files a position's pawns under, so it must move with the pawns and with
 * nothing else, and the board must keep it so through every move it makes and takes back.
 */
internal class PawnKeyTest :
    FunSpec({
        test("the pawn key moves with a pawn and moves back when it is taken off again") {
            val key = PawnKey().toggle(Piece.WHITE_PAWN, e4)

            (key == PawnKey()) shouldEqual false
            key.toggle(Piece.WHITE_PAWN, e4) shouldEqual PawnKey()
            // The order the pawns go on in does not matter, as the key is an exclusive or.
            PawnKey().toggle(Piece.BLACK_PAWN, e5).toggle(Piece.WHITE_PAWN, e4) shouldEqual
                key.toggle(Piece.BLACK_PAWN, e5)
        }

        test("a black pawn and a white pawn on the same square are different keys") {
            PawnKey().toggle(Piece.WHITE_PAWN, e4).key shouldEqual Polyglot().togglePiece(e4, Piece.WHITE_PAWN).key
            (PawnKey().toggle(Piece.WHITE_PAWN, e4) == PawnKey().toggle(Piece.BLACK_PAWN, e4)) shouldEqual false
        }

        test("a piece that is not a pawn leaves the key alone") {
            val key = PawnKey().toggle(Piece.WHITE_PAWN, e4)

            listOf(Piece.WHITE_KNIGHT, Piece.BLACK_QUEEN, Piece.WHITE_KING, Piece.BLACK_ROOK).forEach {
                key.toggle(it, d4) shouldEqual key
            }
        }

        fun board(fen: String): DefaultChess = DefaultChess().apply { load(FEN(fen)) }

        test("the key is the pawns and nothing else") {
            // The same pawns with the pieces moved about. A key that noticed the pieces would make
            // the table useless, since it is only worth having because pawns stay put.
            val one = board("r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQkq -")
            val two = board("4k3/pppppppp/8/1n6/6N1/8/PPPPPPPP/4K3 w - -")

            one.pawnKey shouldEqual two.pawnKey
        }

        test("moving a pawn changes it and moving a piece does not") {
            val position = board("4k3/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQ -")
            val before = position.pawnKey

            position.make(position.moveFor("a1b1"))
            position.pawnKey shouldEqual before

            position.make(position.moveFor("e8d8"))
            position.pawnKey shouldEqual before

            position.make(position.moveFor("e2e4"))
            (position.pawnKey == before) shouldEqual false
        }

        test("the key comes back when the moves are taken back") {
            // It is carried along by exclusive or, which undoes itself, so a search needs to
            // remember nothing. A key that did not come back would poison every structure after it.
            val position = board("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -")
            val before = position.pawnKey

            fun walk(depth: Int) {
                if (depth == 0) return

                position.legalMoves
                    .map { it }
                    .forEach { move ->
                        position.make(move)
                        walk(depth - 1)
                        position.unmake()
                    }
            }

            walk(3)

            position.pawnKey shouldEqual before
        }

        test("two different pawn structures do not share a key") {
            val one = board("4k3/pppppppp/8/8/8/8/PPPPPPPP/4K3 w - -")
            val two = board("4k3/pppppppp/8/8/4P3/8/PPPP1PPP/4K3 w - -")

            (one.pawnKey == two.pawnKey) shouldEqual false
        }
    })
