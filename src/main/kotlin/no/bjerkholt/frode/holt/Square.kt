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

package no.bjerkholt.frode.holt

import kotlin.math.absoluteValue

@JvmInline
value class Square(val index: Int) : Comparable<Square> {

    inline fun toInt() = index

    inline fun toBitboard() = Bitboard(1L shl index)

    inline val file: File inline get() = File[index % 8]
    inline val rank: Rank inline get() = Rank[index / 8]

    inline val blackPawnForward: Square
        inline get() = Square(index - 8)

    inline val whitePawnForward: Square
        inline get() = Square(index + 8)

    inline val blackPawnCapturesLeft: Square
        inline get() = Square(index - 9)

    inline val blackPawnCapturesRight: Square
        inline get() = Square(index - 7)

    inline val whitePawnCapturesLeft: Square
        inline get() = Square(index + 7)

    inline val whitePawnCapturesRight: Square
        inline get() = Square(index + 9)

    inline val blackPawnPush: Square
        inline get() = Square(index - 16)

    inline val whitePawnPush: Square
        inline get() = Square(index + 16)

    inline operator fun plus(delta: Int) = Square(index + delta)

    fun down(): Square? = if (rank == Rank.ONE) null else Square(index - 8)

    fun up(): Square? = if (rank == Rank.EIGHT) null else Square(index + 8)

    fun left(): Square? = if (file == File.A) null else Square(index - 1)

    fun right(): Square? = if (file == File.H) null else Square(index + 1)

    fun leftDown(): Square? = if (file == File.A || rank == Rank.ONE) null else Square(index - 9)

    fun leftUp(): Square? = if (file == File.A || rank == Rank.EIGHT) null else Square(index + 7)

    fun rightDown(): Square? = if (file == File.H || rank == Rank.ONE) null else Square(index - 7)

    fun rightUp(): Square? = if (file == File.H || rank == Rank.EIGHT) null else Square(index + 9)

    fun moveRight(deltaFile: Int): Square? {
        val f: Int = file.index + deltaFile
        return if (f !in 0..7) null else Square(index + deltaFile)
    }

    fun moveUp(deltaRank: Int): Square? {
        val r: Int = rank.index + deltaRank
        return if (r !in 0..7) null else Square(index + 8 * deltaRank)
    }

    fun moveDown(deltaRank: Int): Square? {
        val r: Int = rank.index - deltaRank
        return if (r !in 0..7) null else Square(index - 8 * deltaRank)
    }

    fun move(deltaFile: Int, deltaRank: Int): Square? {
        val f: Int = file.index + deltaFile
        val r: Int = rank.index + deltaRank
        return if (f !in 0..7 || r < 0 || r > 7) null else from(f, r)
    }

    fun trace(operator: (Square) -> Square?): Bitboard {
        var mask = Bitboard()
        var square: Square? = operator(this)
        while (square != null) {
            mask = mask or square.toBitboard()
            square = operator(square)
        }

        return mask
    }

    fun traceUntilBlockerInclusive(operator: (Square) -> Square?, blockers: Bitboard): Bitboard {
        var mask = Bitboard()
        var square: Square? = operator(this)

        while (square != null) {
            mask = mask or square.toBitboard()
            if (blockers contains square) {
                break
            }
            square = operator(square)
        }

        return mask
    }

    fun traceUntilSecondBlockerInclusive(operator: (Square) -> Square?, blockers: Bitboard): Bitboard {
        var mask = Bitboard()
        var firstBlockerEncountered = false
        var square: Square? = operator(this)

        while (square != null) {
            mask = mask or square.toBitboard()
            if (blockers contains square) {
                if (firstBlockerEncountered) {
                    break
                }
                firstBlockerEncountered = true
            }
            square = operator(square)
        }

        return mask
    }

    fun traceUntilBlockerExclusive(operator: (Square) -> Square?, blockers: Bitboard): Bitboard {
        var mask = Bitboard()
        var square: Square? = operator(this)
        while (square != null) {
            if (blockers contains square) {
                break
            }
            mask = mask or square.toBitboard()
            square = operator(square)
        }

        return mask
    }

    fun merge(vararg operators: (Square) -> Square?): Bitboard {
        var mask = Bitboard()

        for (operator in operators) {
            val after = operator(this)
            if (after != null) {
                mask = mask or after.toBitboard()
            }
        }

        return mask
    }

    fun getMoveDirection(other: Square): ((Square) -> Square?)? {
        val df: Int = other.file.index - file.index
        val dr: Int = other.rank.index - rank.index

        if (df == 0) {
            if (dr == 0) {
                return null
            }

            return if (dr > 0) Square::up else Square::down
        }

        if (dr == 0) {
            return if (df > 0) Square::right else Square::left
        }

        if (dr.absoluteValue != df.absoluteValue) {
            return null
        }

        if (df > 0) {
            return if (dr > 0) Square::rightUp else Square::rightDown
        }

        return if (dr > 0) Square::leftUp else Square::leftDown
    }

    inline override fun compareTo(other: Square): Int = index.compareTo(other.index)

    inline override fun toString(): String = "${file}${rank}"

    companion object {

        inline operator fun get(index: Int): Square {
            return Square(index)
        }

        inline operator fun get(name: String): Square {
            val file = File[name[0]]
            val rank = Rank[name[1]]
            return from(file, rank)
        }

        inline fun from(file: File, rank: Rank): Square {
            return Square(rank.index * 8 + file.index)
        }

        inline fun from(file: Int, rank: Int): Square {
            return Square(rank * 8 + file)
        }
    }
}
