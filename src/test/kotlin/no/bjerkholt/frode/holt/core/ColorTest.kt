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

/** The sign of a colour is what turns a score between white's point of view and its own without asking which it is. */
internal class ColorTest :
    FunSpec({
        test("white is plus one and black is minus one") {
            Color.WHITE.sign shouldEqual 1
            Color.BLACK.sign shouldEqual -1
        }

        test("a score turned by the sign of a colour and turned again is the score it was") {
            listOf(Color.WHITE, Color.BLACK).forEach { color ->
                listOf(0, 1, -1, 250, -4000).forEach { score -> score * color.sign * color.sign shouldEqual score }
            }
        }

        test("a score turned by the sign of a colour is negated for black and left alone for white") {
            (250 * Color.WHITE.sign) shouldEqual 250
            (250 * Color.BLACK.sign) shouldEqual -250
        }

        test("the sign of a colour read from a boolean is the one of that colour") {
            Color(true).sign shouldEqual 1
            Color(false).sign shouldEqual -1
        }
    })
