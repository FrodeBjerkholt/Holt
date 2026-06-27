/*
                                * This file is part of Holt, an UCI chess engine written in Kotlin.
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
                                * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
                                * GNU General Public License for more details.
                                *
                                * You should have received a copy of the GNU General Public License
                                * along with this program.  If not, see <https://www.gnu.org/licenses/>.
                                */
package no.bjerkholt.frode.holt.domain

import no.bjerkholt.frode.holt.domain.Square.Companion.squares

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

    val magicSquares =
        arrayOf(
            squares[0],
            squares[1],
            squares[48],
            squares[2],
            squares[57],
            squares[49],
            squares[28],
            squares[3],
            squares[61],
            squares[58],
            squares[50],
            squares[42],
            squares[38],
            squares[29],
            squares[17],
            squares[4],
            squares[62],
            squares[55],
            squares[59],
            squares[36],
            squares[53],
            squares[51],
            squares[43],
            squares[22],
            squares[45],
            squares[39],
            squares[33],
            squares[30],
            squares[24],
            squares[18],
            squares[12],
            squares[5],
            squares[63],
            squares[47],
            squares[56],
            squares[27],
            squares[60],
            squares[41],
            squares[37],
            squares[16],
            squares[54],
            squares[35],
            squares[52],
            squares[21],
            squares[44],
            squares[32],
            squares[23],
            squares[11],
            squares[46],
            squares[26],
            squares[40],
            squares[15],
            squares[34],
            squares[20],
            squares[31],
            squares[10],
            squares[25],
            squares[14],
            squares[19],
            squares[9],
            squares[13],
            squares[8],
            squares[7],
            squares[6],
        )

    /**
     * @param bit a long to bitscan, should not be zero
     * @return index 0..63
     * @author Charles E. Leiserson Harald Prokop Keith H. Randall "Using de Bruijn Sequences to Index a 1 in a
     *   Computer Word"
     */
    inline fun toIndex(bit: Bit): Int = magics[toMagicIndex(bit)]

    inline fun toIndex(bit: Bitboard): Int = magics[toMagicIndex(bit)]

    inline fun toSquare(bit: Bit): Square = magicSquares[toMagicIndex(bit)]

    inline fun toSquare(bit: Bitboard): Square = magicSquares[toMagicIndex(bit)]

    inline fun toMagicIndex(bit: Bit): Int = ((bit * 0x03f79d71b4cb0a89L) shr 58).toInt()

    inline fun toMagicIndex(bit: Bitboard): Int = ((bit * 0x03f79d71b4cb0a89L) shr 58).toInt()
}

inline val Bit.index: Int
    get() = DeBruijn.toIndex(this)
inline val Bit.square: Square
    get() = DeBruijn.toSquare(this)
inline val Bitboard.index: Int
    get() = DeBruijn.toIndex(this)
inline val Bitboard.square: Square
    get() = DeBruijn.toSquare(this)
