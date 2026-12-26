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
import no.bjerkholt.frode.holt.core.Square

internal class PieceChangeTest :
    FunSpec({
        test("a change gives back the piece, the square and whether it came") {
            for (piece in 0 ..< 12) {
                for (square in 0 ..< 64) {
                    for (came in listOf(true, false)) {
                        val change = PieceChange(Piece(piece), Square(square), came)

                        change.piece shouldEqual Piece(piece)
                        change.square shouldEqual Square(square)
                        change.came shouldEqual came
                    }
                }
            }
        }
    })
