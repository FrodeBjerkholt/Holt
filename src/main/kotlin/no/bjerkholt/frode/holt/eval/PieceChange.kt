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
import no.bjerkholt.frode.holt.core.Square

/**
 * A piece that came to a square or went from it, as the [Accumulator] writes a move down until its sums are asked for.
 *
 * Packed into one number, the piece, the square above it and a bit for whether it came, since the accumulator keeps
 * four a ply.
 */
@JvmInline
internal value class PieceChange(val packed: Int) {

    constructor(
        piece: Piece,
        square: Square,
        came: Boolean,
    ) : this(piece.index or (square.index shl SQUARE_SHIFT) or (if (came) CAME else 0))

    val piece: Piece
        get() = Piece(packed and PIECE_MASK)

    val square: Square
        get() = Square((packed shr SQUARE_SHIFT) and SQUARE_MASK)

    /** Whether the piece came to the square rather than went from it. */
    val came: Boolean
        get() = packed and CAME != 0

    private companion object {
        const val PIECE_MASK = 15
        const val SQUARE_SHIFT = 4
        const val SQUARE_MASK = 63
        const val CAME = 1 shl 10
    }
}
