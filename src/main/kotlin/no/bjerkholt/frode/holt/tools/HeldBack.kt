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
import java.util.Locale
import kotlin.math.exp
import no.bjerkholt.frode.holt.eval.Network

/**
 * How far a [Network] is from the positions it was not taught: the number every network of the pile is judged by
 * beside its match, the error over the positions held back.
 *
 * What a network is taught, by bullet, is a number for a position that, put through the curve that turns a score into
 * an expected result, comes close to what happened: partly what the search said of the position, put through the same
 * curve, and partly how the game ended, half of each. Close is the square of the difference. The error here is that
 * square, the mean of it over the positions, worked out from the network as it is written, in the whole numbers the
 * engine adds up, so that what the rounding took from what was taught is in it.
 *
 * Holt taught its networks itself through the fifteenth generation, and this was its trainer's measure. Bullet has
 * taught every network since, and the trainer was taken out in November 2026; the measure stayed.
 */
object HeldBack {
    /** How much of what is wanted is how the game ended, the rest being what the search said. */
    const val RESULT_SHARE = 0.5f

    fun sigmoid(value: Float): Float = 1f / (1f + exp(-value))

    /**
     * The mean squared error of [network] over the positions of [set] from [from] up to [to], reading each position
     * from both kings as the engine does, and nought for no positions at all.
     */
    fun error(network: Network, set: TrainingSet, from: Int, to: Int, resultShare: Float = RESULT_SHARE): Double {
        val shape = network.shape
        val own = ShortArray(shape.hidden)
        val other = ShortArray(shape.hidden)
        val read = TrainingSet.Position()
        val ownSwitches = IntArray(TrainingSet.MAX_PIECES)
        val otherSwitches = IntArray(TrainingSet.MAX_PIECES)
        var error = 0.0

        for (position in from ..< to) {
            set.read(position, read)

            val count = read.perspectives(shape, ownSwitches, otherSwitches)

            network.featureBiases.copyInto(own)
            network.featureBiases.copyInto(other)

            for (p in 0 ..< count) {
                val ownRow = ownSwitches[p] * shape.hidden
                val otherRow = otherSwitches[p] * shape.hidden

                for (i in 0 ..< shape.hidden) {
                    own[i] = (own[i] + network.featureWeights[ownRow + i]).toShort()
                    other[i] = (other[i] + network.featureWeights[otherRow + i]).toShort()
                }
            }

            val bucket = shape.outputBucket(count)
            val said = sigmoid(network.evaluate(own, other, bucket) / Network.SCORE_SCALE.toFloat())
            val searched = sigmoid(read.score / Network.SCORE_SCALE.toFloat())
            val wanted = resultShare * (read.result / 2f) + (1 - resultShare) * searched

            error += (said - wanted) * (said - wanted)
        }

        return if (to > from) error / (to - from) else 0.0
    }
}

private const val USAGE = "RunHeldBack <positions[,more]> <network> [network...]"

/**
 * Prints the error of each network given over all the positions of the files given, as [USAGE] says: the positions as
 * [DataGen] writes them, several files with commas between them, and each network as the `EvalFile` option reads it. A
 * line for each network, the error first, so that a script can take it from the start of the line; the records of the
 * positions are written beside them the first time, as [TrainingSet] keeps them.
 */
fun runHeldBack(args: Array<String>) {
    Network.requireVectorApi()

    val line = CommandLine(args)

    if (line.tooFew(2, USAGE)) return

    val files = line.positional[0].split(',').map { File(it) }

    TrainingSet.read(files) { println(it) }
        .use { set ->
            println("%,d positions".format(Locale.ROOT, set.size))

            for (name in line.positional.drop(1)) {
                val network = Network.read(File(name))
                val started = System.nanoTime()
                val error = HeldBack.error(network, set, 0, set.size)

                println("%.6f  %s  (%.0f s)".format(Locale.ROOT, error, name, seconds(started)))
            }
        }
}
