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
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith

class LargePagesTest :
    FunSpec({
        fun advice(
            os: String,
            vararg arguments: String,
            given: Boolean = false,
            transparent: Boolean = false,
            kernel: String? = null,
            settings: String? = null,
        ) = LargePages.advice(os, arguments.toList(), given, transparent, kernel, settings)

        test("on Windows an engine started without the flag is told to give it") {
            val said = advice("Windows 11", "-Xmx512m").shouldNotBeNull()

            said shouldStartWith "Holt searches about five percent faster on large pages"
            said shouldContain "-XX:+UseLargePages"
            said shouldContain LargePages.GUIDE
        }

        test("on Windows a flag given and refused points to the right to lock pages in memory") {
            val said = advice("Windows 11", "-Xmx512m", "-XX:+UseLargePages").shouldNotBeNull()

            said shouldStartWith "large pages were asked for and not given"
            said shouldContain "Lock pages in memory"
            said shouldContain LargePages.GUIDE
        }

        test("the last of a flag's settings is the one that counts, as it is for the machine") {
            advice("Windows 11", "-XX:-UseLargePages", "-XX:+UseLargePages").shouldNotBeNull() shouldStartWith
                "large pages were asked for"
            advice("Windows 11", "-XX:+UseLargePages", "-XX:-UseLargePages").shouldBeNull()
        }

        test("nothing is said where the pages were had") {
            advice("Windows 11", "-XX:+UseLargePages", given = true).shouldBeNull()
            advice("Linux", "-XX:+UseTransparentHugePages", transparent = true, kernel = "madvise").shouldBeNull()
            advice("Linux", "-XX:+UseLargePages", given = true, kernel = "madvise").shouldBeNull()
        }

        test("nothing is said where large pages were turned off on purpose") {
            advice("Windows 11", "-XX:-UseLargePages").shouldBeNull()
            advice("Linux", "-XX:-UseLargePages", kernel = "madvise").shouldBeNull()
            advice("Linux", "-XX:-UseTransparentHugePages", kernel = "madvise").shouldBeNull()
        }

        test("on Linux the transparent huge pages are suggested where the kernel gives them on asking") {
            advice("Linux", kernel = "madvise").shouldNotBeNull() shouldContain "-XX:+UseTransparentHugePages"
            advice("Linux", "-XX:+UseLargePages", kernel = "madvise").shouldNotBeNull() shouldStartWith
                "large pages were asked for and not given"
            advice("Linux").shouldNotBeNull() shouldContain "-XX:+UseTransparentHugePages"
        }

        test("on Linux with the kernel's transparent huge pages off, the kernel setting is named first") {
            val said = advice("Linux", "-XX:+UseTransparentHugePages", kernel = "never").shouldNotBeNull()

            said shouldContain LargePages.KERNEL_SETTING
            said shouldContain "madvise"
        }

        test("on Linux nothing is said where the kernel gives huge pages to every process unasked") {
            advice("Linux", kernel = "always").shouldBeNull()
        }

        test("started from a release package, the line for its settings file is named in place of the command") {
            val windows = advice("Windows 11", settings = "C:\\Holt\\app\\Holt.cfg").shouldNotBeNull()
            windows shouldContain "add the line java-options=-XX:+UseLargePages at the end of C:\\Holt\\app\\Holt.cfg"
            windows shouldNotContain "start it with"

            val linux = advice("Linux", kernel = "madvise", settings = "/opt/Holt.cfg").shouldNotBeNull()
            linux shouldContain "add the line java-options=-XX:+UseTransparentHugePages at the end of /opt/Holt.cfg"
        }

        test("on macOS, which has no large pages for the heap, nothing is said") {
            advice("Mac OS X").shouldBeNull()
            advice("Mac OS X", "-XX:+UseLargePages").shouldBeNull()
        }

        test("the machine the tests run on can be asked without failing") {
            // Whatever it answers: the surefire machine may or may not be on large pages.
            LargePages.advice()
        }

        test("notes are said once, as info strings, before the first readyok and not again") {
            val lines = mutableListOf<String>()
            val uci = Uci("".reader().buffered(), { lines.add(it) }, null, notes = { listOf("one", "two") })

            uci.handle("uci")
            lines.clear()
            uci.handle("isready")
            uci.handle("isready")

            lines shouldContainExactly listOf("info string one", "info string two", "readyok", "readyok")
        }

        test("notes that fail leave readyok to be said, and are not tried again") {
            val lines = mutableListOf<String>()
            var tries = 0
            val uci =
                Uci(
                    "".reader().buffered(),
                    { lines.add(it) },
                    null,
                    notes = {
                        tries++
                        error("no notes")
                    },
                )

            uci.handle("isready")
            uci.handle("isready")

            lines shouldContainExactly listOf("readyok", "readyok")
            tries shouldBe 1
        }
    })
