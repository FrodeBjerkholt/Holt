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
package no.bjerkholt.frode.holt.core

import no.bjerkholt.frode.holt.core.piece.bishopAttacks
import no.bjerkholt.frode.holt.core.piece.rookAttacks

/**
 * What the pieces are worth, in centipawns, where an exchange is weighed and where the captures are ordered. The
 * search hands down the values a tuning run sets, since core knows nothing of the search; the defaults here are the
 * round values the search started from, which core and its tests use. The king's value only ever ranks it as the least
 * desirable attacker: an exchange that reaches the king has already been decided.
 */
class PieceValues(
    val pawn: Int = 100,
    val knight: Int = 320,
    val bishop: Int = 330,
    val rook: Int = 500,
    val queen: Int = 900,
) {
    private val values = intArrayOf(pawn, knight, bishop, rook, queen, KING, 0)

    operator fun get(type: PieceType): Int = values[type.index]

    companion object {
        private const val KING = 10000

        val DEFAULT = PieceValues()
    }
}

/**
 * Static exchange evaluation, bound to one board and one colour the way an evaluator and a move generator are.
 *
 * [ownSide] is the colour whose move is being weighed. The exchange itself alternates, so both sides are held and the
 * loop swaps between them rather than working out a colour and then asking the board to take itself apart by it.
 */
class See(
    private val position: Position,
    private val ownSide: Side,
    private val enemySide: Side,
    private val values: PieceValues = PieceValues.DEFAULT,
) {
    // Copied out of the values so that the swap loop reads each in one load. The loop's locals are
    // the attackers themselves, so these carry the word.
    private val pawnValue = values.pawn
    private val knightValue = values.knight
    private val bishopValue = values.bishop
    private val rookValue = values.rook
    private val queenValue = values.queen

    /**
     * Whether [move] wins at least [threshold] centipawns once the whole sequence of recaptures on the destination
     * square has been played out.
     *
     * Answering the threshold question rather than computing an exact score lets the swap loop stop as soon as the
     * outcome is settled, which is usually after one or two captures.
     *
     * Castling captures nothing, and en passant and promotions are treated as an even trade. That is the usual
     * simplification: both are rare enough that the swap list is not worth complicating.
     */
    fun greaterOrEqual(move: Move, threshold: Int): Boolean {
        if (move.type != MoveType.NORMAL) return 0 >= threshold

        val from = move.from
        val to = move.to

        // What we stand to win by capturing, measured against the threshold.
        var swap = values[position.getPiece(to).type] - threshold
        if (swap < 0) return false

        // If losing the capturing piece still clears the threshold, nothing later can change the
        // answer.
        swap = values[position.getPiece(from).type] - swap
        if (swap <= 0) return true

        var occupied = (position.occupied xor from.toBitboard()) xor to.toBitboard()
        var attackers = position.attackersTo(to, occupied)

        // Every capture turns swap round: after one of theirs it is what we would be ahead of the
        // threshold by on taking back, after one of ours it is what we would be ahead by on their
        // taking back, negated. ownAhead is 1 while the capture being weighed is ours, which is
        // when stopping after it leaves us at or above the threshold, and 0 while it is theirs. A
        // capture that cannot pay breaks out at swap < 0 on their turn and at swap <= 0 on ours,
        // which is the one test swap < ownAhead, and when the captures run out ownAhead is the
        // answer.
        var ownToMove = true
        var ownAhead = 1

        while (true) {
            ownToMove = !ownToMove
            attackers = attackers and occupied

            // Asked of the side rather than of the board. The board holds a knight of each colour
            // in the one place and has to put them together to be asked for knights, which is work
            // done only to undo it a line later against the colour to move.
            val side = if (ownToMove) ownSide else enemySide
            val sideAttackers = attackers and side.pieces

            if (sideAttackers.isEmpty()) break

            ownAhead = ownAhead xor 1

            // Recapture with the least valuable attacker, revealing any slider lined up behind it.
            // What is revealed may belong to either side, so the boards the sliders are looked for
            // in stay the ones holding both colours.
            val pawn = sideAttackers and side.pawns
            if (pawn.isNotEmpty()) {
                swap = pawnValue - swap
                if (swap < ownAhead) break
                occupied = occupied xor pawn.first()
                attackers = attackers or (to.bishopAttacks(occupied) and position.bishopsAndQueens)
                continue
            }

            val knight = sideAttackers and side.knights
            if (knight.isNotEmpty()) {
                swap = knightValue - swap
                if (swap < ownAhead) break
                occupied = occupied xor knight.first()
                continue
            }

            val bishop = sideAttackers and side.bishops
            if (bishop.isNotEmpty()) {
                swap = bishopValue - swap
                if (swap < ownAhead) break
                occupied = occupied xor bishop.first()
                attackers = attackers or (to.bishopAttacks(occupied) and position.bishopsAndQueens)
                continue
            }

            val rook = sideAttackers and side.rooks
            if (rook.isNotEmpty()) {
                swap = rookValue - swap
                if (swap < ownAhead) break
                occupied = occupied xor rook.first()
                attackers = attackers or (to.rookAttacks(occupied) and position.rooksAndQueens)
                continue
            }

            val queen = sideAttackers and side.queens
            if (queen.isNotEmpty()) {
                swap = queenValue - swap
                if (swap < ownAhead) break
                occupied = occupied xor queen.first()
                attackers =
                    attackers or
                        (to.bishopAttacks(occupied) and position.bishopsAndQueens) or
                        (to.rookAttacks(occupied) and position.rooksAndQueens)
                continue
            }

            // Only the king is left, and it may not recapture into a square the other side still
            // attacks, so the exchange stops a capture short and the answer is the one before it.
            return if ((attackers and side.pieces.inv()).isNotEmpty()) ownAhead == 0 else ownAhead == 1
        }

        return ownAhead == 1
    }
}

/**
 * One [See] a colour for [position], asked of whichever side is to move.
 *
 * A node cannot settle on one: a null move hands the turn over without going anywhere, so the same ply can be asked
 * about either side. Built once a search and shared by everything in it that weighs an exchange.
 */
class Exchanges(private val position: Position, values: PieceValues = PieceValues.DEFAULT) {
    private val white = See(position, position.whiteSide, position.blackSide, values)
    private val black = See(position, position.blackSide, position.whiteSide, values)

    /** Whether [move] wins at least [threshold] centipawns for the side to move. See [See.greaterOrEqual]. */
    fun greaterOrEqual(move: Move, threshold: Int): Boolean =
        (if (position.isWhiteToMove()) white else black).greaterOrEqual(move, threshold)
}
