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

import java.io.File
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import no.bjerkholt.frode.holt.core.Color
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.core.Square
import no.bjerkholt.frode.holt.eval.Network
import no.bjerkholt.frode.holt.eval.Shape

/**
 * Positions to teach a [Network] with, as [DataGen] writes them, held the way the teaching wants them.
 *
 * A position is a record of [RECORD] bytes: the squares that are stood on, a bit each; what stands on each of them,
 * four bits each; the score, the point and whose move it is. All of it is as the side to move sees the board, and what
 * the other side sees follows from each switch by [Network.mirrored] and is not kept.
 *
 * The records are not read into memory but mapped into it. A file of positions has a file of its records beside it,
 * under its name with [SUFFIX] after, written the first time the positions are read and added to when they have grown;
 * see [recordsOf]. Mapped, the records are the system's to keep in memory or leave on the disk as it has room, so the
 * pile is bounded by neither the heap nor what one array holds, which was 8.6 billion switches, about half a billion
 * positions, and which a sixth generation came within a twentieth of. It is also read once rather than every time: 355
 * million positions took twelve minutes to read from their text, and are there at once from their records.
 *
 * The switches had been sixteen bits each with a place kept for where each position's began, forty five bytes a
 * position at the seventeen pieces these games average. A record is twenty eight whatever is on the board.
 */
class TrainingSet
private constructor(
    /** The records of each file, one run of them after another. */
    private val parts: Array<MemorySegment>,
    /** The number of the first position of each part, with the number of positions in all at the end. */
    private val starts: IntArray,
    /** What the mapped files are held by, or null where the records are in the heap. */
    private val arena: Arena?,
) : AutoCloseable {
    val size: Int
        get() = starts[parts.size]

    /** One position read out of a set, and the room to read the next into: one to a thread. */
    class Position {
        /** The switches the position turns on, as the side to move sees the board, the first [count] of these. */
        val switches = IntArray(MAX_PIECES)
        var count = 0

        /** Centipawns, for the side to move. */
        var score = 0

        /** Twice the point the side to move took: nought, one or two. */
        var result = 0

        /** The record's own fields, kept for [perspectives]: the squares stood on, what stands on them, whose move. */
        var squares = 0L
        var low = 0L
        var high = 0L
        var white = true

        /**
         * The switches the position turns on from each point of view in a network of [shape]: the side to move's into
         * [own] and the other side's into [other], the first [count] of each, in the order the pieces stand in the
         * FEN. Each point of view is worked out from its own king, as the engine works it out, through
         * [Network.feature]; with one bucket the side to move's switches are [switches] and the other side's are
         * [Network.mirrored] of them, so a network of the first format is taught exactly as it was.
         */
        fun perspectives(shape: Shape, own: IntArray, other: IntArray): Int {
            // The kings first, since each point of view hangs on where its own king stands.
            var ownKing = 0
            var otherKing = 0
            var left = squares
            var i = 0

            while (left != 0L) {
                val square = left.countTrailingZeroBits() xor RANKS_TURNED
                val kind = kindOf(low, high, i)

                if (kind == OWN_KING) ownKing = square else if (kind == OTHER_KING) otherKing = square

                left = left and (left - 1)
                i++
            }

            val whiteKey = shape.key(true, Square(if (white) ownKing else otherKing))
            val blackKey = shape.key(false, Square(if (white) otherKing else ownKing))

            left = squares
            i = 0

            while (left != 0L) {
                val square = Square(left.countTrailingZeroBits() xor RANKS_TURNED)
                val kind = kindOf(low, high, i)
                val pieceIsWhite = (kind < KINDS_A_SIDE) == white
                val piece = PieceType[kind % KINDS_A_SIDE] color (if (pieceIsWhite) Color.WHITE else Color.BLACK)

                val whites = Network.feature(true, whiteKey, piece, square)
                val blacks = Network.feature(false, blackKey, piece, square)

                own[i] = if (white) whites else blacks
                other[i] = if (white) blacks else whites

                left = left and (left - 1)
                i++
            }

            return i
        }
    }

    /**
     * Reads position number [position] into [into].
     *
     * The switches come out in the order the pieces stand in a FEN, the eighth rank first, which is the order they
     * were kept in when they were kept one by one. It matters: the sums of a position are added up in floating point,
     * where another order gives another last bit, and the same positions are to give the same network as they did. The
     * squares are therefore kept with the ranks turned round, so that the lowest bit is a8, and turned back here for
     * the side that sees the board that way.
     */
    fun read(position: Int, into: Position) {
        var part = 0
        while (starts[part + 1] <= position) part++

        val records = parts[part]
        val at = (position - starts[part]).toLong() * RECORD

        var squares = records.get(LONG, at + SQUARES)
        val low = records.get(LONG, at + PIECES)
        val high = records.get(LONG, at + PIECES + 8)
        val white = records.get(BYTE, at + SIDE).toInt() != 0
        val turn = if (white) RANKS_TURNED else 0
        val switches = into.switches
        var count = 0

        into.squares = squares
        into.low = low
        into.high = high
        into.white = white

        while (squares != 0L) {
            val square = squares.countTrailingZeroBits() xor turn
            val kind = kindOf(low, high, count)

            switches[count++] = (kind shl SQUARE_BITS) or square
            squares = squares and (squares - 1)
        }

        into.count = count
        into.score = records.get(SHORT, at + SCORE).toInt()
        into.result = records.get(BYTE, at + RESULT).toInt()
    }

    /** The switches of [position] in the order they are kept, for looking at one position rather than teaching. */
    fun switches(position: Int): List<Int> =
        Position().let {
            read(position, it)
            it.switches.take(it.count)
        }

    /**
     * Copies the record of position number [position] into [into] from index [at], [RECORD] bytes of it, as it is
     * kept: what [Shuffle] moves from file to file without turning it into anything.
     */
    fun copy(position: Int, into: ByteArray, at: Int) {
        var part = 0
        while (starts[part + 1] <= position) part++

        val from = (position - starts[part]).toLong() * RECORD

        MemorySegment.copy(parts[part], ValueLayout.JAVA_BYTE, from, into, at, RECORD.toInt())
    }

    fun score(position: Int): Int =
        Position().let {
            read(position, it)
            it.score
        }

    fun result(position: Int): Int =
        Position().let {
            read(position, it)
            it.result
        }

    /** Lets go of the files. The set is not to be read after. */
    override fun close() {
        arena?.close()
    }

    companion object {
        /** The bytes of a record, and where in it each thing is. */
        const val RECORD = 28L

        private const val SQUARES = 0L
        private const val PIECES = 8L
        private const val SCORE = 24L
        private const val RESULT = 26L
        private const val SIDE = 27L

        /** The most pieces a record has room for, which is as many as a game has. */
        const val MAX_PIECES = 32

        /**
         * How what stands on the squares is kept: four bits a piece, sixteen pieces to each of the two words, and the
         * kind in them a switch without its square, the side to move's six piece types as nought to five and the other
         * side's as six to eleven. See [kindOf].
         */
        internal const val KIND_BITS = 4

        internal const val KINDS_A_WORD = 16

        internal const val KIND_MASK = 15L

        /** How many kinds a side has, one for each piece type. */
        internal const val KINDS_A_SIDE = 6

        /** The kinds of the two kings: the side to move's is the sixth piece type, the other side's six on. */
        internal const val OWN_KING = 5

        internal const val OTHER_KING = 11

        /** A switch is its kind above its square, which takes six bits, as [Network.whiteFeature] counts them. */
        internal const val SQUARE_BITS = 6

        /**
         * A square's index xor this turns its rank round, a8 for a1. The squares of a record are kept so, with a8 the
         * lowest bit, so that they come out in the order a FEN writes them; see [read].
         */
        internal const val RANKS_TURNED = 56

        /** What stands on the [i]th square stood on, out of the words [low] and [high]: a kind, without a square. */
        internal fun kindOf(low: Long, high: Long, i: Int): Int =
            (((if (i < KINDS_A_WORD) low else high) ushr ((i and (KINDS_A_WORD - 1)) * KIND_BITS)) and KIND_MASK)
                .toInt()

        /** What the file of a file's records is called after it. */
        const val SUFFIX = ".records"

        /**
         * What a file of records begins with: [MAGIC], the bytes of a record, how many records there are, and how many
         * bytes of the positions they were made from, which is where to go on from when there are more.
         */
        const val HEADER = 32L

        internal const val MAGIC = 0x31534F50544C4F48L

        /** The file [file]'s records are kept in; a file that is itself records, as [Shuffle] writes, is its own. */
        fun recordsOf(file: File): File = if (file.name.endsWith(SUFFIX)) file else File(file.path + SUFFIX)

        /**
         * Maps [files], any of which may be compressed, one after another, first bringing the records of each up to
         * date with its positions: written where there are none or they are of another file, added to where the
         * positions have grown, as a generation still being played does, and left alone otherwise. [said] is told what
         * was done to each that needed anything.
         */
        fun read(files: List<File>, said: (String) -> Unit = {}): TrainingSet {
            val arena = Arena.ofShared()
            val starts = IntArray(files.size + 1)

            val parts =
                Array(files.size) { index ->
                    val positions = RecordFile.upToDate(files[index], said)

                    require(starts[index] + positions <= Int.MAX_VALUE) { "more positions than can be numbered" }
                    starts[index + 1] = (starts[index] + positions).toInt()

                    if (positions == 0L) MemorySegment.ofArray(ByteArray(0))
                    else
                        FileChannel.open(recordsOf(files[index]).toPath(), StandardOpenOption.READ).use { channel ->
                            channel.map(FileChannel.MapMode.READ_ONLY, HEADER, positions * RECORD, arena)
                        }
                }

            return TrainingSet(parts, starts, arena)
        }

        fun read(file: File): TrainingSet = read(listOf(file))

        /** The same from lines already in memory, which is what a test has. */
        fun of(lines: List<String>): TrainingSet {
            val records = RecordFile.buffer(lines.size * RECORD.toInt())

            lines.forEach { PositionLine.parse((it + "\u0000").toByteArray(), records) }

            return TrainingSet(arrayOf(MemorySegment.ofArray(records.array())), intArrayOf(0, lines.size), null)
        }
    }
}

/** How a record's numbers lie in it: low byte first, and wherever the record happens to begin. */
private val LONG = ValueLayout.JAVA_LONG_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN)

private val SHORT = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN)

private val BYTE = ValueLayout.JAVA_BYTE
