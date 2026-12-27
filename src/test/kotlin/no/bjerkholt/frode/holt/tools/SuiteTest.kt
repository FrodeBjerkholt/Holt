/*
* This file is part of Holt, a UCI chess engine written in Kotlin.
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
* MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
* GNU General Public License for more details.
*
* You should have received a copy of the GNU General Public License
* along with this program. If not, see <https://www.gnu.org/licenses/>.
*/
package no.bjerkholt.frode.holt.tools

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThanOrEqualTo
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.string.shouldContain
import kotlin.math.abs
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.EPD
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.File
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveType
import no.bjerkholt.frode.holt.core.SAN
import no.bjerkholt.frode.holt.core.load
import no.bjerkholt.frode.holt.core.parse
import no.bjerkholt.frode.holt.search.SearchBudget
import no.bjerkholt.frode.holt.search.TimeLimits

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
            val result = sbd().run(SearchBudget(nodes = 20_000))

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
                move.landing.file shouldEqual if (san == "O-O-O") File.C else File.G
            }
        }
    })

/**
 * The Strategic Test Suite of Dann Corbit and Swaminathan, read off the classpath.
 *
 * Fifteen hundred positions in fifteen themes of a hundred, taken from the LAN v3 file published at
 * github.com/fsmosca/STS-Rating. It asks a different question from the other suites here. Those name one move and
 * count whether it was found; this one names several and says what each is worth, so a run of it measures not how
 * often the engine is right but how badly it is wrong when it is not.
 */
private fun sts(): Suite =
    Suite.of(
        checkNotNull(object {}.javaClass.getResourceAsStream("/sts.epd")) { "sts.epd is not on the classpath" }
            .bufferedReader()
            .readText()
    )

internal class StrategicSuiteTest :
    FunSpec({
        test("the published suite is read in full") {
            val suite = sts()

            suite.records.size shouldEqual 1500
            suite.records.first().operand(EPD.ID) shouldEqual "STS(v1.0) Undermine.001"
            suite.records.last().operand(EPD.ID) shouldContain "STS(v15.0)"
        }

        test("every record names a position, a best move and a list of scored moves it can play") {
            // The same guard the other suites have, and it earns its keep here: fifteen hundred
            // records resolved through the same notation reader the engine answers in, any one of
            // which would otherwise count against the engine for ever if it were misread.
            sts().records.forEach { record ->
                val position = DefaultChess()
                position.load(record)

                val best =
                    checkNotNull(record.operand(EPD.BEST_MOVE)) { "${record.operand(EPD.ID)} names no best move" }
                position.legalMoves.contains(position.legalMoves.get(SAN(best), position)) shouldEqual true

                val scored = record.operands(EPD.SCORED_MOVES).flatMap { it.split(',') }.map { it.trim() }
                scored.size shouldBeGreaterThan 0

                scored.forEach { entry ->
                    val move = entry.substringBeforeLast('=').trim()
                    val points = entry.substringAfterLast('=').trim().toInt()

                    points shouldBeGreaterThan 0
                    points shouldBeLessThanOrEqualTo 10
                    position.legalMoves.contains(position.legalMoves.get(SAN(move), position)) shouldEqual true
                }
            }
        }

        test("every record offers ten points and names the move that wins them") {
            sts().records.forEach { record ->
                val position = DefaultChess()
                position.load(record)

                // Resolved to moves rather than compared as text. One record of the fifteen
                // hundred writes its scored moves in long notation, "Bg7f8" where its best move
                // says "Bf8", and the two are the same move: a long move is only a short one with
                // the square it came from left in, which is what disambiguation already is.
                val points =
                    record
                        .operands(EPD.SCORED_MOVES)
                        .flatMap { it.split(',') }
                        .associate {
                            val san = SAN(it.substringBeforeLast('=').trim())

                            position.legalMoves.get(san, position) to it.substringAfterLast('=').trim().toInt()
                        }

                val best = position.legalMoves.get(SAN(record.operand(EPD.BEST_MOVE)!!), position)

                points.values.max() shouldEqual 10
                points[best] shouldEqual 10
            }
        }

        test("the suite divides into the themes it was written in") {
            val themes = sts().records.mapNotNull { it.operand(EPD.ID) }.map { it.substringBeforeLast('.') }.toSet()

            // Sixteen and not fifteen: one record of the knight theme writes the same three words
            // in a different order from the other ninety nine, which is the published file's doing
            // and not the reader's. It costs that theme one position out of its hundred and is
            // left alone rather than tidied, since a suite edited to read better is not the suite
            // anybody else ran.
            themes.size shouldEqual 16
            themes.count { it.startsWith("STS(v3.0) Knight Outposts") } shouldEqual 2
        }

        test("the published rating regression is applied as the project that publishes it applies it") {
            // A hundred of a hundred and a half of a hundred, checked against the line by hand,
            // so that a transcription slip in either constant shows up here rather than as an
            // engine quietly reporting itself three hundred points stronger than it is.
            fun scored(points: Int) =
                SuiteResult(
                    listOf(SuiteEntry("x.001", "", Move.NONE, false, Depth(1), 1, 1, points = points, available = 10)),
                    0,
                    SearchBudget(),
                )

            val full = scored(10)
            val half = scored(5)

            full.score shouldEqual 100.0
            full.rating() shouldEqual 44.523 * 100 - 242.85
            half.rating() shouldEqual 44.523 * 50 - 242.85
        }

        test("a run scores what was played rather than only whether it was right") {
            // The first ten, at a budget small enough to be a test rather than a benchmark.
            val result = Suite(sts().records.take(10)).run(SearchBudget(nodes = 20_000))

            result.total shouldEqual 10
            result.skipped shouldEqual 0
            result.scored shouldEqual true
            result.available shouldEqual 100

            // Every entry either played a move the record named, and scored it, or played one it
            // did not and scored nothing.
            result.entries.forEach { entry ->
                entry.available shouldEqual 10
                entry.points shouldBeLessThanOrEqualTo 10
                entry.solved shouldEqual (entry.points == 10)
            }

            result.points shouldEqual result.entries.sumOf { it.points }
            result.summary() shouldContain "scored ${result.points} of 100"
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
            val result = Suite.of(mateInOne).run(SearchBudget(time = TimeLimits(maxMillis = 500)))

            result.total shouldEqual 1
            result.solved shouldEqual 1
            result.rate shouldEqual 100.0
            result.entries.first().played.toString() shouldEqual "a1a8"
            result.entries.first().id shouldEqual "mate"
        }

        test("a record whose answer is a castle marked as a mate is read and solved") {
            // The mark made the record one RunSuite could not read, and the whole run stopped on
            // it. Castling is the only mate here: the king on c1 takes c2 from the king on d3,
            // where Rd1 would leave it there to go to.
            val castle = "8/8/8/8/2p5/2pkp1N1/8/R3K3 w Q - bm O-O-O#; id \"castle\";"
            val result = Suite.of(castle).run(SearchBudget(time = TimeLimits(maxMillis = 500)))

            result.total shouldEqual 1
            result.solved shouldEqual 1
            result.entries.first().played.toString() shouldEqual "e1c1"
        }

        test("a record the engine misses is counted as missed") {
            // The move named is legal but plainly not the one a search picks, so this fails fairly.
            val result =
                Suite.of("6k1/5ppp/8/8/8/8/8/R6K w - - bm Ra7; id \"wrong\";")
                    .run(SearchBudget(time = TimeLimits(maxMillis = 200)))

            result.solved shouldEqual 0
            result.rate shouldEqual 0.0
            result.entries.first().solved shouldEqual false
        }

        test("a record naming a move to avoid is solved by not playing it") {
            val avoided =
                Suite.of("6k1/5ppp/8/8/8/8/8/R6K w - - am Ra7; id \"avoid\";")
                    .run(SearchBudget(time = TimeLimits(maxMillis = 200)))
            val played =
                Suite.of("6k1/5ppp/8/8/8/8/8/R6K w - - am Ra8; id \"avoid\";")
                    .run(SearchBudget(time = TimeLimits(maxMillis = 200)))

            avoided.solved shouldEqual 1
            played.solved shouldEqual 0
        }

        test("several moves may be named, apart or with commas between them") {
            val spaced = Suite.of("6k1/5ppp/8/8/8/8/8/R6K w - - bm Ra7 Ra8; id \"either\";")
            val commas = Suite.of("6k1/5ppp/8/8/8/8/8/R6K w - - bm Ra7, Ra8; id \"either\";")

            spaced.run(SearchBudget(time = TimeLimits(maxMillis = 200))).solved shouldEqual 1
            commas.run(SearchBudget(time = TimeLimits(maxMillis = 200))).solved shouldEqual 1
        }

        test("a record asking for nothing is left out rather than counted against the engine") {
            val result =
                Suite.of("$mateInOne\n6k1/5ppp/8/8/8/8/8/R6K w - - id \"no question\";")
                    .run(SearchBudget(time = TimeLimits(maxMillis = 200)))

            result.total shouldEqual 1
            result.skipped shouldEqual 1
            result.rate shouldEqual 100.0
            result.summary() shouldContain "left out"
        }

        test("a record naming a move its position cannot play says which record it was") {
            val suite = Suite.of("6k1/5ppp/8/8/8/8/8/R6K w - - bm Qxh7; id \"impossible\";")

            val failure = runCatching { suite.run(SearchBudget(time = TimeLimits(maxMillis = 200))) }.exceptionOrNull()

            failure!!.message!! shouldContain "impossible"
        }

        test("the summary says what the rate was bought with") {
            val result = Suite.of("$mateInOne\n$freeQueen").run(SearchBudget(time = TimeLimits(maxMillis = 300)))

            result.solved shouldEqual 2
            result.summary() shouldContain "solved 2 of 2 (100.0%)"
            result.summary() shouldContain "300 ms a position"
            result.nodes shouldBeGreaterThan 0
        }

        test("a solved record was solved within what its search used, and a missed record at no point at all") {
            val result =
                Suite.of("$mateInOne\n6k1/5ppp/8/8/8/8/8/R6K w - - bm Ra7; id \"wrong\";")
                    .run(SearchBudget(nodes = 50_000))

            val (found, missed) = result.entries

            found.solved shouldEqual true
            found.solvedAtNodes shouldBeGreaterThan 0L
            found.solvedAtNodes shouldBeLessThanOrEqualTo found.nodes
            missed.solvedAtNodes shouldEqual 0L
        }

        test("the time to solution counts a missed record at everything its search used") {
            val result =
                Suite.of("6k1/5ppp/8/8/8/8/8/R6K w - - bm Ra7; id \"wrong\";").run(SearchBudget(nodes = 50_000))

            (abs(result.solutionNodes - result.entries.first().nodes) < 1.0) shouldEqual true
            result.summary() shouldContain "geometric mean of"
        }

        test("ERET names its theme after a dash, and a full stop inside the theme does not cut it short") {
            fun entry(id: String) =
                SuiteEntry(id, "bm e4", Move.NONE, solved = false, depth = Depth.ZERO, nodes = 0, millis = 0)

            entry("ERET 004 - Endspiel").theme shouldEqual "Endspiel"
            entry("ERET 069 - Pos. Opfer").theme shouldEqual "Pos. Opfer"
            entry("STS(v1.0) Undermine.001").theme shouldEqual "STS(v1.0) Undermine"
            entry("WAC.001").theme shouldEqual "WAC"
        }

        test("a theme of a suite that only counts its answers is ranked and shown by how many it solved") {
            val theme = ThemeResult("Endspiel", points = 0, available = 0, solved = 1, total = 4)

            theme.rate shouldEqual 25.0
            theme.toString() shouldContain "solved    1 of    4"
        }

        test("a report shows every record and then the summary") {
            val result = Suite.of("$mateInOne\n$freeQueen").run(SearchBudget(time = TimeLimits(maxMillis = 300)))
            val report = result.report()

            report shouldContain "ok"
            report shouldContain "mate"
            report shouldContain "queen"
            report.lines().last() shouldEqual result.summary()
        }

        test("each position is searched on its own, not on what the one before it left behind") {
            // The same position twice. Were the table carried over, the second would be answered
            // out of the first and cost nothing, flattering every suite with a repeated motif.
            val result = Suite.of("$mateInOne\n$mateInOne").run(SearchBudget(time = TimeLimits(maxMillis = 300)))

            result.entries.size shouldEqual 2
            result.entries.forEach { it.nodes shouldBeGreaterThan 0 }
        }

        test("a run bounded by nodes gives the same answer every time") {
            // The point of counting nodes rather than milliseconds: the same question asked twice,
            // on another machine or while something else is running, comes back the same.
            val suite = Suite.of("$mateInOne\n$freeQueen")

            fun run() = suite.run(SearchBudget(nodes = 200_000))

            val first = run()
            val second = run()

            second.solved shouldEqual first.solved
            second.nodes shouldEqual first.nodes
            second.entries.map { it.played } shouldEqual first.entries.map { it.played }
            second.entries.map { it.depth } shouldEqual first.entries.map { it.depth }
        }

        test("the summary says which budget bought the rate") {
            val byNodes = Suite.of(freeQueen).run(SearchBudget(nodes = 50_000))
            val byClock = Suite.of(freeQueen).run(SearchBudget(time = TimeLimits(maxMillis = 200)))
            val byBoth = Suite.of(freeQueen).run(SearchBudget(nodes = 50_000, time = TimeLimits(maxMillis = 200)))

            byNodes.perPosition() shouldEqual "50000 nodes a position"
            byClock.perPosition() shouldEqual "200 ms a position"
            byBoth.perPosition() shouldEqual "50000 nodes and 200 ms a position"
            byNodes.summary() shouldContain "at 50000 nodes a position"
        }

        test("a budget bought on several threads says so, since only one thread can be reproduced") {
            val result = Suite.of(freeQueen).run(SearchBudget(nodes = 50_000), SuiteEngine(threads = 4))

            // What each thread was given, not what they shared out between them.
            result.perPosition() shouldEqual "50000 nodes a position on each of 4 threads"
            result.solved shouldEqual 1
        }

        test("the time a position is given is the time it takes") {
            val result = Suite.of(freeQueen).run(SearchBudget(time = TimeLimits(maxMillis = 200)))

            result.entries.first().millis shouldBeLessThanOrEqualTo 5_000
        }
    })

/** How a record's answer is read, scored records in particular, and what the entries and the result write out. */
internal class SuiteRecordTest :
    FunSpec({
        val mateInOne = "6k1/5ppp/8/8/8/8/8/R6K w - -"
        val freeQueen = "4k3/8/8/3q4/4B3/8/4P3/4K3 w - -"

        fun runOne(record: String): SuiteEntry =
            Suite.of(record).run(SearchBudget(time = TimeLimits(maxMillis = 200))).entries.single()

        test("a control character in a published line is dropped, but a tab is a blank and stays") {
            val suite = Suite.of("$mateInOne bm Ra8+;\tid \"tabbed\";\u0000\n")

            suite.records.size shouldEqual 1
            suite.records.single().operand(EPD.ID) shouldEqual "tabbed"
        }

        test("a byte order mark at the start of a file is dropped, and the first record read as any other") {
            // Written by editors that save UTF-8 with a mark, it stood in front of the first FEN's
            // placement, which then named no piece.
            val suite = Suite.of("\uFEFF$mateInOne bm Ra8; id \"marked\";\n$freeQueen bm Bxd5; id \"next\";\n")

            suite.records.map { it.operand(EPD.ID) } shouldEqual listOf("marked", "next")
            suite.run(SearchBudget(time = TimeLimits(maxMillis = 200))).solved shouldEqual 2
        }

        test("a check mark left standing on its own describes the move before it, and is not one") {
            runOne("$mateInOne bm Ra8 +; id \"spaced\";").solved shouldEqual true
        }

        test("what the record asked for is written into the entry the way the record wrote it") {
            runOne("$mateInOne bm Ra8+; id \"asked\";").wanted shouldEqual "bm Ra8+"
            runOne("$mateInOne am Ra7; id \"kept from\";").wanted shouldEqual "am Ra7"
            runOne("$mateInOne bm Ra7, Ra8; id \"either\";").wanted shouldEqual "bm Ra7, Ra8"
        }

        test("a scored record pays the move played what it is worth, and the most on offer is the answer") {
            val entry = runOne("$mateInOne c0 \"Ra8+=10, Ra7=3, Kg1=1\"; id \"scored\";")

            entry.played.toString() shouldEqual "a1a8"
            entry.points shouldEqual 10
            entry.available shouldEqual 10
            entry.scored shouldEqual true
            entry.solved shouldEqual true
        }

        test("a move worth as much as any solves a scored record, whatever the best move names") {
            // The record calls Ra7 best, but scores Ra8+ the same, so the mate answers it.
            val entry = runOne("$mateInOne bm Ra7; c0 \"Ra7=10, Ra8+=10\"; id \"pair\";")

            entry.played.toString() shouldEqual "a1a8"
            entry.solved shouldEqual true
        }

        test("a move scored twice keeps the better of the two, and a promotion's own equals sign is read past") {
            runOne("$mateInOne c0 \"Ra8+=4, Ra8+=10\"; id \"twice\";").let {
                it.points shouldEqual 10
                it.available shouldEqual 10
            }
            // A position where only the queen promotion mates, so that the search cannot prefer
            // another winning move: the record is about reading the equals sign, not about choice.
            runOne("7k/4P3/6K1/8/8/8/8/8 w - - c0 \"e8=Q=10, e8=N=2\"; id \"promotion\";").let {
                it.played.toString() shouldEqual "e7e8q"
                it.points shouldEqual 10
            }
        }

        test("a scored entry without points, or with points that are not a number, is passed over") {
            // Only Ra7 carries points, so the mate wins nothing and the record is not answered.
            val entry = runOne("$mateInOne c0 \"Ra8+, Ra7=3, Kg1=lots\"; id \"partly\";")

            entry.available shouldEqual 3
            entry.points shouldEqual 0
            entry.solved shouldEqual false
        }

        test("a scored move the position cannot play says which record scored it") {
            val error =
                shouldThrow<IllegalArgumentException> {
                    Suite.of("$mateInOne c0 \"Qh7=10\"; id \"bad\";")
                        .run(SearchBudget(time = TimeLimits(maxMillis = 100)))
                }

            error.message!! shouldContain "bad scores Qh7"
        }

        test("an entry writes whether it was solved, what was played, and where the answer was found") {
            val solved =
                SuiteEntry("s.001", "bm e4", Move.parse("e2e4"), true, Depth(5), 1234, 56, solvedAtNodes = 700)
            val missed = SuiteEntry("m.001", "bm d4", Move.parse("e2e4"), false, Depth(5), 1234, 56)
            val scored =
                SuiteEntry("t.001", "bm e4", Move.parse("e2e4"), true, Depth(5), 1234, 56, points = 7, available = 10)

            solved.toString().startsWith("ok  s.001") shouldEqual true
            solved.toString() shouldContain "played e2e4"
            solved.toString() shouldContain "found ${"700".padStart(11)}"
            solved.toString() shouldContain "depth ${"5".padStart(3)}"
            missed.toString().startsWith("--  m.001") shouldEqual true
            missed.toString() shouldContain "found ${"-".padStart(11)}"
            scored.toString() shouldContain "7/10"
            solved.scored shouldEqual false
        }

        test("a theme is rated by points where its records score, and by answers where they only count") {
            val byPoints = ThemeResult("Undermine", points = 30, available = 100, solved = 2, total = 10)
            val byCount = ThemeResult("Endspiel", points = 0, available = 0, solved = 3, total = 4)
            val empty = ThemeResult("Nothing", 0, 0, 0, 0)

            byPoints.rate shouldEqual 30.0
            byPoints.toString() shouldContain "30 of   100"
            byPoints.toString() shouldContain "best move in    2 of   10"
            byCount.rate shouldEqual 75.0
            byCount.toString() shouldContain "solved    3 of    4"
            empty.rate shouldEqual 0.0
        }

        test("the themes come worst first, and are only broken out where they group the records") {
            fun entry(id: String, solved: Boolean) = SuiteEntry(id, "bm e4", Move.NONE, solved, Depth(1), 1, 1)
            val grouped =
                SuiteResult(
                    listOf(entry("A.001", true), entry("A.002", true), entry("B.001", false), entry("B.002", true)),
                    0,
                    SearchBudget(time = TimeLimits(maxMillis = 100)),
                )

            grouped.themes().map { it.theme } shouldEqual listOf("B", "A")
            grouped.themes().map { it.rate } shouldEqual listOf(50.0, 100.0)
            grouped.report().lines().size shouldEqual 4 + 1 + 2 + 2

            // One theme to a record says nothing a rate does not, and neither does a single theme.
            val each =
                SuiteResult(
                    listOf(entry("A.001", true), entry("B.001", false)),
                    0,
                    SearchBudget(time = TimeLimits(maxMillis = 100)),
                )
            val one =
                SuiteResult(
                    listOf(entry("A.001", true), entry("A.002", false)),
                    0,
                    SearchBudget(time = TimeLimits(maxMillis = 100)),
                )

            each.report().lines().size shouldEqual 2 + 2
            one.report().lines().size shouldEqual 2 + 2
        }

        test("a result with nothing in it has no rate, no score, no answers found and no budget to speak of") {
            val empty = SuiteResult(listOf(), 0, SearchBudget())

            empty.rate shouldEqual 0.0
            empty.score shouldEqual 0.0
            empty.solutionNodes shouldEqual 0.0
            empty.scored shouldEqual false
            empty.perPosition() shouldEqual "no limit a position"
            empty.summary() shouldContain "solved 0 of 0 (0.0%) at no limit a position"
        }

        test("a run to a fixed depth searches every position to it, and hands the entries out in order") {
            val handed = mutableListOf<String>()
            val result =
                Suite.of("$freeQueen id \"one\"; bm Bxd5;\n$freeQueen id \"two\"; bm Bxd5;").run(
                    SearchBudget(Depth(2))
                ) {
                    handed += it.id
                }

            result.entries.map { it.depth } shouldEqual listOf(Depth(2), Depth(2))
            handed shouldEqual listOf("one", "two")
            result.entries.map { it.id } shouldEqual handed
        }
    })
