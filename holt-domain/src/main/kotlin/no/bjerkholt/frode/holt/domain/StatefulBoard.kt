/*
                                * This file is part of Holt, an UCI chess engine written in Kotlin.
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
                                * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
                                * GNU General Public License for more details.
                                *
                                * You should have received a copy of the GNU General Public License
                                * along with this program.  If not, see <https://www.gnu.org/licenses/>.
                                */
package no.bjerkholt.frode.holt.domain

interface StatefulBoard : Board, MutableState {

    val whiteSide: BoardSide
    val blackSide: BoardSide

    fun ownSide(): BoardSide = if (isWhiteToMove()) whiteSide else blackSide

    fun enemySide(): BoardSide = if (isWhiteToMove()) blackSide else whiteSide
}

open class DefaultStatefulBoard(private val state: DefaultState = DefaultState()) :
    DefaultBoard(), MutableState by state, StatefulBoard {

    override val whiteSide = WhiteBoardSide(this)
    override val blackSide = BlackBoardSide(this)

    override var enPassantSquare: Square?
        get() = state.enPassantSquare
        set(value) {
            var new: Square? = null

            if (value != null) {
                if (value.rank == Rank.THREE) {
                    val to = value.up()
                    if (to != null && pawnCanEnPassantCapture(to, Piece.BLACK_PAWN)) {
                        new = value
                    }
                } else {
                    val to = value.down()
                    if (to != null && pawnCanEnPassantCapture(to, Piece.WHITE_PAWN)) {
                        new = value
                    }
                }
            }

            state.enPassantSquare = new
        }

    private fun pawnCanEnPassantCapture(square: Square, piece: Piece): Boolean {
        square.left()?.let {
            if (getPiece(it) == piece) {
                return true
            }
        }
        square.right()?.let {
            if (getPiece(it) == piece) {
                return true
            }
        }
        return false
    }

    override fun toString(): String {
        return Lichess.editorURI(FEN(this)).toString()
    }
}
