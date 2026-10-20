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
import no.bjerkholt.frode.holt.core.Square.Companion.e4

/**
 * The key of the pieces a side has besides its pawns moves with those pieces and with nothing else, and the search
 * files what it learns about an evaluation under it, so a pawn that leaves it unmoved is the whole of the point.
 */
internal class NonPawnKeyTest :
    FunSpec({
        test("a key with no pieces in it is nought, and a piece coming and going again leaves it as it was") {
            NonPawnKey().key shouldEqual 0L

            val knight = NonPawnKey().toggle(Piece.WHITE_KNIGHT, c3)

            (knight == NonPawnKey()) shouldEqual false
            knight.toggle(Piece.WHITE_KNIGHT, c3) shouldEqual NonPawnKey()
        }

        test("the order the pieces go on in does not matter, as the key is an exclusive or") {
            NonPawnKey().toggle(Piece.WHITE_KNIGHT, c3).toggle(Piece.WHITE_ROOK, e4) shouldEqual
                NonPawnKey().toggle(Piece.WHITE_ROOK, e4).toggle(Piece.WHITE_KNIGHT, c3)
        }

        test("the same piece on two squares, and two pieces on the same square, are different keys") {
            (NonPawnKey().toggle(Piece.WHITE_KNIGHT, c3) == NonPawnKey().toggle(Piece.WHITE_KNIGHT, d4)) shouldEqual
                false
            (NonPawnKey().toggle(Piece.WHITE_KNIGHT, c3) == NonPawnKey().toggle(Piece.WHITE_BISHOP, c3)) shouldEqual
                false
        }

        test("a pawn leaves the key alone, which is what keeps it from moving with the structure") {
            val key = NonPawnKey().toggle(Piece.WHITE_QUEEN, d4)

            listOf(Piece.WHITE_PAWN, Piece.BLACK_PAWN).forEach { key.toggle(it, e4) shouldEqual key }
        }

        test("a piece is filed under the random number the full position key uses for it") {
            NonPawnKey().toggle(Piece.BLACK_ROOK, e4).key shouldEqual Polyglot().togglePiece(e4, Piece.BLACK_ROOK).key
        }
    })
