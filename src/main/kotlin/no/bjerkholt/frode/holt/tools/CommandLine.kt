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

/**
 * What the arguments of one of Holt's commands say: the positional ones in the order they were given, the words that
 * stand alone, and the values written after a prefix such as `net=`.
 *
 * Every tool in the repository reads its command line this way, a few positional arguments with the words and the
 * `name=value` pairs allowed anywhere among them, so the reading is written once. A word or a prefixed value is not a
 * positional argument, and the positional ones keep their numbering whichever way the others are mixed in. What a word
 * or a prefix means is for the command to say.
 */
internal class CommandLine(
    private val arguments: List<String>,
    /**
     * The prefixes that carry a value after them, `net=` among them: any argument that begins with one is not
     * positional.
     */
    private val prefixes: List<String> = emptyList(),
    /** The words that stand alone: an argument that is one of them is not positional. */
    private val words: Set<String> = emptySet(),
) {
    constructor(
        arguments: Array<String>,
        prefixes: List<String> = emptyList(),
        words: Set<String> = emptySet(),
    ) : this(arguments.toList(), prefixes, words)

    /** The arguments that are neither a word nor a prefixed value, in the order given. */
    val positional: List<String> =
        arguments.filter { argument -> argument !in words && prefixes.none { argument.startsWith(it) } }

    /** Whether [word] was given. */
    fun has(word: String): Boolean = word in arguments

    /**
     * Whether fewer than [needed] positional arguments were given, in which case the command's [usage] is printed: how
     * a command run with nothing is told what it takes, rather than stopped at the first argument it does not find.
     */
    fun tooFew(needed: Int, usage: String): Boolean {
        if (positional.size >= needed) return false

        println("usage: $usage")

        return true
    }

    /** What follows [prefix] in the first argument that begins with it, or null where none does. */
    fun value(prefix: String): String? = arguments.firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)

    /**
     * The same as a whole number, or null where there is no such argument. One that is there and is not a number stops
     * the command: taken for absent, a mistyped `depth=1O` would run at the default and say nothing.
     */
    fun int(prefix: String): Int? = value(prefix)?.let { number(it, prefix, String::toIntOrNull) }

    /**
     * The positional argument at [index] as a whole number, or [default] where fewer were given. One that is there and
     * is not a number stops the command with a message naming it as [what], for the reason [int] gives.
     */
    fun int(index: Int, what: String, default: Int): Int =
        positional.getOrNull(index)?.let { number(it, what, String::toIntOrNull) } ?: default

    /** The same for a number too large for an Int, such as a count of nodes or positions. */
    fun long(index: Int, what: String, default: Long): Long =
        positional.getOrNull(index)?.let { number(it, what, String::toLongOrNull) } ?: default

    /** The same for a fraction. */
    fun float(index: Int, what: String, default: Float): Float =
        positional.getOrNull(index)?.let { number(it, what, String::toFloatOrNull) } ?: default

    private fun <T : Number> number(text: String, what: String, read: (String) -> T?): T =
        requireNotNull(read(text)) { "$what is not a number: $text" }
}

/** The seconds gone since [since], a reading of [System.nanoTime], for a tool to say how long it has taken. */
internal fun seconds(since: Long): Double = (System.nanoTime() - since) / 1_000_000_000.0
