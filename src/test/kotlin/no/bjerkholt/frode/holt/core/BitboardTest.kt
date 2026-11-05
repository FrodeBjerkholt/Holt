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
package no.bjerkholt.frode.holt.core

import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withTests
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.core.Square.Companion.a1
import no.bjerkholt.frode.holt.core.Square.Companion.a8
import no.bjerkholt.frode.holt.core.Square.Companion.b2
import no.bjerkholt.frode.holt.core.Square.Companion.c3
import no.bjerkholt.frode.holt.core.Square.Companion.d2
import no.bjerkholt.frode.holt.core.Square.Companion.d4
import no.bjerkholt.frode.holt.core.Square.Companion.d6
import no.bjerkholt.frode.holt.core.Square.Companion.e4
import no.bjerkholt.frode.holt.core.Square.Companion.e5
import no.bjerkholt.frode.holt.core.Square.Companion.f5
import no.bjerkholt.frode.holt.core.Square.Companion.g7
import no.bjerkholt.frode.holt.core.Square.Companion.h1
import no.bjerkholt.frode.holt.core.Square.Companion.h8

/**
 * The bitboard is the type everything else is built on, so its shifts and its iteration are pinned down here against
 * the squares they are meant to reach. Most of these are one-liners that the whole move generator depends on.
 */
internal class BitboardTest :
    FunSpec({
        fun bits(squares: List<Square>): Bitboard =
            squares.fold(Bitboard.empty) { acc, square -> acc or square.toBitboard() }

        fun Bitboard.squares(): List<Square> = map { it.square }

        test("a single bit knows the square and the index it stands for") {
            e4.toBitboard().square shouldEqual e4
            e4.toBitboard().index shouldEqual e4.index
            a1.toBitboard().data shouldEqual 1L
            h8.toBitboard().data shouldEqual Long.MIN_VALUE
        }

        test("the empty and the full board are what their names say") {
            Bitboard.empty.isEmpty() shouldEqual true
            Bitboard.empty.countOneBits() shouldEqual 0
            Bitboard.full.isNotEmpty() shouldEqual true
            Bitboard.full.countOneBits() shouldEqual 64
            Bitboard.full.inv() shouldEqual Bitboard.empty
        }

        test("the files the pawn shifts mask off are the a and the h file") {
            Bitboard.notLeftFile shouldEqual File.A.toBitboard().inv()
            Bitboard.notRightFile shouldEqual File.H.toBitboard().inv()
        }

        test("a file and a rank are eight squares each") {
            File.E.toBitboard().squares() shouldContainExactly (0..7).map { Square.from(File.E, Rank[it]) }
            Rank.FOUR.toBitboard().squares() shouldContainExactly (0..7).map { Square.from(File[it], Rank.FOUR) }
        }

        withTests(
            nameFn = { "${it.first} moves a bit the way the square's ${it.first} does" },
            listOf(
                Triple("up", { b: Bitboard -> b.up() }, { s: Square -> s.whitePawnForward }),
                Triple("down", { b: Bitboard -> b.down() }, { s: Square -> s.blackPawnForward }),
                Triple("pushUp", { b: Bitboard -> b.pushUp() }, { s: Square -> s.whitePawnPush }),
                Triple("pushDown", { b: Bitboard -> b.pushDown() }, { s: Square -> s.blackPawnPush }),
                Triple("leftUp", { b: Bitboard -> b.leftUp() }, { s: Square -> s.whitePawnCapturesLeft }),
                Triple("rightUp", { b: Bitboard -> b.rightUp() }, { s: Square -> s.whitePawnCapturesRight }),
                Triple("leftDown", { b: Bitboard -> b.leftDown() }, { s: Square -> s.blackPawnCapturesLeft }),
                Triple("rightDown", { b: Bitboard -> b.rightDown() }, { s: Square -> s.blackPawnCapturesRight }),
            ),
        ) { (_, shift, step) ->
            // Well inside the board, where neither the shift nor the square can fall off an edge.
            listOf(c3, d4, e5, f5, d6).forEach { square -> shift(square.toBitboard()).square shouldEqual step(square) }
        }

        test("a shift off the top or the bottom of the board leaves nothing behind") {
            a8.toBitboard().up() shouldEqual Bitboard.empty
            a1.toBitboard().down() shouldEqual Bitboard.empty
            g7.toBitboard().pushUp() shouldEqual Bitboard.empty
            b2.toBitboard().pushDown() shouldEqual Bitboard.empty
        }

        test("contains asks whether any bit is shared, or whether a square is set") {
            val board = bits(listOf(e4, d2))

            (board contains e4) shouldEqual true
            (board contains h1) shouldEqual false
            (board contains bits(listOf(d2, h1))) shouldEqual true
            (board contains bits(listOf(h1, h8))) shouldEqual false
        }

        test("the bits come out in square order, the lowest first") {
            val board = bits(listOf(h8, e4, a1, d2))

            board.squares() shouldContainExactly listOf(a1, d2, e4, h8)
            board.first().square shouldEqual a1
            board.iterator().hasNext() shouldEqual true
            Bitboard.empty.iterator().hasNext() shouldEqual false
        }

        test("forEachBit and forEachSquare visit the same bits the iterator does") {
            val board = bits(listOf(h8, e4, a1, d2))
            val fromBits = mutableListOf<Square>()
            val fromSquares = mutableListOf<Square>()

            board.forEachBit { fromBits += it.square }
            board.forEachSquare { fromSquares += it }

            fromBits shouldContainExactly board.squares()
            fromSquares shouldContainExactly board.squares()
        }

        test("any stops looking once a square answers") {
            val board = bits(listOf(a1, d2, e4, h8))
            val looked = mutableListOf<Square>()

            val found =
                board.any {
                    looked += it
                    it == d2
                }

            found shouldEqual true
            looked shouldContainExactly listOf(a1, d2)
            board.any { it == h1 } shouldEqual false
            Bitboard.empty.any { true } shouldEqual false
        }

        test("merge ors together what each bit is turned into") {
            bits(listOf(a1, h8)).merge { it.up() } shouldEqual bits(listOf(Square.a2))
            bits(listOf(a1, d2)).merge { it.up() } shouldEqual bits(listOf(Square.a2, Square.d3))
            Bitboard.empty.merge { Bitboard.full } shouldEqual Bitboard.empty
        }

        test("more than one bit is told from one or none") {
            Bitboard.empty.isMultipleOneBits() shouldEqual false
            e4.toBitboard().isMultipleOneBits() shouldEqual false
            bits(listOf(e4, d2)).isMultipleOneBits() shouldEqual true
        }

        test("the long operators go straight through to the bits") {
            val board = bits(listOf(a1, h8))

            (board and 1L) shouldEqual a1.toBitboard()
            (board or 2L) shouldEqual bits(listOf(a1, Square.b1, h8))
            (board xor a1.toBitboard()) shouldEqual h8.toBitboard()
            (a1.toBitboard() shl 9) shouldEqual b2.toBitboard()
            (b2.toBitboard() ushr 9) shouldEqual a1.toBitboard()
            // The right shift is unsigned, so the top bit does not smear down.
            (h8.toBitboard() ushr 63) shouldEqual a1.toBitboard()
            (a1.toBitboard() + 1L) shouldEqual Bitboard(2L)
            (Bitboard(2L) - 1L) shouldEqual a1.toBitboard()
            (a1.toBitboard() * 4L) shouldEqual c3.toBitboard().ushr(16)
            a1.toBitboard().compareTo(b2.toBitboard()) shouldEqual -1
        }

        test("the steps along a rank go the way the squares do, and the masks keep them off the next rank") {
            d4.toBitboard().right() shouldEqual e4.toBitboard()
            e4.toBitboard().left() shouldEqual d4.toBitboard()
            e4.toBitboard().rightUp() shouldEqual f5.toBitboard()
            e5.toBitboard().leftDown() shouldEqual d4.toBitboard()
            d4.toBitboard().right() shouldEqual d4.right().toBitboard()
            (h1.toBitboard() and Bitboard.notRightFile).right() shouldEqual Bitboard.empty
            (a8.toBitboard() and Bitboard.notLeftFile).left() shouldEqual Bitboard.empty
        }

        test("an array of bitboards is read and written by square as well as by index") {
            val array = BitboardArray(64)

            array[e4] = bits(listOf(d2, h8))
            array[0] = Bitboard.full

            array[e4.index] shouldEqual bits(listOf(d2, h8))
            array[a1] shouldEqual Bitboard.full
            array.size shouldEqual 64
            array.isEmpty() shouldEqual false
            (Bitboard.full in array) shouldEqual true
            (bits(listOf(d2)) in array) shouldEqual false
            array.containsAll(listOf(Bitboard.full, bits(listOf(d2, h8)), Bitboard.empty)) shouldEqual true
            array.toList().size shouldEqual 64

            array.fill(-1L)

            array.all { it == Bitboard.full } shouldEqual true
        }
    })
