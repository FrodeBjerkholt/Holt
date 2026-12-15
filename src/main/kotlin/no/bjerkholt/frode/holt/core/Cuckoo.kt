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

import no.bjerkholt.frode.holt.core.piece.bishopMoves
import no.bjerkholt.frode.holt.core.piece.kingMoves
import no.bjerkholt.frode.holt.core.piece.knightMoves
import no.bjerkholt.frode.holt.core.piece.pinBetween
import no.bjerkholt.frode.holt.core.piece.rookMoves

/**
 * The moves that can be taken back, by the key each turns a position's into the next one's, for
 * [Chess.upcomingRepetition]: every move of a knight, bishop, rook, queen or king of either colour to a square it
 * reaches on an empty board, the side to move changing with it. One entry serves a move and the move back, whose keys
 * are the same.
 *
 * They are held in a cuckoo table, where a key sits in one of two slots its bits pick, so that looking one up is two
 * reads and a miss costs no more than a hit. Marcel van Kervinck's way of finding a repetition one move ahead, as
 * Stockfish keeps it, Polyglot's keys taking the place of its own.
 */
internal object Cuckoo {
    private const val SIZE = 1 shl 13

    /** The keys of the moves, nought in an empty slot, which no move's key is. */
    private val keys = LongArray(SIZE)

    /** Each slot's move, as its first square's index times 64 and its second's. */
    private val squares = IntArray(SIZE)

    /** The squares a slot's move passes over, which have to be empty for it to be played. */
    private val passed = LongArray(SIZE)

    /** How many moves the table holds. */
    val count: Int

    init {
        var stored = 0
        for (index in Piece.BLACK_KNIGHT.index..Piece.WHITE_KING.index) {
            val piece = Piece(index)
            for (from in 0 until 64) {
                val reach = reachOnEmptyBoard(piece.type, Square[from])
                for (to in from + 1 until 64) {
                    if (!(reach contains Square[to])) continue

                    insert(
                        Polyglot.RANDOM_PIECE[index * 64 + from] xor
                            Polyglot.RANDOM_PIECE[index * 64 + to] xor
                            Polyglot.RANDOM_WHITE_TO_MOVE,
                        from * 64 + to,
                        (Square[from].pinBetween(Square[to]) and Square[to].toBitboard().inv()).toLong(),
                    )
                    stored++
                }
            }
        }
        count = stored
    }

    private fun reachOnEmptyBoard(type: PieceType, square: Square): Bitboard =
        when (type) {
            PieceType.KNIGHT -> square.knightMoves()
            PieceType.BISHOP -> square.bishopMoves()
            PieceType.ROOK -> square.rookMoves()
            PieceType.QUEEN -> square.bishopMoves() or square.rookMoves()
            else -> square.kingMoves()
        }

    /**
     * Puts a move in its first slot, and whatever stood there into its other slot, and so on until a slot is empty.
     * The table is filled less than half, where this ends soon; the bound only turns a set of keys that never lets it
     * end into an error at start.
     */
    private fun insert(key: Long, squaresOf: Int, over: Long) {
        var k = key
        var s = squaresOf
        var p = over
        var slot = first(k)

        repeat(SIZE) {
            val heldKey = keys[slot]
            val heldSquares = squares[slot]
            val heldPassed = passed[slot]
            keys[slot] = k
            squares[slot] = s
            passed[slot] = p
            if (heldKey == 0L) return

            k = heldKey
            s = heldSquares
            p = heldPassed
            slot = if (slot == first(k)) second(k) else first(k)
        }

        error("the cuckoo table could not place every move")
    }

    private fun first(key: Long): Int = (key and (SIZE - 1).toLong()).toInt()

    private fun second(key: Long): Int = ((key ushr 16) and (SIZE - 1).toLong()).toInt()

    /** The slot of the move whose key is [key], or -1 where no move has it. */
    fun slotOf(key: Long): Int {
        val one = first(key)
        if (keys[one] == key) return one

        val two = second(key)
        return if (keys[two] == key) two else -1
    }

    fun from(slot: Int): Square = Square[squares[slot] / 64]

    fun to(slot: Int): Square = Square[squares[slot] % 64]

    fun passed(slot: Int): Bitboard = Bitboard(passed[slot])
}
