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

import java.io.File
import java.lang.management.ManagementFactory
import javax.management.ObjectName
import javax.management.openmbean.CompositeData

/**
 * Whether the engine was started on large pages where it could have been, and what to do about it where it was not.
 *
 * On large pages Holt searches about five percent more nodes a second (see doc/building.md), but only the command that
 * starts the virtual machine can ask for them, and a jar cannot set its own command. Asking is safe everywhere: a
 * machine that cannot have them says so on the error stream, which a GUI does not read, and goes on with small pages.
 * On Windows that is what happens unless the user has been given the right to lock pages in memory, which no one has
 * until it is given, so a user who asks for them may well not get them and never know. The engine therefore looks,
 * once, and says in an `info string` what would make it faster: on Windows the flag where it was not given, or the
 * right where it was given and the machine went on without; on Linux the transparent huge pages, or the kernel's
 * setting that keeps them off. On macOS the machine has no large pages for the heap, so there is nothing to say. Nor
 * is there where large pages were turned off on purpose, or where they were had.
 *
 * Windows' machine turns `UseLargePages` off again when it is refused the right, and Linux's turns
 * `UseTransparentHugePages` off when the kernel has them off, which is how a flag that was given is told from pages
 * that were had. One that had the right but found no large pages free, on a machine up a long time, keeps the flag on
 * and gets small pages all the same; that is not seen here. Nor is a flag set in a file through `-XX:Flags=`, which
 * the machine lists without its `-XX:`.
 *
 * Started from a release package there is no command to add the flag to: the launcher reads the machine's options from
 * a settings file beside the jar, and the advice names a line for that file instead. It goes at the end, in the file's
 * last section, `[JavaOptions]`, the only one whose options the launcher passes on.
 */
internal object LargePages {

    /** Where the set-up is written out, step by step. */
    const val GUIDE = "https://github.com/FrodeBjerkholt/Holt/blob/main/doc/building.md#large-pages"

    /** The file in which Linux says whether it gives transparent huge pages: `always`, `madvise` or `never`. */
    const val KERNEL_SETTING = "/sys/kernel/mm/transparent_hugepage/enabled"

    private const val DIAGNOSTIC = "com.sun.management:type=HotSpotDiagnostic"

    private const val LARGE = "UseLargePages"

    private const val TRANSPARENT = "UseTransparentHugePages"

    /**
     * What to say about large pages on [os] (the `os.name` property), or null for nothing. [arguments] are those the
     * machine was started with, the last of a flag's taking effect as it does there; [given] and [transparent] whether
     * it runs with `UseLargePages` and `UseTransparentHugePages` on; and [kernel] Linux's setting for transparent huge
     * pages, the word marked in [KERNEL_SETTING], or null where there is none to read; [settings] the launcher's
     * settings file where the engine was started from a release package.
     */
    fun advice(
        os: String,
        arguments: List<String>,
        given: Boolean,
        transparent: Boolean,
        kernel: String?,
        settings: String? = null,
    ): String? {
        val large = said(arguments, LARGE)
        val huge = said(arguments, TRANSPARENT)

        fun start(flag: String) =
            if (settings == null) "start it with -XX:+$flag beside -Xmx"
            else "add the line java-options=-XX:+$flag at the end of $settings"

        if (given || transparent || large == false || huge == false) return null

        return when {
            os.startsWith("Windows") ->
                if (large == true)
                    "large pages were asked for and not given: Windows gives them only to a user with the right " +
                        "Lock pages in memory (secpol.msc, Local Policies, User Rights Assignment), from the next " +
                        "sign-in, and Holt then searches about five percent faster; see $GUIDE"
                else "Holt searches about five percent faster on large pages: ${start(LARGE)}; see $GUIDE"
            os == "Linux" ->
                when (kernel) {
                    // The kernel gives them to every process that is large enough, without being
                    // asked.
                    "always" -> null
                    "never" ->
                        "large pages are not in use, and the kernel gives no transparent huge pages: set " +
                            "$KERNEL_SETTING to madvise and ${start(TRANSPARENT)}; see $GUIDE"
                    else ->
                        (if (large == true || huge == true) "large pages were asked for and not given: "
                        else "Holt may search faster on large pages: ") + "${start(TRANSPARENT)}; see $GUIDE"
                }
            else -> null
        }
    }

    /**
     * Whether the flag [name] was turned on or off in [arguments], by the last that names it, or null if none does.
     */
    private fun said(arguments: List<String>, name: String): Boolean? =
        arguments.lastOrNull { it == "-XX:+$name" || it == "-XX:-$name" }?.let { it == "-XX:+$name" }

    /**
     * What to say about the pages this machine runs on, or null for nothing. A machine that will not say, one that is
     * not HotSpot or one put together without `java.management`, is not advised.
     */
    fun advice(): String? =
        try {
            val os = System.getProperty("os.name").orEmpty()

            advice(
                os,
                ManagementFactory.getRuntimeMXBean().inputArguments,
                given = flag(LARGE),
                transparent = flag(TRANSPARENT),
                kernel = if (os == "Linux") kernelSetting() else null,
                settings = packageSettings(),
            )
        } catch (_: Exception) {
            null
        } catch (_: LinkageError) {
            null
        }

    /** Whether the machine runs with the flag [name] on; false for a flag it does not have, as only Linux has some. */
    private fun flag(name: String): Boolean =
        try {
            val option =
                ManagementFactory.getPlatformMBeanServer()
                    .invoke(ObjectName(DIAGNOSTIC), "getVMOption", arrayOf(name), arrayOf(String::class.java.name))
                    as CompositeData
            option.get("value") == "true"
        } catch (_: Exception) {
            false
        }

    /**
     * The settings file of the release package the engine was started from, or null where it was not. The launcher
     * names itself in `jpackage.app-path`, and its file, `Holt.cfg` for `Holt.exe` or `Holt`, lies beside the jar.
     */
    private fun packageSettings(): String? {
        val launcher = System.getProperty("jpackage.app-path") ?: return null
        val jar = File(LargePages::class.java.protectionDomain.codeSource.location.toURI())
        return File(jar.parentFile, File(launcher).name.removeSuffix(".exe") + ".cfg").takeIf { it.isFile }?.path
    }

    /** The word marked in [KERNEL_SETTING], as `madvise` in `always [madvise] never`; null where it cannot be read. */
    private fun kernelSetting(): String? =
        try {
            Regex("""\[(\w+)]""").find(File(KERNEL_SETTING).readText())?.groupValues?.get(1)
        } catch (_: Exception) {
            null
        }
}
