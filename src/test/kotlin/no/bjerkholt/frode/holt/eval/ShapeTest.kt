/*
* This file is part of Holt, a UCI chess engine written in Kotlin.
*
* Copyright (c) 2026-2026. Frode Bjerkholt <frode.bjerkholt@gmail.com>.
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
* along with this program. If not, see <https://www.gnu.org/licenses/>.
*/
package no.bjerkholt.frode.holt.eval

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.core.Square

internal class ShapeTest :
    FunSpec({
        test("a shape counts its weights, says which format it is and names itself as the README writes it") {
            val plain = Shape(16)

            plain.featureWeightCount shouldEqual 768 * 16
            plain.outputWeightCount shouldEqual 2 * 16
            plain.shortCount shouldEqual 768 * 16 + 16 + 2 * 16 + 1
            plain.bucketed shouldEqual false
            plain.mirrors shouldEqual false
            plain.toString() shouldEqual "(768 -> 16)x2 -> 1"

            val bucketed = Shape(8, kingBuckets = 4, outputBuckets = 8)

            bucketed.featureWeightCount shouldEqual 4 * 768 * 8
            bucketed.outputWeightCount shouldEqual 8 * 2 * 8
            bucketed.shortCount shouldEqual 4 * 768 * 8 + 8 + 8 * 2 * 8 + 8
            bucketed.bucketed shouldEqual true
            bucketed.mirrors shouldEqual true
            bucketed.toString() shouldEqual "(768x4 -> 8)x2 -> 1x8"

            // Output buckets alone make the second format too, though nothing is then mirrored.
            Shape(8, outputBuckets = 8).bucketed shouldEqual true
            Shape(8, outputBuckets = 8).mirrors shouldEqual false
        }

        test("a shape refuses a width or a count of buckets no network can have, naming it") {
            shouldThrow<IllegalArgumentException> { Shape(0) }.message shouldEqual "hidden must be at least one: 0"
            shouldThrow<IllegalArgumentException> { Shape(8, kingBuckets = 3) }.message shouldEqual "king buckets: 3"
            shouldThrow<IllegalArgumentException> { Shape(8, outputBuckets = 0) }.message shouldEqual
                "output buckets: 0"
            shouldThrow<IllegalArgumentException> { Shape(8, phases = 2) }.message shouldEqual "phases: 2"
        }

        test(
            "a point of view with no king on the board is refused where the king picks the set, and plain where not"
        ) {
            // A board without a king is summed up as the biases by a network of one set, which a
            // test of the sums asks for.
            Shape(8).key(View.WHITE, Square.NONE) shouldEqual ViewKey.PLAIN

            for (shape in listOf(Shape(8, kingBuckets = 4), Shape(8, kingBuckets = 8))) {
                shouldThrow<IllegalArgumentException> { shape.key(View.WHITE, Square.NONE) }.message shouldEqual
                    "a point of view needs its king on the board"
            }
        }

        test("a shape with stages of the game keeps a set of switches for every king bucket in every stage") {
            val staged = Shape(8, kingBuckets = 4, outputBuckets = 8, phases = 4)

            staged.switchSets shouldEqual 16
            staged.featureWeightCount shouldEqual 16 * 768 * 8
            staged.bucketed shouldEqual true
            staged.toString() shouldEqual "(768x4x4p -> 8)x2 -> 1x8"
            Shape(8, phases = 4).bucketed shouldEqual true
        }

        test("the stage of the game goes up at ten, sixteen and twenty four pieces, and there is one without stages") {
            val staged = Shape(8, kingBuckets = 4, phases = 4)

            listOf(2 to 0, 9 to 0, 10 to 1, 15 to 1, 16 to 2, 23 to 2, 24 to 3, 32 to 3).forEach { (pieces, phase) ->
                staged.phase(pieces) shouldEqual phase
            }
            (0..32).forEach { Shape(8, kingBuckets = 4).phase(it) shouldEqual 0 }
        }

        test("a key in a stage of the game is its king bucket counted on by that stage's sets, mirror and all") {
            val staged = Shape(8, kingBuckets = 4, phases = 4)

            staged.key(View.WHITE, Square.g1, phase = 2) shouldEqual ViewKey(bucket = 8, mirrored = true)
            staged.key(View.WHITE, Square.d4, phase = 3) shouldEqual ViewKey(bucket = 14, mirrored = false)
            staged.key(View.BLACK, Square.e8, phase = 1) shouldEqual ViewKey(bucket = 5, mirrored = true)
            staged.phaseOf(ViewKey(bucket = 14, mirrored = false)) shouldEqual 3
            staged.inPhase(ViewKey(bucket = 14, mirrored = true), 0) shouldEqual ViewKey(bucket = 2, mirrored = true)
            staged.inPhase(ViewKey(bucket = 1, mirrored = false), 3) shouldEqual ViewKey(bucket = 13, mirrored = false)

            // One king bucket and stages: no mirror, the stage is the set.
            Shape(8, phases = 4).key(View.WHITE, Square.g1, phase = 2) shouldEqual
                ViewKey(bucket = 2, mirrored = false)
            Shape(8, phases = 4).key(View.WHITE, Square.g1) shouldEqual ViewKey.PLAIN
        }
    })
