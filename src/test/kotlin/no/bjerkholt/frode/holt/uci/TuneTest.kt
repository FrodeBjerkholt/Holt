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
package no.bjerkholt.frode.holt.uci

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.string.shouldMatch
import no.bjerkholt.frode.holt.search.Tuning

internal class TuneTest :
    FunSpec({
        test("tune lists every number the search runs on with its value and range, one a line") {
            val lines = TestEngine().send("tune").lines

            lines shouldHaveSize Tuning.all.size
            lines.forEach { it shouldMatch Regex("tune [A-Za-z0-9]+ -?\\d+ -?\\d+ -?\\d+") }
            lines.first() shouldEqual "tune ${Tuning.all.first()}"
        }
    })
