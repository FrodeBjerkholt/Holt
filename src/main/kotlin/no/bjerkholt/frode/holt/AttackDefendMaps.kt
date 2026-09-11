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

interface AttackDefendMaps {

    fun attacksFrom(square: Square): Bitboard

    fun attacksTo(square: Square): Bitboard
}

interface IncrementalAttackDefendMaps : AttackDefendMaps {

    fun placePiece(piece: Piece, square: Square)

    fun removePiece(piece: Piece, square: Square)

    fun setEnPassantSquare(square: Square)
}

class CachedAttackDefendMaps(private val board: Board) : IncrementalAttackDefendMaps {
    private val attacksFrom = BitboardArray(64)
    private var cachedFrom: Bitboard = Bitboard()
    private val attacksTo = BitboardArray(64)
    private var cachedTo: Bitboard = Bitboard()
    private var enPassantAttacks: Bitboard = Bitboard()

    override fun placePiece(piece: Piece, square: Square) {
        val attacks = getAttacksFrom(piece, square)
        cachedTo = cachedTo and attacks.inv()
        attacksFrom[square] = attacks
        cachedFrom = (cachedFrom and attacksTo(square).inv()) or square.toBitboard()
    }

    override fun removePiece(piece: Piece, square: Square) {
        cachedTo = cachedTo and attacksFrom[square].inv()
        attacksFrom[square] = Bitboard()
        cachedFrom = (cachedFrom and attacksTo(square).inv()) or square.toBitboard()
    }

    override fun setEnPassantSquare(square: Square) {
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

    override fun attacksFrom(square: Square): Bitboard {
        val bit = square.toBitboard()

        //        if ((cachedFrom and bit).isNotEmpty()) {
        //            return attacksFrom[square]
        //        }

        val piece = board.getPiece(square)
        val attacks = getAttacksFrom(piece, square)

        attacksFrom[square] = attacks
        //        cachedFrom = cachedFrom or bit
        return attacks
    }

    override fun attacksTo(square: Square): Bitboard {
        val bit = square.toBitboard()

        //        if ((cachedTo and bit).isNotEmpty()) {
        //            return attacksTo[square]
        //        }

        val occupied = board.occupied

        val attacks =
            (square.whitePawnAttacks() and board.blackPawns) or
                (square.blackPawnAttacks() and board.whitePawns) or
                (square.knightMoves() and board.knights) or
                (square.bishopAttacks(occupied) and board.bishopsAndQueens) or
                (square.rookAttacks(occupied) and board.rooksAndQueens) or
                (square.kingMoves() and board.king) or
                enPassantAttacks

        attacksTo[square] = attacks
        //        cachedTo = cachedTo or bit
        return attacks
    }
}
