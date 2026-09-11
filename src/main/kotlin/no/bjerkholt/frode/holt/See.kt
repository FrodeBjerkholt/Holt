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

import no.bjerkholt.frode.holt.piece.bishopAttacks
import no.bjerkholt.frode.holt.piece.rookAttacks

/** Centipawn values used for exchange evaluation and move ordering. */
object PieceValues {
    // The king's value is only ever used to rank it as the least desirable attacker; an exchange
    // that reaches the
    // king has already been decided.
    private val values = intArrayOf(100, 320, 330, 500, 900, 10000, 0)

    operator fun get(type: PieceType): Int = values[type.index]
}

/**
 * Static exchange evaluation, answering whether [move] wins at least [threshold] centipawns once the whole sequence of
 * recaptures on the destination square has been played out.
 *
 * Answering the threshold question rather than computing an exact score lets the swap loop stop as soon as the outcome
 * is settled, which is usually after one or two captures.
 *
 * Castling captures nothing, and en passant and promotions are treated as an even trade. That is the usual
 * simplification: both are rare enough that the swap list is not worth complicating.
 */
fun Position.seeGreaterOrEqual(move: Move, threshold: Int): Boolean {
    if (move.type != MoveType.NORMAL) return 0 >= threshold

    val from = move.from
    val to = move.to

    // What we stand to win by capturing, measured against the threshold.
    var swap = PieceValues[getPiece(to).type] - threshold
    if (swap < 0) return false

    // If losing the capturing piece still clears the threshold, nothing later can change the
    // answer.
    swap = PieceValues[getPiece(from).type] - swap
    if (swap <= 0) return true

    var occupied = (occupied xor from.toBitboard()) xor to.toBitboard()
    var attackers = attackersTo(to, occupied)
    var whiteToMove = isWhiteToMove()
    var result = 1

    while (true) {
        whiteToMove = !whiteToMove
        attackers = attackers and occupied

        val side = if (whiteToMove) white else black
        val sideAttackers = attackers and side

        if (sideAttackers.isEmpty()) break

        result = result xor 1

        // Recapture with the least valuable attacker, revealing any slider lined up behind it.
        val pawn = sideAttackers and pawns
        if (pawn.isNotEmpty()) {
            swap = PieceValues[PieceType.PAWN] - swap
            if (swap < result) break
            occupied = occupied xor pawn.first()
            attackers = attackers or (to.bishopAttacks(occupied) and bishopsAndQueens)
            continue
        }

        val knight = sideAttackers and knights
        if (knight.isNotEmpty()) {
            swap = PieceValues[PieceType.KNIGHT] - swap
            if (swap < result) break
            occupied = occupied xor knight.first()
            continue
        }

        val bishop = sideAttackers and bishops
        if (bishop.isNotEmpty()) {
            swap = PieceValues[PieceType.BISHOP] - swap
            if (swap < result) break
            occupied = occupied xor bishop.first()
            attackers = attackers or (to.bishopAttacks(occupied) and bishopsAndQueens)
            continue
        }

        val rook = sideAttackers and rooks
        if (rook.isNotEmpty()) {
            swap = PieceValues[PieceType.ROOK] - swap
            if (swap < result) break
            occupied = occupied xor rook.first()
            attackers = attackers or (to.rookAttacks(occupied) and rooksAndQueens)
            continue
        }

        val queen = sideAttackers and queens
        if (queen.isNotEmpty()) {
            swap = PieceValues[PieceType.QUEEN] - swap
            if (swap < result) break
            occupied = occupied xor queen.first()
            attackers =
                attackers or
                    (to.bishopAttacks(occupied) and bishopsAndQueens) or
                    (to.rookAttacks(occupied) and rooksAndQueens)
            continue
        }

        // Only the king is left, and it may not recapture into a square the other side still
        // attacks.
        return if ((attackers and side.inv()).isNotEmpty()) (result xor 1) == 1 else result == 1
    }

    return result == 1
}
