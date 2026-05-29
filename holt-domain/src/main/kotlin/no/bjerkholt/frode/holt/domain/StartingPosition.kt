/*
 * This file is part of Holt, an UCI chess engine written in Java.
 *
 * Copyright (c) 2026. Frode Bjerkholt <frode.bjerkholt@gmail.com>.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package no.bjerkholt.frode.holt.domain

data class StartingPosition(
    var whiteKingSquare: Square = Square.E1,
    var blackKingSquare: Square = Square.E8,
    var whiteKingSideRookSquare: Square = Square.H1,
    var blackKingSideRookSquare: Square = Square.H8,
    var whiteQueenSideRookSquare: Square = Square.A1,
    var blackQueenSideRookSquare: Square = Square.A8
) {

    companion object {
        fun of(fen: FEN): StartingPosition {
            val board = DefaultStatefulBoard()
            board.load(fen)
            return StartingPosition(
                board.find(Piece.WHITE_KING, Rank.ONE),
                board.find(Piece.BLACK_KING, Rank.EIGHT),
                board.findLast(Piece.WHITE_ROOK, Rank.ONE),
                board.findLast(Piece.BLACK_ROOK, Rank.EIGHT),
                board.find(Piece.WHITE_ROOK, Rank.ONE),
                board.find(Piece.BLACK_ROOK, Rank.EIGHT)
            )
        }

    }

}

private fun Board.find(piece: Piece, rank: Rank): Square =
    rank.find { this[it] == piece } ?: throw IllegalStateException("$piece not found on $rank")

private fun Board.findLast(piece: Piece, rank: Rank): Square =
    rank.findLast { this[it] == piece } ?: throw IllegalStateException("$piece not found on $rank")

