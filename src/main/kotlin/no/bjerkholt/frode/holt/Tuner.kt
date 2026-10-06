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
@file:JvmName("RunTuner")

package no.bjerkholt.frode.holt

import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow

/**
 * Fits the evaluation weights to how games actually finished.
 *
 * The idea is Peter Österlund's, and the sums are small. Take a great many positions, each labelled with the result of
 * the game it came from. Squash the evaluation of each into the nought to one a result is written in, and measure how
 * far it lands from what happened. Then move the weights until that distance stops shrinking. Nothing here knows
 * anything about chess: it only knows that an evaluation which calls a position winning ought to be looking at
 * positions that were won.
 *
 * Positions must be quiet ones, since a static evaluation of a board with a queen hanging says nothing about the game.
 * The published sets are filtered that way already.
 */
class Tuner(private val positions: Positions, private val bounds: Array<IntRange> = Weights.BOUNDS) {

    /**
     * How far the evaluation lands from the results, as a mean square.
     *
     * [scale] is what turns centipawns into a probability. It is fitted first and then left alone, since changing it
     * afterwards would move the error without any weight having improved.
     */
    fun error(weights: Weights, scale: Double): Double {
        // White's, because a result is written from white's. An evaluator built for a colour
        // already answers for that colour, so there is nothing to turn round afterwards.
        val board = positions.board
        val evaluator = DefaultEvaluator(board, board.whiteSide, board.blackSide, weights)
        var total = 0.0

        positions.forEach { _, result ->
            val score = evaluator.evaluate().cp
            val difference = result - sigmoid(score, scale)

            total += difference * difference
        }

        return total / positions.size
    }

    /** The [scale] at which the starting weights land closest to the results, found by halving the interval. */
    fun fitScale(weights: Weights, from: Double = 0.2, to: Double = 3.0, steps: Int = 12): Double {
        var low = from
        var high = to

        repeat(steps) {
            val left = low + (high - low) / 3
            val right = high - (high - low) / 3

            if (error(weights, left) < error(weights, right)) high = right else low = left
        }

        return (low + high) / 2
    }

    /**
     * Moves one weight at a time, as far as it will go in whichever direction helps, until none of them will.
     *
     * Local search rather than a gradient, because the evaluation is not differentiable in these: a danger divisor and
     * a threshold on the number of attackers have no slope to follow. It is slower and it can only find the bottom of
     * the valley it starts in, which is why the weights it starts from are ones already chosen to be roughly right.
     *
     * A move has to be worth [MINIMUM_IMPROVEMENT] to be taken. Without that the search chases the last digit of a
     * double: a cap that almost never binds still shifts the error by a billionth every time it is nudged, and the
     * weight walks the whole of its range one point at a time for nothing at all.
     */
    fun tune(start: Weights, scale: Double, onImprovement: (Int, Int, Double) -> Unit = { _, _, _ -> }): Weights {
        val weights = start.copy()
        var best = error(weights, scale)
        var improved = true

        while (improved) {
            improved = false

            for (index in 0 ..< weights.size) {
                val bound = bounds[index]

                for (step in intArrayOf(1, -1)) {
                    // Kept going in whichever direction helps rather than stopping at one step: a
                    // weight wanting to be twice what it is should not need a sweep per point.
                    while (true) {
                        val was = weights[index]
                        val next = was + step

                        if (next !in bound) break

                        weights[index] = next
                        val error = error(weights, scale)

                        if (error > best - MINIMUM_IMPROVEMENT) {
                            weights[index] = was
                            break
                        }

                        best = error
                        improved = true
                        onImprovement(index, next, error)
                    }
                }
            }
        }

        return weights
    }

    private fun sigmoid(score: Int, scale: Double): Double = 1.0 / (1.0 + 10.0.pow(-scale * score / 400.0))

    companion object {
        /** Small against an error of about six hundredths, and far larger than what a double rounds away. */
        const val MINIMUM_IMPROVEMENT = 1.0e-7
    }
}

/**
 * Positions to fit against, and what the fit is to aim at for each: how the game it came from finished, or the
 * expected score a stronger engine gave it. See [read].
 *
 * Held as the text they were read as rather than as boards, since a board carries a thousand plies of history and
 * calculations with it and there is no room for a hundred thousand of those. One board is loaded over and over
 * instead, which costs a little on every pass and nothing in memory.
 */
class Positions(private val records: List<String>, private val results: DoubleArray) {

    private val position = DefaultPosition()

    /**
     * The one board every position is loaded onto.
     *
     * Named so that anything wanting to be built around a board can be built once, before the walk starts, rather than
     * remade for each of three hundred thousand positions that are all going to arrive here anyway.
     */
    val board: DefaultPosition
        get() = position

    val size: Int
        get() = records.size

    inline fun forEach(action: (DefaultPosition, Double) -> Unit) {
        for (index in 0 ..< size) action(load(index), resultAt(index))
    }

    fun load(index: Int): DefaultPosition {
        position.load(FEN(records[index]))

        return position
    }

    fun resultAt(index: Int): Double = results[index]

    companion object {
        /** What the result opcode says, as the nought, half or one a fit is measured against. */
        const val RESULT = "c9"

        /**
         * The expected score a stronger engine gives the position, nought to one from white's side, which a fit can
         * aim at in place of the result: the same answer to the same question, from something that has seen far more
         * of the game than one result can carry. A comment opcode, as the result is, since the standard has none for
         * it. `ce` holds a centipawn evaluation, and a centipawn means something different to every engine.
         */
        const val EXPECTED = "c8"

        private val RESULTS = mapOf("1-0" to 1.0, "0-1" to 0.0, "1/2-1/2" to 0.5)

        /**
         * Reads a labelled set, one record to a line, keeping the [offset]th line of every [every] so that a sample
         * can be taken without reading only the openings, and so that two sets can be taken that share no position.
         * What each position is read with is what its [target] opcode says, [RESULT] unless asked otherwise, and a
         * record without it is left out.
         */
        fun read(text: String, every: Int = 1, offset: Int = 0, target: String = RESULT): Positions {
            val records = mutableListOf<String>()
            val results = mutableListOf<Double>()
            var seen = 0

            text.lineSequence().forEach { line ->
                val trimmed = line.trim()

                if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach

                val epd = EPD(trimmed)
                val result = targetOf(epd, target) ?: return@forEach

                if (seen++ % every != offset) return@forEach

                records.add(epd.fen.string)
                results.add(result)
            }

            return Positions(records, results.toDoubleArray())
        }

        /** What [epd] says a fit should aim at under [target], or null where it says nothing usable. */
        private fun targetOf(epd: EPD, target: String): Double? =
            if (target == RESULT) RESULTS[epd.operand(RESULT)]
            else epd.operand(target)?.toDoubleOrNull()?.takeIf { it in 0.0..1.0 }
    }
}

/**
 * Fits the weights and prints them.
 *
 * The first argument is the labelled set to read, the second how many of its lines to keep one of, and the third where
 * to start from: `hand` for the numbers chosen by hand, which is a fit of everything from scratch, or `default` for
 * the numbers the engine already plays with.
 *
 * Starting from `default` is what to use when a term has just been added. Everything else is already at the bottom of
 * its valley, so the walk moves the new weights and leaves the rest, and the difference in playing strength afterwards
 * is the new term's rather than a whole refit's.
 *
 * Two words may follow those. `hold=NAME,NAME` leaves the named weights exactly where they start. `evals` fits against
 * the expected scores a stronger engine gave the positions, held in the [Positions.EXPECTED] opcode, rather than
 * against how the games finished: a result is one noisy sample of what a position was worth, and a strong engine's
 * expected score is its estimate of the same thing, so the same weights fitted to it settle in fewer positions and
 * with less to argue about. How well the fitted weights still predict the results is printed alongside, since the
 * results are what they are for in the end.
 */
fun main(args: Array<String>) {
    val path = args.getOrNull(0) ?: "quiet-labeled.epd"
    val every = args.getOrNull(1)?.toIntOrNull() ?: 2
    val from = if (args.getOrNull(2) == "default") Weights.DEFAULT else Weights.HAND_SET
    val target = if (args.contains(EVALS)) Positions.EXPECTED else Positions.RESULT

    // Weights to leave exactly where they start, named as in Weights.NAMES and separated by commas.
    // Fitting a term with part of it held at nothing is how one half of it is told from the other,
    // and holding a weight is done by giving it nowhere to go rather than by special casing it.
    val held =
        (args.firstOrNull { it.startsWith(HOLD) }?.removePrefix(HOLD)?.split(",") ?: listOf())
            .map { name -> Weights.NAMES.indexOf(name.trim()) }
            .filter { it >= 0 }

    val bounds = Weights.BOUNDS.copyOf().also { held.forEach { index -> it[index] = from[index]..from[index] } }

    if (held.isNotEmpty()) println("holding ${held.joinToString(", ") { "${Weights.NAMES[it]}=${from[it]}" }}")

    println("reading $path, fitting to ${if (target == Positions.RESULT) "the results" else "the expected scores"}")

    val text = File(path).readText()

    // Half the positions to fit against and the other half to check the fit on. Weights better only
    // on the ones they were fitted to have learned the sample rather than the game.
    val tuning = Positions.read(text, every, 0, target)
    val holdout = Positions.read(text, every, 1, target)

    val tuner = Tuner(tuning, bounds)
    val checker = Tuner(holdout, bounds)
    val start = Weights(from.copyOf())

    println("${tuning.size} positions to tune on, ${holdout.size} held back")

    val scale = tuner.fitScale(start)
    val before = tuner.error(start, scale)
    val beforeHeld = checker.error(start, scale)

    println(
        "scale ${"%.4f".format(Locale.ROOT, scale)}, error before ${"%.6f".format(Locale.ROOT, before)} " +
            "(held back ${"%.6f".format(Locale.ROOT, beforeHeld)})"
    )

    val started = System.nanoTime()
    val tuned =
        tuner.tune(start, scale) { index, value, error ->
            println("  ${Weights.NAMES[index]} -> $value  error ${"%.6f".format(Locale.ROOT, error)}")
        }
    val after = tuner.error(tuned, scale)
    val afterHeld = checker.error(tuned, scale)

    println()
    println(
        "error after ${"%.6f".format(Locale.ROOT, after)}, " +
            "down ${"%.2f".format(Locale.ROOT, 100.0 * (before - after) / before)}%, " +
            "${(System.nanoTime() - started) / 1_000_000_000} s"
    )
    println(
        "held back  ${"%.6f".format(Locale.ROOT, afterHeld)}, " +
            "down ${"%.2f".format(Locale.ROOT, 100.0 * (beforeHeld - afterHeld) / beforeHeld)}%"
    )

    if (target != Positions.RESULT) {
        // What the fit did to how well the weights predict the results themselves. Measured at the
        // scale that suits the starting weights, so that the two numbers differ in the weights
        // alone.
        val results = Positions.read(text, every, 1)
        val judge = Tuner(results, bounds)
        val resultScale = judge.fitScale(start)

        println(
            "against the results themselves ${"%.6f".format(Locale.ROOT, judge.error(start, resultScale))} before, " +
                "${"%.6f".format(Locale.ROOT, judge.error(tuned, resultScale))} after"
        )
    }

    println()
    println(tuned.asSource())
    println()
    println("intArrayOf(${(0 ..< tuned.size).joinToString(", ") { tuned[it].toString() }})")

    val moved = (0 ..< tuned.size).filter { abs(tuned[it] - start[it]) > 0 }

    println()
    println("moved: ${moved.joinToString(", ") { "${Weights.NAMES[it]} ${start[it]}->${tuned[it]}" }}")
}

private const val HOLD = "hold="

private const val EVALS = "evals"
