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

import java.io.File
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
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
import no.bjerkholt.frode.holt.core.Position
import no.bjerkholt.frode.holt.core.load
import no.bjerkholt.frode.holt.eval.Network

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
            val blocks = SlidingBlocks(order.size, active, block, random)

            for (at in order.indices) order[at] = blocks.next()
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

    val line = CommandLine(args, prefixes = listOf(KINGS, OUTPUTS, WINDOW))
    val kingBuckets = line.int(KINGS) ?: 1
    val outputBuckets = line.int(OUTPUTS) ?: 1
    val window = line.int(WINDOW) ?: 0
    val plain = line.positional

    if (plain.size < 2) {
        println(
            "usage: RunTrainer <positions> <output> [hidden] [epochs] [threads] [result share] [kings=K] [outputs=N] [window=N]"
        )
        return
    }

    val output = File(plain[1])
    val hidden = line.int(2, "hidden", 128)
    val epochs = line.int(3, "epochs", 30)
    // Half the processors unless told, which on a machine of one is none; one is the fewest.
    val threads = line.int(4, "threads", (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1))
    val resultShare = line.float(5, "result share", Trainer.RESULT_SHARE)

    require(hidden >= 1) { "hidden must be at least one: $hidden" }
    require(epochs >= 1) { "epochs must be at least one: $epochs" }
    require(threads >= 1) { "threads must be at least one: $threads" }
    require(resultShare in 0f..1f) { "the result share is a fraction from 0 to 1: $resultShare" }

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

    Teaching(trainer, set, train, output, resultShare, started).run(epochs, window)

    trainer.close()
    set.close()
}

/**
 * One run of the trainer from the command line: [trainer] taught from the first [train] positions of [set], the rest
 * held back to see how well it does on positions it has not met. After every pass the network is written to [output]
 * and the pass reported, [started] being when the run began.
 */
private class Teaching(
    private val trainer: Trainer,
    private val set: TrainingSet,
    private val train: Int,
    private val output: File,
    private val resultShare: Float,
    private val started: Long,
) {
    fun run(epochs: Int, window: Int) {
        trainer.train(set, train, epochs, window) { epoch, error ->
            val network = trainer.network()
            output.outputStream().use { network.write(it) }

            report(epoch, error, network)
        }
    }

    private fun report(epoch: Int, error: Double, network: Network) {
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
}

/**
 * The positions of a pile of [size], [block] at a time, in the order [Trainer.shuffleSliding] describes: the blocks in
 * a shuffled order, [active] of them open at once, each of those shuffled, and every position the next of an open
 * block drawn at random, a block that is used up giving its place to the next one.
 *
 * A class of its own for the state that walk keeps between one position and the next, which is what the blocks are,
 * which are open, and how far each has got.
 */
private class SlidingBlocks(private val size: Int, active: Int, private val block: Int, private val random: Random) {
    private val blocks = (size + block - 1) / block
    private val sequence = IntArray(blocks) { it }.also { it.shuffle(random) }
    private val slots = minOf(active, blocks)
    private val open = Array(slots) { IntArray(block) }
    private val length = IntArray(slots)
    private val taken = IntArray(slots)
    private var nextBlock = 0
    private var live = slots

    init {
        for (slot in 0 ..< slots) load(slot)
    }

    /** The next position, which there must be. */
    fun next(): Int {
        val slot = random.nextInt(live)
        val position = open[slot][taken[slot]++]

        if (taken[slot] == length[slot]) {
            if (nextBlock < blocks) {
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

        return position
    }

    /** Opens the next of the shuffled blocks in [slot], its positions shuffled. */
    private fun load(slot: Int) {
        val from = sequence[nextBlock++] * block
        val to = minOf(from + block, size)
        val positions = open[slot]

        for (i in 0 ..< to - from) positions[i] = from + i

        positions.shuffleFirst(to - from) { random.nextInt(it) }

        length[slot] = to - from
        taken[slot] = 0
    }
}

internal const val HELD_BACK = 50

private const val KINGS = "kings="

private const val OUTPUTS = "outputs="

private const val WINDOW = "window="
