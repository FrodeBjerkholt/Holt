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
import no.bjerkholt.frode.holt.search.Search

/** A depth counts the plies left to look ahead, and is kept from being taken for the ply that counts the other way. */
internal class DepthTest :
    FunSpec({
        test("a depth is moved by a number of plies, which is how a reduction and an extension are written") {
            Depth.ZERO shouldEqual Depth(0)
            (Depth(8) - 1) shouldEqual Depth(7)
            (Depth(8) + 1) shouldEqual Depth(9)
            (Depth(8) - 1 + 2) shouldEqual Depth(9)
            (Depth(1) - 3) shouldEqual Depth(-2)
            Depth(8).plies shouldEqual 8
        }

        test("two depths taken apart give the plies between them, negative where the first is the shallower") {
            (Depth(9) - Depth(4)) shouldEqual 5
            (Depth(4) - Depth(9)) shouldEqual -5
            (Depth(4) - Depth(4)) shouldEqual 0
        }

        test("depths compare by the plies they have left") {
            (Depth(5) > Depth(4)) shouldEqual true
            (Depth(4) < Depth(5)) shouldEqual true
            (Depth(5) >= Depth(5)) shouldEqual true
            (Depth(5) <= Depth(4)) shouldEqual false
            (Depth(0) <= Depth.ZERO) shouldEqual true
            (Depth(-1) <= Depth.ZERO) shouldEqual true
            Depth(2).compareTo(Depth(9)) shouldBeLessThan 0
            Depth(9).compareTo(Depth(2)) shouldBeGreaterThan 0
            Depth(9).compareTo(Depth(9)) shouldEqual 0
        }

        test("the deeper and the shallower of two depths, and a depth held to a floor or a ceiling") {
            (Depth(3) max Depth(9)) shouldEqual Depth(9)
            (Depth(3) min Depth(9)) shouldEqual Depth(3)
            Depth(3).coerceAtLeast(Depth(5)) shouldEqual Depth(5)
            Depth(7).coerceAtLeast(Depth(5)) shouldEqual Depth(7)
            Depth(7).coerceAtMost(Depth(5)) shouldEqual Depth(5)
            Depth(3).coerceAtMost(Depth(5)) shouldEqual Depth(3)
            Depth(MAX_PLY + 50).coerceAtMost(Search.MAX_DEPTH) shouldEqual Search.MAX_DEPTH
        }

        test("a depth writes itself as its plies") { Depth(12).toString() shouldEqual "12" }
    })
