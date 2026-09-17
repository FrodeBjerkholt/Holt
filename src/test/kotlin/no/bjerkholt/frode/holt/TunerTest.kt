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

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThanOrEqualTo
import io.kotest.matchers.doubles.shouldBeGreaterThanOrEqual
import io.kotest.matchers.doubles.shouldBeLessThan
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.string.shouldContain

// A handful of labelled records in the shape the published sets are written in.
private val LABELLED =
    """
    rnb1kbnr/pp1pppp1/7p/2q5/5P2/N1P1P3/P2P2PP/R1BQKBNR w KQkq - c9 "1/2-1/2";
    r1q1kb1r/6pp/b1p1pn2/2P1Np2/QP6/4P3/P2N2PP/R1BR2K1 b kq - c9 "1/2-1/2";
    8/8/1p1k4/1P6/8/3p3P/1r4P1/5K2 w - - c9 "0-1";
    r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - c9 "1-0";
    4k3/8/8/8/8/8/4P3/4K3 w - - c9 "1-0";
    4k3/4p3/8/8/8/8/8/4K3 b - - c9 "0-1";
    """
        .trimIndent()

/** Three of the same, two of them with the expected score a stronger engine gave the position as well. */
private val EVALUATED =
    """
    4k3/8/8/8/8/8/4P3/4K3 w - - c9 "1-0"; ce 120; c8 "0.7312";
    4k3/4p3/8/8/8/8/8/4K3 b - - c9 "0-1"; c8 "0.25";
    8/8/1p1k4/1P6/8/3p3P/1r4P1/5K2 w - - c9 "0-1";
    """
        .trimIndent()

internal class WeightsTest :
    FunSpec({
        test("every weight has a name and a range it may move in") {
            Weights.NAMES.size shouldEqual Weights.DEFAULT.size
            Weights.BOUNDS.size shouldEqual Weights.DEFAULT.size
            Weights.HAND_SET.size shouldEqual Weights.DEFAULT.size
        }

        test("what the engine plays with is inside the ranges a fit is allowed to use") {
            Weights.DEFAULT.forEachIndexed { index, value -> (value in Weights.BOUNDS[index]) shouldEqual true }
        }

        test("a set can be read, written and copied without touching the one it came from") {
            val weights = Weights()
            val copy = weights.copy()

            copy[Weights.ROOK_MIDDLEGAME] = 17

            copy[Weights.ROOK_MIDDLEGAME] shouldEqual 17
            weights[Weights.ROOK_MIDDLEGAME] shouldEqual Weights.DEFAULT[Weights.ROOK_MIDDLEGAME]
        }

        test("a set writes itself as the source it came from") {
            Weights().asSource() shouldContain "ROOK_MIDDLEGAME = ${Weights.DEFAULT[Weights.ROOK_MIDDLEGAME]}"
        }

        test("a weight the evaluation is given is a weight it uses") {
            // Nothing else in the suite would notice an index wired to the wrong name, and a tuner
            // would then spend an afternoon fitting a number that does nothing.
            val position = DefaultPosition()
            position.load(FEN("4k3/8/8/4N3/8/8/PPP5/1K6 w - -"))

            val quiet = Weights()
            quiet[Weights.KNIGHT_MIDDLEGAME] = 0
            quiet[Weights.KNIGHT_ENDGAME] = 0

            val loud = Weights()
            loud[Weights.KNIGHT_MIDDLEGAME] = 20
            loud[Weights.KNIGHT_ENDGAME] = 20

            val own = position.ownSide
            val enemy = position.enemySide

            DefaultEvaluator(position, own, enemy, loud).evaluate() shouldBeGreaterThan
                DefaultEvaluator(position, own, enemy, quiet).evaluate()
        }
    })

internal class PositionsTest :
    FunSpec({
        test("a record is read with the result its game finished in") {
            val positions = Positions.read(LABELLED)

            positions.size shouldEqual 6
            positions.resultAt(0) shouldEqual 0.5
            positions.resultAt(2) shouldEqual 0.0
            positions.resultAt(3) shouldEqual 1.0
        }

        test("a record without a result is not something to fit against") {
            val positions = Positions.read("4k3/8/8/8/8/8/4P3/4K3 w - - bm e2e4; id \"no result\";")

            positions.size shouldEqual 0
        }

        test("a record can be read against the expected score a stronger engine gave it instead of the result") {
            val positions = Positions.read(EVALUATED, target = Positions.EXPECTED)

            positions.size shouldEqual 2
            positions.resultAt(0) shouldEqual 0.7312
            positions.resultAt(1) shouldEqual 0.25
        }

        test("a record without an expected score is left out of a fit against them, and its result still read") {
            Positions.read(EVALUATED).size shouldEqual 3
        }

        test("two halves of a set share no position between them") {
            val tuning = Positions.read(LABELLED, every = 2, offset = 0)
            val holdout = Positions.read(LABELLED, every = 2, offset = 1)

            tuning.size shouldEqual 3
            holdout.size shouldEqual 3
            (tuning.load(0).toFEN() == holdout.load(0).toFEN()) shouldEqual false
            (tuning.load(1).toFEN() == holdout.load(1).toFEN()) shouldEqual false
        }

        test("the board handed back is the record asked for, however many times it is asked") {
            val positions = Positions.read(LABELLED)

            val first = positions.load(0).toFEN()
            positions.load(3)
            positions.load(5)

            positions.load(0).toFEN() shouldEqual first
        }
    })

internal class TunerTest :
    FunSpec({
        val positions = Positions.read(LABELLED)
        val tuner = Tuner(positions)

        test("the error is a mean square, so it sits between nought and one") {
            val error = tuner.error(Weights(), 1.0)

            error shouldBeGreaterThanOrEqual 0.0
            error shouldBeLessThan 1.0
        }

        test("the same weights give the same error twice") {
            tuner.error(Weights(), 1.0) shouldEqual tuner.error(Weights(), 1.0)
        }

        test("a scale is fitted inside the range it was given") {
            val scale = tuner.fitScale(Weights(), from = 0.2, to = 3.0)

            (scale > 0.2) shouldEqual true
            (scale < 3.0) shouldEqual true
        }

        test("fitting moves the evaluation closer to the results, never further") {
            val start = Weights(Weights.HAND_SET.copyOf())
            val scale = tuner.fitScale(start)

            val tuned = tuner.tune(start, scale)

            tuner.error(tuned, scale) shouldBeLessThanOrEqualTo tuner.error(start, scale)
        }

        test("fitting leaves every weight inside the range it was allowed") {
            val start = Weights(Weights.HAND_SET.copyOf())
            val tuned = tuner.tune(start, tuner.fitScale(start))

            (0 ..< tuned.size).forEach { (tuned[it] in Weights.BOUNDS[it]) shouldEqual true }
        }

        test("a set it is not allowed to move comes back as it went in") {
            val fixed = Array(Weights.DEFAULT.size) { Weights.DEFAULT[it]..Weights.DEFAULT[it] }
            val start = Weights()

            val tuned = Tuner(positions, fixed).tune(start, 1.0)

            (0 ..< tuned.size).forEach { tuned[it] shouldEqual start[it] }
        }
    })
