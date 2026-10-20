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
package no.bjerkholt.frode.holt.search

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.ints.shouldBeInRange
import no.bjerkholt.frode.holt.core.Color
import no.bjerkholt.frode.holt.core.Depth

internal class CorrectionHistoryTest :
    FunSpec({
        val pawns = 0x1234_5678_9ABC_DEF0L
        val others = 0x0FED_CBA9_8765_4321L

        test("pawns nothing is known about are not corrected") {
            CorrectionHistory().correction(Color.WHITE, pawns) shouldEqual 0
        }

        test("a search that finds more than the evaluation saw raises it, and one that finds less lowers it") {
            val corrections = CorrectionHistory()

            corrections.update(Color.WHITE, pawns, Depth(8), 40)
            corrections.correction(Color.WHITE, pawns) shouldBeGreaterThan 0

            corrections.update(Color.BLACK, others, Depth(8), -40)
            corrections.correction(Color.BLACK, others) shouldBeLessThan 0
        }

        test("a correction belongs to the pawns and the side to move it was learnt for") {
            val corrections = CorrectionHistory()
            corrections.update(Color.WHITE, pawns, Depth(8), 40)

            corrections.correction(Color.BLACK, pawns) shouldEqual 0
            corrections.correction(Color.WHITE, others) shouldEqual 0
        }

        test("a deeper search counts for more") {
            val shallow = CorrectionHistory().also { it.update(Color.WHITE, pawns, Depth(1), 40) }
            val deep = CorrectionHistory().also { it.update(Color.WHITE, pawns, Depth(8), 40) }

            deep.correction(Color.WHITE, pawns) shouldBeGreaterThan shallow.correction(Color.WHITE, pawns)
            CorrectionHistory.weightOf(Depth(30)) shouldEqual CorrectionHistory.weightOf(Depth(60))
        }

        test("the same difference again and again is what the correction comes to") {
            val corrections = CorrectionHistory()
            repeat(50) { corrections.update(Color.WHITE, pawns, Depth(6), 30) }

            corrections.correction(Color.WHITE, pawns) shouldBeInRange 28..30
        }

        test("no difference, however large or often, moves the evaluation past the limit") {
            val corrections = CorrectionHistory()
            repeat(50) { corrections.update(Color.WHITE, pawns, Depth(20), 30_000) }
            corrections.correction(Color.WHITE, pawns) shouldEqual CorrectionHistory.LIMIT

            repeat(50) { corrections.update(Color.WHITE, pawns, Depth(20), -30_000) }
            corrections.correction(Color.WHITE, pawns) shouldEqual -CorrectionHistory.LIMIT
        }

        test("clearing forgets") {
            val corrections = CorrectionHistory()
            corrections.update(Color.WHITE, pawns, Depth(8), 40)
            corrections.clear()

            corrections.correction(Color.WHITE, pawns) shouldEqual 0
        }
    })
