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
 */
class Network(
    /** How many numbers the board is summed up in, for each of the two points of view. */
    val hidden: Int,
    /** A row of [hidden] for each of the 768 switches, one row after another. */
    val featureWeights: ShortArray,
    /** What the running sums start from. */
    val featureBiases: ShortArray,
    /** A weight for each of the side to move's squashed sums, then one for each of the other side's. */
    val outputWeights: ShortArray,
    val outputBias: Short,
) {
    init {
        require(featureWeights.size == FEATURES * hidden) { "feature weights: ${featureWeights.size}" }
        require(featureBiases.size == hidden) { "feature biases: ${featureBiases.size}" }
        require(outputWeights.size == 2 * hidden) { "output weights: ${outputWeights.size}" }
    }

    /**
     * The score in centipawns for the side whose sums are [own], with [other] the sums as its opponent sees the board.
     */
    fun evaluate(own: ShortArray, other: ShortArray): Int {
        val sum = if (narrow) narrowSum(own, other).toLong() else wideSum(own, 0) + wideSum(other, hidden)

        // The product of two clamped sums carries the feature scale twice, and the bias only once.
        return ((sum / FEATURE_SCALE + outputBias) * SCORE_SCALE / (FEATURE_SCALE * OUTPUT_SCALE)).toInt()
    }

    /**
     * Whether one side's squashed sums, weighed, are sure to fit thirty two bits whatever the position: a clamped sum
     * squared is at most [FEATURE_SCALE] squared, so it is a matter of how many there are and how large the weights.
     * The trainers keep the weights small enough for a network up to 256 wide. It is worth knowing because thirty two
     * bits is what [narrowSum] adds up in, a vector at a time, and sixty four has to be added up one by one.
     */
    private val narrow: Boolean =
        hidden.toLong() * FEATURE_SCALE * FEATURE_SCALE * (outputWeights.maxOfOrNull { abs(it.toInt()) } ?: 0) <=
            Int.MAX_VALUE

    /**
     * Both sides' squashed sums, weighed and added up, a vector at a time: a vector of sums is clamped as shorts, then
     * widened to two vectors of ints, since a clamped sum squared does not fit a short, and squared and weighed there
     * into running totals a lane each, which are added together at the end. A width that is not a whole number of
     * vectors leaves a few for the loop below. It is all whole numbers, so the order they are added in does not
     * matter, and this answers exactly what the plain loop answered: the search it feeds does not change.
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
    private fun narrowSum(own: ShortArray, other: ShortArray): Int {
        val bound = LANES.loopBound(hidden)
        val weights = outputWeights
        var totals = IntVector.zero(INT_LANES)
        var i = 0

        // Written out in full, the two sides and the two halves of each vector, since the part has
        // to be a constant for the widening to become an instruction.
        while (i < bound) {
            val ownClamped = ShortVector.fromArray(LANES, own, i).max(FLOOR).min(CEILING)
            val ownWeights = ShortVector.fromArray(LANES, weights, i)
            val ownLow = ownClamped.convertShape(VectorOperators.S2I, INT_LANES, 0).reinterpretAsInts()
            val ownHigh = ownClamped.convertShape(VectorOperators.S2I, INT_LANES, 1).reinterpretAsInts()
            val ownLowWeights = ownWeights.convertShape(VectorOperators.S2I, INT_LANES, 0).reinterpretAsInts()
            val ownHighWeights = ownWeights.convertShape(VectorOperators.S2I, INT_LANES, 1).reinterpretAsInts()

            val otherClamped = ShortVector.fromArray(LANES, other, i).max(FLOOR).min(CEILING)
            val otherWeights = ShortVector.fromArray(LANES, weights, hidden + i)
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

        var total = totals.reduceLanes(VectorOperators.ADD)

        while (i < hidden) {
            val value = minOf(maxOf(own[i].toInt(), 0), FEATURE_SCALE)
            val others = minOf(maxOf(other[i].toInt(), 0), FEATURE_SCALE)
            total += value * value * weights[i] + others * others * weights[hidden + i]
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

    /** Writes the network as [read] reads it. */
    fun write(stream: OutputStream) {
        val shorts = featureWeights.size + featureBiases.size + outputWeights.size + 1
        val padded = (shorts * 2 + ALIGNMENT - 1) / ALIGNMENT * ALIGNMENT
        val buffer = ByteBuffer.allocate(padded).order(ByteOrder.LITTLE_ENDIAN)

        featureWeights.forEach { buffer.putShort(it) }
        featureBiases.forEach { buffer.putShort(it) }
        outputWeights.forEach { buffer.putShort(it) }
        buffer.putShort(outputBias)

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
        private val WHITE_VIEW = IntArray(FEATURES) { offset -> feature(offset, white = true) }
        private val BLACK_VIEW = IntArray(FEATURES) { offset -> feature(offset, white = false) }

        private fun feature(offset: Int, white: Boolean): Int {
            val piece = Piece(offset shr 6)
            val square = offset and 63
            val own = piece.isWhite == white

            return (if (own) 0 else FEATURES / 2) + piece.type.index * 64 + (if (white) square else square xor 56)
        }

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
            val hidden = (shorts - 1) / (FEATURES + 3)
            val used = hidden * (FEATURES + 3) + 1

            require(hidden > 0 && bytes.size % ALIGNMENT == 0 && (shorts - used) * 2 < ALIGNMENT) {
                "not a (768 -> n)x2 -> 1 network: ${bytes.size} bytes"
            }

            val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()

            val featureWeights = ShortArray(FEATURES * hidden).also { buffer.get(it) }
            val featureBiases = ShortArray(hidden).also { buffer.get(it) }
            val outputWeights = ShortArray(2 * hidden).also { buffer.get(it) }

            return Network(hidden, featureWeights, featureBiases, outputWeights, buffer.get())
        }

        fun read(file: File): Network = file.inputStream().use { read(it) }

        /** The name of the network carried in the jar, beside the classes. */
        const val EMBEDDED_NAME = "gen8-256.nn"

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
         * for and kept: it is a couple of hundred kilobytes of whole numbers and every board wants the same one.
         *
         * It is 256 wide and was trained on 729.7 million positions of Holt's own play in eight generations: the first
         * played by the evaluation that was written down, each later one by the network taught from everything before
         * it. Both halves of that are worth having: at the same number of positions, games the network played make a
         * network 32 Elo stronger than games the written evaluation played, and keeping the older, weaker positions as
         * well rather than starting afresh is worth another 45. The generations add up, until the shape is full: at
         * 128 wide the fifth generation's network played 35 Elo above the one taught from the first 230.4 million
         * positions, and at 64 wide that pile played 41 above the same shape on the first 110.4 million, which played
         * 24 above 97.9 million, which played 136 above the first 37.9 million; the sixth generation, a third more
         * positions at 128 wide, was worth 4 Elo over 2,000 games, which is nothing a match can see, and the seventh,
         * a quarter more at 256 wide, 8 over 1,000, and the eighth, a fifth more, 10 over 1,000. The seventh was the
         * first played with a move drawn among those within thirty centipawns of the best rather than the best every
         * time, and it did no harm that shows. Three generations at the edge of what a match can see say the width is
         * full again; the data is there for the next one.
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
 */
class Accumulator(val network: Network) {

    val white = ShortArray(network.hidden)
    val black = ShortArray(network.hidden)

    fun add(piece: Piece, square: Square) {
        val weights = network.featureWeights
        val hidden = network.hidden

        addRow(white, weights, Network.whiteFeature(piece, square) * hidden, hidden)
        addRow(black, weights, Network.blackFeature(piece, square) * hidden, hidden)
    }

    fun remove(piece: Piece, square: Square) {
        val weights = network.featureWeights
        val hidden = network.hidden

        subtractRow(white, weights, Network.whiteFeature(piece, square) * hidden, hidden)
        subtractRow(black, weights, Network.blackFeature(piece, square) * hidden, hidden)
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
    fun refresh(board: Board) {
        network.featureBiases.copyInto(white)
        network.featureBiases.copyInto(black)

        for (index in 0 ..< 64) {
            val square = Square(index)
            val piece = board.getPiece(square)

            if (piece != Piece.NONE) add(piece, square)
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
class NetworkEvaluator(private val network: Network, private val own: ShortArray, private val other: ShortArray) :
    StaticEvaluator {

    override fun evaluate(): Int = network.evaluate(own, other)
}

/**
 * Evaluators that ask [network]. The two evaluators of a board share one set of running sums, which the board is given
 * to keep up to date. See [Accumulator].
 */
fun Evaluators.Companion.of(network: Network): Evaluators = Evaluators { position, own, _ ->
    val board = position as DefaultPosition

    val accumulator =
        board.accumulator?.takeIf { it.network === network }
            ?: Accumulator(network).also {
                it.refresh(board)
                board.accumulator = it
            }

    if (own.color == Color.WHITE) NetworkEvaluator(network, accumulator.white, accumulator.black)
    else NetworkEvaluator(network, accumulator.black, accumulator.white)
}
