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

    /** What follows [prefix] in the first argument that begins with it, or null where none does. */
    fun value(prefix: String): String? = arguments.firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)

    /** The same as a whole number, or null where there is no such argument or it is not one. */
    fun int(prefix: String): Int? = value(prefix)?.toIntOrNull()
}
