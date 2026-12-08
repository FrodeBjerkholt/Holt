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
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.core.CastlingAbility.Companion.BLACK_KING_SIDE
import no.bjerkholt.frode.holt.core.CastlingAbility.Companion.BLACK_QUEEN_SIDE
import no.bjerkholt.frode.holt.core.CastlingAbility.Companion.WHITE_KING_SIDE
import no.bjerkholt.frode.holt.core.CastlingAbility.Companion.WHITE_QUEEN_SIDE

/** The castling rights are four bits held as a set, and the set operations have to agree with the bits. */
internal class CastlingAbilitiesTest :
    FunSpec({
        test("all four rights are there at the start and none at the end") {
            CastlingAbilities.ALL.size shouldEqual 4
            CastlingAbilities.ALL.isEmpty() shouldEqual false
            CastlingAbilities.NONE.size shouldEqual 0
            CastlingAbilities.NONE.isEmpty() shouldEqual true
            listOf(WHITE_KING_SIDE, WHITE_QUEEN_SIDE, BLACK_KING_SIDE, BLACK_QUEEN_SIDE).forEach {
                (it in CastlingAbilities.ALL) shouldEqual true
                (it in CastlingAbilities.NONE) shouldEqual false
            }
        }

        test("each side's rights are its own two") {
            CastlingAbilities.WHITE.toList() shouldContainExactly listOf(WHITE_KING_SIDE, WHITE_QUEEN_SIDE)
            CastlingAbilities.BLACK.toList() shouldContainExactly listOf(BLACK_KING_SIDE, BLACK_QUEEN_SIDE)
            CastlingAbilities.WHITE.containsAll(listOf(WHITE_KING_SIDE, WHITE_QUEEN_SIDE)) shouldEqual true
            CastlingAbilities.WHITE.containsAll(listOf(WHITE_KING_SIDE, BLACK_KING_SIDE)) shouldEqual false
            // Every set contains all of nothing, the empty one too.
            CastlingAbilities.WHITE.containsAll(emptyList()) shouldEqual true
            CastlingAbilities.NONE.containsAll(emptyList()) shouldEqual true
        }

        test("a right taken away is gone and the rest stay, and taking it again changes nothing") {
            val without = CastlingAbilities.ALL - WHITE_KING_SIDE

            without.size shouldEqual 3
            (WHITE_KING_SIDE in without) shouldEqual false
            (WHITE_QUEEN_SIDE in without) shouldEqual true
            (without - WHITE_KING_SIDE) shouldEqual without
            (without - CastlingAbilities.WHITE) shouldEqual CastlingAbilities.BLACK
            (CastlingAbilities.ALL - CastlingAbilities.BLACK) shouldEqual CastlingAbilities.WHITE
        }

        test("rights added one at a time come out in the order of their bits, whatever order they went in") {
            val abilities = CastlingAbilities.NONE + BLACK_QUEEN_SIDE + WHITE_KING_SIDE

            abilities.toList() shouldContainExactly listOf(WHITE_KING_SIDE, BLACK_QUEEN_SIDE)
            abilities.size shouldEqual 2
            (abilities + WHITE_KING_SIDE) shouldEqual abilities
            (CastlingAbilities.WHITE + BLACK_KING_SIDE + BLACK_QUEEN_SIDE) shouldEqual CastlingAbilities.ALL
        }

        test("the difference between two sets of rights is the rights only one of them has") {
            CastlingAbilities.difference(CastlingAbilities.ALL, CastlingAbilities.WHITE) shouldEqual
                CastlingAbilities.BLACK
            CastlingAbilities.difference(CastlingAbilities.WHITE, CastlingAbilities.WHITE) shouldEqual
                CastlingAbilities.NONE
            CastlingAbilities.difference(
                CastlingAbilities.NONE + WHITE_KING_SIDE + BLACK_KING_SIDE,
                CastlingAbilities.NONE + BLACK_KING_SIDE + BLACK_QUEEN_SIDE,
            ) shouldEqual CastlingAbilities.NONE + WHITE_KING_SIDE + BLACK_QUEEN_SIDE
        }

        test("an ability is its index, and its mask is that bit") {
            CastlingAbility[2] shouldEqual BLACK_KING_SIDE
            BLACK_QUEEN_SIDE.mask shouldEqual 0b1000
            WHITE_KING_SIDE.mask shouldEqual 0b0001
            (WHITE_KING_SIDE < BLACK_QUEEN_SIDE) shouldEqual true
        }
    })
