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

import no.bjerkholt.frode.holt.core.Piece

/**
 * A point of view a [Network] sees the board from: white's or black's. Each has sums of its own, and what the
 * [Accumulator] knows of them is kept by [index].
 *
 * White's is first here, the other way round from `Color`, whose white is one, so the two are types of their own and
 * neither number is taken for the other.
 */
@JvmInline
value class View(val index: Int) {

    inline val isWhite: Boolean
        get() = index == 0

    companion object {
        /** How many there are. */
        const val COUNT = 2

        // Made where they are asked for and not kept, so that each is a constant in the compiled
        // code.
        inline val WHITE: View
            get() = View(0)

        inline val BLACK: View
            get() = View(1)

        /** The point of view of the side [piece] belongs to. */
        fun of(piece: Piece): View = if (piece.isWhite) WHITE else BLACK
    }
}
