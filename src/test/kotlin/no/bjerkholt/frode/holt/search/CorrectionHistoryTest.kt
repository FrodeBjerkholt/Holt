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
package no.bjerkholt.frode.holt.search

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.ints.shouldBeInRange
import no.bjerkholt.frode.holt.core.Color
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.PawnKey

internal class CorrectionHistoryTest :
    FunSpec({
        val pawns = CorrectionKey.of(PawnKey(0x1234_5678_9ABC_DEF0L))
        val others = CorrectionKey.of(PawnKey(0x0FED_CBA9_8765_4321L))
        val full = CorrectionHistory.UNIT_WEIGHT

        test("pawns nothing is known about are not corrected") {
            CorrectionHistory().correction(Color.WHITE, pawns, full) shouldEqual 0
        }

        test("a search that finds more than the evaluation saw raises it, and one that finds less lowers it") {
            val corrections = CorrectionHistory()

            corrections.update(Color.WHITE, pawns, Depth(8), 40)
            corrections.correction(Color.WHITE, pawns, full) shouldBeGreaterThan 0

            corrections.update(Color.BLACK, others, Depth(8), -40)
            corrections.correction(Color.BLACK, others, full) shouldBeLessThan 0
        }

        test("a correction belongs to the pawns and the side to move it was learnt for") {
            val corrections = CorrectionHistory()
            corrections.update(Color.WHITE, pawns, Depth(8), 40)

            corrections.correction(Color.BLACK, pawns, full) shouldEqual 0
            corrections.correction(Color.WHITE, others, full) shouldEqual 0
        }

        test("a deeper search counts for more") {
            val shallow = CorrectionHistory().also { it.update(Color.WHITE, pawns, Depth(1), 40) }
            val deep = CorrectionHistory().also { it.update(Color.WHITE, pawns, Depth(8), 40) }

            deep.correction(Color.WHITE, pawns, full) shouldBeGreaterThan shallow.correction(Color.WHITE, pawns, full)
            CorrectionHistory.weightOf(Depth(30)) shouldEqual CorrectionHistory.weightOf(Depth(60))
        }

        test("the same difference again and again is what the correction comes to") {
            val corrections = CorrectionHistory()
            repeat(50) { corrections.update(Color.WHITE, pawns, Depth(6), 30) }

            corrections.correction(Color.WHITE, pawns, full) shouldBeInRange 28..30
        }

        test("no difference, however large or often, moves the evaluation past the limit") {
            val corrections = CorrectionHistory()
            repeat(50) { corrections.update(Color.WHITE, pawns, Depth(20), 30_000) }
            corrections.correction(Color.WHITE, pawns, full) shouldEqual CorrectionHistory.LIMIT

            repeat(50) { corrections.update(Color.WHITE, pawns, Depth(20), -30_000) }
            corrections.correction(Color.WHITE, pawns, full) shouldEqual -CorrectionHistory.LIMIT
        }

        test("clearing forgets") {
            val corrections = CorrectionHistory()
            corrections.update(Color.WHITE, pawns, Depth(8), 40)
            corrections.clear()

            corrections.correction(Color.WHITE, pawns, full) shouldEqual 0
        }
        test("read at the unit weight a table gives its average divided by the grain, rounded as it always was") {
            // The tables the search had before they were weighed are read at the unit, and their
            // search must stay what it was to the node, so the reading must round as the plain
            // division by the grain did, towards nought on both sides.
            for (difference in listOf(-517, -300, -41, -7, -1, 1, 7, 41, 300, 517)) {
                val corrections = CorrectionHistory().also { it.update(Color.WHITE, pawns, Depth(5), difference) }
                val weight = CorrectionHistory.weightOf(Depth(5))
                val average =
                    (difference * CorrectionHistory.GRAIN * weight / 256).coerceIn(
                        -CorrectionHistory.LIMIT * CorrectionHistory.GRAIN,
                        CorrectionHistory.LIMIT * CorrectionHistory.GRAIN,
                    )

                corrections.correction(Color.WHITE, pawns, full) shouldEqual average / CorrectionHistory.GRAIN
            }
        }

        test("a table read at a lesser weight moves the evaluation the less, and at nought not at all") {
            val corrections = CorrectionHistory()
            repeat(50) { corrections.update(Color.WHITE, pawns, Depth(6), 40) }

            corrections.correction(Color.WHITE, pawns, full / 2) shouldBeInRange 19..20
            corrections.correction(Color.WHITE, pawns, 0) shouldEqual 0
            corrections.correction(Color.WHITE, pawns, 2 * full) shouldBeInRange 78..80
        }

        test("the limit's whole range fits the table, which keeps its averages in shorts at the grain") {
            val limit = Tuning.all.first { it.name == "CorrectionLimit" }

            // A run that tried a limit past this would have every saturated average wrap to the
            // other sign, and measure a broken engine while believing it measured the limit.
            (limit.max * CorrectionHistory.GRAIN <= Short.MAX_VALUE) shouldEqual true
            (CorrectionHistory.LIMIT * CorrectionHistory.GRAIN <= Short.MAX_VALUE) shouldEqual true
        }
    })
