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

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.ints.shouldBeInRange
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.core.PieceValues

internal class TuningTest :
    FunSpec({
        val property = Tuning.PREFIX + "Test"

        afterTest { System.clearProperty(property) }

        test("every number's value lies in its range, and no two share a name") {
            Tuning.all.forEach { it.default shouldBeInRange it.min..it.max }
            Tuning.all.map { it.name }.toSet().size shouldEqual Tuning.all.size
            Tuning.all.size shouldBeGreaterThan 40
        }

        test("how many double extensions a line may have is a number a run may tune, one unless set") {
            val limit = Tuning.all.single { it.name == "DoubleLimit" }

            limit.default shouldEqual 1
            Search.DOUBLE_LIMIT shouldEqual 1
        }

        test("a number is what the command line sets it to, and what is written here otherwise") {
            Tuning.valueOf("Test", 3, 1, 9) shouldEqual 3

            System.setProperty(property, "7")
            Tuning.valueOf("Test", 3, 1, 9) shouldEqual 7
        }

        test("a value that is no number, or out of range, stops the engine rather than being passed over") {
            System.setProperty(property, "1O")
            shouldThrow<IllegalArgumentException> { Tuning.valueOf("Test", 3, 1, 9) }

            System.setProperty(property, "10")
            shouldThrow<IllegalArgumentException> { Tuning.valueOf("Test", 3, 1, 9) }

            System.setProperty(property, "0")
            shouldThrow<IllegalArgumentException> { Tuning.valueOf("Test", 3, 1, 9) }
        }

        test("the search, the histories and the clock run on the numbers as written") {
            Search.NULL_MOVE_REDUCTION shouldEqual Tuning.NULL_MOVE_REDUCTION
            Search.SINGULAR_MIN_DEPTH shouldEqual Tuning.SINGULAR_MIN_DEPTH
            HistoryHeuristic.BONUS_PER_PLY shouldEqual Tuning.HISTORY_BONUS_PER_PLY
            TimePolicy.SCORE_STABILITY_MARGIN shouldEqual Tuning.SCORE_STABILITY_MARGIN
            RootSearch.ASPIRATION_DELTA shouldEqual Tuning.ASPIRATION_DELTA
            CorrectionHistory.LIMIT shouldEqual Tuning.CORRECTION_LIMIT
        }

        test("the piece values the search hands down are the ones core keeps as its defaults") {
            for (type in listOf(PieceType.PAWN, PieceType.KNIGHT, PieceType.BISHOP, PieceType.ROOK, PieceType.QUEEN)) {
                Tuning.PIECE_VALUES[type] shouldEqual PieceValues.DEFAULT[type]
            }
            Search.PIECE_VALUES shouldEqual Tuning.PIECE_VALUES
        }

        test("the correction's curve is the square of the depth at the scale written, up to its cap") {
            CorrectionHistory.weightOf(Depth(3)) shouldEqual 16
            CorrectionHistory.weightOf(Depth(10)) shouldEqual 121
            CorrectionHistory.weightOf(Depth(30)) shouldEqual Tuning.CORRECTION_MAX_WEIGHT
        }

        test("a tunable prints as its name, the value in force and its range") {
            Tunable("NullMoveReduction", 2, 1, 5).toString() shouldEqual "NullMoveReduction 2 1 5"
            Tunable("NullMoveReduction", 2, 1, 5, value = 3).toString() shouldEqual "NullMoveReduction 3 1 5"
        }

        test("a tunable set on the command line keeps the value it is set to beside the one written here") {
            // `tune` printed the value written here whatever the command line said, so a driver
            // asking an engine started with a value was told the engine played with another.
            Tuning.read("Test", 3, 1, 9) shouldEqual Tunable("Test", 3, 1, 9, value = 3)

            System.setProperty(property, "7")
            Tuning.read("Test", 3, 1, 9) shouldEqual Tunable("Test", 3, 1, 9, value = 7)
        }
    })
