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

import no.bjerkholt.frode.holt.piece.*

/**
 * Every piece of either colour that attacks [square], as seen through [occupied].
 *
 * Taking the occupancy as a parameter is what makes this usable for static exchange evaluation: remove each attacker
 * from [occupied] as the exchange is played out and call again, and any slider lined up behind it is revealed.
 */
fun Board.attackersTo(square: Square, occupied: Bitboard): Bitboard =
    ((square.whitePawnAttacks() and blackPawns) or
        (square.blackPawnAttacks() and whitePawns) or
        (square.knightMoves() and knights) or
        (square.bishopAttacks(occupied) and bishopsAndQueens) or
        (square.rookAttacks(occupied) and rooksAndQueens) or
        (square.kingMoves() and king)) and occupied

interface AttackDefendMaps {

    fun attacksFrom(square: Square): Bitboard

    fun attacksTo(square: Square): Bitboard
}

interface IncrementalAttackDefendMaps : AttackDefendMaps {

    fun setEnPassantSquare(square: Square)
}

class DefaultAttackDefendMaps(private val board: Board) : IncrementalAttackDefendMaps {
    private var enPassantSquare: Square = Square.NONE
    private var enPassantAttacks: Bitboard = Bitboard()

    override fun setEnPassantSquare(square: Square) {
        enPassantSquare = square
        enPassantAttacks =
            if (square != Square.NONE)
                (if (square.rank == Rank.SIX) square.blackPawnAttacks() and board.whitePawns
                else square.whitePawnAttacks() and board.blackPawns)
            else Bitboard()
    }

    private fun getAttacksFrom(piece: Piece, square: Square): Bitboard {
        return when (piece.type) {
            PieceType.PAWN -> square.pawnAttacks(piece.color)
            PieceType.KNIGHT -> square.knightMoves()
            PieceType.BISHOP -> square.bishopAttacks(board.occupied)
            PieceType.ROOK -> square.rookAttacks(board.occupied)
            PieceType.QUEEN -> square.queenAttacks(board.occupied)
            PieceType.KING -> square.kingMoves()
            else -> Bitboard()
        }
    }

    override fun attacksFrom(square: Square): Bitboard = getAttacksFrom(board.getPiece(square), square)

    override fun attacksTo(square: Square): Bitboard {
        val attacks = board.attackersTo(square, board.occupied)

        // The pawns that could capture en passant only attack the en passant square itself.
        return if (square == enPassantSquare) attacks or enPassantAttacks else attacks
    }
}
