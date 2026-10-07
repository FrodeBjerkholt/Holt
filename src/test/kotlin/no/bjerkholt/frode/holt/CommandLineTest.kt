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

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual

internal class CommandLineTest :
    FunSpec({
        val prefixes = listOf("net=", "vary=")
        val words = setOf("pesto")

        test("the positional arguments are what is neither a word nor a prefixed value, in the order given") {
            val line = CommandLine(arrayOf("net=a.nn", "out.txt", "pesto", "1000", "vary=0", "4"), prefixes, words)

            line.positional shouldEqual listOf("out.txt", "1000", "4")
        }

        test("a prefixed value is what follows the prefix in the first argument that has it") {
            val line = CommandLine(arrayOf("vary=5", "vary=7"), prefixes)

            line.value("vary=") shouldEqual "5"
            line.value("net=") shouldEqual null
        }

        test("a value read as a number is null where it is not one or is not there") {
            val line = CommandLine(arrayOf("vary=12", "net=a.nn"), prefixes)

            line.int("vary=") shouldEqual 12
            line.int("net=") shouldEqual null
            line.int("start=") shouldEqual null
        }

        test("a word is there if it was given, wherever among the arguments") {
            val line = CommandLine(arrayOf("a", "pesto", "b"), words = words)

            line.has("pesto") shouldEqual true
            line.has("written") shouldEqual false
        }

        test("with no words and no prefixes every argument is positional") {
            CommandLine(listOf("a", "net=b")).positional shouldEqual listOf("a", "net=b")
        }
    })
