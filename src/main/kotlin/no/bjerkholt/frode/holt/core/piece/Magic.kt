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
@file:Suppress("NOTHING_TO_INLINE")

package no.bjerkholt.frode.holt.core.piece

import no.bjerkholt.frode.holt.core.Bitboard
import no.bjerkholt.frode.holt.core.BitboardArray
import no.bjerkholt.frode.holt.core.Square

/**
 * Builds the attack tables of the sliding pieces. A magic is a multiplier that, applied to the blockers on a square's
 * mask and shifted down, gives every arrangement of blockers that attacks differently an index of its own into a table
 * of attack sets. The magics are the constants in [Magics], found once by the search that `MagicTest` keeps, so
 * nothing is searched for when the engine starts; a magic that does not fit its mask is refused here at once, instead
 * of two arrangements writing the same slot and one of them attacking wrongly ever after.
 */
object Magic {
    fun createMagicLookup(square: Square, mask: Bitboard, magic: Bitboard, valueFunction: ValueFunction): MagicLookup {
        val bitCountInIndex = mask.countOneBits()
        val shift = 64 - bitCountInIndex
        val permutationCount = 1 shl bitCountInIndex
        val values = BitboardArray(permutationCount)
        val filled = BooleanArray(permutationCount)

        for (i in 0 ..< permutationCount) {
            val blockers = blockersPermutation(i, mask)
            val key = indexOf(blockers, magic, shift)
            val value = valueFunction(square, blockers)
            check(!filled[key] || values[key] == value) {
                "magic 0x${magic.toLong().toULong().toString(16)} does not fit $square: two arrangements of blockers " +
                    "with different attacks share index $key"
            }
            values[key] = value
            filled[key] = true
        }

        return MagicLookup(mask, magic, shift, values)
    }

    /**
     * The [iteration]th arrangement of blockers on [mask]: the bits of [iteration] pick the mask's squares, lowest
     * first.
     */
    fun blockersPermutation(iteration: Int, mask: Bitboard): Bitboard {
        var iteration = iteration
        var mask = mask
        var blockers = Bitboard()

        while (iteration != 0) {
            if ((iteration and 1) != 0) {
                val shift = mask.countTrailingZeroBits()
                blockers = blockers or (1L shl shift)
            }

            iteration = iteration ushr 1
            mask = mask and mask - 1L
        }

        return blockers
    }

    fun indexOf(bitboard: Bitboard, magic: Bitboard, shift: Int): Int = ((bitboard * magic) ushr shift).toInt()

    typealias ValueFunction = (Square, Bitboard) -> Bitboard
}

class MagicLookup(val mask: Bitboard, val magic: Bitboard, val shift: Int, val values: BitboardArray) {
    inline fun lookup(blockers: Bitboard): Bitboard = values[(((blockers and mask) * magic) ushr shift).toInt()]
}
