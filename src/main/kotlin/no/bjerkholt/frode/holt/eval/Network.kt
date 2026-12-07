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
 * An evaluation that was learnt from games rather than written down: a small neural network, of the kind chess engines
 * call NNUE.
 *
 * The board goes in as 768 switches, one for every piece of either colour on every square, of which the thirty or so
 * that are on say what stands where. Each switch that is on adds its row of [hidden] numbers to a running sum, the
 * accumulator, and that sum is all the network knows of the position. It is kept twice, once as each side sees the
 * board, its own pieces first and its own back rank at the bottom, so that the same weights serve both colours. The
 * two sums are squashed, the side to move's first, and weighed into one number, which is the score.
 *
 * What makes it quick enough to ask at every node is that a move flips two or three switches, so the sums are kept up
 * to date by adding and taking away a row or two rather than worked out again. See [Accumulator].
 *
 * The numbers are whole numbers throughout. The rows and their starting sums are in [FEATURE_SCALE]ths, the weights of
 * the last step in [OUTPUT_SCALE]ths, and the squashing is a clamp to nought and one followed by a squaring, which in
 * whole numbers is a clamp to [FEATURE_SCALE] and a product. It is the arrangement the bullet trainer writes, in the
 * order it writes it, so a network trained there can be read here as it is.
 *
 * A network of the second format knows more of the board for the same sum. Its 768 switches come in
 * [Shape.kingBuckets] sets, and which set a point of view uses is decided by where its own king stands, so that a
 * piece means one thing with the king castled short and another with it in the centre; and a point of view whose king
 * stands on the e to h files sees the board in a mirror, so that the two halves of the board teach the same weights.
 * The last step has [Shape.outputBuckets] sets of weights too, chosen by how many pieces are on the board, since an
 * advantage is worth more with little left. A network of the first format is the second with one bucket of each and no
 * mirror, and is read and summed exactly as it always was.
 *
 * A network of the second format may also keep the switches apart by stage of the game, [Shape.phases] of them told by
 * how many pieces are on the board, each stage with its own sets for every king bucket, as Triumviratus 8.0's network
 * keeps four, which it calls experts. A position still adds and takes away the rows of one set from each point of
 * view, the same work as before, though four times as many rows lie in memory, so whether a node costs what it did is
 * for a measurement to say; what certainly costs more is a capture that takes the board from one stage into the next,
 * after which both sums are built again.
 */
class Network(
    /** How wide the network is and how many buckets of each kind it has, which every count below follows from. */
    val shape: Shape,
    /**
     * A row of [Shape.hidden] for each of the 768 switches, one row after another, and that over again for each king
     * bucket, and all of that over again for each stage of the game.
     */
    val featureWeights: ShortArray,
    /** What the running sums start from. */
    val featureBiases: ShortArray,
    /**
     * A weight for each of the side to move's squashed sums, then one for each of the other side's, and that over
     * again for each output bucket.
     */
    val outputWeights: ShortArray,
    /** One for each output bucket. */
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
     * is where the step takes it, and whether its running totals are sure to fit thirty two bits whatever the
     * position.
     *
     * The first holds for every weight up to 128 either way, and neither bullet nor Holt's own trainer writes a weight
     * larger than 127 either way, so every network Holt has met passes it; one that did not would be added up one
     * number at a time, and answer the same. For the second, a clamped sum squared is at most [FEATURE_SCALE] squared,
     * and a lane of one of the four totals takes one term for every vector of sums, so it is a matter of how many
     * vectors there are and how large the weights. The lanes are read out and added together in sixty four bits, each
     * total's on its own, so what has to fit is one lane of one total.
     *
     * It was the whole, counted for one side, which a network up to 256 wide passes and a network 512 wide did not: it
     * was then added up one number at a time in sixty four bits, at 376,000 nodes a second where 256 wide ran 650,000.
     * A lane of a 512-wide network is a quarter of that.
     *
     * At 1024 wide a lane of the one total there was only just fit on a machine whose vectors hold sixteen shorts,
     * sixty five vectors of four terms at bullet's largest weight of 127 coming to 2,147,125,500 where thirty two bits
     * hold 2,147,483,647, and did not fit at all on one whose vectors hold eight, where the engine fell back to the
     * slow way, at a fraction of its speed, and answered the same. Four totals read out one by one give a lane a
     * quarter of that to hold, and the 1024-wide network fits on either machine.
     */
    private val narrow: Boolean =
        (outputWeights.maxOfOrNull { abs(it.toInt()) } ?: 0).let { largest ->
            FEATURE_SCALE * largest <= Short.MAX_VALUE &&
                1L * (hidden / LANES.length() + 1) * FEATURE_SCALE * FEATURE_SCALE * largest <= Int.MAX_VALUE
        }

    /**
     * Both sides' squashed sums, weighed and added up, a vector at a time, into running totals a lane each, which are
     * added together at the end, in sixty four bits. A width that is not a whole number of vectors leaves a few for
     * the loop below. It is all whole numbers, so the order they are added in does not matter, and this answers
     * exactly what the plain loop answered: the search it feeds does not change.
     *
     * A whole vector of sums is clamped as shorts and multiplied by its weights as shorts, which fits (see [narrow]),
     * and the clamped sum is then multiplied by that product in ints, since the product of the three does not fit a
     * short. The shorts are not widened to ints one half at a time but read as ints as they lie, two to an int (see
     * [evenLanes] and [oddLanes]), the sums at even places in one total and those at odd places in another: every sum
     * is still multiplied by its own product once, and the order of the terms is all that changes. The step before
     * widened half a vector of sums and half a vector of weights to ints and squared and weighed them there, twice the
     * reads and the clamps, and widenings where this has shifts, for the same products: 211 nanoseconds an evaluation
     * of the 1024-wide network on random sums, against 150 this way. Taking the product in shorts first was tried then
     * as well and was no faster, since the halves still had to be widened. Before that a whole vector was widened in
     * two halves, the upper by asking [ShortVector.convertShape] for its part 1, which the virtual machine does not
     * make one instruction of on a processor whose vectors are 128 bits wide, and an evaluation took 415 nanoseconds.
     *
     * It was a plain loop, in the belief that the virtual machine would turn it into vector instructions by itself. It
     * did not, and at 256 wide the loop was taking a third of the search's time: 930 nanoseconds an evaluation, which
     * was 270 the first time it was written with vectors.
     *
     * One thing about writing it in Kotlin. Casting a `Vector<Int>` to an [IntVector] with `as` makes the compiler put
     * a null check in front of the cast, a call to a method of the Kotlin runtime with the vector as its argument.
     * That is enough for the virtual machine to give up keeping the vector in a register and make an object of it at
     * every step, and the loop then ran four times slower than the same loop in Java. `reinterpretAsInts` gives an
     * [IntVector] without a cast.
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
        // own, since neither the whole nor the four totals together always fit thirty two bits
        // where a lane of one total does. This was the lanes widened to longs as a vector and
        // added together with one instruction, which the profile of November 2026 put at a fifth
        // of the search: on this machine that instruction is not one, and the virtual machine was
        // adding the lanes up the slow way instead.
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
     * Inline, and with no type written for what it hands back, as with [evenLanes] and [oddLanes]: a type written out
     * puts a null check on the vector, as a cast does (see [narrowSum]), the vector is made an object, and an
     * evaluation took 955 nanoseconds when the step was first written with a function of this kind.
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
     * above it, a sixth of the search in November 2026, though the search ran no faster once the numbers were written
     * out: the charge was the loop's. Written out all the same, so that a profile charges the loop and not the API,
     * and the lane counts a processor has are few.
     *
     * Inline, so that the totals never cross a call. The virtual machine stops taking small methods into a large one
     * past a count of the nodes it has built, and the loop of [narrowSum] in even and odd lanes is large enough that
     * the last two of its four asks were left as calls, each total made an object to be handed over: 154 nanoseconds
     * an evaluation on random sums, where it is 150 with the asks written inline as part of the loop's own code. The
     * methods of the API they come to are ones the virtual machine always takes in.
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

        /** The switch [piece] on [square] turns on as black sees the board. */
        fun blackFeature(piece: Piece, square: Square): Int = BLACK_VIEW[(piece.index shl 6) or square.index]

        /**
         * The switch that is [feature] to one side, as the other side sees it: the piece changes colour and the board
         * is turned round.
         */
        fun mirrored(feature: Int): Int = ((feature + FEATURES / 2) % FEATURES) xor 56

        /**
         * How many of the sums one vector instruction handles, which is as many as the processor will take: sixteen
         * where vectors are 256 bits wide. See [Accumulator].
         */
        private val LANES: VectorSpecies<Short> = ShortVector.SPECIES_PREFERRED

        /** The same width in ints, which is half as many lanes. */
        private val INT_LANES: VectorSpecies<Int> = IntVector.SPECIES_PREFERRED

        /** The clamp's bounds as vectors, made once. */
        private val FLOOR: ShortVector = ShortVector.zero(LANES)
        private val CEILING: ShortVector = ShortVector.broadcast(LANES, FEATURE_SCALE.toShort())

        /** The low half of an int, where a vector of shorts read as ints holds the short at the even place. */
        private const val LOW_HALF = 0xFFFF

        /** How far the high half of an int is from the low. */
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

        /** The name of the network carried in the jar, beside the classes. */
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
         * for and kept: it is twenty five megabytes of whole numbers and every board wants the same one.
         *
         * It is 1024 wide, with four king buckets, each with its first layer kept apart by four stages of the game,
         * and eight output buckets, and was trained on 9,347.9 million positions of Holt's own play in fifty
         * generations: the first played by the evaluation that was written down, each later one by the network taught
         * from everything before it. Both halves of that are worth having: at the same number of positions, games the
         * network played make a network 32 Elo stronger than games the written evaluation played, and keeping the
         * older, weaker positions as well rather than starting afresh is worth another 45. The generations add up,
         * until the shape is full: at 128 wide the fifth generation's network played 35 Elo above the one taught from
         * the first 230.4 million positions, and at 64 wide that pile played 41 above the same shape on the first
         * 110.4 million, which played 24 above 97.9 million, which played 136 above the first 37.9 million; the sixth
         * generation, a third more positions at 128 wide, was worth 4 Elo over 2,000 games, which is nothing a match
         * can see, and the seventh, a quarter more at 256 wide, 8 over 1,000, and the eighth, a fifth more, 10 over
         * 1,000. The seventh was the first played with a move drawn among those within thirty centipawns of the best
         * rather than the best every time, and it did no harm that shows. Three generations at the edge of what a
         * match can see said the plain shape was full again at this width.
         *
         * What paid next was not width but shape. On the nine generations' 850.2 million positions a network with four
         * king buckets and eight output buckets beat the plain one taught from the same positions, with the same seed
         * and passes, by 31 Elo over 664 games, at a seventh fewer nodes a second, and the eighth generation's plain
         * network, which it replaced in the jar, by 38 over 541. Where each king stands tells the network what kind of
         * position it is looking at, and how many pieces are left tells it which stage of the game, and each gets
         * weights of its own for it. The held back error favoured it too, 0.024422 against 0.024924, and for once the
         * games agreed.
         *
         * How wide to make it is a question about the data, not about the shape, and the answer has changed four times
         * as the pile grew. On the first generation's 37.9 million positions 128 wide fit them by a fraction more,
         * cost more to ask at every node, and lost by 40 Elo over 663 games; even once the Vector API had paid most of
         * that cost back it was still 16 Elo behind over 800. On 230.4 million it won by 66 Elo over 334 games, and on
         * 477.5 million 256 wide wins by 37 over 602, at a fifth fewer nodes a second. With the buckets, and eight
         * generations more, 1,812.2 million positions in all, 512 wide beat 256 by 28 over 693 games, again at a fifth
         * fewer nodes a second, and the 256-wide network had itself beaten the nine generations' by 56 over 296. On
         * the thirty two generations' 3,612.3 million, 1024 wide beat 512 by 17 over 1,534 games from unbalanced
         * openings, at a fifth fewer nodes a second once more, and took twice as long to teach, two hours and fifty
         * minutes. So each width stops being able to use what it is given, and that is what more positions paying less
         * and less has meant each time. A held back error still does not tell which way a width will go: it favoured
         * the wider network on every pile, including the one where 128 wide lost twice. Ask the games.
         *
         * A width, once it pays, goes on paying for more of the same. The fifteen generations after the seventeenth,
         * each played by the 512-wide network taught from everything before it, doubled the pile to 3,612.3 million
         * positions, and the network taught from all of it beat the seventeen generations' one, of the same shape and
         * width and taught the same way, by 24 Elo over 946 games from unbalanced openings. That was the first match
         * to measure what the size of the pile is worth with nothing else changed, and it said 512 wide had not yet
         * had all it could use. This network is the next width up, taught from the same pile.
         *
         * From the thirty third generation on the games were played by the 1024-wide network in the jar, and for every
         * billion positions added a network taught from the whole pile has taken its place without a match, at the
         * owner's word in November 2026; this is the one taught from the first fifty generations.
         *
         * From the forty eighth generation on a generation is a billion positions, fifty runs of twenty million played
         * on this machine and on a MacBook Pro M5 Max beside it, taken in the order they were done, and a network is
         * taught from the whole pile for each. The fiftieth generation, the last whose games were searched to a hard
         * count of 2,000 nodes a move, took every run so played and came to more than a billion; from the fifty first
         * on the games are searched to a soft mark of nodes, past which no further iteration is begun: 10,000 for the
         * fifty first generation's first three runs, 5,000 since.
         *
         * The stages came after the fifty generations, in December 2026, as Triumviratus 8.0 has them: a set of
         * first-layer weights for each of four stages told by the pieces left, up to nine, ten to fifteen, sixteen to
         * twenty three, and more, each a shared base and a part of its own while it was taught. Taught from the same
         * positions in the same way as the network without them, it beat that one by 16.3 +/- 12.1 Elo over 1,702
         * games from unbalanced openings, and its held back error was 0.025109 against 0.025429. Its first layer is
         * four times as large, though a position reads only the quarter for its stage; what that costs in speed is in
         * the games, which were played on the clock.
         *
         * This one, like every network since the sixteenth generation's, was taught by bullet on the GPU rather than
         * by Holt's own trainer, set up to teach as the trainer does. On one pile the two gave networks that played
         * level over 3,000 games, and bullet took half an hour where the trainer took fourteen.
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
