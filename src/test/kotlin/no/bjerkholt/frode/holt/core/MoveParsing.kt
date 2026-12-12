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

/**
 * A move read from its two squares and, for a promotion, the letter of the piece it becomes, as the tests write moves:
 * `e2e4`, `e7e8q`. It asks nothing of a position, so a castle or a capture en passant comes back as a plain move,
 * which is all a test that names one needs. Kept with the tests, which are all that read moves so: the engine reads a
 * move from the GUI as the position it is played in has it, and refuses one the position cannot play.
 */
fun Move.Companion.parse(move: String): Move {
    val from = move.substring(0, 2)
    val to = move.substring(2, 4)

    if (move.length == 5) {
        return Move(Square[from], Square[to], PieceType.fromLetter(move[4]))
    }

    return Move(Square[from], Square[to])
}
