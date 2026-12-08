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

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withTests
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.equals.shouldNotEqual

// The first Bratko Kopec position, which is the shape almost every published test suite is in.
private const val BRATKO_KOPEC = "1k1r4/pp1b1R2/3q2pp/4p3/2B5/4Q3/PPP2B2/2K5 b - - bm Qd1+; id \"BK.01\";"

private const val BARE_KINGS = "8/8/8/8/8/8/8/K6k w - -"

internal class EPDPositionTest :
    FunSpec({
        test("the position is read by the FEN class, clocks and all") {
            EPD(BRATKO_KOPEC).fen shouldEqual FEN("1k1r4/pp1b1R2/3q2pp/4p3/2B5/4Q3/PPP2B2/2K5 b - - 0 1")
        }

        test("a record that says nothing of its clocks starts them where a game starts them") {
            val position = DefaultPosition()

            position.load(EPD("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"))

            position.halfMoveClock shouldEqual 0
            position.fullMoveCount shouldEqual 1
        }

        test("the clock operations become the fields a FEN keeps them in") {
            val epd = EPD("$BARE_KINGS hmvc 37; fmvn 120;")
            val position = DefaultPosition()

            position.load(epd)

            position.halfMoveClock shouldEqual 37
            position.fullMoveCount shouldEqual 120
            epd.fen shouldEqual FEN("8/8/8/8/8/8/8/K6k w - - 37 120")
        }

        test("a clock written as something other than a number is left at its default") {
            EPD("$BARE_KINGS hmvc x; fmvn;").fen shouldEqual FEN("8/8/8/8/8/8/8/K6k w - - 0 1")
        }

        test("a record sets a board up the way the same position written as a FEN does") {
            val fromEpd = DefaultChess()
            val fromFen = DefaultChess()

            fromEpd.load(EPD(BRATKO_KOPEC))
            fromFen.load(FEN("1k1r4/pp1b1R2/3q2pp/4p3/2B5/4Q3/PPP2B2/2K5 b - - 0 1"))

            fromEpd.zobristKey shouldEqual fromFen.zobristKey
            fromEpd.legalMoves.map { it.toString() } shouldEqual fromFen.legalMoves.map { it.toString() }
        }

        test("the en passant square survives the trip") {
            val position = DefaultPosition()

            position.load(EPD("rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6 id \"ep\";"))

            position.enPassantSquare shouldEqual Square.f6
            position.castlingAbilities.contains(CastlingAbility.WHITE_KING_SIDE) shouldEqual true
        }
    })

internal class EPDOperationTest :
    FunSpec({
        test("an operation is read as an opcode and what follows it") {
            val epd = EPD(BRATKO_KOPEC)

            epd.operations.map { it.opcode } shouldEqual listOf(EPD.BEST_MOVE, EPD.ID)
            epd.operand(EPD.BEST_MOVE) shouldEqual "Qd1+"
            epd.operand(EPD.ID) shouldEqual "BK.01"
        }

        test("an opcode the record does not mention is nothing rather than a failure") {
            val epd = EPD(BRATKO_KOPEC)

            epd.operation(EPD.AVOID_MOVE) shouldEqual null
            epd.operand(EPD.AVOID_MOVE) shouldEqual null
            epd.operands(EPD.AVOID_MOVE) shouldEqual listOf<String>()
            (EPD.AVOID_MOVE in epd) shouldEqual false
            (EPD.BEST_MOVE in epd) shouldEqual true
        }

        test("an operation may be given several operands") {
            val epd = EPD("$BARE_KINGS bm Rd1 Rd2; pv e2e4 e7e5 g1f3;")

            epd.operands(EPD.BEST_MOVE) shouldEqual listOf("Rd1", "Rd2")
            epd.operands("pv") shouldEqual listOf("e2e4", "e7e5", "g1f3")
        }

        test("an operation may be given none at all") {
            val epd = EPD("$BARE_KINGS noop; draw_reject;")

            epd.operations shouldEqual listOf(EPD.Operation("noop"), EPD.Operation("draw_reject"))
            ("noop" in epd) shouldEqual true
        }

        test("a quoted operand may hold blanks, which is the point of quoting it") {
            val epd = EPD("$BARE_KINGS id \"Fine #70\"; c0 \"White to move wins\";")

            epd.operand(EPD.ID) shouldEqual "Fine #70"
            epd.operand("c0") shouldEqual "White to move wins"
        }

        test("a semicolon inside a string does not end the operation") {
            val epd = EPD("$BARE_KINGS c0 \"first; second\"; id \"after\";")

            epd.operand("c0") shouldEqual "first; second"
            epd.operand(EPD.ID) shouldEqual "after"
        }

        test("a backslash lets a string hold a quote or a backslash") {
            val epd = EPD("""$BARE_KINGS c0 "say \"this\""; c1 "a\\b";""")

            epd.operand("c0") shouldEqual """say "this""""
            epd.operand("c1") shouldEqual """a\b"""
        }

        test("whether an operand was quoted is remembered") {
            val epd = EPD("$BARE_KINGS bm Rd1; id \"short\";")

            epd.operation(EPD.BEST_MOVE)?.operands?.first()?.quoted shouldEqual false
            epd.operation(EPD.ID)?.operands?.first()?.quoted shouldEqual true
        }

        withTests(
            nameFn = { "a record written as ${it.first} is read the same way" },
            listOf(
                // A missing last semicolon, which the end of the record ends anyway.
                "$BARE_KINGS bm Rd1" to listOf("Rd1"),
                // Blanks where a reader might not expect them.
                "$BARE_KINGS   bm   Rd1  ;" to listOf("Rd1"),
                // A semicolon standing on its own, leaving an operation with nothing in it.
                "$BARE_KINGS ; bm Rd1;;" to listOf("Rd1"),
            ),
        ) { (record, operands) ->
            val epd = EPD(record)

            epd.operations.size shouldEqual 1
            epd.operands(EPD.BEST_MOVE) shouldEqual operands
        }
    })

internal class EPDWritingTest :
    FunSpec({
        test("a record is held as it was written") {
            EPD(BRATKO_KOPEC).toString() shouldEqual BRATKO_KOPEC
            EPD(BRATKO_KOPEC).string shouldEqual BRATKO_KOPEC
        }

        test("two records of the same text are the same record") {
            EPD(BRATKO_KOPEC) shouldEqual EPD(BRATKO_KOPEC)
            (EPD(BRATKO_KOPEC) == EPD(BARE_KINGS)) shouldEqual false
            EPD(BARE_KINGS).compareTo(EPD(BRATKO_KOPEC)) shouldEqual BARE_KINGS.compareTo(BRATKO_KOPEC)
        }

        withTests(
            nameFn = { "an operation of ${it.first} is written as ${it.second}" },
            listOf(
                EPD.Operation("noop") to "noop;",
                EPD.Operation(EPD.BEST_MOVE, listOf(EPD.Operand("Rd1"))) to "bm Rd1;",
                EPD.Operation(EPD.BEST_MOVE, listOf(EPD.Operand("Rd1"), EPD.Operand("Rd2"))) to "bm Rd1 Rd2;",
                EPD.Operation(EPD.ID, listOf(EPD.Operand("short", quoted = true))) to "id \"short\";",
                EPD.Operation(EPD.ID, listOf(EPD.Operand("a; b", quoted = true))) to "id \"a; b\";",
                EPD.Operation("c0", listOf(EPD.Operand("""say "this"""", quoted = true))) to """c0 "say \"this\"";""",
                EPD.Operation("c1", listOf(EPD.Operand("""a\b""", quoted = true))) to """c1 "a\\b";""",
            ),
        ) { (operation, written) ->
            operation.toString() shouldEqual written
        }

        test("operations written out and read back are the operations they started as") {
            // The two directions have to agree about quoting and escaping, which is the only
            // thing that lets an operation holding a quote or a semicolon survive being written.
            val operations =
                listOf(
                    EPD.Operation(EPD.BEST_MOVE, listOf(EPD.Operand("Rd1"), EPD.Operand("Rd2"))),
                    EPD.Operation(EPD.ID, listOf(EPD.Operand("""a "quoted"; tricky \ name""", quoted = true))),
                    EPD.Operation("noop"),
                )

            val epd = EPD("$BARE_KINGS ${operations.joinToString(" ")}")

            epd.operations shouldEqual operations
        }

        withTests(
            nameFn = { "a FEN of ${it.first} becomes the record ${it.second}" },
            listOf(
                "1k1r4/pp1b1R2/3q2pp/4p3/2B5/4Q3/PPP2B2/2K5 b - - 12 34" to
                    "1k1r4/pp1b1R2/3q2pp/4p3/2B5/4Q3/PPP2B2/2K5 b - - hmvc 12; fmvn 34;",
                // A FEN that stops at the four fields a record has room for leaves nothing to
                // carry.
                "8/8/8/8/8/8/8/K6k w - -" to BARE_KINGS,
            ),
        ) { (fen, record) ->
            FEN(fen).toEPD().toString() shouldEqual record
        }

        test("a position hands back a record of itself") {
            val position = DefaultPosition()
            position.load(FEN("1k1r4/pp1b1R2/3q2pp/4p3/2B5/4Q3/PPP2B2/2K5 b - - 12 34"))

            val epd = position.toEPD()

            // The clocks a FEN keeps in fields are written out as the operations a record uses.
            epd.toString() shouldEqual "1k1r4/pp1b1R2/3q2pp/4p3/2B5/4Q3/PPP2B2/2K5 b - - hmvc 12; fmvn 34;"
            epd.fen shouldEqual position.toFEN()
        }
    })

internal class EPDFailureTest :
    FunSpec({
        withTests(
            nameFn = { "a record missing its position fields is refused: \"$it\"" },
            listOf("", "   ", "8/8/8/8/8/8/8/K6k", "8/8/8/8/8/8/8/K6k w", "8/8/8/8/8/8/8/K6k w -", "bm Rd1;"),
        ) { record ->
            // Nothing is read until something is asked for, as with a FEN, so the record itself is
            // built happily.
            shouldThrow<IllegalArgumentException> { EPD(record).fen }
            shouldThrow<IllegalArgumentException> { EPD(record).operations }
        }

        test("a string that is never closed is refused") {
            shouldThrow<IllegalArgumentException> { EPD("$BARE_KINGS id \"never ends").operations }
            shouldThrow<IllegalArgumentException> { EPD("$BARE_KINGS id \"never ends").fen }
        }

        test("a position that is not a position is still refused by the FEN class") {
            shouldThrow<IllegalArgumentException> { EPD("nonsense w - - id \"bad\";").fill(DefaultPosition()) }
        }

        test("a FEN too short to describe a position cannot be made a record of") {
            shouldThrow<IllegalArgumentException> { FEN("8/8/8/8/8/8/8/K6k w").toEPD() }
        }
    })

internal class EPDSuiteTest :
    FunSpec({
        test("a suite record gives up both a position to search and the move it is looking for") {
            val position = DefaultChess()
            val epd = EPD(BRATKO_KOPEC)

            position.load(epd)

            // The whole point of the format: the board is set up, and the move written beside it
            // is one this position can actually play.
            val expected = position.legalMoves.get(SAN(epd.operand(EPD.BEST_MOVE)!!), position)

            expected.toString() shouldEqual "d6d1"
            position.legalMoves.map { it.toString() } shouldContain "d6d1"
            epd.operand(EPD.ID) shouldEqual "BK.01"
        }

        test("a run of records is read one line at a time") {
            val suite =
                """
                2rr3k/pp3pp1/1nnqbN1p/3pN3/2pP4/2P3Q1/PPB4P/R4RK1 w - - bm Qg6; id "WAC.001";
                8/7p/5k2/5p2/p1p2P2/Pr1pPK2/1P1R3P/8 b - - bm Rxb2; id "WAC.002";
                5rk1/1ppb3p/p1pb4/6q1/3P1p1r/2P1R2P/PP1BQ1P1/5RKN w - - bm Rg3; id "WAC.003";
                """
                    .trimIndent()

            val records = suite.lines().map { EPD(it) }

            records.map { it.operand(EPD.ID) } shouldEqual listOf("WAC.001", "WAC.002", "WAC.003")

            // Every one of them describes a position whose named move is a move it can play.
            records.forEach { epd ->
                val position = DefaultPosition()
                position.load(epd)

                position.legalMoves.get(SAN(epd.operand(EPD.BEST_MOVE)!!), position) shouldNotEqual Move.NONE
            }
        }
    })
