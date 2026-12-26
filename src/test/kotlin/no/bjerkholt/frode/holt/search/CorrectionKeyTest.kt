/*
* This file is part of Holt, a UCI chess engine written in Kotlin.
*
* Copyright (c) 2026-2026. Frode Bjerkholt <frode.bjerkholt@gmail.com>.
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
* along with this program. If not, see <https://www.gnu.org/licenses/>.
*/
package no.bjerkholt.frode.holt.search

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.ints.shouldBeInRange
import no.bjerkholt.frode.holt.core.PawnKey
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.Square

internal class CorrectionKeyTest :
    FunSpec({
        val slots = 1 shl 14
        val knight = MoveContext.of(Piece.WHITE_KNIGHT, Square.f3)
        val pawn = MoveContext.of(Piece.BLACK_PAWN, Square.d5)

        test("a position without the moves above it has no key to be filed under") {
            CorrectionKey.of(MoveContext.NONE).isNone shouldEqual true
            CorrectionKey.of(MoveContext.NONE, pawn).isNone shouldEqual true
            CorrectionKey.of(knight, MoveContext.NONE).isNone shouldEqual true

            CorrectionKey.of(knight).isNone shouldEqual false
            CorrectionKey.of(knight, pawn).isNone shouldEqual false
        }

        test("a move is filed under its own number and a structure under the low bits of its key") {
            CorrectionKey.of(knight).slot(slots) shouldEqual knight.index
            CorrectionKey.of(PawnKey(0x1234_5678_9ABC_DEF0L)).slot(slots) shouldEqual 0x1EF0
        }

        test("two moves are told apart by the order they came in") {
            (CorrectionKey.of(knight, pawn) == CorrectionKey.of(pawn, knight)) shouldEqual false
        }

        test("the pairs with one move before them each have a slot of their own") {
            val filed = (0 ..< MoveContext.COUNT).map { CorrectionKey.of(MoveContext(it), pawn).slot(slots) }

            filed.forEach { it shouldBeInRange 0 ..< slots }
            filed.toSet().size shouldEqual MoveContext.COUNT
        }
    })
