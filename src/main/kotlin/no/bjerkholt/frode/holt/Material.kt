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

import no.bjerkholt.frode.holt.Bitboard.Companion.darkSquares
import no.bjerkholt.frode.holt.Bitboard.Companion.lightSquares

interface Material {

    val pieceCounts: IntArray
}

class DefaultMaterial(val board: Board) : Material {
    override val pieceCounts: IntArray = IntArray(12)

    fun placePiece(piece: Piece) {
        pieceCounts[piece.type.index]++
    }

    fun removePiece(piece: Piece) {
        pieceCounts[piece.type.index]--
    }

    fun isInsufficientMaterial(): Boolean {
        if (board.pawns.isNotEmpty() || board.queens.isNotEmpty() || board.rooks.isNotEmpty()) {
            return false
        }

        val whiteCount = board.white.countOneBits()
        val blackCount = board.black.countOneBits()

        val count = whiteCount + blackCount

        if (count == 4) {
            val whiteBishopCount = pieceCounts[Piece.WHITE_BISHOP.index]
            val blackBishopCount = pieceCounts[Piece.BLACK_BISHOP.index]

            if (whiteCount > 1 && blackCount > 1) {
                return !((whiteBishopCount == 1 && blackBishopCount == 1) &&
                    ((board.whiteBishops and lightSquares).isEmpty() !=
                        ((board.blackBishops and lightSquares).isEmpty())))
            }

            if (whiteCount == 3 || blackCount == 3) {
                return whiteBishopCount == 2 &&
                    ((lightSquares and board.whiteBishops).isEmpty() ||
                        (darkSquares and board.whiteBishops).isEmpty()) ||
                    blackBishopCount == 2 &&
                        ((lightSquares and board.blackBishops).isEmpty() ||
                            (darkSquares and board.blackBishops).isEmpty())
            }

            return pieceCounts[Piece.WHITE_KNIGHT.index] == 2 || pieceCounts[Piece.BLACK_KNIGHT.index] == 2
        }

        if (
            (board.whiteKing or board.whiteBishops) == board.white &&
                ((board.blackKing or board.blackBishops) == board.black)
        ) {
            return (((board.whiteBishops and lightSquares).isEmpty()) xor
                ((board.blackBishops and darkSquares).isEmpty()))
        }

        return count < 4
    }
}
