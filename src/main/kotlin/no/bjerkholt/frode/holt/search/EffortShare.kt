/*
* This file is part of Holt, a UCI chess engine written in Kotlin.
*
* Copyright (c) 2026-2026. Frode Bjerkholt <frode.bjerkholt@gmail.com>.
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
* along with this program. If not, see <https://www.gnu.org/licenses/>.
*/
package no.bjerkholt.frode.holt.search

/**
 * How much of an iteration's nodes one root move took, in thousandths, or [UNKNOWN] where that cannot be said. See
 * [RootEffort].
 */
@JvmInline
internal value class EffortShare(val thousandths: Int) {

    val isUnknown: Boolean
        get() = thousandths == UNKNOWN_THOUSANDTHS

    override fun toString(): String = if (isUnknown) "unknown" else "$thousandths/$WHOLE"

    companion object {
        /** The thousandths of a move that took every node. */
        const val WHOLE = 1000

        private const val UNKNOWN_THOUSANDTHS = -1

        /** The share of a move the iteration has no count for. */
        val UNKNOWN = EffortShare(UNKNOWN_THOUSANDTHS)

        /** The share of a move that took [spent] of the [total] nodes. */
        fun of(spent: Long, total: Long): EffortShare = EffortShare((spent * WHOLE / total).toInt())
    }
}
