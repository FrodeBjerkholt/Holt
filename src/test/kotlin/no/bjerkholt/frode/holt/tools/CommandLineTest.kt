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
package no.bjerkholt.frode.holt.tools

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual
import java.io.ByteArrayOutputStream
import java.io.PrintStream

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

        test("a value read as a number is null where it is not there, and stops the command where it is not one") {
            val line = CommandLine(arrayOf("vary=12", "net=a.nn"), prefixes)

            line.int("vary=") shouldEqual 12
            line.int("start=") shouldEqual null
            shouldThrow<IllegalArgumentException> { line.int("net=") }.message shouldEqual "net= is not a number: a.nn"
        }

        test("a positional number is its default where it was not given, and stops the command where it is mistyped") {
            val line = CommandLine(arrayOf("out.txt", "1000", "4O", "0.25"))

            line.long(1, "positions", 5) shouldEqual 1000L
            line.float(3, "result share", 0.5f) shouldEqual 0.25f
            line.int(4, "seed", 7) shouldEqual 7
            shouldThrow<IllegalArgumentException> { line.int(2, "threads", 1) }.message shouldEqual
                "threads is not a number: 4O"
        }

        test("a word is there if it was given, wherever among the arguments") {
            val line = CommandLine(arrayOf("a", "pesto", "b"), words = words)

            line.has("pesto") shouldEqual true
            line.has("written") shouldEqual false
        }

        test("too few positional arguments print the usage and say so, and enough do neither") {
            val printed = ByteArrayOutputStream()
            val out = System.out

            System.setOut(PrintStream(printed, true, Charsets.UTF_8))
            try {
                CommandLine(arrayOf("in.txt"), prefixes).tooFew(2, "Tool <in> <out>") shouldEqual true
                CommandLine(arrayOf("in.txt", "net=a.nn", "out.txt"), prefixes)
                    .tooFew(2, "Tool <in> <out>") shouldEqual false
            } finally {
                System.setOut(out)
            }

            printed.toString(Charsets.UTF_8).trim() shouldEqual "usage: Tool <in> <out>"
        }

        test("with no words and no prefixes every argument is positional") {
            CommandLine(listOf("a", "net=b")).positional shouldEqual listOf("a", "net=b")
        }
    })
