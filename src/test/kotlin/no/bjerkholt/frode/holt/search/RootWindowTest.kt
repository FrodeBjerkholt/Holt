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
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.core.Score.Companion.INFINITE

internal class RootWindowTest :
    FunSpec({
        test("a window drawn round a score opens the delta either side of it") {
            val window = RootWindow.around(Score(40), delta = 25)

            window.alpha shouldEqual Score(15)
            window.beta shouldEqual Score(65)
        }

        test("bounds below nothing are read back as they were made, whichever of the two they are") {
            val below = RootWindow.around(Score(-300), delta = 25)
            val astride = RootWindow.around(Score(0), delta = 25)

            below.alpha shouldEqual Score(-325)
            below.beta shouldEqual Score(-275)
            astride.alpha shouldEqual Score(-25)
            astride.beta shouldEqual Score(25)
        }

        test("the whole window runs from the least score to the greatest") {
            RootWindow.WHOLE.alpha shouldEqual -INFINITE
            RootWindow.WHOLE.beta shouldEqual INFINITE
        }

        test("a score is held only strictly between the bounds") {
            val window = RootWindow.between(Score(15), Score(65))

            window.holds(Score(16)) shouldEqual true
            window.holds(Score(64)) shouldEqual true
            window.holds(Score(15)) shouldEqual false
            window.holds(Score(65)) shouldEqual false
        }

        test("a pass fails low at the lower bound and below it, and not above") {
            val window = RootWindow.between(Score(15), Score(65))

            window.failedLowAt(Score(15)) shouldEqual true
            window.failedLowAt(Score(-80)) shouldEqual true
            window.failedLowAt(Score(16)) shouldEqual false
            window.failedLowAt(Score(65)) shouldEqual false
        }

        test("after a fail low the window opens below the score and its upper bound comes halfway in") {
            val window = RootWindow.between(Score(15), Score(65)).loweredTo(Score(10), delta = 25)

            window.alpha shouldEqual Score(-15)
            window.beta shouldEqual Score(40)
        }

        test("after a fail high the window opens above the score and its lower bound stays") {
            val window = RootWindow.between(Score(15), Score(65)).raisedTo(Score(70), delta = 25)

            window.alpha shouldEqual Score(15)
            window.beta shouldEqual Score(95)
        }

        test("no bound leaves what a score can be") {
            val low = RootWindow.between(Score(-31990), Score(-31900)).loweredTo(Score(-31995), delta = 500)
            val high = RootWindow.between(Score(31900), Score(31990)).raisedTo(Score(31995), delta = 500)

            low.alpha shouldEqual -INFINITE
            high.beta shouldEqual INFINITE
        }

        test("only the window from the least score to the greatest is whole") {
            RootWindow.WHOLE.isWhole shouldEqual true
            RootWindow.between(-INFINITE, INFINITE).isWhole shouldEqual true
            RootWindow.between(-INFINITE - 5, INFINITE + 5).isWhole shouldEqual true
            RootWindow.between(-INFINITE, Score(31000)).isWhole shouldEqual false
            RootWindow.between(Score(-31000), INFINITE).isWhole shouldEqual false
        }
    })
