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

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual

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
        }
    })
