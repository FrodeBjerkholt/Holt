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
@file:Suppress("NOTHING_TO_INLINE")

package no.bjerkholt.frode.holt

/**
 * A key for the pawns alone, ignoring every other piece on the board.
 *
 * The point of it is that pawns hardly ever move. A search will pass through millions of positions sharing one pawn
 * structure, and anything worked out from the pawns alone is the same in all of them, so it is worth working out once
 * and looking up thereafter. See [PawnTable].
 *
 * Built from the same random numbers the full position key uses, with every square of every piece that is not a pawn
 * set to nought. That is what lets the board keep this up to date with an exclusive or and no question asked: a knight
 * arriving toggles nothing, because toggling nothing is what its entry says.
 */
@JvmInline
value class PawnKey(val key: Long = 0L) {

    /** This key with [piece] on [square] come or gone, which is the same thing to an exclusive or. */
    fun toggle(piece: Piece, square: Square): PawnKey = PawnKey(key xor RANDOM[piece.index * 64 + square.index])

    companion object {
        private val RANDOM =
            LongArray(768) { index ->
                // Piece indices nought and one are the black and the white pawn. See DefaultBoard.
                if (index / 64 <= 1) Polyglot.RANDOM_PIECE[index] else 0L
            }
    }
}

/**
 * A key for the pieces of one colour that are not pawns, kept the way [PawnKey] is and from the same random numbers,
 * so that what the search learns about an evaluation can be filed under what a side has besides its pawns. See
 * [CorrectionHistory].
 */
@JvmInline
value class NonPawnKey(val key: Long = 0L) {

    /** This key with [piece] on [square] come or gone, which is the same thing to an exclusive or. */
    fun toggle(piece: Piece, square: Square): NonPawnKey = NonPawnKey(key xor RANDOM[piece.index * 64 + square.index])

    companion object {
        private val RANDOM = LongArray(768) { index -> if (index / 64 >= 2) Polyglot.RANDOM_PIECE[index] else 0L }
    }
}

/**
 * What the pawns alone are worth, remembered by pawn structure so it is worked out once rather than at every leaf.
 *
 * Holds four things, and the split between them matters. The score is what the pawns come to on their own account. The
 * passed pawns come back out as bitboards, because what a passed pawn is worth in itself depends only on the pawns and
 * belongs in here, while what it is worth given where the kings are standing does not and cannot. And the occupied
 * files come back out as eight bit masks, one a colour, because which files are open is a fact about the pawns that
 * the rooks want and the pawns themselves have no use for.
 *
 * That last one is the argument for the whole arrangement in miniature. A rook's file is asked about at every leaf and
 * changes only when a pawn moves, which is the definition of what a table like this is for.
 *
 * The fourth is which wings each side has a pawn majority on that can make a passed pawn. Whether a majority is worth
 * anything depends on which wing the enemy king is on, and the king is no part of a pawn structure, so the table keeps
 * the wings and the evaluator asks about the king.
 *
 * One slot a structure, and a structure landing on a slot another one holds simply takes it. There is nothing to
 * choose between two pawn structures, and a table of this size is wanted for how often it hits rather than for keeping
 * anything in particular.
 *
 * An empty slot reads as a structure with no pawns, which is exactly what it is: key nought, no passed pawns, no
 * occupied files, no majorities, worth nothing. A real structure hashing to nought would be read as that too, which is
 * a chance of one in two to the sixty four and the same chance every other hash in the engine runs.
 */
class PawnTable {

    private val keys = LongArray(SIZE)
    private val middlegame = IntArray(SIZE)
    private val endgame = IntArray(SIZE)
    private val whitePassed = LongArray(SIZE)
    private val blackPassed = LongArray(SIZE)
    // Two a slot, the black colour's first, so that a colour finds its own by its index and nobody
    // asks which it is.
    private val files = IntArray(2 * SIZE)
    private val majorities = IntArray(SIZE)

    fun slotFor(key: PawnKey): Int = (key.key and MASK).toInt()

    fun holds(slot: Int, key: PawnKey): Boolean = keys[slot] == key.key

    fun middlegameAt(slot: Int): Int = middlegame[slot]

    fun endgameAt(slot: Int): Int = endgame[slot]

    fun whitePassedAt(slot: Int): Bitboard = Bitboard(whitePassed[slot])

    fun blackPassedAt(slot: Int): Bitboard = Bitboard(blackPassed[slot])

    /** Which of the eight files hold a white pawn, bit nought being the a file. See [filesOf]. */
    fun whiteFilesAt(slot: Int): Int = filesAt(slot, Color.WHITE)

    fun blackFilesAt(slot: Int): Int = filesAt(slot, Color.BLACK)

    /** Which of the eight files hold a pawn of [color], bit nought being the a file. */
    fun filesAt(slot: Int, color: Color): Int = files[2 * slot + color.index]

    /**
     * Which wings each side holds a pawn majority on that can make a passed pawn, four bits: white's queenside and
     * kingside in the lowest two, black's in the two above. See [QUEENSIDE] and [KINGSIDE].
     */
    fun majoritiesAt(slot: Int): Int = majorities[slot]

    /** The two bits of [majoritiesAt] that are [color]'s, queenside in the lower and kingside in the upper. */
    fun majoritiesAt(slot: Int, color: Color): Int = (majorities[slot] shr (2 - 2 * color.index)) and 3

    fun store(
        slot: Int,
        key: PawnKey,
        middlegame: Int,
        endgame: Int,
        white: Bitboard,
        black: Bitboard,
        whiteFiles: Int,
        blackFiles: Int,
        majorities: Int,
    ) {
        keys[slot] = key.key
        this.middlegame[slot] = middlegame
        this.endgame[slot] = endgame
        whitePassed[slot] = white.toLong()
        blackPassed[slot] = black.toLong()
        files[2 * slot + Color.WHITE.index] = whiteFiles
        files[2 * slot + Color.BLACK.index] = blackFiles
        this.majorities[slot] = majorities
    }

    companion object {
        /** Slots, a power of two so that a key becomes one by masking. Eight thousand covers a search's structures. */
        const val SIZE = 1 shl 13

        const val MASK = (SIZE - 1).toLong()

        /** The bit in [majoritiesAt] for a majority on the a to d files, shifted up by two for black. */
        const val QUEENSIDE = 1

        /** The bit in [majoritiesAt] for a majority on the e to h files, shifted up by two for black. */
        const val KINGSIDE = 2

        /**
         * The files these pawns stand on, folded into the low eight bits.
         *
         * Every rank of the board is folded onto the first by shifting and merging, so the eight bits left at the
         * bottom say which files hold at least one of them. Three shifts rather than a walk of the pawns, since a
         * count of what is on each file is not wanted here, only whether anything is.
         */
        fun filesOf(pawns: Bitboard): Int {
            var folded = pawns.toLong()

            folded = folded or (folded ushr 32)
            folded = folded or (folded ushr 16)
            folded = folded or (folded ushr 8)

            return (folded and 0xFFL).toInt()
        }
    }
}
