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
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThanOrEqualTo
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.string.shouldContain

/** The Eigenmann Rapid Engine Test as published, read off the classpath. */
private fun eret(): Suite =
    Suite.of(
        checkNotNull(object {}.javaClass.getResourceAsStream("/eret.epd")) { "eret.epd is not on the classpath" }
            .bufferedReader()
            .readText()
    )

internal class EretSuiteTest :
    FunSpec({
        test("the published suite is read in full") {
            val suite = eret()

            suite.records.size shouldEqual 111
            suite.records.first().operand(EPD.ID) shouldEqual "ERET 001 - Entlastung"
            suite.records.last().operand(EPD.ID) shouldContain "ERET 111"
        }

        test("every record names a position and a move that position can play") {
            // This is what makes a rate worth quoting. A record whose FEN or move was wrong would
            // count as a failure for ever after, and nothing else here would notice.
            eret().records.forEach { record ->
                val position = DefaultChess()
                position.load(record)

                val opcode = if (EPD.BEST_MOVE in record) EPD.BEST_MOVE else EPD.AVOID_MOVE
                val moves =
                    record.operands(opcode).flatMap { it.split(',') }.map { it.trim() }.filter { it.isNotEmpty() }

                moves.size shouldBeGreaterThan 0

                moves.forEach { san ->
                    val move = position.legalMoves.get(SAN(san), position)

                    position.legalMoves.contains(move) shouldEqual true
                }
            }
        }

        test("every record asks for exactly one of a move to find or a move to avoid") {
            val records = eret().records

            records.count { EPD.BEST_MOVE in it } shouldEqual 106
            records.count { EPD.AVOID_MOVE in it } shouldEqual 5
            records.count { EPD.BEST_MOVE in it && EPD.AVOID_MOVE in it } shouldEqual 0
        }

        test("the two records carrying a spare field after the position are still read") {
            // Both are written "w q - -", a dash more than a position has room for. Reading either
            // as anything but white to move, castling rights, no en passant, changes the test.
            val records = eret().records

            records[0].fen shouldEqual FEN("r1bqk1r1/1p1p1n2/p1n2pN1/2p1b2Q/2P1Pp2/1PN5/PB4PP/R4RK1 w q - 0 1")
            records[0].operand(EPD.BEST_MOVE) shouldEqual "Rxf4"

            records[4].fen shouldEqual FEN("r3kbnr/1b3ppp/pqn5/1pp1P3/3p4/1BN2N2/PP2QPPP/R1BR2K1 w kq - 0 1")
            records[4].operand(EPD.BEST_MOVE) shouldEqual "Bxf7"
        }
    })

/** Dann Corbit's Silent but Deadly, a set of quiet positions whose answers are never a capture. */
private fun sbd(): Suite =
    Suite.of(
        checkNotNull(object {}.javaClass.getResourceAsStream("/sbd.epd")) { "sbd.epd is not on the classpath" }
            .bufferedReader()
            .readText()
    )

internal class SilentButDeadlySuiteTest :
    FunSpec({
        test("the published suite is read in full") {
            val suite = sbd()

            suite.records.size shouldEqual 134
            suite.records.first().operand(EPD.ID) shouldEqual "sbd.001"
            suite.records.last().operand(EPD.ID) shouldEqual "sbd.134"
        }

        test("a record is read despite the spare semicolon and the bare identifier") {
            // Written "b - - ; bm Qc7; id sbd.001", with a semicolon where the operations start, an
            // identifier that was never quoted and two spaces before it. All three are things a
            // reader meets in the wild.
            val first = sbd().records.first()

            first.fen shouldEqual FEN("1qr3k1/p2nbppp/bp2p3/3p4/3P4/1P2PNP1/P2Q1PBP/1N2R1K1 b - - 0 1")
            first.operand(EPD.BEST_MOVE) shouldEqual "Qc7"
            first.operation(EPD.ID)?.operands?.first()?.quoted shouldEqual false
        }

        test("every record names a position and a move that position can play") {
            sbd().records.forEach { record ->
                val position = DefaultChess()
                position.load(record)

                // Two records write the check marker apart from the move, as "Re8 +". The marker is
                // not a move.
                val moves =
                    record
                        .operands(EPD.BEST_MOVE)
                        .flatMap { it.split(',') }
                        .map { it.trim() }
                        .filter { it.isNotEmpty() && !it.all { mark -> mark == '+' || mark == '#' } }

                moves.size shouldBeGreaterThan 0
                moves.forEach { san ->
                    position.legalMoves.contains(position.legalMoves.get(SAN(san), position)) shouldEqual true
                }
            }
        }

        test("a run of the suite scores every record it read") {
            // Every record here names a best move, so none should be passed over as asking nothing.
            // A marker read as a move would instead throw, and a record dropped would quietly
            // shrink the denominator.
            val result = sbd().run(millisPerPosition = Long.MAX_VALUE, nodes = 20_000)

            result.total shouldEqual 134
            result.skipped shouldEqual 0
        }

        test("half the suite answers with castling, and each one resolves to the castle it names") {
            // The reason this suite is worth having beyond its positions: sixty seven of the
            // hundred and thirty four answer 0-0 or 0-0-0, and many of those positions can castle
            // either way. A matcher that let both notations answer to the same move would score
            // them by coin toss.
            val castling = sbd().records.filter { it.operand(EPD.BEST_MOVE)?.startsWith("O-O") == true }

            castling.size shouldEqual 67

            castling.forEach { record ->
                val position = DefaultChess()
                position.load(record)

                val san = record.operand(EPD.BEST_MOVE)!!
                val move = position.legalMoves.get(SAN(san), position)

                move.type shouldEqual MoveType.CASTLING
                move.to.file shouldEqual if (san == "O-O-O") File.C else File.G
            }
        }
    })

internal class SuiteTest :
    FunSpec({
        // Two positions an engine answers without thinking, so the runner is checked quickly.
        val mateInOne = "6k1/5ppp/8/8/8/8/8/R6K w - - bm Ra8; id \"mate\";"
        val freeQueen = "4k3/8/8/3q4/4B3/8/4P3/4K3 w - - bm Bxd5; id \"queen\";"

        test("a suite is read one record to a line, comments and blanks left out") {
            val suite = Suite.of("$mateInOne\n\n# a heading a published file might carry\n$freeQueen\n")

            suite.records.size shouldEqual 2
            suite.records.map { it.operand(EPD.ID) } shouldEqual listOf("mate", "queen")
        }

        test("a record the engine answers is counted as solved") {
            val result = Suite.of(mateInOne).run(millisPerPosition = 500)

            result.total shouldEqual 1
            result.solved shouldEqual 1
            result.rate shouldEqual 100.0
            result.entries.first().played.toString() shouldEqual "a1a8"
            result.entries.first().id shouldEqual "mate"
        }

        test("a record the engine misses is counted as missed") {
            // The move named is legal but plainly not the one a search picks, so this fails fairly.
            val result = Suite.of("6k1/5ppp/8/8/8/8/8/R6K w - - bm Ra7; id \"wrong\";").run(millisPerPosition = 200)

            result.solved shouldEqual 0
            result.rate shouldEqual 0.0
            result.entries.first().solved shouldEqual false
        }

        test("a record naming a move to avoid is solved by not playing it") {
            val avoided = Suite.of("6k1/5ppp/8/8/8/8/8/R6K w - - am Ra7; id \"avoid\";").run(millisPerPosition = 200)
            val played = Suite.of("6k1/5ppp/8/8/8/8/8/R6K w - - am Ra8; id \"avoid\";").run(millisPerPosition = 200)

            avoided.solved shouldEqual 1
            played.solved shouldEqual 0
        }

        test("several moves may be named, apart or with commas between them") {
            val spaced = Suite.of("6k1/5ppp/8/8/8/8/8/R6K w - - bm Ra7 Ra8; id \"either\";")
            val commas = Suite.of("6k1/5ppp/8/8/8/8/8/R6K w - - bm Ra7, Ra8; id \"either\";")

            spaced.run(millisPerPosition = 200).solved shouldEqual 1
            commas.run(millisPerPosition = 200).solved shouldEqual 1
        }

        test("a record asking for nothing is left out rather than counted against the engine") {
            val result = Suite.of("$mateInOne\n6k1/5ppp/8/8/8/8/8/R6K w - - id \"no question\";").run(200)

            result.total shouldEqual 1
            result.skipped shouldEqual 1
            result.rate shouldEqual 100.0
            result.summary() shouldContain "left out"
        }

        test("a record naming a move its position cannot play says which record it was") {
            val suite = Suite.of("6k1/5ppp/8/8/8/8/8/R6K w - - bm Qxh7; id \"impossible\";")

            val failure = runCatching { suite.run(200) }.exceptionOrNull()

            failure!!.message!! shouldContain "impossible"
        }

        test("the summary says what the rate was bought with") {
            val result = Suite.of("$mateInOne\n$freeQueen").run(millisPerPosition = 300)

            result.solved shouldEqual 2
            result.summary() shouldContain "solved 2 of 2 (100.0%)"
            result.summary() shouldContain "300 ms a position"
            result.nodes shouldBeGreaterThan 0
        }

        test("a report shows every record and then the summary") {
            val result = Suite.of("$mateInOne\n$freeQueen").run(millisPerPosition = 300)
            val report = result.report()

            report shouldContain "ok"
            report shouldContain "mate"
            report shouldContain "queen"
            report.lines().last() shouldEqual result.summary()
        }

        test("each position is searched on its own, not on what the one before it left behind") {
            // The same position twice. Were the table carried over, the second would be answered
            // out of the first and cost nothing, flattering every suite with a repeated motif.
            val result = Suite.of("$mateInOne\n$mateInOne").run(millisPerPosition = 300)

            result.entries.size shouldEqual 2
            result.entries.forEach { it.nodes shouldBeGreaterThan 0 }
        }

        test("a run bounded by nodes gives the same answer every time") {
            // The point of counting nodes rather than milliseconds: the same question asked twice,
            // or asked on another machine, or asked while something else is running, comes back the
            // same.
            val suite = Suite.of("$mateInOne\n$freeQueen")

            fun run() = suite.run(millisPerPosition = Long.MAX_VALUE, nodes = 200_000)

            val first = run()
            val second = run()

            second.solved shouldEqual first.solved
            second.nodes shouldEqual first.nodes
            second.entries.map { it.played } shouldEqual first.entries.map { it.played }
            second.entries.map { it.depth } shouldEqual first.entries.map { it.depth }
        }

        test("the summary says which budget bought the rate") {
            val byNodes = Suite.of(freeQueen).run(millisPerPosition = Long.MAX_VALUE, nodes = 50_000)
            val byClock = Suite.of(freeQueen).run(millisPerPosition = 200)
            val byBoth = Suite.of(freeQueen).run(millisPerPosition = 200, nodes = 50_000)

            byNodes.budget() shouldEqual "50000 nodes a position"
            byClock.budget() shouldEqual "200 ms a position"
            byBoth.budget() shouldEqual "50000 nodes and 200 ms a position"
            byNodes.summary() shouldContain "at 50000 nodes a position"
        }

        test("a budget bought on several threads says so, since only one thread can be reproduced") {
            val result = Suite.of(freeQueen).run(millisPerPosition = Long.MAX_VALUE, nodes = 50_000, threads = 4)

            // What each thread was given, not what they shared out between them.
            result.budget() shouldEqual "50000 nodes a position on each of 4 threads"
            result.solved shouldEqual 1
        }

        test("the time a position is given is the time it takes") {
            val result = Suite.of(freeQueen).run(millisPerPosition = 200)

            result.entries.first().millis shouldBeLessThanOrEqualTo 5_000
        }
    })
