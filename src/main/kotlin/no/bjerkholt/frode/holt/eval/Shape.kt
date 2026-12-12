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
package no.bjerkholt.frode.holt.eval

import no.bjerkholt.frode.holt.core.Square

/**
 * The shape of a [Network]: how many numbers the board is summed up in for each point of view, how many sets of
 * switches there are, one for each region a king may stand in and each stage of the game, and how many sets of output
 * weights, one for each band of piece counts.
 *
 * They go everywhere together. A network is built to them and a file of one begins with them, bullet teaches to them,
 * and every count of weights follows from them. So they are one thing here rather than four numbers handed round
 * beside each other, and what a shape may be is said once, below. One bucket of each is the first format, the plain
 * `(768 -> n)x2 -> 1` network as the bullet trainer writes it, which sees the board in no mirror; more of any is the
 * second. See [Network] for what the buckets buy.
 *
 * A class and not a value class, which holds one value: a shape is made a few times a run and read at a node, never
 * made at one.
 */
data class Shape(
    /** How many numbers the board is summed up in, for each of the two points of view. */
    val hidden: Int,
    /** How many sets of switches there are, one for each region the king may stand in. See [kingBucket]. */
    val kingBuckets: Int = 1,
    /** How many sets of output weights there are, one for each band of piece counts. See [outputBucket]. */
    val outputBuckets: Int = 1,
    /**
     * How many stages of the game the switches are kept apart for, each with its own sets of them, one for each king
     * bucket: one, or four. See [phase].
     */
    val phases: Int = 1,
) {

    init {
        require(hidden >= 1) { "hidden must be at least one: $hidden" }
        require(kingBuckets == 1 || kingBuckets == 4 || kingBuckets == 8) { "king buckets: $kingBuckets" }
        require(outputBuckets >= 1) { "output buckets: $outputBuckets" }
        require(phases == 1 || phases == 4) { "phases: $phases" }

        // Counted in longs, since a header may ask for more than an int counts: that count came
        // round below nought, passed the check on a file's length, and the arrays were asked for.
        val numbers =
            phases.toLong() * kingBuckets * Network.FEATURES * hidden +
                hidden +
                outputBuckets.toLong() * 2 * hidden +
                outputBuckets
        require(numbers <= Int.MAX_VALUE) { "more numbers than an array holds: $numbers" }
    }

    /**
     * Whether a point of view whose king stands on the e to h files sees the board in a mirror, which is what more
     * than one king bucket brings with it.
     */
    val mirrors: Boolean
        get() = kingBuckets > 1

    /**
     * Whether this is the second format, which a file of the network says of itself in a header. See [Network.write].
     */
    val bucketed: Boolean
        get() = kingBuckets > 1 || outputBuckets > 1 || phases > 1

    /**
     * How many sets of 768 switches there are: one for each king bucket, and that over again for each stage of the
     * game. A [ViewKey]'s bucket counts them, the stages one after another and the king buckets within each.
     */
    val switchSets: Int
        get() = phases * kingBuckets

    /** How many numbers the rows come to: [hidden] for each of the 768 switches, and that over again a set of them. */
    val featureWeightCount: Int
        get() = switchSets * Network.FEATURES * hidden

    /**
     * How many numbers the last step's weights come to: one for each of both sides' sums, and that over again an
     * output bucket.
     */
    val outputWeightCount: Int
        get() = outputBuckets * 2 * hidden

    /**
     * How many numbers the weights and the biases come to in all, which is what a file of the network holds besides
     * its header.
     */
    val shortCount: Int
        get() = featureWeightCount + hidden + outputWeightCount + outputBuckets

    /**
     * The king bucket for a king on [view], a square from its own point of view and already mirrored onto the a to d
     * files.
     */
    fun kingBucket(view: Int): Int =
        when (kingBuckets) {
            1 -> 0
            4 -> KING_BUCKETS_4[(view shr 3) * 4 + (view and 7)]
            else -> KING_BUCKETS_8[(view shr 3) * 4 + (view and 7)]
        }

    /**
     * What a point of view with its king on [kingSquare] uses of a network of this shape in stage [phase] of the game:
     * the set of switches and whether it sees the board in a mirror. The first format has one set and never mirrors,
     * so its key is always [ViewKey.PLAIN], whether or not there is a king: a board with none is summed up as the
     * biases, which a test asks for. With more sets than one, a king that is not on the board has no bucket, and is
     * refused rather than read past the table of them; a position is never without one, see FEN, so this is a word for
     * a caller's mistake.
     */
    fun key(white: Boolean, kingSquare: Square, phase: Int = 0): ViewKey {
        if (kingBuckets == 1) return if (phase == 0) ViewKey.PLAIN else ViewKey(phase, mirrored = false)

        require(kingSquare != Square.NONE) { "a point of view needs its king on the board" }

        val view = if (white) kingSquare.index else kingSquare.index xor 56
        val mirror = (view and 7) >= 4

        return ViewKey(phase * kingBuckets + kingBucket(if (mirror) view xor 7 else view), mirror)
    }

    /**
     * The stage of the game a position with [pieces] pieces on the board is in, kings and pawns counted: with four, up
     * to nine pieces, ten to fifteen, sixteen to twenty three, and twenty four or more, as Triumviratus 8.0 cuts them.
     * Both points of view are in the same stage, so that a capture that crosses from one into the next has both sums
     * built again, and no other move changes it: a promotion takes a pawn away for the piece it puts down.
     *
     * A piece means one thing in the middle game and another with little left, and the king buckets and the output
     * buckets already say so in part, where the king stands and how much an advantage is worth. Sets of switches of
     * their own for each stage say it in the sums themselves, for no more work at a node than a set for each king
     * bucket costs: a position still adds and takes away the rows of one set.
     */
    fun phase(pieces: Int): Int = if (phases == 1) 0 else PHASES_4[pieces.coerceIn(0, PHASES_4.size - 1)]

    /** The stage of the game the set of switches [key] stands for is kept for. See [phase]. */
    fun phaseOf(key: ViewKey): Int = key.bucket / kingBuckets

    /** The key [key] would be in stage [phase] of the game: the same king bucket and mirror in that stage's sets. */
    fun inPhase(key: ViewKey, phase: Int): ViewKey =
        ViewKey(phase * kingBuckets + key.bucket % kingBuckets, key.mirrored)

    /**
     * Which of the output buckets a position with [pieces] pieces on the board uses: the first for up to five pieces,
     * then one more for every four, as Calvin bands them.
     */
    fun outputBucket(pieces: Int): Int =
        if (outputBuckets == 1) 0 else ((pieces - 2) / 4).coerceIn(0, outputBuckets - 1)

    /**
     * The shape as the README writes it: `(768 -> 256)x2 -> 1`, or `(768x4 -> 256)x2 -> 1x8` with buckets, and
     * `(768x4x4p -> 1024)x2 -> 1x8` with four stages of the game as well.
     */
    override fun toString(): String =
        "(768" +
            (if (kingBuckets > 1) "x$kingBuckets" else "") +
            (if (phases > 1) "x${phases}p" else "") +
            " -> $hidden)x2 -> 1" +
            (if (outputBuckets > 1) "x$outputBuckets" else "")

    companion object {
        /**
         * The stage of the game for each count of pieces on the board, from none to thirty two, with four stages. See
         * [phase].
         */
        private val PHASES_4 =
            IntArray(33) { pieces -> if (pieces <= 9) 0 else if (pieces <= 15) 1 else if (pieces <= 23) 2 else 3 }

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
    }
}
