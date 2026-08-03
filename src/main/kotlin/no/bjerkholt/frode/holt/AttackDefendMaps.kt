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

    fun getAttacksFrom(square: Square): Bitboard

    fun getAttacksTo(square: Square): Bitboard
}

interface IncrementalAttackDefendMaps : AttackDefendMaps {

    fun placePiece(piece: Piece, square: Square)

    fun removePiece(piece: Piece, square: Square)
}

class DefaultIncrementalAttackDefendMaps(val position: Position) : IncrementalAttackDefendMaps {

    private val squareAttacks: Array<Attacks> = Array(64) { Attacks() }

    override fun placePiece(piece: Piece, square: Square) {
        val attacks = squareAttacks[square.index]
        attacks.to = getAttacksTo(piece, square)
        updateAffected(attacks, square)
    }

    override fun removePiece(piece: Piece, square: Square) {
        val attacks = squareAttacks[square.index]
        updateAffected(attacks, square)
        attacks.to = Bitboard()
    }

    private fun updateAffected(attacks: Attacks, square: Square) {
        ((attacks.from or attacks.to) and position.occupied).forEachBit { bit ->
            val sq = bit.square
            val index = sq.index
            val attacks = squareAttacks[index]
            val after = getAttacksTo(position[square], sq)
            val diff = attacks.to xor after
            diff.forEach { toggleAttackFrom(it, sq) }
            attacks.to = after
        }

        attacks.to.forEachBit { toggleAttackFrom(it, square) }
    }

    private fun toggleAttackFrom(bit: Bitboard, from: Square) {
        val index = bit.index
        val attacks = squareAttacks[index]
        attacks.from = attacks.from xor from.toBitboard()
    }

    private fun getAttacksTo(piece: Piece, square: Square): Bitboard {
        return when (val pieceType = piece.type) {
            PieceType.PAWN -> square.pawnAttacks(position.colorToMove)
            PieceType.KNIGHT -> square.knightMoves()
            PieceType.BISHOP -> square.bishopAttacks(position.occupied)
            PieceType.ROOK -> square.rookAttacks(position.occupied)
            PieceType.QUEEN -> square.queenAttacks(position.occupied)
            PieceType.KING -> square.kingMoves()
            else -> {
                throw IllegalArgumentException("Unknown piece type: $pieceType")
            }
        }
    }

    override fun getAttacksFrom(square: Square): Bitboard {
        return squareAttacks[square.index].from
    }

    override fun getAttacksTo(square: Square): Bitboard {
        return squareAttacks[square.index].to
    }

    private class Attacks(var to: Bitboard = Bitboard(), var from: Bitboard = Bitboard())
}
