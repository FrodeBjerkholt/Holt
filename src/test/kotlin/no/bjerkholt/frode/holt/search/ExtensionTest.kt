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
import no.bjerkholt.frode.holt.core.Depth

/** What the search makes of a move before playing it, and the cutoff that is not a number of plies at all. */
internal class ExtensionTest :
    FunSpec({
        test("a cutoff is never read as an extension, not even as the ply taken off a move") {
            Extension.MULTI_CUT.isMultiCut shouldEqual true

            listOf(Extension.NEGATIVE, Extension.NONE, Extension.SINGULAR, Extension.CHECK, Extension.DOUBLE).forEach {
                it.isMultiCut shouldEqual false
            }
        }

        test("each extension is the plies it adds to the depth the move was given") {
            (Depth(8) - 1 + Extension.NONE.plies) shouldEqual Depth(7)
            (Depth(8) - 1 + Extension.SINGULAR.plies) shouldEqual Depth(8)
            (Depth(8) - 1 + Extension.CHECK.plies) shouldEqual Depth(8)
            (Depth(8) - 1 + Extension.DOUBLE.plies) shouldEqual Depth(9)
            (Depth(8) - 1 + Extension.NEGATIVE.plies) shouldEqual Depth(6)
        }

        test("an extension writes itself as its plies, and the cutoff as what it is") {
            Extension.DOUBLE.toString() shouldEqual "2"
            Extension.NEGATIVE.toString() shouldEqual "-1"
            Extension.MULTI_CUT.toString() shouldEqual "multi-cut"
        }
    })
