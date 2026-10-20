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

import no.bjerkholt.frode.holt.core.matches

/**
 * One option the engine offers a GUI: the line that announces it in answer to `uci`, and what a `setoption` naming it
 * does.
 *
 * The announcement and the effect are kept together so that an option cannot be offered without being handled, or
 * handled without being offered, and so that a new one is a single entry in [Uci] rather than a line in two places.
 * The protocol compares names without regard to case, which is what [matches] does.
 */
class UciOption private constructor(val name: String, private val kind: String, private val change: (String) -> Unit) {

    /** The line a GUI is told the option by. */
    val announcement: String
        get() = "option name $name type $kind"

    /** Whether a `setoption` for [other] is meant for this option. */
    fun matches(other: String): Boolean = name.equals(other, ignoreCase = true)

    /** Carries out a `setoption` for this option, [value] being everything after the word `value`, or nothing. */
    fun set(value: String) = change(value)

    companion object {
        /** What a string option holds when it is unset, both as announced and as a GUI may send it back. */
        private const val EMPTY = "<empty>"

        /** An option that is on or off. Anything but `true` is off. */
        fun check(name: String, default: Boolean, apply: (Boolean) -> Unit) =
            UciOption(name, "check default $default") { apply(it.equals("true", ignoreCase = true)) }

        /**
         * A whole number held between [min] and [max]. A value outside them is brought into them, and one that is not
         * a number is ignored.
         */
        fun spin(name: String, default: Int, min: Int, max: Int, apply: (Int) -> Unit) =
            UciOption(name, "spin default $default min $min max $max") { value ->
                value.toIntOrNull()?.let { apply(it.coerceIn(min, max)) }
            }

        /** As [spin], for a number too large to be sure of an [Int], such as milliseconds. */
        fun spin(name: String, default: Long, min: Long, max: Long, apply: (Long) -> Unit) =
            UciOption(name, "spin default $default min $min max $max") { value ->
                value.toLongOrNull()?.let { apply(it.coerceIn(min, max)) }
            }

        /** A text option, a file name usually. It is handed null where it has been emptied. */
        fun string(name: String, apply: (String?) -> Unit) =
            UciOption(name, "string default $EMPTY") { value ->
                apply(value.takeIf { it.isNotBlank() && it != EMPTY })
            }

        /** An option that is not a setting but something to do. */
        fun button(name: String, apply: () -> Unit) = UciOption(name, "button") { apply() }
    }
}
