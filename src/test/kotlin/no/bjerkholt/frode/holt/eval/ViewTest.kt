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
package no.bjerkholt.frode.holt.eval

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.core.Piece

internal class ViewTest :
    FunSpec({
        test("a piece is seen from the point of view of its own side") {
            View.of(Piece.WHITE_KNIGHT) shouldEqual View.WHITE
            View.of(Piece.BLACK_KNIGHT) shouldEqual View.BLACK
            View.WHITE.isWhite shouldEqual true
            View.BLACK.isWhite shouldEqual false
        }
    })
