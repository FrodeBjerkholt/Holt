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
import io.kotest.matchers.string.shouldContain
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.lang.reflect.InvocationTargetException

/**
 * A suite run that is given a word it does not know stops, since a mistyped switch word would otherwise be taken for a
 * positional argument past the last one and passed over, and the run would measure the search as it is.
 */
internal class RunSuiteTest :
    FunSpec({
        test("a word the runner does not know stops the run and is named") {
            // Called through its class: every command's main shares the package, and a call by
            // name here reaches whichever the compiler resolves it to rather than this one.
            val main = Class.forName("no.bjerkholt.frode.holt.RunSuite").getMethod("main", Array<String>::class.java)
            val arguments = arrayOf("no-such-suite.epd", "1000", "1", "1", "depth=2", "nomultcut")

            val thrown =
                shouldThrow<InvocationTargetException> { main.invoke(null, arguments) }.cause
                    as IllegalArgumentException

            thrown.message shouldContain "nomultcut"
            File("no-such-suite.epd").exists() shouldEqual false
        }

        fun run(vararg arguments: String): String {
            val main = Class.forName("no.bjerkholt.frode.holt.RunSuite").getMethod("main", Array<String>::class.java)
            val printed = ByteArrayOutputStream()
            val out = System.out

            System.setOut(PrintStream(printed, true, Charsets.UTF_8))
            try {
                main.invoke(null, arrayOf(*arguments))
            } finally {
                System.setOut(out)
            }

            return printed.toString(Charsets.UTF_8)
        }

        test("a depth given alone lifts the node budget, and one given with a node count keeps it") {
            // One quiet position, so that the run to a depth is over in a moment and reaches it.
            val suite = File.createTempFile("one-position", ".epd").apply { deleteOnExit() }
            suite.writeText("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - bm e5; id \"one\";\n")

            // The hash size and the thread count can only follow a node count, so a run to a depth
            // alone takes their defaults.
            val byDepth = run(suite.path, "depth=4")
            byDepth.lines().first() shouldContain "records, depth 4, 4 thread(s), "

            val held = run(suite.path, "${Suite.DEFAULT_NODES}", "64", "1", "depth=4")
            held.lines().first() shouldContain
                "${Suite.DEFAULT_NODES} nodes a position a thread, depth 4, 1 thread(s), "
        }

        test("a depth, a node count or a hash size the run cannot use is refused, saying so") {
            val main = Class.forName("no.bjerkholt.frode.holt.RunSuite").getMethod("main", Array<String>::class.java)

            fun refused(vararg arguments: String): String =
                (shouldThrow<InvocationTargetException> { main.invoke(null, arrayOf(*arguments)) }.cause
                        as IllegalArgumentException)
                    .message!!

            refused("src/test/resources/eret.epd", "depth=0") shouldContain "depth must be from 1 to"
            refused("src/test/resources/eret.epd", "0") shouldContain "nodes must be at least one"
            refused("src/test/resources/eret.epd", "1000", "0") shouldContain "hash must be at least one"
        }

        test("help lists every word with what it does, and runs nothing") {
            val main = Class.forName("no.bjerkholt.frode.holt.RunSuite").getMethod("main", Array<String>::class.java)
            val printed = ByteArrayOutputStream()
            val out = System.out

            System.setOut(PrintStream(printed, true, Charsets.UTF_8))
            try {
                main.invoke(null, arrayOf("help"))
            } finally {
                System.setOut(out)
            }

            val usage = printed.toString(Charsets.UTF_8)

            listOf(
                    "depth=N",
                    "net=FILE",
                    "wide",
                    "nonegext",
                    "noprobcut",
                    "nopruning",
                    "nofinny",
                    "noevalcache",
                    "noonemove",
                    "nofhreduce",
                    "norootnodes",
                    "nominorcorr",
                    "nocont2corr",
                    "nopawnhist",
                    "nofaillowbonus",
                    "nottcutlearn",
                    "noevaldiff",
                )
                .forEach { usage shouldContain it }
            usage shouldContain "every iteration searched in the widest window there is"
        }
    })
