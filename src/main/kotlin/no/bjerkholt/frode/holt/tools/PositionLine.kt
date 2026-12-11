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
package no.bjerkholt.frode.holt.tools

import java.nio.ByteBuffer
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.Square
import no.bjerkholt.frode.holt.eval.Network

/**
 * A line of positions as [DataGen] writes it, `board side castling en-passant clock move | score | result`, and how it
 * becomes a [TrainingSet] record.
 *
 * Every line is read from the bytes it came in, without being made into a string, since billions of them are read and
 * the reading is most of what it costs to make the records. The functions here are small so that each can be read on
 * its own; none of them allocates.
 */
internal object PositionLine {

    /** The longest line kept; anything past it is cut off. */
    const val MAX_LINE = 256

    private const val MAX_SCORE = 32_000

    private const val BAR = '|'.code.toByte()

    private const val SPACE = ' '.code.toByte()

    /** Where a board begins: a FEN's first square is a8, the fifty seventh as the engine counts them. */
    private const val A8 = 56

    private const val NOT_EIGHT_BY_EIGHT = "a board that is not eight ranks of eight squares"

    /**
     * Whether a line that did not end in a new line is all there: both bars, and the three characters of the result
     * after the second. One that is not is a line caught half written.
     */
    fun isWhole(line: ByteArray, length: Int): Boolean {
        var bars = 0
        var second = 0

        for (i in 0 ..< length) {
            if (line[i] == BAR && ++bars == 2) second = i
        }

        return bars == 2 && length >= second + 5
    }

    /**
     * Reads one [line], which ends in a nought, and writes its record at [into]'s place.
     *
     * The record has everything as the side to move sees it, so the score and the point are turned round for black. A
     * line that is not one of positions, with no board, a letter that is no piece or a bar missing, is refused, and
     * may leave part of a record behind it; see [RecordFile].
     */
    fun parse(line: ByteArray, into: ByteBuffer) {
        // The side to move stands after the board, and decides how the board is to be seen.
        val boardEnd = indexOf(line, SPACE, from = 0)
        val white = line[boardEnd + 1] == 'w'.code.toByte()

        writeBoard(line, boardEnd, white, into)

        // Two bars: the score is after the first and the result after the second.
        val scoreStart = afterBar(line, boardEnd)
        val score = scoreFrom(line, scoreStart)
        val point = pointFrom(line, afterBar(line, scoreStart))

        into.putShort((if (white) score else -score).coerceIn(-MAX_SCORE, MAX_SCORE).toShort())
        into.put((if (white) point else 2 - point).toByte())
        into.put((if (white) 1 else 0).toByte())
    }

    /**
     * Writes the squares that are stood on, a bit each, and what stands on them, four bits each in two words, for the
     * board that fills the first [end] bytes of [line].
     *
     * Each rank is counted out to its eight squares, since the squares run on from one rank into the next: a rank too
     * long would put its last piece on the rank above, and a rank too short every piece after it a square out.
     */
    private fun writeBoard(line: ByteArray, end: Int, white: Boolean, into: ByteBuffer) {
        var squares = 0L
        var low = 0L
        var high = 0L
        var count = 0
        var square = A8
        var file = 0

        for (i in 0 ..< end) {
            val char = line[i].toInt().toChar()

            when {
                char == '/' -> {
                    require(file == 8) { NOT_EIGHT_BY_EIGHT }
                    square -= 16
                    file = 0
                }
                char.isDigit() -> {
                    square += char - '0'
                    file += char - '0'
                }
                else -> {
                    // Asked before the square is looked up, which a rank too many would have read
                    // before the start of the table.
                    require(count < TrainingSet.MAX_PIECES) { "more than ${TrainingSet.MAX_PIECES} pieces on a board" }
                    require(file < 8 && square in 0..63) { "a piece off the board" }

                    val piece = Piece.fromLetter(char)
                    val feature =
                        if (white) Network.whiteFeature(piece, Square(square))
                        else Network.blackFeature(piece, Square(square))

                    // What stands there is the switch without its square, which the bit says.
                    val kind = (feature ushr TrainingSet.SQUARE_BITS).toLong()
                    val shift = (count and (TrainingSet.KINDS_A_WORD - 1)) * TrainingSet.KIND_BITS

                    if (count < TrainingSet.KINDS_A_WORD) low = low or (kind shl shift)
                    else high = high or (kind shl shift)

                    squares = squares or (1L shl (square xor TrainingSet.RANKS_TURNED))
                    count++
                    square++
                    file++
                }
            }
        }

        // Eight whole ranks end on the first square of the second rank.
        require(file == 8 && square == 8) { NOT_EIGHT_BY_EIGHT }

        into.putLong(squares)
        into.putLong(low)
        into.putLong(high)
    }

    /**
     * The place of the first [byte] of [line] from [from] on.
     *
     * Not stopped at the nought that ends the line, since a test at every byte cost the reading three percent. The
     * array is nought past the end of the line instead, see [RecordFile], so a line without the byte runs off the end
     * of the array and is refused there, rather than finding it in what a longer line before had left.
     */
    private fun indexOf(line: ByteArray, byte: Byte, from: Int): Int {
        var at = from

        while (line[at] != byte) at++

        return at
    }

    /** Where the number after the next bar begins: past the bar and the space that follows it. */
    private fun afterBar(line: ByteArray, from: Int): Int = indexOf(line, BAR, from) + 2

    /** The score that begins at [from], in centipawns for white, with its sign if it has one. */
    private fun scoreFrom(line: ByteArray, from: Int): Int {
        var at = from

        val negative = line[at] == '-'.code.toByte()
        if (negative) at++

        var score = 0
        while (line[at] in '0'.code.toByte()..'9'.code.toByte()) score = score * 10 + (line[at++] - '0'.code.toByte())

        return if (negative) -score else score
    }

    /** Twice the point white took, from the result that begins at [from]: `1.0`, `0.5` or `0.0`. */
    private fun pointFrom(line: ByteArray, from: Int): Int =
        if (line[from] == '1'.code.toByte()) 2 else if (line[from + 2] == '5'.code.toByte()) 1 else 0
}
