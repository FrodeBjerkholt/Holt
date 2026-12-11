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
package no.bjerkholt.frode.holt.uci

import no.bjerkholt.frode.holt.core.File
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveType
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.core.Position
import no.bjerkholt.frode.holt.core.Rank
import no.bjerkholt.frode.holt.core.Square
import no.bjerkholt.frode.holt.core.moveFor

/**
 * A move as the UCI protocol writes it: the square a piece leaves and the square it goes to, with the letter of what a
 * pawn becomes after them, as in `e2e4` or `e7e8q`.
 *
 * Castling has two names. The king's two squares, as in `e1g1`, are what a GUI sends in the ordinary game; the king
 * onto its own rook, as in `e1h1`, is how Chess960 writes it, since there a king may have both a step to a square and
 * a castling that lands there. Either is read, and [of] says which is written. Outside Chess960 the king onto its rook
 * is written too where the king's two squares would not name the castling alone, which only a Chess960 position played
 * without the GUI saying so has; see [Move.toString].
 *
 * Only the text is held here, and what can be read off it without a board. Which legal move it names depends on the
 * position, and is [Position.moveFor]'s to say.
 */
@JvmInline
value class UciMove(val text: String) {

    /**
     * Whether the text has the shape of a move at all: two squares of the board and at most a letter after them.
     * Anything else names no move, whatever the position.
     */
    val isWellFormed: Boolean
        get() = text.length in 4..5 && isSquareAt(0) && isSquareAt(2)

    /** The square the piece leaves. Only meaningful where [isWellFormed]. */
    val from: Square
        get() = squareAt(0)

    /** The square written second: where the piece goes, or for castling the king's square or its rook's. */
    val to: Square
        get() = squareAt(2)

    /**
     * What a pawn becomes, or [PieceType.NONE] where no letter is written. A letter that names no piece answers with a
     * type no move promotes to, so that the move is not found rather than taken for one that promotes to nothing.
     */
    val promoteTo: PieceType
        get() = if (text.length > 4) PieceType.fromLetter(text[4]) else PieceType.NONE

    private fun isSquareAt(at: Int): Boolean = text[at].lowercaseChar() in 'a'..'h' && text[at + 1] in '1'..'8'

    private fun squareAt(at: Int): Square = Square.from(File[text[at]], Rank[text[at + 1]])

    override fun toString(): String = text

    companion object {
        /**
         * How [move] is written: castling as the king onto its rook in [chess960], and otherwise as the king's two
         * squares where they name it; see [Move.toString].
         */
        fun of(move: Move, chess960: Boolean = false): UciMove =
            UciMove(if (chess960 && move.type == MoveType.CASTLING) "${move.from}${move.to}" else move.toString())
    }
}

/** The legal move [uci] names in this position, or [Move.NONE] where it names none. See [UciMove]. */
fun Position.moveFor(uci: UciMove): Move =
    if (uci.isWellFormed) moveFor(uci.from, uci.to, uci.promoteTo) else Move.NONE

/** The same, for a move written out as text, which is how the tests and a GUI's `position` command have it. */
fun Position.moveFor(uci: String): Move = moveFor(UciMove(uci))
