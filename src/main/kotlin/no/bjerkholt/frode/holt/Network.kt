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

import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import jdk.incubator.vector.IntVector
import jdk.incubator.vector.LongVector
import jdk.incubator.vector.ShortVector
import jdk.incubator.vector.VectorOperators
import jdk.incubator.vector.VectorSpecies
import kotlin.math.abs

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
 * A network of the second format knows more of the board for the same sum. Its 768 switches come in [kingBuckets]
 * sets, and which set a point of view uses is decided by where its own king stands, so that a piece means one thing
 * with the king castled short and another with it in the centre; and a point of view whose king stands on the e to h
 * files sees the board in a mirror, so that the two halves of the board teach the same weights. The last step has
 * [outputBuckets] sets of weights too, chosen by how many pieces are on the board, since an advantage is worth more
 * with little left. A network of the first format is the second with one bucket of each and no mirror, and is read and
 * summed exactly as it always was.
 */
class Network(
    /** How many numbers the board is summed up in, for each of the two points of view. */
    val hidden: Int,
    /**
     * A row of [hidden] for each of the 768 switches, one row after another, and that over again for each king bucket.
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
    /** How many sets of switches there are, one for each region the king may stand in. See [kingBucket]. */
    val kingBuckets: Int = 1,
    /** How many sets of output weights there are, one for each band of piece counts. See [outputBucket]. */
    val outputBuckets: Int = 1,
) {
    /** A network of the first format: one bucket of each. */
    constructor(
        hidden: Int,
        featureWeights: ShortArray,
        featureBiases: ShortArray,
        outputWeights: ShortArray,
        outputBias: Short,
    ) : this(hidden, featureWeights, featureBiases, outputWeights, shortArrayOf(outputBias), 1, 1)

    /** The output bias of a network of the first format, which has only the one. */
    val outputBias: Short
        get() = outputBiases[0]

    /**
     * The network's shape as the README writes it: `(768 -> 256)x2 -> 1`, or `(768x4 -> 256)x2 -> 1x8` with buckets.
     */
    val shape: String
        get() =
            "(768" +
                (if (kingBuckets > 1) "x$kingBuckets" else "") +
                " -> $hidden)x2 -> 1" +
                (if (outputBuckets > 1) "x$outputBuckets" else "")

    /** Whether a point of view whose king stands on the e to h files sees the board in a mirror: the second format. */
    val mirrors: Boolean
        get() = kingBuckets > 1

    init {
        require(kingBuckets == 1 || kingBuckets == 4 || kingBuckets == 8) { "king buckets: $kingBuckets" }
        require(outputBuckets >= 1) { "output buckets: $outputBuckets" }
        require(featureWeights.size == kingBuckets * FEATURES * hidden) { "feature weights: ${featureWeights.size}" }
        require(featureBiases.size == hidden) { "feature biases: ${featureBiases.size}" }
        require(outputWeights.size == outputBuckets * 2 * hidden) { "output weights: ${outputWeights.size}" }
        require(outputBiases.size == outputBuckets) { "output biases: ${outputBiases.size}" }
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
     * Whether the running totals of [narrowSum] are sure to fit thirty two bits whatever the position. A clamped sum
     * squared is at most [FEATURE_SCALE] squared, and a lane of the totals takes four terms for every vector of sums,
     * so it is a matter of how many vectors there are and how large the weights. The lanes are added together in sixty
     * four bits, so what has to fit is one lane and not the whole.
     *
     * It was the whole, counted for one side, which a network up to 256 wide passes and a network 512 wide did not: it
     * was then added up one number at a time in sixty four bits, at 376,000 nodes a second where 256 wide ran 650,000.
     * A lane of a 512-wide network is a quarter of that.
     */
    private val narrow: Boolean =
        4L *
            (hidden / LANES.length() + 1) *
            FEATURE_SCALE *
            FEATURE_SCALE *
            (outputWeights.maxOfOrNull { abs(it.toInt()) } ?: 0) <= Int.MAX_VALUE

    /**
     * Both sides' squashed sums, weighed and added up, a vector at a time: a vector of sums is clamped as shorts, then
     * widened to two vectors of ints, since a clamped sum squared does not fit a short, and squared and weighed there
     * into running totals a lane each, which are added together at the end, in sixty four bits. A width that is not a
     * whole number of vectors leaves a few for the loop below. It is all whole numbers, so the order they are added in
     * does not matter, and this answers exactly what the plain loop answered: the search it feeds does not change.
     *
     * It was a plain loop, in the belief that the virtual machine would turn it into vector instructions by itself. It
     * did not, and at 256 wide the loop was taking a third of the search's time: 930 nanoseconds an evaluation, which
     * is 270 this way.
     *
     * One thing about writing it in Kotlin. [ShortVector.convertShape] hands back a `Vector<Int>`, and casting that to
     * an [IntVector] with `as` makes the compiler put a null check in front of the cast, a call to a method of the
     * Kotlin runtime with the vector as its argument. That is enough for the virtual machine to give up keeping the
     * vector in a register and make an object of it at every step, and the loop then ran four times slower than the
     * same loop in Java. `reinterpretAsInts` gives the same [IntVector] without a cast.
     */
    private fun narrowSum(own: ShortArray, other: ShortArray, offset: Int): Long {
        val bound = LANES.loopBound(hidden)
        val weights = outputWeights
        var totals = IntVector.zero(INT_LANES)
        var i = 0

        // Written out in full, the two sides and the two halves of each vector, since the part has
        // to be a constant for the widening to become an instruction.
        while (i < bound) {
            val ownClamped = ShortVector.fromArray(LANES, own, i).max(FLOOR).min(CEILING)
            val ownWeights = ShortVector.fromArray(LANES, weights, offset + i)
            val ownLow = ownClamped.convertShape(VectorOperators.S2I, INT_LANES, 0).reinterpretAsInts()
            val ownHigh = ownClamped.convertShape(VectorOperators.S2I, INT_LANES, 1).reinterpretAsInts()
            val ownLowWeights = ownWeights.convertShape(VectorOperators.S2I, INT_LANES, 0).reinterpretAsInts()
            val ownHighWeights = ownWeights.convertShape(VectorOperators.S2I, INT_LANES, 1).reinterpretAsInts()

            val otherClamped = ShortVector.fromArray(LANES, other, i).max(FLOOR).min(CEILING)
            val otherWeights = ShortVector.fromArray(LANES, weights, offset + hidden + i)
            val otherLow = otherClamped.convertShape(VectorOperators.S2I, INT_LANES, 0).reinterpretAsInts()
            val otherHigh = otherClamped.convertShape(VectorOperators.S2I, INT_LANES, 1).reinterpretAsInts()
            val otherLowWeights = otherWeights.convertShape(VectorOperators.S2I, INT_LANES, 0).reinterpretAsInts()
            val otherHighWeights = otherWeights.convertShape(VectorOperators.S2I, INT_LANES, 1).reinterpretAsInts()

            totals =
                totals
                    .add(ownLow.mul(ownLow).mul(ownLowWeights))
                    .add(ownHigh.mul(ownHigh).mul(ownHighWeights))
                    .add(otherLow.mul(otherLow).mul(otherLowWeights))
                    .add(otherHigh.mul(otherHigh).mul(otherHighWeights))
            i += LANES.length()
        }

        // The lanes of ints are widened to lanes of longs before they are added together, in two
        // halves.
        val low = totals.convertShape(VectorOperators.I2L, LONG_LANES, 0).reinterpretAsLongs()
        val high = totals.convertShape(VectorOperators.I2L, LONG_LANES, 1).reinterpretAsLongs()
        var total = low.add(high).reduceLanes(VectorOperators.ADD)

        while (i < hidden) {
            val value = minOf(maxOf(own[i].toInt(), 0), FEATURE_SCALE)
            val others = minOf(maxOf(other[i].toInt(), 0), FEATURE_SCALE)
            total += value * value * weights[offset + i] + others * others * weights[offset + hidden + i]
            i++
        }

        return total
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
     * eight shorts, the letters H, N and 2, the king buckets, the width, the output buckets and two noughts, so that a
     * reader can tell the two apart and a file of the first format is a file of the first format still.
     */
    fun write(stream: OutputStream) {
        val second = kingBuckets > 1 || outputBuckets > 1
        val shorts =
            (if (second) HEADER_SHORTS else 0) +
                featureWeights.size +
                featureBiases.size +
                outputWeights.size +
                outputBiases.size
        val padded = (shorts * 2 + ALIGNMENT - 1) / ALIGNMENT * ALIGNMENT
        val buffer = ByteBuffer.allocate(padded).order(ByteOrder.LITTLE_ENDIAN)

        if (second) {
            MAGIC.forEach { buffer.putShort(it) }
            buffer.putShort(kingBuckets.toShort())
            buffer.putShort(hidden.toShort())
            buffer.putShort(outputBuckets.toShort())
            buffer.putShort(0)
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

        /**
         * Where the row of [piece] on [square] starts in a network's rows, as white sees the board and as black does:
         * a side's own pieces come first, and its own back rank is the first rank.
         */
        /** The header a file of the second format begins with: the letters H, N and 2. */
        val MAGIC: ShortArray = shortArrayOf('H'.code.toShort(), 'N'.code.toShort(), '2'.code.toShort())

        /** The header's length in shorts: the magic, the king buckets, the width, the output buckets, two spare. */
        const val HEADER_SHORTS = 8

        /**
         * Which of four king buckets each square of the a to d half of the board falls in, from a point of view whose
         * own back rank is at the bottom: the two files next to the corner on the first two ranks, the two next to the
         * middle on the same ranks, the third and fourth ranks, and everything above. A king on the e to h files is
         * mirrored onto this half first. Where the king is tells the network what the position is about, a castled
         * king and a centralised one above all, and four regions is the coarsest division that tells those apart.
         */
        private val KING_BUCKETS_4 =
            intArrayOf(0, 0, 1, 1, 0, 0, 1, 1, 2, 2, 2, 2, 2, 2, 2, 2, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3)

        /**
         * The same for eight buckets, each of the four cut in two: the back rank apart from the second, the third rank
         * apart from the fourth, and the fifth and sixth ranks apart from the seventh and eighth.
         */
        private val KING_BUCKETS_8 =
            intArrayOf(0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 6, 6, 6, 6, 6, 6, 6, 6, 7, 7, 7, 7, 7, 7, 7, 7)

        /**
         * The king bucket for a king on [view], a square from its own point of view and already mirrored onto the a to
         * d files, in a network of [buckets] king buckets, which are one, four or eight.
         */
        fun kingBucket(view: Int, buckets: Int): Int =
            when (buckets) {
                1 -> 0
                4 -> KING_BUCKETS_4[(view shr 3) * 4 + (view and 7)]
                else -> KING_BUCKETS_8[(view shr 3) * 4 + (view and 7)]
            }

        /**
         * What a point of view with its king on [kingSquare] uses of a network of [buckets] king buckets: the bucket
         * and whether it sees the board in a mirror, packed as bucket times two plus the mirror. The first format has
         * one bucket and never mirrors, so its key is always nought.
         */
        fun key(white: Boolean, kingSquare: Square, buckets: Int): Int {
            if (buckets == 1) return 0

            val view = if (white) kingSquare.index else kingSquare.index xor 56
            val mirror = (view and 7) >= 4

            return kingBucket(if (mirror) view xor 7 else view, buckets) * 2 + (if (mirror) 1 else 0)
        }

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
         * The switch for [piece] on [square] from the point of view that [key] describes (see [key]): the king
         * bucket's set of 768, and within it the piece and the square as that side sees them, in a mirror if the key
         * says so.
         */
        fun feature(white: Boolean, key: Int, piece: Piece, square: Square): Int {
            val table =
                if (key and 1 == 0) (if (white) WHITE_VIEW else BLACK_VIEW)
                else (if (white) WHITE_MIRRORED else BLACK_MIRRORED)

            return (key shr 1) * FEATURES + table[(piece.index shl 6) or square.index]
        }

        /**
         * Which of [buckets] sets of output weights a position with [pieces] pieces on the board uses: the first for
         * up to five pieces, then one more for every four, as Calvin bands them.
         */
        fun outputBucket(pieces: Int, buckets: Int): Int =
            if (buckets == 1) 0 else ((pieces - 2) / 4).coerceIn(0, buckets - 1)

        /** The switch [piece] on [square] turns on as white sees the board, counted from nought. */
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

        /** The same width in ints, which is half as many lanes, so a vector of shorts widens into [PARTS] of them. */
        private val INT_LANES: VectorSpecies<Int> = IntVector.SPECIES_PREFERRED

        /** And half as many again in longs, for adding the lanes of the totals together. */
        private val LONG_LANES: VectorSpecies<Long> = LongVector.SPECIES_PREFERRED

        private val PARTS: Int = LANES.length() / INT_LANES.length()

        /** The clamp's bounds as vectors, made once. */
        private val FLOOR: ShortVector = ShortVector.zero(LANES)

        private val CEILING: ShortVector = ShortVector.broadcast(LANES, FEATURE_SCALE.toShort())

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
            val used =
                (if (second) HEADER_SHORTS else 0) +
                    kingBuckets * FEATURES * hidden +
                    hidden +
                    outputBuckets * 2 * hidden +
                    outputBuckets

            require(hidden > 0 && bytes.size % ALIGNMENT == 0 && used <= shorts && (shorts - used) * 2 < ALIGNMENT) {
                "not a (768 -> n)x2 -> 1 network, nor one of the second format: ${bytes.size} bytes"
            }

            if (second) buffer.position(HEADER_SHORTS)

            val featureWeights = ShortArray(kingBuckets * FEATURES * hidden).also { buffer.get(it) }
            val featureBiases = ShortArray(hidden).also { buffer.get(it) }
            val outputWeights = ShortArray(outputBuckets * 2 * hidden).also { buffer.get(it) }
            val outputBiases = ShortArray(outputBuckets).also { buffer.get(it) }

            return Network(
                hidden,
                featureWeights,
                featureBiases,
                outputWeights,
                outputBiases,
                kingBuckets,
                outputBuckets,
            )
        }

        fun read(file: File): Network = file.inputStream().use { read(it) }

        /** The name of the network carried in the jar, beside the classes. */
        const val EMBEDDED_NAME = "gen9-256-k4o8.nn"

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
         * for and kept: it is a megabyte and a half of whole numbers and every board wants the same one.
         *
         * It is 256 wide, with four king buckets and eight output buckets, and was trained on 850.2 million positions
         * of Holt's own play in nine generations: the first played by the evaluation that was written down, each later
         * one by the network taught from everything before it. Both halves of that are worth having: at the same
         * number of positions, games the network played make a network 32 Elo stronger than games the written
         * evaluation played, and keeping the older, weaker positions as well rather than starting afresh is worth
         * another 45. The generations add up, until the shape is full: at 128 wide the fifth generation's network
         * played 35 Elo above the one taught from the first 230.4 million positions, and at 64 wide that pile played
         * 41 above the same shape on the first 110.4 million, which played 24 above 97.9 million, which played 136
         * above the first 37.9 million; the sixth generation, a third more positions at 128 wide, was worth 4 Elo over
         * 2,000 games, which is nothing a match can see, and the seventh, a quarter more at 256 wide, 8 over 1,000,
         * and the eighth, a fifth more, 10 over 1,000. The seventh was the first played with a move drawn among those
         * within thirty centipawns of the best rather than the best every time, and it did no harm that shows. Three
         * generations at the edge of what a match can see said the plain shape was full again at this width.
         *
         * What paid next was not width but shape. On the nine generations' 850.2 million positions a network with four
         * king buckets and eight output buckets beat the plain one taught from the same positions, with the same seed
         * and passes, by 31 Elo over 664 games, at a seventh fewer nodes a second, and the eighth generation's plain
         * network, which it replaced in the jar, by 38 over 541. Where each king stands tells the network what kind of
         * position it is looking at, and how many pieces are left tells it which stage of the game, and each gets
         * weights of its own for it. The held back error favoured it too, 0.024422 against 0.024924, and for once the
         * games agreed.
         *
         * How wide to make it is a question about the data, not about the shape, and the answer has changed twice as
         * the pile grew. On the first generation's 37.9 million positions 128 wide fit them by a fraction more, cost
         * more to ask at every node, and lost by 40 Elo over 663 games; even once the Vector API had paid most of that
         * cost back it was still 16 Elo behind over 800. On 230.4 million it won by 66 Elo over 334 games, and on
         * 477.5 million 256 wide wins by 37 over 602, at a fifth fewer nodes a second. So each width stops being able
         * to use what it is given, and that is what more positions paying less and less has meant both times. A held
         * back error still does not tell which way a width will go: it favoured the wider network on every pile,
         * including the one where 128 wide lost twice. Ask the games.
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
 * The running sums of a [Network] for one board, as each side sees it, kept up to date as pieces come and go.
 *
 * A board that has one tells it of every piece placed and removed, which is every move made and taken back, and of
 * every position set up. Taking a piece away is adding it exactly reversed, in whole numbers, so a move taken back
 * leaves the sums as they were and nothing has to be remembered from before it.
 *
 * A king that crosses into another bucket is the exception: its side's sum has to be built again for the new set of
 * switches, and again when the move is taken back. With [refreshCache] it is not built from nothing. Each point of
 * view keeps, for every set of switches it has used, the sum it last had there and the pieces it had it for, and a
 * rebuild starts from that and adds and takes away only the pieces that have come and gone since, a handful as a rule
 * where the board has thirty two. The sums come out the same to the last bit, since they are added up in whole numbers
 * that wrap the same way in any order. Stockfish keeps the same cache, which its authors call Finny tables.
 */
class Accumulator(val network: Network, val refreshCache: Boolean = true) {

    val white = ShortArray(network.hidden)
    val black = ShortArray(network.hidden)

    // The refresh cache: by point of view, white first, and by key (see Network.key), the sum last
    // built for that
    // set of switches, and the pieces it was built for as a bitboard for each piece. Null until a
    // key is first used.
    private val keys = if (network.mirrors) network.kingBuckets * 2 else 1
    private val cachedSums = Array(2) { arrayOfNulls<ShortArray>(keys) }
    private val cachedPieces = Array(2) { arrayOfNulls<LongArray>(keys) }

    // What each point of view is using of the network, see Network.key, or STALE where its king
    // has moved somewhere that wants another set of switches and the sum is to be built again.
    private var whiteKey = 0
    private var blackKey = 0

    /** Whether either point of view's sum is waiting to be built again. See [freshen]. */
    val stale: Boolean
        get() = whiteKey == STALE || blackKey == STALE

    fun add(piece: Piece, square: Square) = update(piece, square, adding = true)

    fun remove(piece: Piece, square: Square) = update(piece, square, adding = false)

    /**
     * Tells both points of view of a piece coming or going. A point of view whose own king has just been put down
     * somewhere that wants another set of switches, or the board in a mirror, is not told: its whole sum is marked to
     * be built again from the board when it is next wanted, which also means a move taken back costs nothing to undo.
     * The other point of view treats the king like any other piece.
     */
    private fun update(piece: Piece, square: Square, adding: Boolean) {
        val weights = network.featureWeights
        val hidden = network.hidden

        if (adding && piece.type == PieceType.KING && network.mirrors) {
            val key = Network.key(piece.isWhite, square, network.kingBuckets)

            if (piece.isWhite && key != whiteKey) whiteKey = STALE
            if (!piece.isWhite && key != blackKey) blackKey = STALE
        }

        if (whiteKey != STALE) {
            val row = Network.feature(true, whiteKey, piece, square) * hidden
            if (adding) addRow(white, weights, row, hidden) else subtractRow(white, weights, row, hidden)
        }

        if (blackKey != STALE) {
            val row = Network.feature(false, blackKey, piece, square) * hidden
            if (adding) addRow(black, weights, row, hidden) else subtractRow(black, weights, row, hidden)
        }
    }

    private companion object {
        /**
         * How many of the rows' numbers one vector instruction handles, which is as many as the processor this is
         * running on will take: sixteen where vectors are 256 bits wide, so a 64-wide row is four instructions rather
         * than sixty four turns of a loop.
         */
        val LANES: VectorSpecies<Short> = ShortVector.SPECIES_PREFERRED

        /**
         * Adds the row beginning at [row] of [weights] into [sums], a vector at a time.
         *
         * A width that is not a whole number of vectors leaves a few at the end for the loop below, which is the same
         * arithmetic one at a time. Both wrap at sixteen bits the same way, so this answers exactly what the plain
         * loop answered and the search it feeds does not change.
         */
        /** A key that says the sum is to be built again before it is read. */
        const val STALE = -1

        /** Kinds of piece of both colours, as [Piece] numbers them. */
        const val PIECES = 12

        fun addRow(sums: ShortArray, weights: ShortArray, row: Int, hidden: Int) {
            val bound = LANES.loopBound(hidden)
            var i = 0

            while (i < bound) {
                ShortVector.fromArray(LANES, sums, i)
                    .add(ShortVector.fromArray(LANES, weights, row + i))
                    .intoArray(sums, i)
                i += LANES.length()
            }

            while (i < hidden) {
                sums[i] = (sums[i] + weights[row + i]).toShort()
                i++
            }
        }

        /** Takes the row beginning at [row] of [weights] back out of [sums]. See [addRow]. */
        fun subtractRow(sums: ShortArray, weights: ShortArray, row: Int, hidden: Int) {
            val bound = LANES.loopBound(hidden)
            var i = 0

            while (i < bound) {
                ShortVector.fromArray(LANES, sums, i)
                    .sub(ShortVector.fromArray(LANES, weights, row + i))
                    .intoArray(sums, i)
                i += LANES.length()
            }

            while (i < hidden) {
                sums[i] = (sums[i] - weights[row + i]).toShort()
                i++
            }
        }
    }

    /** Works the sums out from nothing for what stands on [board]. */
    /** Builds both sums again from [board], whatever they held. */
    fun refresh(board: Board) {
        whiteKey = STALE
        blackKey = STALE
        freshen(board)
    }

    /** Builds again from [board] whichever sums are marked stale, before they are read. See [update]. */
    fun freshen(board: Board) {
        if (whiteKey == STALE) rebuild(board, white = true)
        if (blackKey == STALE) rebuild(board, white = false)
    }

    private fun rebuild(board: Board, white: Boolean) {
        val sums = if (white) this.white else black
        val key = Network.key(white, if (white) board.whiteKingSquare else board.blackKingSquare, network.kingBuckets)

        if (refreshCache) refreshFromCache(board, white, key, sums) else buildFromNothing(board, white, key, sums)

        if (white) whiteKey = key else blackKey = key
    }

    /** Adds every piece on [board] to the biases, as the point of view [white] sees it through [key]. */
    private fun buildFromNothing(board: Board, white: Boolean, key: Int, sums: ShortArray) {
        val weights = network.featureWeights
        val hidden = network.hidden

        network.featureBiases.copyInto(sums)

        for (index in 0 ..< 64) {
            val square = Square(index)
            val piece = board.getPiece(square)

            if (piece != Piece.NONE) addRow(sums, weights, Network.feature(white, key, piece, square) * hidden, hidden)
        }
    }

    /**
     * Brings the cached sum for [key] from the pieces it was last built for to the pieces on [board], and copies it
     * into [sums]. A key used for the first time starts from the biases and an empty board, which is building from
     * nothing.
     */
    private fun refreshFromCache(board: Board, white: Boolean, key: Int, sums: ShortArray) {
        val side = if (white) 0 else 1
        val weights = network.featureWeights
        val hidden = network.hidden
        val cached = cachedSums[side][key] ?: network.featureBiases.copyOf().also { cachedSums[side][key] = it }
        val pieces = cachedPieces[side][key] ?: LongArray(PIECES).also { cachedPieces[side][key] = it }

        for (index in 0 ..< PIECES) {
            val now = pieceBoard(board, index).data
            val then = pieces[index]

            if (now == then) continue

            val piece = Piece(index)
            var added = now and then.inv()
            var removed = then and now.inv()

            while (added != 0L) {
                val square = Square(added.countTrailingZeroBits())
                addRow(cached, weights, Network.feature(white, key, piece, square) * hidden, hidden)
                added = added and (added - 1)
            }

            while (removed != 0L) {
                val square = Square(removed.countTrailingZeroBits())
                subtractRow(cached, weights, Network.feature(white, key, piece, square) * hidden, hidden)
                removed = removed and (removed - 1)
            }

            pieces[index] = now
        }

        cached.copyInto(sums)
    }

    /**
     * The squares of the piece whose index is [index], black's pawns first and white's king last, as [Piece] has it.
     */
    private fun pieceBoard(board: Board, index: Int): Bitboard =
        when (index) {
            0 -> board.blackPawns
            1 -> board.whitePawns
            2 -> board.blackKnights
            3 -> board.whiteKnights
            4 -> board.blackBishops
            5 -> board.whiteBishops
            6 -> board.blackRooks
            7 -> board.whiteRooks
            8 -> board.blackQueens
            9 -> board.whiteQueens
            10 -> board.blackKing
            else -> board.whiteKing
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

        return Score(
            network.evaluate(own, other, Network.outputBucket(board.occupied.countOneBits(), network.outputBuckets))
        )
    }
}

/**
 * Evaluators that ask [network]. The two evaluators of a board share one set of running sums, which the board is given
 * to keep up to date. See [Accumulator].
 */
fun Evaluators.Companion.of(network: Network, refreshCache: Boolean = true): Evaluators =
    Evaluators { position, own, _ ->
        val board = position as DefaultPosition

        val accumulator =
            board.accumulator?.takeIf { it.network === network && it.refreshCache == refreshCache }
                ?: Accumulator(network, refreshCache).also {
                    it.refresh(board)
                    board.accumulator = it
                }

        NetworkEvaluator(network, accumulator, board, ownWhite = own.color == Color.WHITE)
    }
