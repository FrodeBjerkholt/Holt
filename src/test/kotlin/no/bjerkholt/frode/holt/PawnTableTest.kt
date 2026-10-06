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
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.ints.shouldBeLessThan
import no.bjerkholt.frode.holt.Square.Companion.a2
import no.bjerkholt.frode.holt.Square.Companion.d4
import no.bjerkholt.frode.holt.Square.Companion.e4
import no.bjerkholt.frode.holt.Square.Companion.e5
import no.bjerkholt.frode.holt.Square.Companion.h7

/**
 * The pawn table remembers what the pawn structure was worth under a key made of the pawns alone, so the key must move
 * only with pawns and the table must hand back exactly what was put in.
 */
internal class PawnTableTest :
    FunSpec({
        test("the pawn key moves with a pawn and moves back when it is taken off again") {
            val key = PawnKey().toggle(Piece.WHITE_PAWN, e4)

            (key == PawnKey()) shouldEqual false
            key.toggle(Piece.WHITE_PAWN, e4) shouldEqual PawnKey()
            // The order the pawns go on in does not matter, as the key is an exclusive or.
            PawnKey().toggle(Piece.BLACK_PAWN, e5).toggle(Piece.WHITE_PAWN, e4) shouldEqual
                key.toggle(Piece.BLACK_PAWN, e5)
        }

        test("a black pawn and a white pawn on the same square are different keys") {
            PawnKey().toggle(Piece.WHITE_PAWN, e4).key shouldEqual Polyglot().togglePiece(e4, Piece.WHITE_PAWN).key
            (PawnKey().toggle(Piece.WHITE_PAWN, e4) == PawnKey().toggle(Piece.BLACK_PAWN, e4)) shouldEqual false
        }

        test("a piece that is not a pawn leaves the key alone") {
            val key = PawnKey().toggle(Piece.WHITE_PAWN, e4)

            listOf(Piece.WHITE_KNIGHT, Piece.BLACK_QUEEN, Piece.WHITE_KING, Piece.BLACK_ROOK).forEach {
                key.toggle(it, d4) shouldEqual key
            }
        }

        test("the files a set of pawns stands on are folded into one byte") {
            PawnTable.filesOf(Bitboard.empty) shouldEqual 0
            PawnTable.filesOf(a2.toBitboard()) shouldEqual 0b00000001
            PawnTable.filesOf(h7.toBitboard()) shouldEqual 0b10000000
            PawnTable.filesOf(a2.toBitboard() or e4.toBitboard() or e5.toBitboard()) shouldEqual 0b00010001
            PawnTable.filesOf(Rank.TWO.toBitboard()) shouldEqual 0xFF
            PawnTable.filesOf(File.D.toBitboard()) shouldEqual 0b00001000
        }

        test("a slot is the low bits of the key, so every key has a slot in the table") {
            val table = PawnTable()

            table.slotFor(PawnKey(0L)) shouldEqual 0
            table.slotFor(PawnKey(PawnTable.MASK)) shouldEqual PawnTable.SIZE - 1
            table.slotFor(PawnKey(-1L)) shouldEqual PawnTable.SIZE - 1
            table.slotFor(PawnKey(PawnTable.SIZE.toLong())) shouldEqual 0
            table.slotFor(PawnKey().toggle(Piece.WHITE_PAWN, e4)) shouldBeLessThan PawnTable.SIZE
        }

        test("what is stored under a key is what comes back, and another key does not hold it") {
            val table = PawnTable()
            val key = PawnKey().toggle(Piece.WHITE_PAWN, e4)
            val slot = table.slotFor(key)

            table.holds(slot, key) shouldEqual false

            table.store(
                slot,
                key,
                middlegame = 17,
                endgame = -23,
                white = e4.toBitboard(),
                black = h7.toBitboard(),
                whiteFiles = 0b00010000,
                blackFiles = 0b10000000,
                majorities = PawnTable.QUEENSIDE or PawnTable.KINGSIDE,
            )

            table.holds(slot, key) shouldEqual true
            table.holds(slot, PawnKey(key.key + 1)) shouldEqual false
            table.middlegameAt(slot) shouldEqual 17
            table.endgameAt(slot) shouldEqual -23
            table.whitePassedAt(slot) shouldEqual e4.toBitboard()
            table.blackPassedAt(slot) shouldEqual h7.toBitboard()
            table.whiteFilesAt(slot) shouldEqual 0b00010000
            table.blackFilesAt(slot) shouldEqual 0b10000000
            table.majoritiesAt(slot) shouldEqual 3
        }

        test("the files and the majorities are found by colour, each colour its own, with no question asked which") {
            val table = PawnTable()
            val key = PawnKey().toggle(Piece.WHITE_PAWN, e4)
            val slot = table.slotFor(key)

            table.store(
                slot,
                key,
                middlegame = 0,
                endgame = 0,
                white = Bitboard.empty,
                black = Bitboard.empty,
                whiteFiles = 0b00010000,
                blackFiles = 0b10000000,
                majorities = PawnTable.KINGSIDE or (PawnTable.QUEENSIDE shl 2),
            )

            table.filesAt(slot, Color.WHITE) shouldEqual 0b00010000
            table.filesAt(slot, Color.BLACK) shouldEqual 0b10000000
            table.filesAt(slot, Color.WHITE) shouldEqual table.whiteFilesAt(slot)
            table.filesAt(slot, Color.BLACK) shouldEqual table.blackFilesAt(slot)

            table.majoritiesAt(slot, Color.WHITE) shouldEqual PawnTable.KINGSIDE
            table.majoritiesAt(slot, Color.BLACK) shouldEqual PawnTable.QUEENSIDE

            // A slot is told apart from its neighbour, since two colours share each pair of cells.
            table.filesAt(slot + 1, Color.WHITE) shouldEqual 0
            table.filesAt(slot + 1, Color.BLACK) shouldEqual 0
        }

        test("a newer entry in the same slot replaces the older one") {
            val table = PawnTable()
            val first = PawnKey().toggle(Piece.WHITE_PAWN, e4)
            val second = PawnKey(first.key xor (1L shl 40)) // the same slot, another key
            val slot = table.slotFor(first)

            table.slotFor(second) shouldEqual slot

            table.store(slot, first, 1, 2, Bitboard.empty, Bitboard.empty, 0, 0, 0)
            table.store(slot, second, 3, 4, Bitboard.full, Bitboard.full, 0xFF, 0xFF, PawnTable.KINGSIDE)

            table.holds(slot, first) shouldEqual false
            table.holds(slot, second) shouldEqual true
            table.middlegameAt(slot) shouldEqual 3
            table.endgameAt(slot) shouldEqual 4
            table.whitePassedAt(slot) shouldEqual Bitboard.full
            table.majoritiesAt(slot) shouldEqual PawnTable.KINGSIDE
        }
    })
