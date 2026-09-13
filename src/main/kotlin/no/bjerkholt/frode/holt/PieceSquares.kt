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
package no.bjerkholt.frode.holt

/**
 * The piece square tables summed over the whole board, and the phase with them, carried along as pieces are placed and
 * taken rather than added up again every time somebody asks.
 *
 * An evaluation used to begin by walking all thirty two squares and reading three tables at each of them, at every
 * leaf of the search. Nothing about that sum changes when a piece moves except the two squares it moved between, so
 * nearly all of it was being worked out again to arrive at the number it already had.
 *
 * This is the same trick the Zobrist key already uses and works for the same reason: the total is a sum over the
 * pieces, so a piece arriving adds its share and a piece leaving takes its share back. That also means a search needs
 * to remember nothing to undo it. Addition of whole numbers undoes itself exactly, and taking a move back is the same
 * placings and removals in the other order, so the totals land back where they started with no history to unwind and
 * no rounding to accumulate.
 *
 * Kept honest by [Board.verifyPieceSquares], which adds the board up the slow way and says whether the two agree.
 */
class PieceSquares {

    /** The middlegame table summed over the board, from white's point of view. */
    var middlegame = 0
        private set

    /** The endgame table summed the same way. */
    var endgame = 0
        private set

    /** How much material is still on, as [PestoEvaluator.PHASE_WEIGHTS] counts it. */
    var phase = 0
        private set

    /**
     * Counts [piece] on [square] towards the totals.
     *
     * [Piece.NONE] is not a piece and has no row in the tables. Every caller already asks whether a square held
     * anything before saying so, which is what makes the tables safe to index without checking here.
     */
    fun add(piece: Piece, square: Square) {
        val offset = (piece.index shl 6) or square.index

        middlegame += PestoEvaluator.MIDDLEGAME[offset]
        endgame += PestoEvaluator.ENDGAME[offset]
        phase += PestoEvaluator.PHASE_WEIGHTS[piece.index]
    }

    /** Takes [piece] on [square] back out of them, which is [add] exactly reversed. */
    fun remove(piece: Piece, square: Square) {
        val offset = (piece.index shl 6) or square.index

        middlegame -= PestoEvaluator.MIDDLEGAME[offset]
        endgame -= PestoEvaluator.ENDGAME[offset]
        phase -= PestoEvaluator.PHASE_WEIGHTS[piece.index]
    }

    /** Back to an empty board. */
    fun clear() {
        middlegame = 0
        endgame = 0
        phase = 0
    }

    /**
     * Throws the totals away and adds [board] up from scratch.
     *
     * Done once when a position is set up rather than never. Loading a position walks every square and takes off
     * whatever was there, so the running totals would come out right anyway; adding them up again costs one pass at
     * the start of a search that will visit millions of nodes, and means the totals are known to be right at the
     * outset rather than known to be right if the loader is.
     */
    fun reset(board: Board) {
        clear()

        // Every square rather than the occupied ones. A board being set up has had its pieces put
        // on it but not yet worked out what it holds, and the bitboard of occupied squares is one
        // of the things it has not worked out: reading it here found an empty board and quietly
        // threw away totals that were already right.
        for (index in 0 ..< SQUARES) {
            val square = Square(index)
            val piece = board.getPiece(square)

            if (piece != Piece.NONE) add(piece, square)
        }
    }

    override fun toString(): String = "middlegame=$middlegame, endgame=$endgame, phase=$phase"

    private companion object {
        /** Squares on a board, walked in full when the totals are built from scratch. */
        const val SQUARES = 64
    }
}

/**
 * The same totals worked out the slow way, by reading every occupied square.
 *
 * What [PieceSquares] is supposed to equal at all times. Kept for the tests to compare against, and for anybody who
 * suspects the carried totals have drifted: a running total is only as good as every one of the places that maintain
 * it, and the way that fails is quietly.
 */
fun Board.countPieceSquares(): PieceSquares = PieceSquares().also { it.reset(this) }

/** Whether the totals carried along still match what the board actually holds. */
fun Board.verifyPieceSquares(): Boolean {
    val counted = countPieceSquares()

    return counted.middlegame == pieceSquares.middlegame &&
        counted.endgame == pieceSquares.endgame &&
        counted.phase == pieceSquares.phase
}
