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
@file:JvmName("RunTrainer")

package no.bjerkholt.frode.holt

import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream
import jdk.incubator.vector.FloatVector
import jdk.incubator.vector.VectorOperators
import jdk.incubator.vector.VectorSpecies
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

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
         * The switches the position turns on from each point of view in a network of [kingBuckets] king buckets: the
         * side to move's into [own] and the other side's into [other], the first [count] of each, in the order the
         * pieces stand in the FEN. Each point of view is worked out from its own king, as the engine works it out,
         * through [Network.feature]; with one bucket the side to move's switches are [switches] and the other side's
         * are [Network.mirrored] of them, so a network of the first format is taught exactly as it was.
         */
        fun perspectives(kingBuckets: Int, own: IntArray, other: IntArray): Int {
            // The kings first, since each point of view hangs on where its own king stands.
            var ownKing = 0
            var otherKing = 0
            var left = squares
            var i = 0

            while (left != 0L) {
                val square = left.countTrailingZeroBits() xor 56
                val kind = kindAt(i)

                if (kind == OWN_KING) ownKing = square else if (kind == OTHER_KING) otherKing = square

                left = left and (left - 1)
                i++
            }

            val whiteKey = Network.key(true, Square(if (white) ownKing else otherKing), kingBuckets)
            val blackKey = Network.key(false, Square(if (white) otherKing else ownKing), kingBuckets)

            left = squares
            i = 0

            while (left != 0L) {
                val square = Square(left.countTrailingZeroBits() xor 56)
                val kind = kindAt(i)
                val pieceIsWhite = (kind < OTHER_KING - 5) == white
                val piece = Piece((kind % 6) * 2 + (if (pieceIsWhite) 1 else 0))

                val whites = Network.feature(true, whiteKey, piece, square)
                val blacks = Network.feature(false, blackKey, piece, square)

                own[i] = if (white) whites else blacks
                other[i] = if (white) blacks else whites

                left = left and (left - 1)
                i++
            }

            return i
        }

        /**
         * What stands on the [i]th square stood on: the switch's piece, own or other and its type, without a square.
         */
        private fun kindAt(i: Int): Int = (((if (i < 16) low else high) ushr ((i and 15) shl 2)) and 15L).toInt()

        private companion object {
            /** The kinds of the two kings: the side to move's is the sixth piece type, the other side's six on. */
            const val OWN_KING = 5
            const val OTHER_KING = 11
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
        val turn = if (white) 56 else 0
        val switches = into.switches
        var count = 0

        into.squares = squares
        into.low = low
        into.high = high
        into.white = white

        while (squares != 0L) {
            val square = squares.countTrailingZeroBits() xor turn
            val kinds = if (count < 16) low else high
            val kind = ((kinds ushr ((count and 15) shl 2)) and 15L).toInt()

            switches[count++] = (kind shl 6) or square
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

        /** What the file of a file's records is called after it. */
        const val SUFFIX = ".records"

        /**
         * What a file of records begins with: [MAGIC], the bytes of a record, how many records there are, and how many
         * bytes of the positions they were made from, which is where to go on from when there are more.
         */
        const val HEADER = 32L

        private const val MAGIC = 0x31534F50544C4F48L

        /** The file [file]'s records are kept in; a file that is itself records, as [Shuffle] writes, is its own. */
        fun recordsOf(file: File): File = if (file.name.endsWith(SUFFIX)) file else File(file.path + SUFFIX)

        /** The start of a file of records that hold [positions], made from [through] bytes of positions. */
        fun header(positions: Long, through: Long): ByteBuffer =
            buffer(HEADER.toInt()).putLong(MAGIC).putLong(RECORD).putLong(positions).putLong(through).flip()

        /** How many positions the records in [file] say they hold and how far into their text they reach, or null. */
        private fun counted(file: File): LongArray? {
            if (file.length() < HEADER) return null

            val header = buffer(HEADER.toInt())

            FileChannel.open(file.toPath(), StandardOpenOption.READ).use { channel ->
                while (header.hasRemaining() && channel.read(header) >= 0) Unit
            }

            header.flip()

            if (header.remaining() != HEADER.toInt() || header.getLong() != MAGIC || header.getLong() != RECORD)
                return null

            return longArrayOf(header.getLong(), header.getLong())
        }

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
                    val positions = upToDate(files[index], said)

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
            val records = buffer(lines.size * RECORD.toInt())

            lines.forEach { parse((it + "\u0000").toByteArray(), records) }

            return TrainingSet(arrayOf(MemorySegment.ofArray(records.array())), intArrayOf(0, lines.size), null)
        }

        private fun buffer(bytes: Int): ByteBuffer = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN)

        /**
         * Brings the records of [file] up to date and returns how many there are.
         *
         * Only whole lines are turned into records, and the header says how far into the positions the last of them
         * reached, so that a file caught while it is being written to is gone on with from there the next time. The
         * header is written last: records a run was stopped in the middle of are past what it counts, and are written
         * over. Compressed positions cannot be gone on with, and are read again from the start when they have changed.
         */
        private fun upToDate(file: File, said: (String) -> Unit): Long {
            val records = recordsOf(file)

            if (records == file) {
                val held = requireNotNull(counted(file)) { "${file.name} is not a file of records" }

                require(file.length() >= HEADER + held[0] * RECORD) { "${file.name} holds fewer records than it says" }

                return held[0]
            }

            val length = file.length()
            val compressed = file.name.endsWith(".gz")

            var positions = 0L
            var through = 0L

            val held = counted(records)

            if (held != null) {
                positions = held[0]
                through = held[1]

                val usable =
                    records.length() >= HEADER + positions * RECORD &&
                        (through == length || (!compressed && through < length))

                if (!usable) {
                    positions = 0
                    through = 0
                }
            }

            if (through == length && records.length() >= HEADER) return positions

            val before = positions

            RandomAccessFile(records, "rw").use { output ->
                val channel = output.channel
                val out = buffer(RECORD.toInt() * 32_768)

                output.setLength(HEADER + positions * RECORD)
                channel.position(HEADER + positions * RECORD)

                val input = file.inputStream()
                input.channel.position(if (compressed) 0 else through)

                // No further than the file reached when it was looked at, so that what is written
                // to it meanwhile is left for the next time whole.
                val bounded = Bounded(input, length - (if (compressed) 0 else through))
                val stream =
                    if (compressed) BufferedInputStream(GZIPInputStream(bounded, 1 shl 16), 1 shl 20)
                    else BufferedInputStream(bounded, 1 shl 20)

                val read =
                    stream.use {
                        scan(it) { line, length, ended ->
                            val kept = ended || whole(line, length)

                            if (kept) {
                                if (!out.hasRemaining()) {
                                    out.flip()
                                    while (out.hasRemaining()) channel.write(out)
                                    out.clear()
                                }

                                parse(line, out)
                                positions++
                            }

                            kept
                        }
                    }

                out.flip()
                while (out.hasRemaining()) channel.write(out)

                through = if (compressed) length else through + read

                val header = header(positions, through)

                channel.position(0)
                while (header.hasRemaining()) channel.write(header)
                channel.force(true)
            }

            said(
                "%s: %,d positions, %,d of them new to %s"
                    .format(Locale.ROOT, file.name, positions, positions - before, records.name)
            )

            return positions
        }

        /** A stream that ends after [left] bytes of [stream], whatever more there is. */
        private class Bounded(private val stream: InputStream, private var left: Long) : InputStream() {
            override fun read(): Int {
                if (left <= 0) return -1

                return stream.read().also { if (it >= 0) left-- }
            }

            override fun read(bytes: ByteArray, from: Int, count: Int): Int {
                if (left <= 0) return -1

                return stream.read(bytes, from, minOf(count.toLong(), left).toInt()).also { if (it > 0) left -= it }
            }

            override fun close() = stream.close()
        }

        /**
         * Hands [each] every line of [stream] that has anything on it, with its length and whether it ended in a new
         * line, which the last may not, and returns how many bytes of the stream the lines it kept came to: everything
         * up to the last new line, and the rest as well where [each] kept a last line that had none. The array is
         * reused, and the line in it ends in a nought.
         */
        private inline fun scan(stream: InputStream, each: (ByteArray, Int, Boolean) -> Boolean): Long {
            val line = ByteArray(MAX_LINE)
            var length = 0
            var read = 0L
            var through = 0L

            while (true) {
                val byte = stream.read()

                if (byte < 0) {
                    line[length] = 0
                    if (length > 0 && each(line, length, false)) through = read

                    return through
                }

                read++

                if (byte == '\n'.code) {
                    line[length] = 0
                    if (length > 0) each(line, length, true)

                    through = read
                    length = 0
                } else if (byte != '\r'.code && length < MAX_LINE - 1) {
                    line[length++] = byte.toByte()
                }
            }
        }

        /**
         * Whether a line that did not end in a new line is all there: both bars, and the three characters of the
         * result after the second. One that is not is a line caught half written.
         */
        private fun whole(line: ByteArray, length: Int): Boolean {
            var bars = 0
            var second = 0

            for (i in 0 ..< length) {
                if (line[i] == '|'.code.toByte() && ++bars == 2) second = i
            }

            return bars == 2 && length >= second + 5
        }

        /**
         * Reads one line, `board side castling en-passant clock move | score | result`, and writes its record at
         * [into]'s place.
         */
        private fun parse(line: ByteArray, into: ByteBuffer) {
            var at = 0

            // The side to move stands after the board, and decides how the board is to be seen.
            while (line[at] != ' '.code.toByte()) at++
            val white = line[at + 1] == 'w'.code.toByte()

            var squares = 0L
            var low = 0L
            var high = 0L
            var count = 0
            var square = 56

            for (i in 0 ..< at) {
                val char = line[i].toInt().toChar()

                when {
                    char == '/' -> square -= 16
                    char.isDigit() -> square += char - '0'
                    else -> {
                        val piece = Piece.fromLetter(char)
                        val feature =
                            if (white) Network.whiteFeature(piece, Square(square))
                            else Network.blackFeature(piece, Square(square))

                        require(count < MAX_PIECES) { "more than $MAX_PIECES pieces on a board" }

                        // What stands there is the switch without its square, which the bit says.
                        val kind = (feature ushr 6).toLong()

                        if (count < 16) low = low or (kind shl (count shl 2))
                        else high = high or (kind shl ((count - 16) shl 2))

                        squares = squares or (1L shl (square xor 56))
                        count++
                        square++
                    }
                }
            }

            // Two bars: the score is after the first and the result after the second.
            while (line[at] != '|'.code.toByte()) at++
            at += 2

            val negative = line[at] == '-'.code.toByte()
            if (negative) at++

            var score = 0
            while (line[at] in '0'.code.toByte()..'9'.code.toByte()) score =
                score * 10 + (line[at++] - '0'.code.toByte())
            if (negative) score = -score

            while (line[at] != '|'.code.toByte()) at++
            at += 2

            // "1.0", "0.5" or "0.0", as white sees it.
            val point = if (line[at] == '1'.code.toByte()) 2 else if (line[at + 2] == '5'.code.toByte()) 1 else 0

            into.putLong(squares)
            into.putLong(low)
            into.putLong(high)
            into.putShort((if (white) score else -score).coerceIn(-MAX_SCORE, MAX_SCORE).toShort())
            into.put((if (white) point else 2 - point).toByte())
            into.put((if (white) 1 else 0).toByte())
        }

        private const val MAX_LINE = 256

        private const val MAX_SCORE = 32_000
    }
}

/** How a record's numbers lie in it: low byte first, and wherever the record happens to begin. */
private val LONG = ValueLayout.JAVA_LONG_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN)

private val SHORT = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN)

private val BYTE = ValueLayout.JAVA_BYTE

/**
 * Teaches a [Network] from a [TrainingSet].
 *
 * What is taught is a number for a position that, put through the curve that turns a score into an expected result,
 * comes close to what happened: partly what the search said of the position, put through the same curve, and partly
 * how the game ended, [resultShare] saying how much of each. Close is measured as the square of the difference, and
 * the weights are moved against its slope a batch of positions at a time by Adam, with a step that shrinks along a
 * cosine from [stepStart] to [stepEnd] over the whole run. The weights are kept where whole numbers can hold them. All
 * of which is the bullet trainer's way of doing it, in small.
 *
 * The work of a batch is shared between [threads] threads, each adding up the slope of its share of the positions, and
 * the sums are put together before the weights move, so that a run gives the same network whatever the threads did
 * first, and the same network again for the same [seed].
 */
class Trainer(
    val hidden: Int,
    private val threads: Int = 1,
    private val resultShare: Float = RESULT_SHARE,
    private val batchSize: Int = BATCH_SIZE,
    seed: Long = 1,
    private val stepStart: Double = STEP_START,
    private val stepEnd: Double = STEP_END,
    /**
     * The network's second shape, see [Network]: a set of switches for each region a point of view's king may stand
     * in, and a set of output weights for each band of piece counts. One of each is the first shape, taught exactly as
     * it was.
     */
    private val kingBuckets: Int = 1,
    private val outputBuckets: Int = 1,
) {
    private val random = Random(seed)

    private val featureWeights = FloatArray(kingBuckets * Network.FEATURES * hidden) { uniform(Network.FEATURES) }
    private val featureBiases = FloatArray(hidden)
    private val outputWeights = FloatArray(outputBuckets * 2 * hidden) { uniform(2 * hidden) }
    private val outputBias = FloatArray(outputBuckets)

    private val parameters = listOf(featureWeights, featureBiases, outputWeights, outputBias)
    private val means = parameters.map { FloatArray(it.size) }
    private val variances = parameters.map { FloatArray(it.size) }

    private val workers = List(threads) { Worker() }
    private val pool = Executors.newFixedThreadPool(threads) { task -> Thread(task).also { it.isDaemon = true } }

    private var steps = 0

    private fun uniform(inputs: Int): Float {
        val bound = 1.0 / sqrt(inputs.toDouble())

        return ((random.nextDouble() * 2 - 1) * bound).toFloat()
    }

    /**
     * Goes through the first [train] positions of [set] [epochs] times, in a new order each time, and hands [each] the
     * number of the pass and the error over the positions it taught from.
     *
     * With [window] nought the order is a shuffle of all the positions, which is the order the teaching has always had
     * and the one that gives the same network as before. It also reads the pile all over at once, and a pile mapped
     * from a file larger than memory then goes to the disk for nearly every position. A [window] above nought keeps
     * the reading together instead: see [shuffleSliding].
     */
    fun train(
        set: TrainingSet,
        train: Int = set.size,
        epochs: Int,
        window: Int = 0,
        block: Int = BLOCK,
        each: (Int, Double) -> Unit = { _, _ -> },
    ) {
        val order = IntArray(train) { it }
        val batches = (train + batchSize - 1) / batchSize
        val total = epochs.toLong() * batches

        for (epoch in 1..epochs) {
            if (window > 0) shuffleSliding(order, window, block, random) else order.shuffle(random)

            var error = 0.0

            for (batch in 0 ..< batches) {
                val from = batch * batchSize
                val to = minOf(from + batchSize, train)

                error += accumulate(set, order, from, to)

                val progress = steps.toDouble() / total
                val step = stepEnd + (stepStart - stepEnd) * (1 + cos(PI * progress)) / 2

                move(step.toFloat(), to - from)
            }

            each(epoch, error / train)
        }
    }

    /** The mean squared error over the positions of [set] from [from] up to [to], which moves nothing. */
    fun error(set: TrainingSet, from: Int, to: Int): Double {
        if (to <= from) return 0.0

        val order = IntArray(to - from) { from + it }

        return accumulate(set, order, 0, order.size, learn = false) / (to - from)
    }

    /**
     * Has every worker add up its share of the positions [from] up to [to] of [order], and returns the error. Only the
     * error where there is nothing to [learn].
     */
    private fun accumulate(set: TrainingSet, order: IntArray, from: Int, to: Int, learn: Boolean = true): Double {
        val share = (to - from + threads - 1) / threads

        val tasks =
            workers.mapIndexed { index, worker ->
                Callable {
                    val start = minOf(from + index * share, to)
                    worker.accumulate(set, order, start, minOf(start + share, to), learn)
                }
            }

        return if (threads == 1) tasks[0].call() else pool.invokeAll(tasks).sumOf { it.get() }
    }

    /** One step of Adam against the slope the workers have added up over [count] positions. */
    private fun move(step: Float, count: Int) {
        steps++

        val meanCorrection = 1 - MEAN_DECAY.toDouble().pow(steps.toDouble()).toFloat()
        val varianceCorrection = 1 - VARIANCE_DECAY.toDouble().pow(steps.toDouble()).toFloat()

        for (p in parameters.indices) {
            val values = parameters[p]
            val mean = means[p]
            val variance = variances[p]
            val first = workers[0].slopes[p]

            for (w in 1 ..< workers.size) {
                val other = workers[w].slopes[p]
                for (i in first.indices) first[i] += other[i]
            }

            for (i in values.indices) {
                val slope = first[i] / count

                mean[i] = MEAN_DECAY * mean[i] + (1 - MEAN_DECAY) * slope
                variance[i] = VARIANCE_DECAY * variance[i] + (1 - VARIANCE_DECAY) * slope * slope

                val towards = (mean[i] / meanCorrection) / (sqrt(variance[i] / varianceCorrection) + EPSILON)

                values[i] = (values[i] - step * (towards + WEIGHT_DECAY * values[i])).coerceIn(-MAX_WEIGHT, MAX_WEIGHT)
            }
        }

        workers.forEach { worker -> worker.slopes.forEach { it.fill(0f) } }
    }

    /** The network as it stands, in the whole numbers it is played with. */
    fun network(): Network =
        Network(
            hidden,
            ShortArray(featureWeights.size) { quantised(featureWeights[it], Network.FEATURE_SCALE) },
            ShortArray(featureBiases.size) { quantised(featureBiases[it], Network.FEATURE_SCALE) },
            ShortArray(outputWeights.size) { quantised(outputWeights[it], Network.OUTPUT_SCALE) },
            ShortArray(outputBias.size) { quantised(outputBias[it], Network.FEATURE_SCALE * Network.OUTPUT_SCALE) },
            kingBuckets,
            outputBuckets,
        )

    private fun quantised(value: Float, scale: Int): Short =
        (value * scale).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

    fun close() {
        pool.shutdown()
    }

    /** One thread's share of a batch: its own sums of the slope, and room to work a position out in. */
    private inner class Worker {
        val slopes = parameters.map { FloatArray(it.size) }

        private val own = FloatArray(hidden)
        private val other = FloatArray(hidden)
        private val ownSlope = FloatArray(hidden)
        private val otherSlope = FloatArray(hidden)
        private val read = TrainingSet.Position()
        private val ownSwitches = IntArray(TrainingSet.MAX_PIECES)
        private val otherSwitches = IntArray(TrainingSet.MAX_PIECES)

        fun accumulate(set: TrainingSet, order: IntArray, from: Int, to: Int, learn: Boolean): Double {
            val featureSlopes = slopes[0]
            val biasSlopes = slopes[1]
            val outputSlopes = slopes[2]
            val hidden = hidden

            var error = 0.0

            for (k in from ..< to) {
                set.read(order[k], read)

                // Each side's switches from its own king, and the output bucket from the count.
                val count = read.perspectives(kingBuckets, ownSwitches, otherSwitches)
                val bucket = Network.outputBucket(count, outputBuckets)
                val offset = bucket * 2 * hidden

                featureBiases.copyInto(own)
                featureBiases.copyInto(other)

                for (p in 0 ..< count) {
                    addRow(own, featureWeights, ownSwitches[p] * hidden)
                    addRow(other, featureWeights, otherSwitches[p] * hidden)
                }

                // The one sum that runs across the width, left one number at a time so that it
                // adds up in the order it always did: a vector of running totals would give
                // another last bit, and another network. It is two rows' worth of work against the
                // seventy or so the rest comes to.
                var output = outputBias[bucket]

                for (i in 0 ..< hidden) {
                    val clamped = own[i].coerceIn(0f, 1f)
                    output += outputWeights[offset + i] * clamped * clamped
                }

                for (i in 0 ..< hidden) {
                    val clamped = other[i].coerceIn(0f, 1f)
                    output += outputWeights[offset + hidden + i] * clamped * clamped
                }

                val said = sigmoid(output)
                val searched = sigmoid(read.score / Network.SCORE_SCALE.toFloat())
                val wanted = resultShare * (read.result / 2f) + (1 - resultShare) * searched
                val difference = said - wanted

                error += difference * difference

                if (!learn) continue

                // The slope of the squared difference with respect to the output, through the
                // curve.
                val slope = 2 * difference * said * (1 - said)

                slopes[3][bucket] += slope

                slopesOf(own, offset, slope, ownSlope, outputSlopes)
                slopesOf(other, offset + hidden, slope, otherSlope, outputSlopes)

                addRows(biasSlopes, ownSlope, otherSlope)

                for (p in 0 ..< count) {
                    addInto(featureSlopes, ownSwitches[p] * hidden, ownSlope)
                    addInto(featureSlopes, otherSwitches[p] * hidden, otherSlope)
                }
            }

            return error
        }

        /**
         * The slopes of one side's sums from [at] in the weights: what the output's slope [slope] makes of each sum
         * through the clamp and the square, into [into], and each clamped sum squared, weighed by the slope, added to
         * the output weights' slopes in [outputSlopes]. The clamp passes nothing on outside nought and one, and the
         * square twice the value inside.
         *
         * A vector at a time, which gives the same numbers as one at a time: each lane does one sum's arithmetic in
         * the order it was written, and nothing is added across the lanes. So does every loop here but the output's.
         */
        private fun slopesOf(sums: FloatArray, at: Int, slope: Float, into: FloatArray, outputSlopes: FloatArray) {
            val bound = LANES.loopBound(hidden)
            var i = 0

            while (i < bound) {
                val sum = FloatVector.fromArray(LANES, sums, i)
                val clamped = sum.max(0f).min(1f)
                val weights = FloatVector.fromArray(LANES, outputWeights, at + i)
                val inside = sum.compare(VectorOperators.GT, 0f).and(sum.compare(VectorOperators.LT, 1f))

                FloatVector.fromArray(LANES, outputSlopes, at + i)
                    .add(clamped.mul(slope).mul(clamped))
                    .intoArray(outputSlopes, at + i)
                weights.mul(slope).mul(2f).mul(clamped).blend(0f, inside.not()).intoArray(into, i)
                i += LANES.length()
            }

            while (i < hidden) {
                val clamped = sums[i].coerceIn(0f, 1f)
                outputSlopes[at + i] += slope * clamped * clamped
                into[i] = if (sums[i] > 0f && sums[i] < 1f) slope * outputWeights[at + i] * 2 * clamped else 0f
                i++
            }
        }

        /** Adds the row beginning at [row] of [weights] into [sums]: `sums[i] += weights[row + i]`. */
        private fun addRow(sums: FloatArray, weights: FloatArray, row: Int) {
            val bound = LANES.loopBound(hidden)
            var i = 0

            while (i < bound) {
                FloatVector.fromArray(LANES, sums, i)
                    .add(FloatVector.fromArray(LANES, weights, row + i))
                    .intoArray(sums, i)
                i += LANES.length()
            }

            while (i < hidden) {
                sums[i] += weights[row + i]
                i++
            }
        }

        /** Adds [values] into the row beginning at [row] of [rows]: `rows[row + i] += values[i]`. */
        private fun addInto(rows: FloatArray, row: Int, values: FloatArray) {
            val bound = LANES.loopBound(hidden)
            var i = 0

            while (i < bound) {
                FloatVector.fromArray(LANES, rows, row + i)
                    .add(FloatVector.fromArray(LANES, values, i))
                    .intoArray(rows, row + i)
                i += LANES.length()
            }

            while (i < hidden) {
                rows[row + i] += values[i]
                i++
            }
        }

        /** Adds two rows into a third: `sums[i] += first[i] + second[i]`, the two added first as they were. */
        private fun addRows(sums: FloatArray, first: FloatArray, second: FloatArray) {
            val bound = LANES.loopBound(hidden)
            var i = 0

            while (i < bound) {
                FloatVector.fromArray(LANES, sums, i)
                    .add(FloatVector.fromArray(LANES, first, i).add(FloatVector.fromArray(LANES, second, i)))
                    .intoArray(sums, i)
                i += LANES.length()
            }

            while (i < hidden) {
                sums[i] += first[i] + second[i]
                i++
            }
        }
    }

    companion object {
        /**
         * How many of a row's numbers one vector instruction handles: eight where vectors are 256 bits wide. The
         * teaching had been plain loops over the rows, in the belief that the virtual machine would turn them into
         * vector instructions by itself, and a profile said it did not: the four row loops, adding the rows of the
         * switches into the sums and the slopes back into the rows, took three quarters of the time at scalar speed.
         */
        private val LANES: VectorSpecies<Float> = FloatVector.SPECIES_PREFERRED

        /** How many positions a block of [shuffleSliding] is: a million or so, twenty eight megabytes of records. */
        const val BLOCK = 1 shl 20

        /**
         * Fills [order] with every number below its size, in an order that is shuffled but stays together: the
         * positions are cut into blocks of [block] as they lie in the pile and the blocks are shuffled, and then
         * [active] blocks at a time are open, each with its positions shuffled. Every position of the order is the
         * next one of a block chosen at random among those that are open, and a block that is used up is replaced by
         * the next of the shuffled blocks, so that the blocks in play change one at a time, a sliding buffer.
         *
         * A batch then holds positions from [active] blocks drawn from all over the pile, which is nearly as mixed as
         * a batch out of a shuffle of everything, a few hundred positions of each block against a few of every game.
         * The positions being read at any time lie in those few blocks, a couple of gigabytes of the file with sixty
         * four of them, so a pile that does not fit in memory is read a block at a time rather than a page at a time
         * from all over the disk. The blocks fall differently at every pass.
         *
         * It was [active] blocks shuffled together and then the next [active], and the network was taught to the
         * window it had just seen: on one pile, after three passes, the error over positions held back was 0.0009
         * above that of a shuffle of everything while the error over the positions taught was below it, and the error
         * is read at the end of a pass, right after the last window. Opened and closed one at a time the blocks give
         * the network no edge to be taught to.
         */
        fun shuffleSliding(order: IntArray, active: Int, block: Int, random: Random) {
            val blocks = (order.size + block - 1) / block
            val sequence = IntArray(blocks) { it }
            sequence.shuffle(random)

            val slots = minOf(active, blocks)
            val open = Array(slots) { IntArray(block) }
            val length = IntArray(slots)
            val taken = IntArray(slots)
            var next = 0

            fun load(slot: Int) {
                val from = sequence[next++] * block
                val to = minOf(from + block, order.size)
                val positions = open[slot]

                for (i in 0 ..< to - from) positions[i] = from + i

                for (i in to - from - 1 downTo 1) {
                    val j = random.nextInt(i + 1)
                    val kept = positions[i]

                    positions[i] = positions[j]
                    positions[j] = kept
                }

                length[slot] = to - from
                taken[slot] = 0
            }

            for (slot in 0 ..< slots) load(slot)

            var live = slots

            for (at in order.indices) {
                val slot = random.nextInt(live)

                order[at] = open[slot][taken[slot]++]

                if (taken[slot] == length[slot]) {
                    if (next < blocks) {
                        load(slot)
                    } else {
                        // Nothing left to open: the last slot in play takes this one's place.
                        live--
                        if (slot != live) {
                            val kept = open[slot]

                            open[slot] = open[live]
                            open[live] = kept
                            length[slot] = length[live]
                            taken[slot] = taken[live]
                        }
                    }
                }
            }
        }

        /** How much of what is taught is how the game ended, the rest being what the search said. */
        const val RESULT_SHARE = 0.5f

        const val BATCH_SIZE = 16_384

        const val STEP_START = 0.001

        const val STEP_END = 0.000_01

        private const val MEAN_DECAY = 0.9f

        private const val VARIANCE_DECAY = 0.999f

        private const val EPSILON = 1e-8f

        private const val WEIGHT_DECAY = 0.01f

        /** No weight is let past this, so that every one of them fits the whole numbers a network is written in. */
        private const val MAX_WEIGHT = 1.98f

        fun sigmoid(value: Float): Float = 1f / (1f + exp(-value))

        /**
         * The mean squared error of [network] itself over the positions of [set] from [from] up to [to], which is what
         * the rounding to whole numbers has left of what was taught.
         */
        fun error(network: Network, set: TrainingSet, from: Int, to: Int, resultShare: Float = RESULT_SHARE): Double {
            val own = ShortArray(network.hidden)
            val other = ShortArray(network.hidden)
            val read = TrainingSet.Position()
            val ownSwitches = IntArray(TrainingSet.MAX_PIECES)
            val otherSwitches = IntArray(TrainingSet.MAX_PIECES)
            var error = 0.0

            for (position in from ..< to) {
                set.read(position, read)

                val count = read.perspectives(network.kingBuckets, ownSwitches, otherSwitches)

                network.featureBiases.copyInto(own)
                network.featureBiases.copyInto(other)

                for (p in 0 ..< count) {
                    val ownRow = ownSwitches[p] * network.hidden
                    val otherRow = otherSwitches[p] * network.hidden

                    for (i in 0 ..< network.hidden) {
                        own[i] = (own[i] + network.featureWeights[ownRow + i]).toShort()
                        other[i] = (other[i] + network.featureWeights[otherRow + i]).toShort()
                    }
                }

                val bucket = Network.outputBucket(count, network.outputBuckets)
                val said = sigmoid(network.evaluate(own, other, bucket) / Network.SCORE_SCALE.toFloat())
                val searched = sigmoid(read.score / Network.SCORE_SCALE.toFloat())
                val wanted = resultShare * (read.result / 2f) + (1 - resultShare) * searched

                error += (said - wanted) * (said - wanted)
            }

            return if (to > from) error / (to - from) else 0.0
        }
    }
}

/**
 * Trains a network: `RunTrainer <positions> <output> [hidden] [epochs] [threads] [result share] [kings=K]
 * [outputs=N]`, where the positions may be several files with commas between them. `kings=4 outputs=8` teaches the
 * second shape, a set of switches for each of four regions the king may stand in and a set of output weights for each
 * of eight bands of piece counts; without them the network is the first shape, one of each. `window=N` goes through
 * the positions with N blocks of a million open at a time rather than all over the pile at once, which is what a pile
 * larger than memory needs; see [Trainer.shuffleSliding].
 *
 * The last fiftieth of the positions is held back, never taught from, and the error over it is printed after every
 * pass beside the error over the rest, so that a network learning its examples by heart shows. The network is written
 * after every pass, so a run can be stopped once the held back error has stopped falling.
 */
fun main(args: Array<String>) {
    Network.requireVectorApi()

    val kingBuckets = args.firstOrNull { it.startsWith(KINGS) }?.removePrefix(KINGS)?.toIntOrNull() ?: 1
    val outputBuckets = args.firstOrNull { it.startsWith(OUTPUTS) }?.removePrefix(OUTPUTS)?.toIntOrNull() ?: 1
    val window = args.firstOrNull { it.startsWith(WINDOW) }?.removePrefix(WINDOW)?.toIntOrNull() ?: 0
    val plain = args.filterNot { it.startsWith(KINGS) || it.startsWith(OUTPUTS) || it.startsWith(WINDOW) }

    if (plain.size < 2) {
        println(
            "usage: RunTrainer <positions> <output> [hidden] [epochs] [threads] [result share] [kings=K] [outputs=N] [window=N]"
        )
        return
    }

    val output = File(plain[1])
    val hidden = plain.getOrNull(2)?.toIntOrNull() ?: 128
    val epochs = plain.getOrNull(3)?.toIntOrNull() ?: 30
    val threads = plain.getOrNull(4)?.toIntOrNull() ?: Runtime.getRuntime().availableProcessors() / 2
    val resultShare = plain.getOrNull(5)?.toFloatOrNull() ?: Trainer.RESULT_SHARE

    val started = System.nanoTime()
    val set = TrainingSet.read(plain[0].split(',').map { File(it) }) { println(it) }
    val train = set.size - set.size / HELD_BACK
    val trainer = Trainer(hidden, threads, resultShare, kingBuckets = kingBuckets, outputBuckets = outputBuckets)

    println(
        "%,d positions read in %.0f s, %,d of them held back; %s, %d passes, %d threads, result share %.2f"
            .format(
                Locale.ROOT,
                set.size,
                seconds(started),
                set.size - train,
                trainer.network().shape,
                epochs,
                threads,
                resultShare,
            )
    )

    if (window > 0)
        println("with %d blocks of %,d positions open at a time".format(Locale.ROOT, window, Trainer.BLOCK))

    trainer.train(set, train, epochs, window) { epoch, error ->
        val network = trainer.network()
        output.outputStream().use { network.write(it) }

        println(
            "pass %d: error %.6f, held back %.6f, held back as written %.6f, %.0f s"
                .format(
                    Locale.ROOT,
                    epoch,
                    error,
                    trainer.error(set, train, set.size),
                    Trainer.error(network, set, train, set.size, resultShare),
                    seconds(started),
                )
        )
    }

    trainer.close()
    set.close()
}

internal fun seconds(since: Long): Double = (System.nanoTime() - since) / 1_000_000_000.0

internal const val HELD_BACK = 50

private const val KINGS = "kings="

private const val OUTPUTS = "outputs="

private const val WINDOW = "window="
