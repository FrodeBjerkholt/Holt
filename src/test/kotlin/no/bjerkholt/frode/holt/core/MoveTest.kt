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
import io.kotest.matchers.shouldBe
import no.bjerkholt.frode.holt.core.Square.Companion.a1
import no.bjerkholt.frode.holt.core.Square.Companion.a2
import no.bjerkholt.frode.holt.core.Square.Companion.a4
import no.bjerkholt.frode.holt.core.Square.Companion.b1
import no.bjerkholt.frode.holt.core.Square.Companion.c2
import no.bjerkholt.frode.holt.core.Square.Companion.c4
import no.bjerkholt.frode.holt.core.Square.Companion.d6
import no.bjerkholt.frode.holt.core.Square.Companion.e1
import no.bjerkholt.frode.holt.core.Square.Companion.e2
import no.bjerkholt.frode.holt.core.Square.Companion.e4
import no.bjerkholt.frode.holt.core.Square.Companion.e5
import no.bjerkholt.frode.holt.core.Square.Companion.e7
import no.bjerkholt.frode.holt.core.Square.Companion.e8
import no.bjerkholt.frode.holt.core.Square.Companion.g1

class MoveTest :
    FunSpec({
        test("Move should pack and unpack a normal move") {
            val move = Move(e2, e4)

            move.from shouldBe e2
            move.to shouldBe e4
            move.type shouldBe MoveType.NORMAL
            move.toString() shouldBe "e2e4"
            move.isOk() shouldBe true
        }

        test("Move should pack and unpack promotion moves") {
            val cases =
                listOf(
                    Triple(PieceType.KNIGHT, "e7e8n", Move(e7, e8, PieceType.KNIGHT)),
                    Triple(PieceType.BISHOP, "e7e8b", Move(e7, e8, PieceType.BISHOP)),
                    Triple(PieceType.ROOK, "e7e8r", Move(e7, e8, PieceType.ROOK)),
                    Triple(PieceType.QUEEN, "e7e8q", Move(e7, e8, PieceType.QUEEN)),
                )

            cases.forEach { (promoteTo, notation, move) ->
                move.from shouldBe e7
                move.to shouldBe e8
                move.promoteTo shouldBe promoteTo
                move.type shouldBe MoveType.PROMOTION
                move.toString() shouldBe notation
            }
        }

        test("Move helper constructors should set the expected type") {
            val enPassant = Move.enPassant(e5, d6)
            val castling = Move.castling(e1, g1)
            val template = Move.from(b1)

            enPassant.type shouldBe MoveType.EN_PASSANT
            enPassant.from shouldBe e5
            enPassant.to shouldBe d6

            castling.type shouldBe MoveType.CASTLING
            castling.from shouldBe e1
            castling.to shouldBe g1

            template.type shouldBe MoveType.NORMAL
            template.from shouldBe b1
            template.to shouldBe a1
        }

        test("Move helper withPromoteToKnight should set the expected properties") {
            val move = Move(e7, e8).withPromoteToKnight()
            move.type shouldBe MoveType.PROMOTION
            move.from shouldBe e7
            move.to shouldBe e8
            move.promoteTo shouldBe PieceType.KNIGHT
        }

        test("Move helper withPromoteToBishop should set the expected properties") {
            val move = Move(e7, e8).withPromoteToBishop()
            move.type shouldBe MoveType.PROMOTION
            move.from shouldBe e7
            move.to shouldBe e8
            move.promoteTo shouldBe PieceType.BISHOP
        }

        test("Move helper withPromoteToRook should set the expected properties") {
            val move = Move(e7, e8).withPromoteToRook()
            move.type shouldBe MoveType.PROMOTION
            move.from shouldBe e7
            move.to shouldBe e8
            move.promoteTo shouldBe PieceType.ROOK
        }

        test("Move helper withPromoteToQueen should set the expected properties") {
            val move = Move(e7, e8).withPromoteToQueen()
            move.type shouldBe MoveType.PROMOTION
            move.from shouldBe e7
            move.to shouldBe e8
            move.promoteTo shouldBe PieceType.QUEEN
        }

        test("Move null and none values should not be ok") {
            Move.NULL.isOk() shouldBe false
            Move.NONE.isOk() shouldBe false
            Move(a2, a4).isOk() shouldBe true
        }

        test("Move compareTo should treat equal moves as equal") {
            val first = Move(c2, c4)
            val second = Move(c2, c4)

            first.compareTo(second) shouldBe 0
            first shouldBe second
        }
    })
