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

@Suppress("NOTHING_TO_INLINE")
object DeBruijn {

    val magics =
        intArrayOf(
            0,
            1,
            48,
            2,
            57,
            49,
            28,
            3,
            61,
            58,
            50,
            42,
            38,
            29,
            17,
            4,
            62,
            55,
            59,
            36,
            53,
            51,
            43,
            22,
            45,
            39,
            33,
            30,
            24,
            18,
            12,
            5,
            63,
            47,
            56,
            27,
            60,
            41,
            37,
            16,
            54,
            35,
            52,
            21,
            44,
            32,
            23,
            11,
            46,
            26,
            40,
            15,
            34,
            20,
            31,
            10,
            25,
            14,
            19,
            9,
            13,
            8,
            7,
            6,
        )

    /**
     * @param bit a long to bitscan, should not be zero
     * @return index 0..63
     * @author Charles E. Leiserson Harald Prokop Keith H. Randall "Using de Bruijn Sequences to Index a 1 in a
     *   Computer Word"
     */
    inline fun toIndex(bit: Bitboard): Int = magics[toMagicIndex(bit)]

    inline fun toSquare(bit: Bitboard): Square = Square(toIndex(bit))

    inline fun toMagicIndex(bit: Bitboard): Int = ((bit * 0x03f79d71b4cb0a89L) shr 58).toInt()
}

inline val Bitboard.index: Int
    inline get() = DeBruijn.toIndex(this)

inline val Bitboard.square: Square
    inline get() = DeBruijn.toSquare(this)
