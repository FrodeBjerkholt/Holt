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

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

/**
 * An opening book in the Polyglot format, which is what nearly every book published for chess engines is written in.
 *
 * The engine's own search is settled: the same position searched to the same budget always gives the same move, so
 * without a book Holt plays the same game every time against the same opponent. A book is the usual cure, and it costs
 * nothing in strength because a move it answers with is a move nobody had to search for.
 *
 * The format is a list of sixteen byte records, each a position's key, a move, a weight and a field for learning that
 * is not used here, with the high byte of every number first and the records in order of their key. That ordering is
 * what makes a book of millions of records usable: the records for a position are found by halving the list rather
 * than reading it. The key is the one [Polyglot] keeps, which is why a book written for any other engine fits Holt.
 *
 * Several records may share a key, one for each move the book knows in that position, and the weight says how often
 * each is meant to be picked. Drawing among them by weight is what brings the variety, and it is done afresh for
 * either colour, since a book knows nothing of whose turn it happens to be.
 */
class Book private constructor(private val entries: ByteBuffer, val size: Int) {

    /**
     * A move for the position [chess] stands at, drawn among the book's moves for it by their weights, or [Move.NONE]
     * where the book does not know the position or knows only moves that are not legal in it.
     *
     * Legality is checked rather than assumed. A book is a file like any other and may have been written for a
     * different position of the same key, and a move that cannot be played would otherwise be handed to the GUI.
     */
    fun moveFor(chess: Chess, random: Random = Random.Default): Move {
        val key = chess.zobristKey
        var at = firstEntryFor(key)
        if (at < 0) return Move.NONE

        var total = 0
        var chosen = Move.NONE

        // One pass, keeping each candidate with a probability of its share of the weight seen so
        // far, which draws
        // by weight without first gathering the moves into a list.
        while (at < size && keyAt(at) == key) {
            val move = moveAt(chess, at)
            val weight = weightAt(at)

            if (move != Move.NONE && weight > 0) {
                total += weight
                if (random.nextInt(total) < weight) chosen = move
            }

            at++
        }

        return chosen
    }

    /** Where the records for [key] begin, or −1 where the book has none, found by halving the list. */
    private fun firstEntryFor(key: Long): Int {
        var low = 0
        var high = size - 1
        var found = -1

        while (low <= high) {
            val middle = (low + high) / 2
            // Keys are unsigned, and comparing them as signed longs would put half of them in the
            // wrong order.
            val order = java.lang.Long.compareUnsigned(keyAt(middle), key)

            when {
                order < 0 -> low = middle + 1
                order > 0 -> high = middle - 1
                else -> {
                    found = middle
                    high = middle - 1
                }
            }
        }

        return found
    }

    private fun keyAt(index: Int): Long = entries.getLong(index * ENTRY_BYTES)

    private fun weightAt(index: Int): Int = entries.getShort(index * ENTRY_BYTES + 10).toInt() and 0xFFFF

    /**
     * The move of record [index] as a move legal in [chess], or [Move.NONE] where it is not one.
     *
     * The record holds the squares in three bits each and what a pawn promotes to in three more. Castling is written
     * as the king moving to its own rook's square, which is not how the engine names it, so a king moving from its
     * starting square onto a rook of its own is read as castling that way.
     */
    private fun moveAt(chess: Chess, index: Int): Move {
        val bits = entries.getShort(index * ENTRY_BYTES + 8).toInt() and 0xFFFF

        val to = Square(((bits shr 3) and 7) * 8 + (bits and 7))
        val from = Square(((bits shr 9) and 7) * 8 + ((bits shr 6) and 7))
        val promotion = PROMOTIONS[(bits shr 12) and 7]

        val named =
            if (chess.getPiece(from).type == PieceType.KING && chess.getPiece(to).type == PieceType.ROOK) {
                // The rook's square says which way, and the king's own square says which rank.
                val file = if (to.file.index > from.file.index) "g" else "c"
                "${from}$file${to.rank}"
            } else {
                "$from$to${if (promotion == PieceType.NONE) "" else promotion.toString().lowercase()}"
            }

        return chess.moveFor(named)
    }

    companion object {
        /** Key, move, weight and a field for learning: eight bytes and three pairs. */
        const val ENTRY_BYTES = 16

        /** What the three bits for a promotion mean, nought being no promotion at all. */
        private val PROMOTIONS =
            arrayOf(
                PieceType.NONE,
                PieceType.KNIGHT,
                PieceType.BISHOP,
                PieceType.ROOK,
                PieceType.QUEEN,
                PieceType.NONE,
                PieceType.NONE,
                PieceType.NONE,
            )

        /**
         * Reads [file] as a Polyglot book, or answers null with a word on [complain] where it cannot be read as one.
         *
         * The whole file is held in memory: a book of a million moves is sixteen megabytes, which is less than the
         * transposition table, and halving a list in memory beats seeking about a file at every move of a game.
         */
        fun read(file: File, complain: (String) -> Unit = {}): Book? {
            if (!file.isFile) {
                complain("no book at $file")
                return null
            }

            val bytes = file.readBytes()

            if (bytes.isEmpty() || bytes.size % ENTRY_BYTES != 0) {
                complain("$file is ${bytes.size} bytes, which is not a whole number of Polyglot records")
                return null
            }

            // Polyglot writes the high byte of every number first, whatever the machine would do.
            return Book(ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN), bytes.size / ENTRY_BYTES)
        }
    }
}
