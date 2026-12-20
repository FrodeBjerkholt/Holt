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
package no.bjerkholt.frode.holt.search

import no.bjerkholt.frode.holt.core.Polyglot
import no.bjerkholt.frode.holt.core.Score

/**
 * What the network said of the positions one thread evaluated last.
 *
 * The transposition table keeps evaluations too, but loses them as deeper entries take their place, and is not given
 * those of positions nothing was stored for. An evaluation goes by what stands on the board and who is to move, which
 * the key tells, so asking here instead of the network changes nothing but the time.
 *
 * An entry is the upper 48 bits of the key and the evaluation. The bits left out are among those that chose the entry,
 * so one position is taken for another only where their whole keys are the same.
 */
class EvaluationCache {

    private val entries = LongArray(SIZE)

    /** The evaluation written down for the position with [key], or [Score.NONE] where there is none. */
    fun get(key: Polyglot): Score {
        val entry = entries[indexOf(key)]
        val raw = (entry and SCORE_BITS).toInt()

        // An entry never written is nought, which is no evaluation, see [OFFSET].
        return if (raw == 0 || (entry xor key.key) and SCORE_BITS.inv() != 0L) Score.NONE else Score(raw - OFFSET)
    }

    fun put(key: Polyglot, score: Score) {
        entries[indexOf(key)] = (key.key and SCORE_BITS.inv()) or (score.cp + OFFSET).toLong()
    }

    private fun indexOf(key: Polyglot): Int = key.key.toInt() and (SIZE - 1)

    private companion object {
        /**
         * How many evaluations are held, a power of two: no fewer than the sixteen bits of the key an entry leaves out
         * can tell apart. A larger table finds more positions but has to be fetched from further away.
         */
        const val SIZE = 1 shl 16

        /** The bits of an entry that hold the evaluation. */
        const val SCORE_BITS = 0xFFFFL

        /**
         * Added to an evaluation before it is written down, so that what is written is above nought whichever side is
         * better: [Score.MAX_EVAL] is the most an evaluation may say.
         */
        const val OFFSET = 0x8000
    }
}
