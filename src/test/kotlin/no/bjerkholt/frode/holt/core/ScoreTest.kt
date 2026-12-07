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
package no.bjerkholt.frode.holt.core

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.ints.shouldBeLessThan

/**
 * A score is a number of centipawns that can be negated, moved by centipawns and taken apart into the centipawns
 * between two of them, and the search leans on every one of those staying what it says.
 */
internal class ScoreTest :
    FunSpec({
        test("a score is negated, moved by centipawns and taken apart into the centipawns between two") {
            (-Score(30)) shouldEqual Score(-30)
            (Score(30) + 15) shouldEqual Score(45)
            (Score(30) - 15) shouldEqual Score(15)
            (Score(30) - Score(10)) shouldEqual 20
            (Score(-30) - Score(10)) shouldEqual -40
        }

        test("scores compare as the centipawns do, and none is above every other score") {
            (Score(1) > Score(0)) shouldEqual true
            (Score(-1) < Score(0)) shouldEqual true
            (Score(5) >= Score(5)) shouldEqual true
            (Score(5) <= Score(4)) shouldEqual false
            Score(3).compareTo(Score(7)) shouldBeLessThan 0
            Score(7).compareTo(Score(3)) shouldBeGreaterThan 0
            Score(7).compareTo(Score(7)) shouldEqual 0

            (Score.NONE < -Score.INFINITE) shouldEqual true
            (Score.INFINITE > Score.MATE) shouldEqual true
        }

        test("the larger and the smaller of two scores, and a score held to a floor or a ceiling") {
            (Score(3) max Score(9)) shouldEqual Score(9)
            (Score(3) min Score(9)) shouldEqual Score(3)
            (Score(-3) max Score(-9)) shouldEqual Score(-3)
            Score(3).coerceAtLeast(Score(10)) shouldEqual Score(10)
            Score(30).coerceAtLeast(Score(10)) shouldEqual Score(30)
            Score(30).coerceAtMost(Score(10)) shouldEqual Score(10)
            Score(3).coerceAtMost(Score(10)) shouldEqual Score(3)
            (-Score.INFINITE - 5).coerceAtLeast(-Score.INFINITE) shouldEqual -Score.INFINITE
        }

        test("the score halfway between two is rounded towards zero, as integer division is") {
            (Score(10) midway Score(20)) shouldEqual Score(15)
            (Score(10) midway Score(21)) shouldEqual Score(15)
            (Score(-10) midway Score(-21)) shouldEqual Score(-15)
            (Score(-3) midway Score(0)) shouldEqual Score(-1)
            (Score(-5) midway Score(2)) shouldEqual Score(-1)
        }

        test("a score is between two others only where it is above the one and below the other") {
            Score(5).isBetween(Score(4), Score(6)) shouldEqual true
            Score(5).isBetween(Score(5), Score(6)) shouldEqual false
            Score(5).isBetween(Score(4), Score(5)) shouldEqual false
            Score(5).isBetween(Score(6), Score(4)) shouldEqual false
        }

        test("the scores of a mate, of a tablebase win and of nothing in particular are told apart at their edges") {
            Score.MATE.isMate shouldEqual true
            Score.LONGEST_MATE.isMate shouldEqual true
            (Score.LONGEST_MATE - 1).isMate shouldEqual false
            (-Score.LONGEST_MATE).isMate shouldEqual true

            Score.TABLEBASE_WIN.isMate shouldEqual false
            Score.TABLEBASE_WIN.isDecisive shouldEqual true
            Score.LONGEST_MATE.isDecisive shouldEqual true
            Score.LONGEST_TABLEBASE_WIN.isDecisive shouldEqual true
            (Score.LONGEST_TABLEBASE_WIN - 1).isDecisive shouldEqual false
            Score(0).isDecisive shouldEqual false
            Score(900).isMate shouldEqual false
        }

        test("the constants stand in the order the search relies on") {
            (Score.INFINITE > Score.MATE) shouldEqual true
            (Score.MATE > Score.LONGEST_MATE) shouldEqual true
            (Score.LONGEST_MATE > Score.TABLEBASE_WIN) shouldEqual true
            (Score.TABLEBASE_WIN > Score.LONGEST_TABLEBASE_WIN) shouldEqual true
            (Score.LONGEST_TABLEBASE_WIN > Score.MAX_EVAL) shouldEqual true
            (Score.MAX_EVAL > Score.DRAW) shouldEqual true
            Score.DRAW shouldEqual Score(0)
            (Score.LONGEST_MATE - Score.LONGEST_TABLEBASE_WIN) shouldEqual MAX_PLY
        }

        test("a mate is counted in the plies to it, positive for the side giving it") {
            Score.MATE.matePlies shouldEqual 0
            (Score.MATE - 1).matePlies shouldEqual 1
            (Score.MATE - 6).matePlies shouldEqual 6
            (-Score.MATE + 3).matePlies shouldEqual -3
        }

        test("a score moved by plies is how a mate far from the root is written") {
            (-Score.MATE + Ply(4)) shouldEqual Score(-Score.MATE.cp + 4)
            (Score.MATE - Ply(4)) shouldEqual Score(Score.MATE.cp - 4)
            (Score.TABLEBASE_WIN - Ply(2)) shouldEqual Score.TABLEBASE_WIN - 2
        }

        test("an ordinary score goes into the table and comes back out untouched") {
            listOf(0, 1, -1, 250, -4000, Score.LONGEST_TABLEBASE_WIN.cp - 1).forEach { cp ->
                Score(cp).toTable(Ply(7)) shouldEqual Score(cp)
                Score(cp).fromTable(Ply(7)) shouldEqual Score(cp)
            }
        }

        test("a mate or a tablebase win is kept as a distance from the position and read back as one from the root") {
            listOf(Score.MATE - 1, Score.MATE - 30, Score.TABLEBASE_WIN, Score.LONGEST_TABLEBASE_WIN).forEach { score
                ->
                score.toTable(Ply(9)) shouldEqual score + 9
                (-score).toTable(Ply(9)) shouldEqual -score - 9
                score.toTable(Ply(9)).fromTable(Ply(9)) shouldEqual score
                (-score).toTable(Ply(9)).fromTable(Ply(9)) shouldEqual -score
            }
        }

        test("a score writes itself as its centipawns") {
            Score(-137).toString() shouldEqual "-137"
            Score(0).toString() shouldEqual "0"
        }

        test("an array of scores gives back what was put in, and nothing at all as the score of none") {
            val scores = ScoreArray(3)

            scores[0] shouldEqual Score(0)

            scores[0] = Score(250)
            scores[1] = Score.NONE
            scores[2] = -Score.INFINITE

            scores[0] shouldEqual Score(250)
            scores[1] shouldEqual Score.NONE
            scores[2] shouldEqual -Score.INFINITE
            scores.storage.toList() shouldEqual listOf(250, Int.MIN_VALUE, -32001)
        }
    })
