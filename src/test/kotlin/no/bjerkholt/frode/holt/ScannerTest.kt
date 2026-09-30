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
package no.bjerkholt.frode.holt

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual

/** The scanner is what the FEN reader walks a record with, one blank-separated word at a time. */
internal class ScannerTest :
    FunSpec({
        test("the words come out one at a time, however much blank lies between them") {
            val scanner = Scanner("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w  KQkq\t-")

            scanner.next() shouldEqual "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR"
            scanner.next() shouldEqual "w"
            scanner.next() shouldEqual "KQkq"
            scanner.hasNext() shouldEqual true
            scanner.next() shouldEqual "-"
            scanner.hasNext() shouldEqual false
        }

        test("a number is told from a word before it is taken") {
            val scanner = Scanner("- 12 x")

            scanner.hasNextInt() shouldEqual false
            scanner.next() shouldEqual "-"
            scanner.hasNextInt() shouldEqual true
            scanner.nextInt() shouldEqual 12
            scanner.hasNextInt() shouldEqual false
            scanner.next() shouldEqual "x"
            scanner.hasNextInt() shouldEqual false
        }

        test("reading past the end is an error rather than a blank") {
            val scanner = Scanner("only")

            scanner.next() shouldEqual "only"

            shouldThrow<IndexOutOfBoundsException> { scanner.next() }
        }

        test("a word that is not a number cannot be read as one") {
            shouldThrow<NumberFormatException> { Scanner("KQkq").nextInt() }
        }
    })
