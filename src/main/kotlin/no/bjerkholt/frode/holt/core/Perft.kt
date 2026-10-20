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

class Perft : DefaultPosition() {

    fun run(depth: Int): Long {
        if (depth == 1) {
            return legalMoves.size.toLong()
        }

        var nodes = 0L
        val moves = legalMoves
        val count = moves.size

        for (i in 0 ..< count) {
            make(moves[i])
            nodes += run(depth - 1)
            unmake()
        }

        return nodes
    }
}

/**
 * Perft over the full [Chess] implementation, so move generation is measured with the incremental Polyglot hashing and
 * game state tracking that a real game carries.
 *
 * The loop is repeated rather than shared with [Perft] so that each class binds `make`/`unmake`/`legalMoves` to its
 * own concrete type, exactly as a caller of that class would.
 */
class ChessPerft : DefaultChess() {

    fun run(depth: Int): Long {
        if (depth == 1) {
            return legalMoves.size.toLong()
        }

        var nodes = 0L
        val moves = legalMoves
        val count = moves.size

        for (i in 0 ..< count) {
            make(moves[i])
            nodes += run(depth - 1)
            unmake()
        }

        return nodes
    }
}
