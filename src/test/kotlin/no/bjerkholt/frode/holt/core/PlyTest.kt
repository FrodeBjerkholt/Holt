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

/** A ply counts the way down from the root, and is kept from being taken for the depth that counts the other way. */
internal class PlyTest :
    FunSpec({
        test("the root is the ply nought, and a ply is moved by a number of plies") {
            Ply.ROOT shouldEqual Ply(0)
            Ply.ROOT.index shouldEqual 0
            (Ply(3) + 2) shouldEqual Ply(5)
            (Ply(3) - 2) shouldEqual Ply(1)
            (Ply(3) + 0) shouldEqual Ply(3)
        }

        test("two plies taken apart give the plies between them, negative where the first is the nearer the root") {
            (Ply(7) - Ply(4)) shouldEqual 3
            (Ply(4) - Ply(7)) shouldEqual -3
            (Ply(4) - Ply(4)) shouldEqual 0
        }

        test("plies compare by how far from the root they are") {
            (Ply(5) > Ply(4)) shouldEqual true
            (Ply(4) < Ply(5)) shouldEqual true
            (Ply(5) >= Ply(5)) shouldEqual true
            (Ply(5) <= Ply(4)) shouldEqual false
            Ply(2).compareTo(Ply(9)) shouldBeLessThan 0
            Ply(9).compareTo(Ply(2)) shouldBeGreaterThan 0
            Ply(9).compareTo(Ply(9)) shouldEqual 0
        }

        test("a ply writes itself as its number") { Ply(12).toString() shouldEqual "12" }
    })
