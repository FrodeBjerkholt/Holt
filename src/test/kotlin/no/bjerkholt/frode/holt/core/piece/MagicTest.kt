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
package no.bjerkholt.frode.holt.core.piece

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlin.random.Random
import no.bjerkholt.frode.holt.core.Bitboard
import no.bjerkholt.frode.holt.core.BitboardArray
import no.bjerkholt.frode.holt.core.File
import no.bjerkholt.frode.holt.core.Rank
import no.bjerkholt.frode.holt.core.Square

/**
 * Checks the magic tables against rays traced square by square, and keeps the search that found the magics in
 * [Magics]: it is run again from the same seed, so the table and the search cannot drift apart unnoticed, and when
 * they differ the failure gives the table to paste in.
 */
class MagicTest :
    FunSpec({
        /** A ray of a slider: its step, and the edge of the board where it ends. */
        class Ray(val step: (Square) -> Square, val edge: Bitboard)

        val rookRays =
            listOf(
                Ray(Square::up, Rank.EIGHT.toBitboard()),
                Ray(Square::down, Rank.ONE.toBitboard()),
                Ray(Square::left, File.A.toBitboard()),
                Ray(Square::right, File.H.toBitboard()),
            )
        val bishopRays =
            listOf(
                Ray(Square::leftUp, Rank.EIGHT.toBitboard() or File.A.toBitboard()),
                Ray(Square::leftDown, Rank.ONE.toBitboard() or File.A.toBitboard()),
                Ray(Square::rightUp, Rank.EIGHT.toBitboard() or File.H.toBitboard()),
                Ray(Square::rightDown, Rank.ONE.toBitboard() or File.H.toBitboard()),
            )

        fun traced(square: Square, blockers: Bitboard, rays: List<Ray>): Bitboard =
            rays.fold(Bitboard.empty) { attacks, ray ->
                attacks or square.traceUntilBlockerInclusive(ray.step, blockers)
            }

        /**
         * The squares whose blockers matter: the rays without their last square, which is attacked whatever stands
         * there.
         */
        fun mask(square: Square, rays: List<Ray>): Bitboard =
            rays.fold(Bitboard.empty) { mask, ray -> mask or square.traceUntilBlockerExclusive(ray.step, ray.edge) }

        /**
         * The search the magics were found by: sparse random multipliers, tried until one gives every arrangement of
         * blockers that attacks differently an index of its own.
         */
        fun findMagic(square: Square, rays: List<Ray>, random: Random): Bitboard {
            val mask = mask(square, rays)
            val bits = mask.countOneBits()
            val size = 1 shl bits
            val shift = 64 - bits
            val blockers = BitboardArray(size)
            val attacks = BitboardArray(size)
            for (i in 0 ..< size) {
                blockers[i] = Magic.blockersPermutation(i, mask)
                attacks[i] = traced(square, blockers[i], rays)
            }
            val used = BitboardArray(size)
            repeat(100_000_000) {
                val magic = Bitboard(random.nextLong() and random.nextLong() and random.nextLong())
                if (((mask * magic) and -0x100000000000000L).countOneBits() < 6) return@repeat
                used.fill(0L)
                for (i in 0 ..< size) {
                    val key = Magic.indexOf(blockers[i], magic, shift)
                    if (used[key].isEmpty()) used[key] = attacks[i] else if (used[key] != attacks[i]) return@repeat
                }
                return magic
            }
            error("no magic found for $square")
        }

        fun table(magics: List<Bitboard>): String =
            magics
                .mapIndexed { index, magic ->
                    val digits = "%016x".format(magic.toLong())
                    "0x" + digits.chunked(4).joinToString("_") + "uL, // ${Square[index]}"
                }
                .joinToString("\n")

        test("the rook's and the bishop's masks are the rays without their last squares") {
            for (index in 0 ..< 64) {
                Rook.attacks[index].mask shouldBe mask(Square[index], rookRays)
                Bishop.attacks[index].mask shouldBe mask(Square[index], bishopRays)
            }
        }

        test("every arrangement of blockers looks up the attacks a ray trace gives") {
            for (index in 0 ..< 64) {
                val square = Square[index]
                for (lookup in listOf(Rook.attacks[index] to rookRays, Bishop.attacks[index] to bishopRays)) {
                    val (table, rays) = lookup
                    for (i in 0 ..< (1 shl table.mask.countOneBits())) {
                        val blockers = Magic.blockersPermutation(i, table.mask)
                        table.lookup(blockers) shouldBe traced(square, blockers, rays)
                    }
                }
            }
        }

        test("blockers off the mask do not change the attacks") {
            val random = Random(7)
            repeat(10_000) {
                val square = Square[random.nextInt(64)]
                val blockers = Bitboard(random.nextLong() and random.nextLong())
                Rook.attacks[square.index].lookup(blockers) shouldBe traced(square, blockers, rookRays)
                Bishop.attacks[square.index].lookup(blockers) shouldBe traced(square, blockers, bishopRays)
            }
        }

        test("a magic that gives two different attack sets one index is refused") {
            val a1 = Square[0]
            shouldThrow<IllegalStateException> {
                Magic.createMagicLookup(a1, mask(a1, rookRays), Bitboard.empty) { square, blockers ->
                    traced(square, blockers, rookRays)
                }
            }
        }

        test("the stored magics are the ones the search finds from its seed") {
            val random = Random(1)
            val rook = List(64) { findMagic(Square[it], rookRays, random) }
            val bishop = List(64) { findMagic(Square[it], bishopRays, random) }
            withClue("the rook's table should be\n${table(rook)}\nand the bishop's\n${table(bishop)}\n") {
                Magics.ROOK.toList() shouldBe rook.map { it.toLong() }
                Magics.BISHOP.toList() shouldBe bishop.map { it.toLong() }
            }
        }
    })
