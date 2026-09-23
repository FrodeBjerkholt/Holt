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
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Positions to teach a [Network] with, as [DataGen] writes them, held the way the teaching wants them.
 *
 * A position is kept as the switches it turns on, as the side to move sees the board, which is sixteen bits a piece.
 * What the other side sees follows from each by [Network.mirrored] and is not kept. The score and the result are the
 * side to move's as well. Thirty million positions come to a little under two gigabytes this way, which is what lets
 * every pass over them run from memory.
 */
class TrainingSet
private constructor(
    /**
     * Where each position's switches begin in the run of them, with one more at the end for where the last one stops.
     * Counted in switches, not in words, and held in sixty four bits because the run outgrew thirty two.
     */
    val offsets: LongArray,
    /**
     * Every position's switches, one after another, four to a word.
     *
     * A switch is a number under 768 and was a `Short` of its own, which is the plainest way to hold it and holds as
     * many as an array has places: 2.15 billion. At the sixteen and a half pieces a position these games average that
     * is about 129 million positions, and the pile passed 98 million the day this was written, so a third generation
     * would not have fitted. Packed four to a word the same bytes hold four times as many, and reading one costs a
     * shift and a mask over reading an array. See [featureAt].
     */
    private val packed: LongArray,
    /** Centipawns, for the side to move. */
    val scores: ShortArray,
    /** Twice the point the side to move took: nought, one or two. */
    val results: ByteArray,
) {
    val size: Int
        get() = scores.size

    /** The switch at [at] in the run of every position's switches, which [offsets] gives the bounds of. */
    fun featureAt(at: Long): Int =
        ((packed[(at ushr PACKED_SHIFT).toInt()] ushr (((at and PACKED_MASK).toInt()) shl 4)) and 0xFFFFL).toInt()

    companion object {
        /**
         * Reads [files], any of which may be compressed, one after another. The lines are read twice, once to count
         * and once to keep, and a file that is still being written to, as the generator's is, is read only as far as
         * the count reached.
         */
        fun read(files: List<File>): TrainingSet {
            val counts = IntArray(files.size)
            var pieces = 0L

            files.forEachIndexed { index, file ->
                open(file).use { stream ->
                    scan(stream) { _, count ->
                        counts[index]++
                        pieces += count
                    }
                }
            }

            require(pieces / PACKED_PER_WORD < Int.MAX_VALUE) { "$pieces switches are more than one array holds" }

            val positions = counts.sum()
            val offsets = LongArray(positions + 1)
            val packed = LongArray(words(pieces))
            val scores = ShortArray(positions)
            val results = ByteArray(positions)

            var position = 0
            var next = 0L

            files.forEachIndexed { index, file ->
                val last = position + counts[index]

                open(file).use { stream ->
                    scan(stream) { line, _ ->
                        if (position == last) return@scan

                        offsets[position] = next
                        next = parse(line, packed, next, scores, results, position)
                        position++
                    }
                }
            }

            offsets[positions] = next

            return TrainingSet(offsets, packed, scores, results)
        }

        fun read(file: File): TrainingSet = read(listOf(file))

        /** The same from lines already in memory, which is what a test has. */
        fun of(lines: List<String>): TrainingSet {
            val offsets = LongArray(lines.size + 1)
            val pieces = lines.sumOf { line -> line.substringBefore(' ').count { it.isLetter() } }.toLong()
            val packed = LongArray(words(pieces))
            val scores = ShortArray(lines.size)
            val results = ByteArray(lines.size)

            var next = 0L

            lines.forEachIndexed { position, line ->
                offsets[position] = next
                next = parse(line.toByteArray(), packed, next, scores, results, position)
            }

            offsets[lines.size] = next

            return TrainingSet(offsets, packed, scores, results)
        }

        private fun open(file: File): InputStream {
            val stream = BufferedInputStream(file.inputStream(), 1 shl 20)

            return if (file.name.endsWith(".gz")) BufferedInputStream(GZIPInputStream(stream, 1 shl 16), 1 shl 20)
            else stream
        }

        /** Hands [each] every line of [stream] with the number of pieces on its board. The array is reused. */
        private inline fun scan(stream: InputStream, each: (ByteArray, Int) -> Unit) {
            val line = ByteArray(MAX_LINE)
            var length = 0
            var pieces = 0
            var board = true

            while (true) {
                val byte = stream.read()

                if (byte == '\n'.code || byte < 0) {
                    if (length > 0) {
                        line[length] = 0
                        each(line, pieces)
                    }

                    if (byte < 0) return

                    length = 0
                    pieces = 0
                    board = true
                } else if (byte != '\r'.code && length < MAX_LINE - 1) {
                    if (byte == ' '.code) board = false
                    if (board && byte >= 'A'.code) pieces++

                    line[length++] = byte.toByte()
                }
            }
        }

        /** How many switches go in a word, and the shift and mask that follow from it. See [TrainingSet.featureAt]. */
        const val PACKED_PER_WORD = 4

        const val PACKED_SHIFT = 2
        const val PACKED_MASK = 3L

        /** Words enough for [pieces] switches, the last one part filled where they do not divide. */
        fun words(pieces: Long): Int = ((pieces + PACKED_PER_WORD - 1) / PACKED_PER_WORD).toInt()

        /**
         * Writes [feature] as the switch at [at]. Sequential, and the array starts at nought, so nothing is cleared.
         */
        private fun pack(packed: LongArray, at: Long, feature: Int) {
            val word = (at ushr PACKED_SHIFT).toInt()
            val shift = ((at and PACKED_MASK).toInt()) shl 4

            packed[word] = packed[word] or ((feature.toLong() and 0xFFFFL) shl shift)
        }

        /**
         * Reads one line, `board side castling en-passant clock move | score | result`, writing its switches into
         * [packed] from [from] on and the rest at [position]. Returns where the next position's switches go.
         */
        private fun parse(
            line: ByteArray,
            packed: LongArray,
            from: Long,
            scores: ShortArray,
            results: ByteArray,
            position: Int,
        ): Long {
            var at = 0

            // The side to move stands after the board, and decides how the board is to be seen.
            while (line[at] != ' '.code.toByte()) at++
            val white = line[at + 1] == 'w'.code.toByte()

            var next = from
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

                        pack(packed, next++, feature)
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

            scores[position] = (if (white) score else -score).coerceIn(-MAX_SCORE, MAX_SCORE).toShort()
            results[position] = (if (white) point else 2 - point).toByte()

            return next
        }

        private const val MAX_LINE = 256

        private const val MAX_SCORE = 32_000
    }
}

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
) {
    private val random = Random(seed)

    private val featureWeights = FloatArray(Network.FEATURES * hidden) { uniform(Network.FEATURES) }
    private val featureBiases = FloatArray(hidden)
    private val outputWeights = FloatArray(2 * hidden) { uniform(2 * hidden) }
    private val outputBias = FloatArray(1)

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
     */
    fun train(set: TrainingSet, train: Int = set.size, epochs: Int, each: (Int, Double) -> Unit = { _, _ -> }) {
        val order = IntArray(train) { it }
        val batches = (train + batchSize - 1) / batchSize
        val total = epochs.toLong() * batches

        for (epoch in 1..epochs) {
            order.shuffle(random)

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

        val meanCorrection = 1 - Math.pow(MEAN_DECAY.toDouble(), steps.toDouble()).toFloat()
        val varianceCorrection = 1 - Math.pow(VARIANCE_DECAY.toDouble(), steps.toDouble()).toFloat()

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
            quantised(outputBias[0], Network.FEATURE_SCALE * Network.OUTPUT_SCALE),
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

        fun accumulate(set: TrainingSet, order: IntArray, from: Int, to: Int, learn: Boolean): Double {
            val featureSlopes = slopes[0]
            val biasSlopes = slopes[1]
            val outputSlopes = slopes[2]
            val hidden = hidden

            var error = 0.0

            for (k in from ..< to) {
                val position = order[k]
                val start = set.offsets[position]
                val end = set.offsets[position + 1]

                featureBiases.copyInto(own)
                featureBiases.copyInto(other)

                for (p in start ..< end) {
                    val feature = set.featureAt(p)
                    val ownRow = feature * hidden
                    val otherRow = Network.mirrored(feature) * hidden

                    for (i in 0 ..< hidden) own[i] += featureWeights[ownRow + i]
                    for (i in 0 ..< hidden) other[i] += featureWeights[otherRow + i]
                }

                var output = outputBias[0]

                for (i in 0 ..< hidden) {
                    val clamped = own[i].coerceIn(0f, 1f)
                    output += outputWeights[i] * clamped * clamped
                }

                for (i in 0 ..< hidden) {
                    val clamped = other[i].coerceIn(0f, 1f)
                    output += outputWeights[hidden + i] * clamped * clamped
                }

                val said = sigmoid(output)
                val searched = sigmoid(set.scores[position] / Network.SCORE_SCALE.toFloat())
                val wanted = resultShare * (set.results[position] / 2f) + (1 - resultShare) * searched
                val difference = said - wanted

                error += difference * difference

                if (!learn) continue

                // The slope of the squared difference with respect to the output, through the
                // curve.
                val slope = 2 * difference * said * (1 - said)

                slopes[3][0] += slope

                for (i in 0 ..< hidden) {
                    val clamped = own[i].coerceIn(0f, 1f)
                    outputSlopes[i] += slope * clamped * clamped

                    // The clamp passes nothing on outside nought and one, and the square twice the
                    // value inside.
                    ownSlope[i] = if (own[i] > 0f && own[i] < 1f) slope * outputWeights[i] * 2 * clamped else 0f
                }

                for (i in 0 ..< hidden) {
                    val clamped = other[i].coerceIn(0f, 1f)
                    outputSlopes[hidden + i] += slope * clamped * clamped

                    otherSlope[i] =
                        if (other[i] > 0f && other[i] < 1f) slope * outputWeights[hidden + i] * 2 * clamped else 0f
                }

                for (i in 0 ..< hidden) biasSlopes[i] += ownSlope[i] + otherSlope[i]

                for (p in start ..< end) {
                    val feature = set.featureAt(p)
                    val ownRow = feature * hidden
                    val otherRow = Network.mirrored(feature) * hidden

                    for (i in 0 ..< hidden) featureSlopes[ownRow + i] += ownSlope[i]
                    for (i in 0 ..< hidden) featureSlopes[otherRow + i] += otherSlope[i]
                }
            }

            return error
        }
    }

    companion object {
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
            var error = 0.0

            for (position in from ..< to) {
                network.featureBiases.copyInto(own)
                network.featureBiases.copyInto(other)

                for (p in set.offsets[position] ..< set.offsets[position + 1]) {
                    val feature = set.featureAt(p)
                    val ownRow = feature * network.hidden
                    val otherRow = Network.mirrored(feature) * network.hidden

                    for (i in 0 ..< network.hidden) {
                        own[i] = (own[i] + network.featureWeights[ownRow + i]).toShort()
                        other[i] = (other[i] + network.featureWeights[otherRow + i]).toShort()
                    }
                }

                val said = sigmoid(network.evaluate(own, other) / Network.SCORE_SCALE.toFloat())
                val searched = sigmoid(set.scores[position] / Network.SCORE_SCALE.toFloat())
                val wanted = resultShare * (set.results[position] / 2f) + (1 - resultShare) * searched

                error += (said - wanted) * (said - wanted)
            }

            return if (to > from) error / (to - from) else 0.0
        }
    }
}

/**
 * Trains a network: `RunTrainer <positions> <output> [hidden] [epochs] [threads] [result share]`, where the positions
 * may be several files with commas between them.
 *
 * The last fiftieth of the positions is held back, never taught from, and the error over it is printed after every
 * pass beside the error over the rest, so that a network learning its examples by heart shows. The network is written
 * after every pass, so a run can be stopped once the held back error has stopped falling.
 */
fun main(args: Array<String>) {
    Network.requireVectorApi()

    if (args.size < 2) {
        println("usage: RunTrainer <positions> <output> [hidden] [epochs] [threads] [result share]")
        return
    }

    val output = File(args[1])
    val hidden = args.getOrNull(2)?.toIntOrNull() ?: 128
    val epochs = args.getOrNull(3)?.toIntOrNull() ?: 30
    val threads = args.getOrNull(4)?.toIntOrNull() ?: Runtime.getRuntime().availableProcessors() / 2
    val resultShare = args.getOrNull(5)?.toFloatOrNull() ?: Trainer.RESULT_SHARE

    val started = System.nanoTime()
    val set = TrainingSet.read(args[0].split(',').map { File(it) })
    val train = set.size - set.size / HELD_BACK

    println(
        "%,d positions read in %.0f s, %,d of them held back; (768 -> %d)x2 -> 1, %d passes, %d threads, result share %.2f"
            .format(Locale.ROOT, set.size, seconds(started), set.size - train, hidden, epochs, threads, resultShare)
    )

    val trainer = Trainer(hidden, threads, resultShare)

    trainer.train(set, train, epochs) { epoch, error ->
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
}

private fun seconds(since: Long): Double = (System.nanoTime() - since) / 1_000_000_000.0

private const val HELD_BACK = 50
