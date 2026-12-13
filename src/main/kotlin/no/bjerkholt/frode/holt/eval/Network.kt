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

package no.bjerkholt.frode.holt.eval

import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import jdk.incubator.vector.IntVector
import jdk.incubator.vector.ShortVector
import jdk.incubator.vector.VectorOperators
import jdk.incubator.vector.VectorSpecies
import kotlin.math.abs
import no.bjerkholt.frode.holt.core.Board
import no.bjerkholt.frode.holt.core.Color
import no.bjerkholt.frode.holt.core.DefaultPosition
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.core.Square

/**
 * The evaluation: a small neural network of the kind chess engines call NNUE.
 *
 * The board goes in as 768 switches, one for every piece of either colour on every square. Each switch that is on adds
 * its row of [hidden] numbers to a running sum, the accumulator, kept twice, once as each side sees the board, its own
 * pieces first and its own back rank at the bottom, so that the same weights serve both colours. The two sums are
 * squashed, the side to move's first, and weighed into the score. A move flips two or three switches, so the sums are
 * kept up to date rather than worked out again; see [Accumulator].
 *
 * The numbers are whole numbers throughout, in the arrangement and order the bullet trainer writes: the rows and their
 * starting sums in [FEATURE_SCALE]ths, the last weights in [OUTPUT_SCALE]ths, and the squashing a clamp to nought and
 * [FEATURE_SCALE] followed by a squaring.
 *
 * In the second format the switches come in [Shape.kingBuckets] sets chosen by where the point of view's own king
 * stands, seen in a mirror when it stands on the e to h files so that both halves of the board teach the same weights,
 * and the last step in [Shape.outputBuckets] sets chosen by how many pieces are on the board, since an advantage is
 * worth more with little left. It may also keep [Shape.phases] stages of the game apart by the pieces left, as
 * Triumviratus 8.0's network keeps four experts; a capture that crosses from one stage into the next rebuilds both
 * sums. The first format is the second with one bucket of each and no mirror.
 */
class Network(
    /** How wide the network is and how many buckets of each kind it has, which every count below follows from. */
    val shape: Shape,
    /**
     * A row of [Shape.hidden] for each of the 768 switches, one row after another, and that over again for each king
     * bucket, and all of that over again for each stage of the game.
     */
    val featureWeights: ShortArray,
    val featureBiases: ShortArray,
    /**
     * A weight for each of the side to move's squashed sums, then one for each of the other side's, and that over
     * again for each output bucket.
     */
    val outputWeights: ShortArray,
    val outputBiases: ShortArray,
) {
    /** A network of the first format: one bucket of each. */
    constructor(
        hidden: Int,
        featureWeights: ShortArray,
        featureBiases: ShortArray,
        outputWeights: ShortArray,
        outputBias: Short,
    ) : this(Shape(hidden), featureWeights, featureBiases, outputWeights, shortArrayOf(outputBias))

    /** The output bias of a network of the first format, which has only the one. */
    val outputBias: Short
        get() = outputBiases[0]

    /** The shape's width, kept at hand: the sums below run across it at every node. */
    private val hidden = shape.hidden

    init {
        require(featureWeights.size == shape.featureWeightCount) { "feature weights: ${featureWeights.size}" }
        require(featureBiases.size == hidden) { "feature biases: ${featureBiases.size}" }
        require(outputWeights.size == shape.outputWeightCount) { "output weights: ${outputWeights.size}" }
        require(outputBiases.size == shape.outputBuckets) { "output biases: ${outputBiases.size}" }
    }

    /**
     * The score in centipawns for the side whose sums are [own], with [other] the sums as its opponent sees the board.
     */
    fun evaluate(own: ShortArray, other: ShortArray, bucket: Int = 0): Int {
        val offset = bucket * 2 * hidden
        val sum = if (narrow) narrowSum(own, other, offset) else wideSum(own, offset) + wideSum(other, offset + hidden)

        // The product of two clamped sums carries the feature scale twice, and the bias only once.
        return ((sum / FEATURE_SCALE + outputBiases[bucket]) * SCORE_SCALE / (FEATURE_SCALE * OUTPUT_SCALE)).toInt()
    }

    /**
     * Whether [narrowSum] answers exactly for this network: whether a clamped sum times its weight fits a short, which
     * is where the step takes it, and whether a lane of one of its four running totals is sure to fit thirty two bits
     * whatever the position. A network that fails either is added up one number at a time by [wideSum], at a fraction
     * of the speed, and answers the same.
     *
     * The first holds for every weight up to 128 either way, and bullet writes none larger than 127. For the second, a
     * clamped sum squared is at most [FEATURE_SCALE] squared and a lane takes one term for every vector of sums; the
     * lanes are added together in sixty four bits, each total's on its own, so only one lane of one total has to fit.
     * Split four ways, a 1024-wide network fits whether the vectors hold eight shorts or sixteen.
     */
    private val narrow: Boolean =
        (outputWeights.maxOfOrNull { abs(it.toInt()) } ?: 0).let { largest ->
            FEATURE_SCALE * largest <= Short.MAX_VALUE &&
                1L * (hidden / LANES.length() + 1) * FEATURE_SCALE * FEATURE_SCALE * largest <= Int.MAX_VALUE
        }

    /**
     * Both sides' squashed sums, weighed and added up a vector at a time into running totals a lane each, which are
     * added together at the end in sixty four bits. A width that is not a whole number of vectors leaves a few for the
     * loop below. It is all whole numbers, so the order of the additions does not matter and this answers exactly what
     * [wideSum] answers. The virtual machine does not turn the plain loop into vector instructions by itself.
     *
     * A whole vector of sums is clamped and multiplied by its weights as shorts, which fits (see [narrow]), and the
     * clamped sum is then multiplied by that product in ints. The shorts are not widened to ints but read as ints as
     * they lie, two to an int (see [evenLanes] and [oddLanes]), the sums at even places in one total and those at odd
     * places in another. Widening half vectors was slower, and so was widening with [ShortVector.convertShape], which
     * is not one instruction where vectors are 128 bits wide.
     *
     * Casting a `Vector<Int>` to an [IntVector] with `as` makes the Kotlin compiler put a null check in front of the
     * cast, a call with the vector as its argument, and the virtual machine then makes an object of the vector at
     * every step: the loop ran four times slower than the same loop in Java. `reinterpretAsInts` gives an [IntVector]
     * without a cast.
     */
    private fun narrowSum(own: ShortArray, other: ShortArray, offset: Int): Long {
        val bound = LANES.loopBound(hidden)
        val weights = outputWeights
        val otherOffset = offset + hidden

        // Four running totals, each side's even places and its odd places in totals of their own,
        // so that the four products of a step do not queue up behind each other: each add waits
        // only for the one before it in its own total, and the processor keeps the four going at
        // once. A lane of a total takes one term a step, as many as [narrow] counted, and each
        // total is read out on its own at the end, since the four together might not fit thirty
        // two bits where each of them does.
        var ownEvenTotals = IntVector.zero(INT_LANES)
        var ownOddTotals = IntVector.zero(INT_LANES)
        var otherEvenTotals = IntVector.zero(INT_LANES)
        var otherOddTotals = IntVector.zero(INT_LANES)
        var i = 0

        while (i < bound) {
            val ownClamped = clamped(own, i)
            val ownProducts = ownClamped.mul(ShortVector.fromArray(LANES, weights, offset + i))
            val otherClamped = clamped(other, i)
            val otherProducts = otherClamped.mul(ShortVector.fromArray(LANES, weights, otherOffset + i))

            ownEvenTotals = ownEvenTotals.add(evenLanes(ownClamped).mul(signedEvenLanes(ownProducts)))
            ownOddTotals = ownOddTotals.add(oddLanes(ownClamped).mul(oddLanes(ownProducts)))
            otherEvenTotals = otherEvenTotals.add(evenLanes(otherClamped).mul(signedEvenLanes(otherProducts)))
            otherOddTotals = otherOddTotals.add(oddLanes(otherClamped).mul(oddLanes(otherProducts)))
            i += LANES.length()
        }

        // The lanes are read out one at a time and added together as longs, each total's on its
        // own, since only a lane of one total is sure to fit thirty two bits. Widened to longs as
        // a vector and added with one instruction, they took a fifth of the search: on this
        // machine that instruction is not one.
        var total =
            sumOfLanes(ownEvenTotals) +
                sumOfLanes(ownOddTotals) +
                sumOfLanes(otherEvenTotals) +
                sumOfLanes(otherOddTotals)

        while (i < hidden) {
            val value = minOf(maxOf(own[i].toInt(), 0), FEATURE_SCALE)
            val others = minOf(maxOf(other[i].toInt(), 0), FEATURE_SCALE)
            total += value * value * weights[offset + i] + others * others * weights[offset + hidden + i]
            i++
        }

        return total
    }

    /**
     * A vector of [sums] from [index], clamped to nought and [FEATURE_SCALE].
     *
     * Inline, and with no type written for what it hands back, as with [evenLanes] and [oddLanes]: where the build
     * leaves Kotlin's null checks on, a type written out puts one on the vector, as a cast does (see [narrowSum]), and
     * the vector is made an object.
     */
    private inline fun clamped(sums: ShortArray, index: Int) =
        ShortVector.fromArray(LANES, sums, index).max(FLOOR).min(CEILING)

    /**
     * The shorts at even places in [shorts], as ints, where each is nought or more: read as ints, a vector of shorts
     * holds two to an int, the one at the even place in the low half, so the low half is all there is to take.
     */
    private inline fun evenLanes(shorts: ShortVector) = shorts.reinterpretAsInts().and(LOW_HALF)

    /** As [evenLanes], for shorts of either sign: the low half moved up and back down again, bringing its sign. */
    private inline fun signedEvenLanes(shorts: ShortVector) =
        shorts
            .reinterpretAsInts()
            .lanewise(VectorOperators.LSHL, SHORT_BITS)
            .lanewise(VectorOperators.ASHR, SHORT_BITS)

    /** The shorts at odd places in [shorts], as ints, of either sign: the high half of each int moved down. */
    private inline fun oddLanes(shorts: ShortVector) =
        shorts.reinterpretAsInts().lanewise(VectorOperators.ASHR, SHORT_BITS)

    /**
     * The lanes of [totals] added together as longs, each asked for by a number written out. Asked for by a counter in
     * a loop, a lane comes back through a method of the API, which a profile then charges with the time of the loop
     * above it; written out, the profile charges the loop.
     *
     * Inline, so that the totals never cross a call: the loop of [narrowSum] is large enough that the virtual machine
     * stops taking small methods into it, and left the last two of its four asks as calls, each total made an object.
     * The null check Kotlin puts in front of a vector handed to a function is such a call too, and the fourth one fell
     * past that point and made the last total an object at every evaluation: the build turns those checks off.
     */
    private inline fun sumOfLanes(totals: IntVector): Long =
        when (INT_LANES.length()) {
            4 -> totals.lane(0).toLong() + totals.lane(1) + totals.lane(2) + totals.lane(3)
            8 ->
                totals.lane(0).toLong() +
                    totals.lane(1) +
                    totals.lane(2) +
                    totals.lane(3) +
                    totals.lane(4) +
                    totals.lane(5) +
                    totals.lane(6) +
                    totals.lane(7)
            else -> (0 ..< INT_LANES.length()).sumOf { totals.lane(it).toLong() }
        }

    private fun wideSum(sums: ShortArray, offset: Int): Long {
        var total = 0L

        for (i in 0 ..< hidden) {
            val value = minOf(maxOf(sums[i].toInt(), 0), FEATURE_SCALE)
            total += value * value * outputWeights[offset + i]
        }

        return total
    }

    /**
     * Writes the network as [read] reads it: the first format as bullet writes it, and the second behind a header of
     * eight shorts, the letters H, N and 2, the king buckets, the width, the output buckets, the stages of the game
     * and a nought, so that a reader can tell the two apart and a file of the first format is a file of the first
     * format still. One stage is written as nought, as the spare short always was, so that a network without stages is
     * written to the byte as it was before they came.
     */
    fun write(stream: OutputStream) {
        val second = shape.bucketed
        val shorts = (if (second) HEADER_SHORTS else 0) + shape.shortCount
        val padded = (shorts * 2 + ALIGNMENT - 1) / ALIGNMENT * ALIGNMENT
        val buffer = ByteBuffer.allocate(padded).order(ByteOrder.LITTLE_ENDIAN)

        if (second) {
            MAGIC.forEach { buffer.putShort(it) }
            buffer.putShort(shape.kingBuckets.toShort())
            buffer.putShort(hidden.toShort())
            buffer.putShort(shape.outputBuckets.toShort())
            buffer.putShort(if (shape.phases == 1) 0 else shape.phases.toShort())
            buffer.putShort(0)
        }

        featureWeights.forEach { buffer.putShort(it) }
        featureBiases.forEach { buffer.putShort(it) }
        outputWeights.forEach { buffer.putShort(it) }
        outputBiases.forEach { buffer.putShort(it) }

        DataOutputStream(stream).write(buffer.array())
    }

    companion object {
        /** A piece of either colour on any square: twelve pieces by sixty four squares. */
        const val FEATURES = 768

        /** What one is written as in the rows, the running sums and the clamp. */
        const val FEATURE_SCALE = 255

        /** What one is written as in the last step's weights. */
        const val OUTPUT_SCALE = 64

        /**
         * Centipawns to one unit of what the network was trained to say: a score of this much is three wins in four.
         */
        const val SCORE_SCALE = 400

        /** The file is filled out to a multiple of this many bytes, as the bullet trainer leaves it. */
        private const val ALIGNMENT = 64

        /** The header a file of the second format begins with: the letters H, N and 2. */
        val MAGIC: ShortArray = shortArrayOf('H'.code.toShort(), 'N'.code.toShort(), '2'.code.toShort())

        /**
         * The header's length in shorts: the magic, the king buckets, the width, the output buckets, the stages of the
         * game (nought for one), one spare.
         */
        const val HEADER_SHORTS = 8

        // The switch of a piece on a square from each point of view, plain and mirrored, before the
        // king bucket's offset: indexed by the piece's index times sixty four plus the square's.
        private val WHITE_VIEW = IntArray(FEATURES) { offset -> feature(offset, white = true, mirror = false) }
        private val BLACK_VIEW = IntArray(FEATURES) { offset -> feature(offset, white = false, mirror = false) }
        private val WHITE_MIRRORED = IntArray(FEATURES) { offset -> feature(offset, white = true, mirror = true) }
        private val BLACK_MIRRORED = IntArray(FEATURES) { offset -> feature(offset, white = false, mirror = true) }

        private fun feature(offset: Int, white: Boolean, mirror: Boolean): Int {
            val piece = Piece(offset shr 6)
            val square = offset and 63
            val own = piece.isWhite == white
            val view = if (white) square else square xor 56

            return (if (own) 0 else FEATURES / 2) + piece.type.index * 64 + (if (mirror) view xor 7 else view)
        }

        /**
         * The switch for [piece] on [square] from the point of view that [key] describes (see [Shape.key]): the set of
         * 768 for its king bucket and stage of the game, and within it the piece and the square as that side sees
         * them, in a mirror if the key says so.
         */
        fun feature(white: Boolean, key: ViewKey, piece: Piece, square: Square): Int {
            val table =
                if (key.mirrored) (if (white) WHITE_MIRRORED else BLACK_MIRRORED)
                else (if (white) WHITE_VIEW else BLACK_VIEW)

            return key.bucket * FEATURES + table[(piece.index shl 6) or square.index]
        }

        /**
         * The switch [piece] on [square] turns on as white sees the board, counted from nought, which is also the row
         * it adds in the network's rows: a side's own pieces come first, and its own back rank is the first rank.
         */
        fun whiteFeature(piece: Piece, square: Square): Int = WHITE_VIEW[(piece.index shl 6) or square.index]

        fun blackFeature(piece: Piece, square: Square): Int = BLACK_VIEW[(piece.index shl 6) or square.index]

        /**
         * The switch that is [feature] to one side, as the other side sees it: the piece changes colour and the board
         * is turned round.
         */
        fun mirrored(feature: Int): Int = ((feature + FEATURES / 2) % FEATURES) xor 56

        /** As many of the sums as one vector instruction of this processor takes: sixteen at 256 bits. */
        private val LANES: VectorSpecies<Short> = ShortVector.SPECIES_PREFERRED

        /** The same width in ints, which is half as many lanes. */
        private val INT_LANES: VectorSpecies<Int> = IntVector.SPECIES_PREFERRED

        private val FLOOR: ShortVector = ShortVector.zero(LANES)
        private val CEILING: ShortVector = ShortVector.broadcast(LANES, FEATURE_SCALE.toShort())

        /** The low half of an int, where a vector of shorts read as ints holds the short at the even place. */
        private const val LOW_HALF = 0xFFFF

        private const val SHORT_BITS = 16

        /**
         * Reads a network as the bullet trainer writes a `(768 -> hidden)x2 -> 1` one: sixteen bit numbers, low byte
         * first, the rows, their starting sums, the last weights and their bias, filled out to a multiple of
         * [ALIGNMENT] bytes. How wide it is follows from how long it is.
         */
        fun read(stream: InputStream): Network {
            val bytes = stream.readBytes()
            val shorts = bytes.size / 2
            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()

            // The second format says what it is; the first has to be worked out from its length.
            val second = shorts > HEADER_SHORTS && MAGIC.indices.all { buffer.get(it) == MAGIC[it] }
            val kingBuckets = if (second) buffer.get(3).toInt() else 1
            val hidden = if (second) buffer.get(4).toInt() else (shorts - 1) / (FEATURES + 3)
            val outputBuckets = if (second) buffer.get(5).toInt() else 1
            val phases = if (second) maxOf(buffer.get(6).toInt(), 1) else 1
            val notANetwork = { "not a (768 -> n)x2 -> 1 network, nor one of the second format: ${bytes.size} bytes" }

            // A file too short for the first format works its width out as none, which is no shape
            // at all, so that is asked before the shape is made.
            require(hidden > 0 && bytes.size % ALIGNMENT == 0, notANetwork)

            val shape = Shape(hidden, kingBuckets, outputBuckets, phases)
            val used = (if (second) HEADER_SHORTS else 0) + shape.shortCount

            require(used <= shorts && (shorts - used) * 2 < ALIGNMENT, notANetwork)

            if (second) buffer.position(HEADER_SHORTS)

            val featureWeights = ShortArray(shape.featureWeightCount).also { buffer.get(it) }
            val featureBiases = ShortArray(shape.hidden).also { buffer.get(it) }
            val outputWeights = ShortArray(shape.outputWeightCount).also { buffer.get(it) }
            val outputBiases = ShortArray(shape.outputBuckets).also { buffer.get(it) }

            return Network(shape, featureWeights, featureBiases, outputWeights, outputBiases)
        }

        fun read(file: File): Network = file.inputStream().use { read(it) }

        const val EMBEDDED_NAME = "gen50-1024-k4x4p-o8.nn"

        /**
         * Stops with a word of explanation when the virtual machine has not been told to resolve the Vector API.
         *
         * [Accumulator] adds up the rows with it, and it is an incubator module, which a virtual machine leaves alone
         * unless `--add-modules jdk.incubator.vector` asks for it. Without that the engine answers `uci` and sets up a
         * position quite happily, since nothing has needed the module yet, and then falls over with a stack trace on
         * the first `go` — which in a game is a loss rather than a refusal to start. Every entry point asks this first
         * so that the answer comes before anything depends on it. The class is looked up by name on purpose: naming it
         * in code would load it here and defeat the point.
         */
        fun requireVectorApi() {
            try {
                Class.forName("jdk.incubator.vector.ShortVector")
            } catch (_: ClassNotFoundException) {
                System.err.println(
                    "Holt adds up its network with the Vector API, which a virtual machine only resolves when it " +
                        "is asked to.\nRun it with: java --add-modules jdk.incubator.vector -jar holt.jar"
                )
                kotlin.system.exitProcess(1)
            }
        }

        /**
         * The network the engine plays with unless it is given another, read from the jar the first time it is asked
         * for and kept: it is twenty five megabytes of whole numbers and every board wants the same one. It is 1024
         * wide, with four king buckets, each with its first layer kept apart by four stages of the game, and eight
         * output buckets, taught by bullet from Holt's own play; how it came to be is in `doc/features.md`.
         */
        val EMBEDDED: Network by lazy {
            val stream =
                Network::class.java.getResourceAsStream("/$EMBEDDED_NAME")
                    ?: error("the network $EMBEDDED_NAME is missing from the jar")

            stream.use { read(it) }
        }
    }
}

/**
 * Scores a position with a [Network], for the colour it was built for. See [StaticEvaluator].
 *
 * A network answers for the side to move, whose sums it is given first, since having the move is part of what it was
 * taught to weigh. A search asks the evaluator of the side to move and no other, so each colour's evaluator is handed
 * its [own] side's sums first and the [other] side's second when it is made, and never has to ask whose move it is.
 * Asked about a position where its side is not to move, it answers as though it were.
 */
class NetworkEvaluator(
    private val network: Network,
    private val accumulator: Accumulator,
    private val board: Board,
    private val ownWhite: Boolean,
) : StaticEvaluator {

    override fun evaluate(): Score {
        if (accumulator.stale) accumulator.freshen(board)

        val own = if (ownWhite) accumulator.white else accumulator.black
        val other = if (ownWhite) accumulator.black else accumulator.white

        val raw = network.evaluate(own, other, network.shape.outputBucket(board.occupied.countOneBits()))

        // Held to what an evaluation may say, see [Score.MAX_EVAL]: the sums and weights can add up
        // far past it, for a network given from outside or a board of many queens, and past it the
        // table's copy of the evaluation would differ from this, and further still a search would
        // take an evaluation for a win proved.
        return Score(raw.coerceIn(-Score.MAX_EVAL.cp, Score.MAX_EVAL.cp))
    }
}

/**
 * Evaluators that ask [network]. The two evaluators of a board share one set of running sums, which the board is given
 * to keep up to date. See [Accumulator], whose [refreshCache] and [stacked] change how fast the sums are kept, never
 * what they come to.
 */
fun Evaluators.Companion.of(network: Network, refreshCache: Boolean = true, stacked: Boolean = true): Evaluators =
    Evaluators { position, own, _ ->
        val board = position as DefaultPosition

        val accumulator =
            board.accumulator?.takeIf {
                it.network === network && it.refreshCache == refreshCache && it.stacked == stacked
            }
                ?: Accumulator(network, refreshCache, stacked).also {
                    it.refresh(board)
                    board.accumulator = it
                }

        NetworkEvaluator(network, accumulator, board, ownWhite = own.color == Color.WHITE)
    }
