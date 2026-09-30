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

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withTests
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.equals.shouldEqual

/**
 * The pieces, their types, the colours, files and ranks are all small integers with letters on them, and the FEN and
 * SAN readers lean on the letters going both ways.
 */
internal class PieceTest :
    FunSpec({
        withTests(
            nameFn = { "the letter ${it} is a piece and the piece writes itself as the letter" },
            Piece.LETTERS.toList(),
        ) { letter ->
            val piece = Piece.fromLetter(letter)

            piece.toString() shouldEqual letter.toString()
            piece.isWhite shouldEqual letter.isUpperCase()
            piece.color shouldEqual if (letter.isUpperCase()) Color.WHITE else Color.BLACK
            // A pawn has no letter in SAN, so its type is not read from one.
            piece.type shouldEqual if (letter.uppercaseChar() == 'P') PieceType.PAWN else PieceType.fromLetter(letter)
            piece.type.toPiece(piece.color) shouldEqual piece
        }

        test("a letter that is no piece is refused") {
            shouldThrow<IllegalArgumentException> { Piece.fromLetter('x') }
            shouldThrow<IllegalArgumentException> { Piece.fromLetter('-') }
        }

        test("no piece writes itself as a dash") { Piece.NONE.toString() shouldEqual "-" }

        test("the pieces are laid out black then white in the order of the types") {
            Piece.BLACK_PAWN shouldEqual Piece[0]
            Piece.WHITE_KING shouldEqual Piece[11]
            Piece.NONE.index shouldEqual 12
            (Piece.BLACK_PAWN < Piece.WHITE_PAWN) shouldEqual true
            (Piece.WHITE_PAWN < Piece.BLACK_KNIGHT) shouldEqual true
        }

        test("a type is coloured into a piece either way round") {
            PieceType.KNIGHT.toWhitePiece() shouldEqual Piece.WHITE_KNIGHT
            PieceType.KNIGHT.toBlackPiece() shouldEqual Piece.BLACK_KNIGHT
            (PieceType.QUEEN color Color.WHITE) shouldEqual Piece.WHITE_QUEEN
            (PieceType.QUEEN color Color.BLACK) shouldEqual Piece.BLACK_QUEEN
            Piece.WHITE_ROOK.type shouldEqual PieceType.ROOK
            Piece.BLACK_BISHOP.type shouldEqual PieceType.BISHOP
        }

        test("a type reads its letter in either case and takes none to mean a pawn") {
            PieceType.fromLetter(null) shouldEqual PieceType.PAWN
            PieceType.fromLetter('N') shouldEqual PieceType.KNIGHT
            PieceType.fromLetter('n') shouldEqual PieceType.KNIGHT
            PieceType.fromLetter('k') shouldEqual PieceType.KING
            PieceType.PAWN.toString() shouldEqual ""
            PieceType.KING.toString() shouldEqual "K"
            (PieceType.PAWN < PieceType.KING) shouldEqual true
        }

        test("a colour is read from the FEN letter and written back as it") {
            Color.fromFen("w") shouldEqual Color.WHITE
            Color.fromFen("b") shouldEqual Color.BLACK
            Color.fromFen('w') shouldEqual Color.WHITE
            Color.fromFen('b') shouldEqual Color.BLACK
            Color.WHITE.fen shouldEqual 'w'
            Color.BLACK.fen shouldEqual 'b'
            Color(true) shouldEqual Color.WHITE
            Color(false) shouldEqual Color.BLACK
            (Color.BLACK < Color.WHITE) shouldEqual true
            shouldThrow<IllegalArgumentException> { Color.fromFen("white") }
        }

        test("a file is read from its letter in either case, or from nothing at all") {
            File['e'] shouldEqual File.E
            File['E'] shouldEqual File.E
            File["h"] shouldEqual File.H
            File[null as String?] shouldEqual null
            File[3] shouldEqual File.D
            File.A.toString() shouldEqual "a"
            File.H.toString() shouldEqual "h"
            (File.A + 2) shouldEqual File.C
            (File.A < File.B) shouldEqual true
            File.NONE.index shouldEqual 8
        }

        test("a rank is read from its digit and counts from one") {
            Rank['1'] shouldEqual Rank.ONE
            Rank['8'] shouldEqual Rank.EIGHT
            Rank[3] shouldEqual Rank.FOUR
            Rank.ONE.toString() shouldEqual "1"
            Rank.EIGHT.toString() shouldEqual "8"
            Rank.NONE.index shouldEqual 8
        }

        test("an array of pieces is read and written by index") {
            val array = PieceArray(3) { Piece[it] }

            array[0] shouldEqual Piece.BLACK_PAWN
            array[2] shouldEqual Piece.BLACK_KNIGHT
            array.size shouldEqual 3
            array.isEmpty() shouldEqual false
            (Piece.WHITE_PAWN in array) shouldEqual true
            (Piece.WHITE_KING in array) shouldEqual false
            array.containsAll(listOf(Piece.BLACK_PAWN, Piece.BLACK_KNIGHT)) shouldEqual true

            array[1] = Piece.NONE

            array.toList() shouldContainExactly listOf(Piece.BLACK_PAWN, Piece.NONE, Piece.BLACK_KNIGHT)
            PieceArray(0).isEmpty() shouldEqual true
        }
    })
