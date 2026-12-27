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
import io.kotest.matchers.equals.shouldEqual

internal class TimeLimitsTest :
    FunSpec({
        test("a search starting late has the time already gone taken from both limits") {
            TimeLimits(maxMillis = 1_000, softMillis = 400).late(100) shouldEqual
                TimeLimits(maxMillis = 900, softMillis = 300)
        }

        test("a limit that has run out leaves a millisecond, so that the search still answers") {
            TimeLimits(maxMillis = 1_000, softMillis = 400).late(5_000) shouldEqual
                TimeLimits(maxMillis = 1, softMillis = 1)
        }

        test("no limit stays none however late the search is") {
            TimeLimits.NONE.late(5_000) shouldEqual TimeLimits.NONE
            TimeLimits(maxMillis = 1_000).late(100) shouldEqual TimeLimits(maxMillis = 900)
        }

        test("a helper's clock keeps the most it may take and has no mark to aim at") {
            TimeLimits(maxMillis = 1_000, softMillis = 400).withoutSoftLimit() shouldEqual
                TimeLimits(maxMillis = 1_000)
        }
    })
