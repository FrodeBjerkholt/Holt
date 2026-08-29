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

import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withTests
import io.kotest.matchers.equals.shouldEqual

internal class AttacksFromTest :
    FunSpec({
        withTests(
            nameFn = { "Attacks from ${it.second} for a position from FEN = ${it.first}" },
            Triple(
                FEN("8/8/8/2r5/3P4/8/8/8 w - -"),
                Square.c5,
                0b00000100_00000100_00000100_11111011_00000100_00000100_00000100_00000100UL
            ),
            Triple(
                FEN("7q/8/5b2/4p3/8/8/8/8 w - -"),
                Square.e5,
                0b00101000_00000000_00000000_00000000UL
            ),
            Triple(
                FEN("1k1r3q/1ppn3p/p4b2/4p3/8/P2N2P1/1PP1R1BP/2K1Q3 w - -"),
                Square.e5,
                0b00101000_00000000_00000000_00000000UL
            ),
            Triple(
                FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"),
                Square.f2,
                0b01010000_00000000_00000000UL
            ),
            Triple(
                FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"),
                Square.e3,
                0b00000000UL
            ),
        ) { (fen, square, attacksTo) ->
            val position = PositionWithAttackDefendMaps()
            position.load(fen)
            position.load(fen)
            val actual = position.attackDefendMaps.attacksFrom(square).toULong()
            actual shouldEqual attacksTo
        }
    })

internal class AttacksToTest :
    FunSpec({
        withTests(
            nameFn = { "Attacks to ${it.second} for a position from FEN = ${it.first}" },
            Triple(
                FEN("8/8/8/2r5/3P4/8/8/8 w - -"),
                Square.c5,
                0b00000000_00000000_00000000_00000000_00001000_00000000_00000000_00000000UL
            ),
            Triple(
                FEN("7q/8/5b2/4p3/8/8/8/8 w - -"),
                Square.e5,
                0b00000000_00000000_00100000_00000000_00000000_00000000_00000000_00000000UL
            ),
            Triple(
                FEN("1k1r3q/1ppn3p/p4b2/4p3/8/P2N2P1/1PP1R1BP/2K1Q3 w - -"),
                Square.e5,
                0b00000000_00001000_00100000_00000000_00000000_00001000_00010000_00000000UL
            ),
            Triple(
                FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"),
                Square.f2,
                0b00000000_00000000_00000000_00000100_00000000_00000000_00010000_01100000UL
            ),
            Triple(
                FEN("3Q4/1B6/4PB2/2Pk4/P1p1P3/2N5/3R4/3R1N2 w - -"),
                Square.d5,
                0b00001000_00000010_00000000_00000000_00010000_00000100_00001000_00000000UL
            ),
        ) { (fen, square, attacksTo) ->
            val position = PositionWithAttackDefendMaps()
            position.load(fen)
            val actual = position.attackDefendMaps.attacksTo(square).toULong()
            actual shouldEqual attacksTo
        }
    })

private class PositionWithAttackDefendMaps : DefaultPosition() {

    val attackDefendMaps: IncrementalAttackDefendMaps = CachedAttackDefendMaps(this)

    override fun placePiece(piece: Piece, square: Square) {
        super.placePiece(piece, square)
        attackDefendMaps.placePiece(piece, square)
    }

    override fun removePiece(piece: Piece, square: Square) {
        super.removePiece(piece, square)
        attackDefendMaps.removePiece(piece, square)
    }

    override inline var enPassantSquare: Square
        inline get() = super.enPassantSquare
        inline set(value) {
            super.enPassantSquare = value
            attackDefendMaps.setEnPassantSquare(super.enPassantSquare)
        }
}


