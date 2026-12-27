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
package no.bjerkholt.frode.holt.uci

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.equals.shouldNotEqual
import io.kotest.matchers.string.shouldMatch
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random
import kotlin.time.Duration.Companion.seconds
import no.bjerkholt.frode.holt.core.Color
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.DefaultPosition
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveType
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.core.load
import no.bjerkholt.frode.holt.eval.Evaluators
import no.bjerkholt.frode.holt.eval.randomNetwork
import no.bjerkholt.frode.holt.search.Deadline
import no.bjerkholt.frode.holt.search.EffortShare
import no.bjerkholt.frode.holt.search.INTO_THE_TABLES
import no.bjerkholt.frode.holt.search.ParallelSearch
import no.bjerkholt.frode.holt.search.RootSearch
import no.bjerkholt.frode.holt.search.Search
import no.bjerkholt.frode.holt.search.SearchOptions
import no.bjerkholt.frode.holt.search.Steadiness
import no.bjerkholt.frode.holt.search.TimePolicy
import no.bjerkholt.frode.holt.search.TranspositionTable
import no.bjerkholt.frode.holt.syzygy.SYZYGY_PATH
import no.bjerkholt.frode.holt.syzygy.tablebasesPresent

/** The first move of the line an `info` line shows. */
internal fun String.firstMove(): String = substringAfter(" pv ").substringBefore(" ")

/** The depth an `info` line is for. */
internal fun String.depthOf(): Int = substringAfter("info depth ").substringBefore(" ").toInt()

/** An engine fed commands one at a time, with everything it says back collected. */
internal class TestEngine(input: String = "", warmUpDepth: Depth? = null, random: Random = Random.Default) {

    val lines = mutableListOf<String>()

    val uci = Uci(input.reader().buffered(), { line -> synchronized(lines) { lines.add(line) } }, warmUpDepth, random)

    fun send(vararg commands: String): TestEngine {
        commands.forEach { uci.handle(it) }

        return this
    }

    /** Sends a `go`, waits for the search to end on its own, and answers with everything it said. */
    fun think(command: String): List<String> {
        synchronized(lines) { lines.clear() }
        uci.handle(command)
        uci.awaitSearch()

        return synchronized(lines) { lines.toList() }
    }

    val bestMove: String
        get() = synchronized(lines) { lines.last { it.startsWith(BEST_MOVE) }.removePrefix(BEST_MOVE) }

    companion object {
        const val BEST_MOVE = "bestmove "
    }
}

// The rook is far enough away that the mating move cannot simply be taken.
private const val MATE_IN_ONE = "6k1/5ppp/8/8/8/8/8/R6K w - -"

internal class UciCommandTest :
    FunSpec({
        test("the engine names itself and its options") {
            val engine = TestEngine().send("uci")

            engine.lines shouldContain "id name ${Uci.NAME_AND_VERSION}"
            engine.lines shouldContain "id author ${Uci.AUTHOR}"
            engine.lines shouldContain "option name Clear Hash type button"
            engine.lines.last() shouldEqual "uciok"
            engine.lines shouldContain "option name Hash type spin default 256 min 1 max 16384"
            engine.lines shouldContain
                "option name Threads type spin default 1 min 1 max ${ParallelSearch.MAX_THREADS}"
            engine.lines shouldContain "option name UCI_Chess960 type check default false"
            engine.lines shouldContain "option name RandomizeRootMoves type check default false"
            engine.lines shouldContain
                "option name RandomizeUntilMove type spin default ${Uci.RANDOMIZE_UNTIL_MOVE} min 0 max ${Uci.MAX_RANDOMIZE_UNTIL_MOVE}"
            engine.lines shouldContain
                "option name RootMoveDelta type spin default ${RootSearch.NEAR_BEST_DELTA} min 0 max ${Uci.MAX_ROOT_MOVE_DELTA}"
            engine.lines shouldContain
                "option name MoveOverhead type spin default ${Limits.OVERHEAD_MILLIS} min 0 max ${Uci.MAX_MOVE_OVERHEAD}"
        }

        test(
            "castling is written as the king onto its rook when the GUI plays Chess960, or where the king stays, and read either way"
        ) {
            // The only mate in one is to castle: the rook lands on f1 and the king, on g1 already,
            // stands in the way of the rook getting there any other way. Without the option the
            // king's two squares would be g1g1, which names no move, so it is written onto its rook
            // there too.
            val mate = "4rkr1/4p1p1/8/8/8/8/8/6KR w K - 0 1"

            val plain = TestEngine().send("position fen $mate")
            plain.think("go depth 3")
            plain.bestMove shouldEqual "g1h1"

            val chess960 = TestEngine().send("setoption name UCI_Chess960 value true", "position fen $mate")
            val said = chess960.think("go depth 3")
            chess960.bestMove shouldEqual "g1h1"
            said.last { it.contains(" pv ") }.substringAfter(" pv ").startsWith("g1h1") shouldEqual true

            // The move is read by either name, whatever the option says.
            for (name in listOf("g1h1", "g1g1")) {
                val engine = TestEngine().send("position fen $mate moves $name")
                engine.lines.none { it.startsWith("info string unknown move") } shouldEqual true
            }
        }

        test("a numbered Chess960 or Chess324 starting position can be set up by its number") {
            fun unknown(engine: TestEngine): Boolean = engine.lines.any { it.startsWith("info string unknown move") }

            // A knight from d1 and a knight from f1: moves the variants' first positions have and
            // the ordinary game does not.
            unknown(TestEngine().send("position chess960 0 moves d1c3")) shouldEqual false
            unknown(TestEngine().send("position startpos moves d1c3")) shouldEqual true
            unknown(TestEngine().send("position chess324 0 moves f1e3")) shouldEqual false
            unknown(TestEngine().send("position startpos moves f1e3")) shouldEqual true

            // Without a number, or with one out of range, the ordinary game.
            unknown(TestEngine().send("position chess960 moves e2e4")) shouldEqual false
            unknown(TestEngine().send("position chess960 moves d1c3")) shouldEqual true
            unknown(TestEngine().send("position chess324 999 moves d1c3")) shouldEqual true
        }

        test("by default no move is drawn, however wide the delta") {
            // A new game before each, as below, so that what one search leaves in the table
            // cannot move the next to another move.
            val engine = TestEngine(random = Random(1)).send("setoption name RootMoveDelta value 100")
            val moves =
                (1..5).map {
                    engine.send("ucinewgame", "position startpos").think("go depth 4")
                    engine.bestMove
                }

            moves.toSet().size shouldEqual 1
            engine.lines.none { it.startsWith("info string playing") } shouldEqual true
        }

        test("with the choice among moves turned off, a position is answered the same every time") {
            // A new game before each, which empties the table: what one search leaves in it is
            // enough for the next to settle on another move, with nothing drawn at all. The
            // network taught from five generations plays d4 on an empty table and e4 after it.
            val engine = TestEngine(random = Random(1)).send("setoption name RandomizeRootMoves value false")
            val moves =
                (1..5).map {
                    engine.send("ucinewgame", "position startpos").think("go depth 4")
                    engine.bestMove
                }

            moves.toSet().size shouldEqual 1
            engine.lines.none { it.startsWith("info string playing") } shouldEqual true
        }

        test("turned on, the opening is not always answered with the same move, and a move drawn is shown last") {
            // Twelve tries at a delta of a whole pawn, which at this depth names a dozen first
            // moves whatever network is in the jar, where the engine's ten often names the best
            // alone and thirty named it alone for the 256-wide network: with two or more to draw
            // from, all twelve coming out alike is a chance of one in a couple of thousand at the
            // very worst.
            val engine =
                TestEngine(random = Random(1))
                    .send("setoption name RandomizeRootMoves value true", "setoption name RootMoveDelta value 100")
            val moves = mutableSetOf<String>()

            repeat(12) {
                val said = engine.send("position startpos").think("go depth 4")
                val played = engine.bestMove
                moves.add(played)

                // A move drawn in place of the best is said so. The iteration's own line begins
                // with the best, and a line for the move drawn, which a GUI takes for the engine's
                // last word on the move it plays, comes after it, before the move.
                val drawn = said.firstOrNull { it.startsWith("info string playing") }
                val lines = said.filter { it.startsWith("info depth") && " pv " in it }
                if (drawn != null) {
                    drawn.startsWith("info string playing $played,") shouldEqual true
                    lines[lines.size - 2].firstMove() shouldNotEqual played
                    lines[lines.size - 2].depthOf() shouldEqual lines.last().depthOf()
                }
                lines.last().firstMove() shouldEqual played
            }

            moves.size shouldBeGreaterThan 1
        }

        test("whatever move is played, the last line before it begins with it, on one thread or several") {
            // Two ways the move played could differ from the last line written: a move drawn among
            // those nearly as good, and a group of threads answering with a helper's move, the one
            // that searched deepest, where the lines written are the first thread's. Before the
            // engine told the move played, a short search from the book's kind of opening ended on
            // a line for another move about one time in thirty on one thread and one in ten on
            // four. A dozen positions, a dozen short searches each.
            val positions =
                listOf(
                    "rnb1kbnr/ppp1pppp/8/4q3/8/2N5/PPPP1PPP/R1BQKBNR w KQkq - 2 4",
                    "rnbqkbnr/pp2pppp/2p5/8/2pP4/4P3/PP3PPP/RNBQKBNR w KQkq - 0 4",
                    "rnbqk1nr/pppp1ppp/3b4/4p3/3PP3/5N2/PPP2PPP/RNBQKB1R b KQkq - 0 3",
                    "rnbqkbnr/p1pp1ppp/1p2p3/8/3PP3/8/PPP2PPP/RNBQKBNR w KQkq - 0 3",
                    "r1bqk2r/pppp1ppp/2n2n2/8/2P5/2P2N2/P3PPPP/R1BQKB1R b KQkq - 0 6",
                    "rnbqk2r/pp1p1ppp/4pn2/8/1b1PP3/2NB4/PP3PPP/R1BQK1NR b KQkq - 1 5",
                )

            for (threads in listOf(1, 4)) {
                val engine =
                    TestEngine(random = Random(3))
                        .send(
                            "setoption name RandomizeRootMoves value true",
                            "setoption name Threads value $threads",
                            "setoption name RootMoveDelta value 30",
                        )

                for (fen in positions) repeat(2) {
                    val said = engine.send("ucinewgame", "position fen $fen").think("go movetime 40")

                    said.last { it.startsWith("info depth") && " pv " in it }.firstMove() shouldEqual engine.bestMove
                }
            }
        }

        test("past the move a game is varied until, the search's own move is played") {
            // The opening position at move nine, where eight is the last move varied: no move is
            // drawn however wide the delta. Told to vary until nine, one is.
            val late = "position fen rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 9"

            val settled =
                TestEngine(random = Random(1))
                    .send("setoption name RandomizeRootMoves value true", "setoption name RootMoveDelta value 100")
            val drawn = (1..12).flatMap { settled.send(late).think("go depth 4") }
            drawn.none { it.startsWith("info string playing") } shouldEqual true

            val varied =
                TestEngine(random = Random(1))
                    .send(
                        "setoption name RandomizeRootMoves value true",
                        "setoption name RootMoveDelta value 100",
                        "setoption name RandomizeUntilMove value 9",
                    )
            (1..12)
                .flatMap { varied.send(late).think("go depth 4") }
                .any { it.startsWith("info string playing") } shouldEqual true
        }

        test("the delta is a setting, and a mate is played whatever it is") {
            val engine =
                TestEngine(random = Random(3))
                    .send("setoption name RandomizeRootMoves value true", "setoption name RootMoveDelta value 500")

            engine.send("position fen $MATE_IN_ONE").think("go depth 3")

            engine.bestMove shouldEqual "a1a8"
        }

        test("a search on several threads still answers with one move") {
            val engine = TestEngine().send("setoption name Threads value 4", "position fen $MATE_IN_ONE")

            engine.think("go depth 4")

            engine.bestMove shouldEqual "a1a8"
        }

        test("the thread count survives the position it was set before") {
            val engine =
                TestEngine()
                    .send("setoption name Threads value 4")
                    // The group is kept from one position to the next and its boards brought up to
                    // date, and the count has to outlast that.
                    .send("position startpos moves e2e4 e7e5", "position fen $MATE_IN_ONE")

            engine.think("go depth 4")

            engine.bestMove shouldEqual "a1a8"
        }

        test("a thread count that is not a number, or is out of range, leaves the engine playing") {
            val engine = TestEngine().send("setoption name Threads value plenty", "position fen $MATE_IN_ONE")

            engine.think("go depth 4")
            engine.bestMove shouldEqual "a1a8"

            engine.send("setoption name Threads value 0")
            engine.think("go depth 4")
            engine.bestMove shouldEqual "a1a8"
        }

        test("the engine reports that it is ready") {
            TestEngine().send("isready").lines shouldEqual listOf("readyok")
        }

        test("a command the engine does not know is passed over") {
            val engine = TestEngine().send("joho", "debug on", "ponderhit")

            engine.lines shouldEqual listOf<String>()
        }

        test("a word in front of a command does not hide it") {
            // The protocol asks for the rest of the line to be parsed, not the whole line dropped.
            TestEngine().send("joho isready").lines shouldEqual listOf("readyok")
        }

        test("quit ends the loop") {
            TestEngine().uci.handle("quit") shouldEqual false
            TestEngine().uci.handle("isready") shouldEqual true
        }

        test("the loop answers what it is given until quit") {
            val engine = TestEngine("uci\nisready\nquit\ngo infinite\n")

            engine.uci.run()

            engine.lines shouldContain "uciok"
            engine.lines shouldContain "readyok"
            // Nothing after quit was read, so no search was ever started.
            engine.lines.none { it.startsWith("bestmove") } shouldEqual true
        }

        test("the loop ends when the input runs out") {
            // A GUI that has gone away closes the pipe rather than saying goodbye.
            val engine = TestEngine("isready\n")

            engine.uci.run()

            engine.lines shouldEqual listOf("readyok")
        }

        test("a hash size is accepted, and so is clearing it") {
            val engine = TestEngine().send("setoption name Hash value 4", "setoption name Clear Hash", "isready")

            engine.lines shouldEqual listOf("readyok")
        }

        test("the table is as large as the default where no Hash is set, and as large as Hash says where one is") {
            // How full the table is at the end of the same search, in thousandths: the default is
            // all but empty, where sixteen megabytes, the size the table is made at, and one are
            // filling up.
            fun hashfull(vararg setUp: String): Int {
                val engine = TestEngine().send(*setUp, "isready", "position startpos")
                val last = engine.think("go depth 10").last { " hashfull " in it }

                return last.substringAfter(" hashfull ").substringBefore(' ').toInt()
            }

            val default = hashfull()
            val sixteen = hashfull("setoption name Hash value 16")
            val one = hashfull("setoption name Hash value 1")

            default shouldBeLessThan sixteen
            sixteen shouldBeLessThan one
        }

        test("an option the engine does not have is ignored") {
            val engine = TestEngine().send("setoption name Ponder value true", "setoption", "isready")

            engine.lines shouldEqual listOf("readyok")
        }

        test("an unplayable move is reported and the rest of the line dropped") {
            val engine = TestEngine().send("position startpos moves e2e4 e7e5 a1a8 g1f3")

            engine.lines shouldEqual listOf("info string unknown move a1a8")
        }

        test("text that is not a move at all is reported the same way, rather than failing the whole command") {
            val engine = TestEngine().send("position startpos moves e2e4 zzzz g1f3")

            engine.lines shouldEqual listOf("info string unknown move zzzz")
        }

        test("a position that makes no sense does not bring the engine down") {
            val engine = TestEngine().send("position fen not a fen at all", "isready")

            engine.lines.first() shouldMatch Regex("info string position failed: .*")
            engine.lines.last() shouldEqual "readyok"
        }

        test("an error in a command, not only an exception, is said and the loop goes on") {
            // The memory running out while a `go` builds the searches for more threads than the
            // heap holds is an error, not an exception, and let through it ended the thread reading
            // the commands, and with it the engine, with nothing said. A test cannot run the heap
            // out on purpose, so the error is made where it can reach: in what sends the lines.
            val said = mutableListOf<String>()
            var mishaps = 0
            val engine =
                Uci(
                    "isready\nisready\nquit\n".reader().buffered(),
                    { line ->
                        if (line == "readyok" && mishaps++ == 0) throw OutOfMemoryError("pretended")
                        said.add(line)
                    },
                )

            engine.run()

            said shouldEqual listOf("info string isready failed: pretended", "readyok")
        }
    })

internal class UciSearchTest :
    FunSpec({
        test("a search reports what it is doing and then the move it settled on") {
            val engine = TestEngine().send("position startpos")

            val output = engine.think("go depth 4")

            // An iteration a line, and one more after the last where the move drawn among those
            // nearly as good is not the best. See [Uci.tellPlayed].
            output.filter { it.startsWith("info depth ") }.map { it.depthOf() }.distinct() shouldEqual
                listOf(1, 2, 3, 4)
            output.first() shouldMatch
                Regex("info depth 1 seldepth \\d+ score cp -?\\d+ nodes \\d+ nps \\d+ hashfull \\d+ time \\d+ pv .*")
            output.last() shouldMatch Regex("bestmove [a-h][1-8][a-h][1-8][nbrq]?")
        }

        test("the line the engine expects begins with the move it is making") {
            // With the draw among nearly-as-good moves off: on, the line begins with the best move
            // and the move made may be another, which is tested with the option.
            val engine = TestEngine().send("setoption name RandomizeRootMoves value false", "position startpos")

            val output = engine.think("go depth 5")
            val principalVariation = output.last { it.contains(" pv ") }.substringAfter(" pv ").split(" ")

            principalVariation.first() shouldEqual engine.bestMove
            principalVariation.size shouldBeGreaterThan 1
            principalVariation.forEach { it shouldMatch Regex("[a-h][1-8][a-h][1-8][nbrq]?") }
        }

        test("the line shown is no longer than the search that found it") {
            // The table still holds the deeper line the search before this one left behind, and
            // showing that beside a shallow score would put a line in front of the GUI that this
            // iteration never looked at.
            val engine = TestEngine().send("position startpos")

            engine.think("go depth 6")
            val output = engine.think("go depth 1")

            output.first { it.contains(" pv ") }.substringAfter(" pv ").split(" ").size shouldEqual 1
        }

        test("the line runs as deep as the search that found it") {
            // The line is read back out of the table one position at a time, so it runs to full
            // length only while every position along it is still held. A search deep enough to
            // fill the table used to lose one or two of them, and report a line that stopped
            // short of the score beside it.
            //
            // How deep the search that found a line went is not on the wire. An iteration whose
            // window fails high runs the re-search a ply shallower for each time it did (see
            // FailsHigh), and reports what that shallower pass found under the iteration's own
            // depth, so a line one or more plies short of its depth is what the engine promises
            // there, not a position lost. Turning ProbCut on was enough for the eleventh iteration
            // here, searched through the engine, to report a line of ten. Which iterations fail
            // high turns on the position and on every change to the search, so no allowance of a
            // ply or two would say what is promised. The table's part is tested where it can be
            // told apart: with the re-search left at full depth, every pass of an iteration goes as
            // deep as its number, and its line, read back with the engine's own table and reporter,
            // has to run the whole way.
            val fen = "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"
            val board = DefaultChess(FEN(fen))
            val table = TranspositionTable()
            val info = UciInfo(board, table)
            val search = Search(board, table = table, options = SearchOptions(failHighReduction = false))
            val lengths = mutableListOf<Pair<Int, Int>>()

            search.search(Depth(12)) { result ->
                val line = info.lines(result, millis = 1, multiPv = 1, tablebases = false).single()

                lengths += result.depth.plies to line.substringAfter(" pv ").split(" ").size
            }

            lengths.size shouldEqual 12
            lengths.forEach { (depth, length) -> length shouldEqual depth }
        }

        test("a mate is reported in moves rather than plies") {
            val engine = TestEngine().send("position fen $MATE_IN_ONE")

            val output = engine.think("go depth 3")

            output.any { it.contains("score mate 1") } shouldEqual true
            engine.bestMove shouldEqual "a1a8"
        }

        test("being mated is reported as a mate against the engine") {
            // The king has nowhere to go, so black has to move the pawn, and the queen mates on g7
            // either way.
            val engine = TestEngine().send("position fen 7k/p7/6QK/8/8/8/8/8 b - -")

            val output = engine.think("go depth 3")

            output.any { it.contains("score mate -1") } shouldEqual true
            engine.bestMove shouldMatch Regex("a7a[65]")
        }

        test("a game that is already over is answered with no move") {
            // The rook arrives, and black has nothing left to do about it.
            val engine = TestEngine().send("position fen $MATE_IN_ONE moves a1a8")

            engine.think("go depth 4")

            engine.bestMove shouldEqual Uci.NO_MOVE
        }

        test("a position met for the third time is still answered with a move") {
            // The knights have gone out and home twice, so the starting position stands for the
            // third time. That is a draw to claim and not the end of the game: a GUI that leaves
            // the claim to the players asks for a move, and has to get one.
            val engine = TestEngine().send("position startpos moves g1f3 g8f6 f3g1 f6g8 g1f3 g8f6 f3g1 f6g8")

            engine.think("go depth 4")

            engine.bestMove shouldMatch Regex("[a-h][12][a-h][34]")
        }

        test("the moves after a position are played out") {
            val engine = TestEngine().send("position startpos moves e2e4 e7e5 g1f3 b8c6 f1c4 f8c5")

            engine.think("go depth 3")

            // Whatever it picks, it has to be something white can play in the position those moves
            // lead to.
            val position = DefaultChess(FEN("r1bqk1nr/pppp1ppp/2n5/2b1p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4"))

            position.legalMoves.map { it.toString() } shouldContain engine.bestMove
        }

        test("a promotion is played as the piece it names") {
            // A pawn left on the board as well, so that promoting does not leave a position too
            // bare to play on.
            val engine = TestEngine().send("position fen 7k/4P3/8/8/8/8/7P/4K3 w - - moves e7e8n")

            engine.think("go depth 2")

            // A knight, not the queen a search would have picked, and the two leave the king
            // different squares to run to, so only the move as written explains what black can
            // answer with.
            val position = DefaultChess(FEN("4N2k/8/8/8/8/8/7P/4K3 b - - 0 1"))

            position.legalMoves.map { it.toString() } shouldContain engine.bestMove
        }

        test("a node limit is passed on to the search") {
            val engine = TestEngine().send("position startpos")

            val output = engine.think("go nodes 5000")
            val nodes = output.last { it.startsWith("info depth ") }.substringAfter(" nodes ").substringBefore(" ")

            nodes.toLong() shouldBeLessThan 50_000
        }

        test("a move time is kept to").config(timeout = 30.seconds) {
            val engine = TestEngine().send("position startpos")

            val started = System.nanoTime()
            engine.think("go movetime 300")
            val elapsed = (System.nanoTime() - started) / 1_000_000

            elapsed shouldBeLessThan 5_000
            engine.bestMove shouldMatch Regex("[a-h][1-8][a-h][1-8][nbrq]?")
        }

        test("an endless search is ended by stop").config(timeout = 30.seconds) {
            val engine = TestEngine().send("position startpos")

            engine.uci.handle("go infinite")
            // Answered while the engine is thinking, which is the whole point of searching on
            // another thread.
            engine.uci.handle("isready")
            engine.uci.handle("stop")

            engine.lines shouldContain "readyok"
            engine.bestMove shouldMatch Regex("[a-h][1-8][a-h][1-8][nbrq]?")
        }

        test("a new position waits for the search it replaces").config(timeout = 30.seconds) {
            val engine = TestEngine().send("position startpos")

            engine.uci.handle("go infinite")
            engine.uci.handle("position fen $MATE_IN_ONE")

            // The search was stopped and answered before the position under it changed.
            engine.bestMove shouldMatch Regex("[a-h][1-8][a-h][1-8][nbrq]?")

            engine.think("go depth 2")
            engine.bestMove shouldEqual "a1a8"
        }

        test("a new game starts again from the opening position") {
            val engine = TestEngine().send("position fen $MATE_IN_ONE", "ucinewgame")

            engine.think("go depth 2")

            val position = DefaultChess(FEN.STARTING_POSITION)

            position.legalMoves.map { it.toString() } shouldContain engine.bestMove
        }
    })

internal class UciLimitsTest :
    FunSpec({
        test("a go with nothing in it limits nothing") {
            val limits = Limits.parse(listOf())

            limits.depth shouldEqual Search.MAX_DEPTH
            limits.nodes shouldEqual Long.MAX_VALUE
            limits.millisFor(Color.WHITE) shouldEqual Long.MAX_VALUE
            limits.softMillisFor(Color.WHITE) shouldEqual Long.MAX_VALUE
        }

        test("what the go asked for is read back") {
            val limits = Limits.parse("wtime 300000 btime 290000 winc 2000 binc 1000 movestogo 40 depth 9".split(" "))

            limits.whiteMillis shouldEqual 300_000
            limits.blackMillis shouldEqual 290_000
            limits.whiteIncrement shouldEqual 2_000
            limits.blackIncrement shouldEqual 1_000
            limits.movesToGo shouldEqual 40
            limits.depth shouldEqual Depth(9)
        }

        test("a word the engine does not know does not upset the one after it") {
            // The moves after searchmoves are not keywords and must not be taken for values.
            val limits = Limits.parse("searchmoves e2e4 d2d4 ponder depth 7".split(" "))

            limits.depth shouldEqual Depth(7)
        }

        test("an infinite search has no deadline") {
            Limits.parse(listOf("infinite")).millisFor(Color.WHITE) shouldEqual Long.MAX_VALUE
        }

        test("a move time is spent, less what it costs to answer, and nothing ends it sooner") {
            val limits = Limits.parse("movetime 1000".split(" "))

            limits.millisFor(Color.WHITE) shouldEqual 1000 - Limits.OVERHEAD_MILLIS
            limits.softMillisFor(Color.WHITE) shouldEqual Long.MAX_VALUE
        }

        test("a clock is shared out over the moves that are left") {
            val limits = Limits.parse("wtime 60000 btime 60000 movestogo 20".split(" "))

            // A twentieth of a minute is the share. Part of it is what a move is meant to take, and
            // several of them the most it may, the same for either side here.
            limits.softMillisFor(Color.WHITE) shouldEqual 60_000L / 20 * Limits.SOFT_PERCENT / 100
            limits.millisFor(Color.WHITE) shouldEqual 60_000 / 20 * Limits.HARD_SHARES - Limits.OVERHEAD_MILLIS
            limits.millisFor(Color.BLACK) shouldEqual limits.millisFor(Color.WHITE)
        }

        test("what a move is meant to take is never more than it may take") {
            listOf("wtime 60000 winc 1000", "wtime 300 winc 80", "wtime 100 winc 5000", "wtime 8000 movestogo 1")
                .forEach {
                    val limits = Limits.parse(it.split(" "))

                    (limits.softMillisFor(Color.WHITE) <= limits.millisFor(Color.WHITE)) shouldEqual true
                }
        }

        test("each side is given its own clock") {
            val limits = Limits.parse("wtime 600000 btime 6000".split(" "))

            limits.millisFor(Color.WHITE) shouldBeGreaterThan limits.millisFor(Color.BLACK)
        }

        test("an increment is mostly spent, since it comes back") {
            val without = Limits.parse("wtime 60000 movestogo 30".split(" ")).softMillisFor(Color.WHITE)
            val with = Limits.parse("wtime 60000 winc 4000 movestogo 30".split(" ")).softMillisFor(Color.WHITE)

            with shouldBeGreaterThan without
            with shouldBeLessThan without + 4_000
        }

        test("no move is given the whole clock") {
            // An increment larger than the time left would otherwise hand over everything there is.
            val limits = Limits.parse("wtime 1000 winc 30000".split(" "))

            limits.millisFor(Color.WHITE) shouldBeLessThan 1_000
        }

        test("a clock that has run out is still a clock, and the move is made at once") {
            listOf("wtime 0 btime 5000 winc 80 binc 80", "wtime -350 btime 5000").forEach { go ->
                val limits = Limits.parse(go.split(" "))

                limits.millisFor(Color.WHITE) shouldBeLessThan 100L
                limits.softMillisFor(Color.WHITE) shouldBeLessThan 100L
            }
        }

        test("an increment below nought counts as none, and never makes a clock look like no clock") {
            // Twenty milliseconds over the moves left is nothing, and three quarters of minus
            // two is minus one, which is what the share answers for no clock at all: the engine
            // thought until it was told to stop.
            Limits.parse("wtime 20 winc -2".split(" ")).millisFor(Color.WHITE) shouldBeLessThan 100L
            Limits.parse("wtime 20 winc -2".split(" ")).softMillisFor(Color.WHITE) shouldBeLessThan 100L

            Limits.parse("wtime 60000 winc -4000".split(" ")).millisFor(Color.WHITE) shouldEqual
                Limits.parse("wtime 60000".split(" ")).millisFor(Color.WHITE)
        }

        test("a clock longer than any game is shared out as a long one, not wrapped round to nothing") {
            val limits = Limits.parse("wtime ${Long.MAX_VALUE} winc ${Long.MAX_VALUE} movestogo 1".split(" "))

            limits.softMillisFor(Color.WHITE) shouldBeGreaterThan 1_000_000L
            (limits.softMillisFor(Color.WHITE) <= limits.millisFor(Color.WHITE)) shouldEqual true

            // The mark is stretched further as the search goes, and that stays inside a long too:
            // the most it is stretched by is a best move that has only just changed, with a score
            // that has only just moved and few of the nodes spent on it.
            val policy = TimePolicy(scoreStabilityTiming = true, effortTiming = true, overtakingKept = true)
            listOf(0, EffortShare.WHOLE / 2, EffortShare.WHOLE).forEach { share ->
                policy.allowance(
                    limits.softMillisFor(Color.WHITE),
                    Steadiness(move = 0),
                    Depth(20),
                    EffortShare(share),
                ) shouldBeGreaterThan 1_000_000L
            }
        }

        test("a clock nearly run out still leaves time to move with") {
            listOf("wtime 1", "wtime 10 winc 0 movestogo 1", "wtime 40").forEach { go ->
                Limits.parse(go.split(" ")).millisFor(Color.WHITE) shouldBeGreaterThan 0
                Limits.parse(go.split(" ")).softMillisFor(Color.WHITE) shouldBeGreaterThan 0
            }
        }
    })

internal class UciSyzygyTest :
    FunSpec({
        test("the engine offers a path to the endgame tables") {
            TestEngine().send("uci").lines shouldContain "option name SyzygyPath type string default <empty>"
        }

        test("a path to the tables loads them and says how many were found").config(enabled = tablebasesPresent) {
            TestEngine().send("setoption name SyzygyPath value $SYZYGY_PATH").lines shouldContain
                "info string found 145 tablebases of up to 5 pieces"
        }

        test("a search capturing its way into the tables reports what it looked up").config(
            enabled = tablebasesPresent
        ) {
            val engine =
                TestEngine().send("setoption name SyzygyPath value $SYZYGY_PATH", "position fen $INTO_THE_TABLES")

            val said = engine.think("go depth 6")

            // Taking the rook now, or after a check: either wins it. See SyzygySearchTest.
            setOf("e1d2", "c4e4") shouldContain engine.bestMove
            said.any { Regex(" tbhits [1-9]").containsMatchIn(it) } shouldEqual true
        }

        test("an empty path puts the tables away again").config(enabled = tablebasesPresent) {
            val engine =
                TestEngine()
                    .send("setoption name SyzygyPath value $SYZYGY_PATH")
                    .send("setoption name SyzygyPath value <empty>", "position fen $INTO_THE_TABLES")

            engine.think("go depth 4").none { it.contains(" tbhits ") } shouldEqual true
        }
    })

internal class UciWarmUpTest :
    FunSpec({
        test("isready is answered where the warming up fails, with the failure said after it") {
            val lines = mutableListOf<String>()
            val failing = WarmUp(Depth(1), awaitCompiler = { error("no compiler to ask") })
            val uci = Uci("".reader().buffered(), { lines.add(it) }, failing, Random.Default)

            // A GUI waits for readyok and for nothing else, so an engine that said only what went
            // wrong was taken for dead.
            uci.handle("isready")

            lines shouldEqual listOf("readyok", "info string isready failed: no compiler to ask")

            // What was warmed before the failure is not warmed again.
            uci.handle("isready")

            lines.drop(2) shouldEqual listOf("readyok")
        }

        test("warming up says nothing but that the engine is ready") {
            TestEngine(warmUpDepth = Depth(3)).send("isready").lines shouldEqual listOf("readyok")
        }

        test("the game played afterwards is the one the GUI set up, whatever was warmed up on") {
            val engine = TestEngine(warmUpDepth = Depth(3)).send("isready", "position startpos moves e2e4")

            engine.think("go depth 2")

            // Black's reply to the king's pawn: a move from the seventh or eighth rank.
            ("78".contains(engine.bestMove[1])) shouldEqual true
        }

        test("nothing is left behind: the first search after warming up is the search of an engine never warmed") {
            // The table, the histories and the corrections a search learns are all the warming up's
            // own, thrown away with it, so the lines told agree to the node once the clock is taken
            // out of them. The move played is not drawn among those nearly as good, which a random
            // with no seed does, and a move drawn is told in a line of its own.
            fun told(warmUpDepth: Depth?): List<String> =
                TestEngine(warmUpDepth = warmUpDepth)
                    .send("setoption name RandomizeRootMoves value false", "isready", "position startpos moves e2e4")
                    .think("go depth 8")
                    .filter { it.startsWith("info depth ") }
                    .map { it.replace(Regex(" (nps|time) \\d+"), "") }

            told(Depth(6)) shouldEqual told(null)
        }

        test("the compiling is waited for no longer than it is given") {
            CompileQueue.awaitEmpty(limitMillis = 50) shouldBeLessThan 1_000L
        }

        test("an engine not asked to warm up answers without searching anything") {
            TestEngine().send("isready").lines shouldEqual listOf("readyok")
        }

        test("warming up on the endgame tables says nothing either").config(enabled = tablebasesPresent) {
            val engine = TestEngine(warmUpDepth = Depth(3)).send("setoption name SyzygyPath value $SYZYGY_PATH")

            engine.send("isready").lines.drop(1) shouldEqual listOf("readyok")
        }

        test("tables named after the engine was warmed are warmed when it is next asked, as quietly").config(
            enabled = tablebasesPresent
        ) {
            val engine = TestEngine(warmUpDepth = Depth(3)).send("isready")

            engine.send("setoption name SyzygyPath value $SYZYGY_PATH", "isready").lines.drop(2) shouldEqual
                listOf("readyok")
        }

        test("following the book to warm up says nothing and leaves the engine's own drawing where it was") {
            // One record: the king's pawn from the starting position, whose Polyglot key this is.
            val record = ByteBuffer.allocate(Book.ENTRY_BYTES).order(ByteOrder.BIG_ENDIAN)
            record.putLong(0x463b96181691fc9cL).putShort(((1 shl 9) or (4 shl 6) or (3 shl 3) or 4).toShort())
            record.putShort(100).putInt(0)
            val file = File.createTempFile("book", ".bin").also { it.deleteOnExit() }
            file.writeBytes(record.array())

            fun drawnAfter(warmUpDepth: Depth?): List<Int> {
                val random = Random(7)
                val engine = TestEngine(warmUpDepth = warmUpDepth, random = random)
                engine.send("setoption name BookFile value ${file.absolutePath}", "setoption name OwnBook value true")
                synchronized(engine.lines) { engine.lines.clear() }

                engine.send("isready").lines shouldEqual listOf("readyok")
                engine.send("position startpos", "go depth 1").bestMove shouldEqual "e2e4"

                return List(4) { random.nextInt() }
            }

            drawnAfter(Depth(2)) shouldEqual drawnAfter(null)
        }

        test("a warming up that the machine has no time for is left at its ceiling, however deep it was to go") {
            val started = System.nanoTime()

            WarmUp(Search.MAX_DEPTH, limitMillis = 100).run(Evaluators.DEFAULT, tablebases = null, book = null)

            // Left to itself this depth is never reached. The margin is for a machine busy with
            // other tests.
            (System.nanoTime() - started) / 1_000_000 shouldBeLessThan 5_000L
        }

        test("a bench whose moment has gone searches nothing") {
            Bench().run(Depth(3), deadline = Deadline.after(0)).nodes shouldEqual 0L
        }

        test("a moment to come has time left, one that has gone has none, and no moment never goes") {
            Deadline.after(60_000).hasPassed() shouldEqual false
            Deadline.after(60_000).millisLeft() shouldBeGreaterThan 50_000L
            Deadline.after(0).hasPassed() shouldEqual true
            Deadline.NEVER.millisLeft() shouldEqual Long.MAX_VALUE

            // A moment further off than the clock can count is no moment, not one long gone.
            Deadline.after(10_000_000_000_000).hasPassed() shouldEqual false
            Deadline.after(Long.MAX_VALUE).millisLeft() shouldEqual Long.MAX_VALUE
        }
    })

internal class UciNetworkTest :
    FunSpec({
        fun networkFile(): File {
            val file = File.createTempFile("holt-network", ".nn").also { it.deleteOnExit() }
            file.outputStream().use { randomNetwork().write(it) }

            return file
        }

        test("the engine offers to be given a network") {
            TestEngine().send("uci").lines shouldContain "option name EvalFile type string default <empty>"
        }

        test("a network that is named is read and played with") {
            val file = networkFile()
            val engine = TestEngine().send("setoption name EvalFile value ${file.path}")

            engine.lines shouldContain "info string network ${file.name}, (768 -> 16)x2 -> 1"

            engine.send("position startpos moves e2e4 e7e5").think("go depth 4")
            engine.bestMove.length shouldBeGreaterThan 3
        }

        test("a network that is not there leaves the engine playing as it did") {
            val engine = TestEngine().send("setoption name EvalFile value no-such-file.nn")

            engine.lines.last().startsWith("info string no network at") shouldEqual true

            engine.send("position fen $MATE_IN_ONE").think("go depth 2")
            engine.bestMove shouldEqual "a1a8"
        }

        test("taking the network away again goes back to the evaluation that was written down") {
            // Both engines settled on the search's own move, so that the moves can be compared.
            val settled = "setoption name RandomizeRootMoves value false"
            val plain = TestEngine().send(settled, "position startpos").think("go depth 5").last()

            val engine = TestEngine().send(settled, "setoption name EvalFile value ${networkFile().path}")
            engine.send("setoption name EvalFile value <empty>", "position startpos")

            engine.think("go depth 5").last() shouldEqual plain
        }
    })

/** The corners of what the GUI may send: a promotion with no piece named, and limits outside their range. */
internal class UciParsingTest :
    FunSpec({
        fun position(fen: String): DefaultPosition {
            val position = DefaultPosition()
            position.load(FEN(fen))

            return position
        }

        test("a promotion named without its piece is played as a queen") {
            val move = position("7k/4P3/8/8/8/8/7P/4K3 w - -").moveFor("e7e8")

            move.type shouldEqual MoveType.PROMOTION
            move.promoteTo shouldEqual PieceType.QUEEN

            val engine = TestEngine().send("position fen 7k/4P3/8/8/8/8/7P/4K3 w - - moves e7e8")

            engine.lines.any { it.startsWith("info string unknown move") } shouldEqual false
        }

        test("a promotion to a piece there is no letter for is no move") {
            position("7k/4P3/8/8/8/8/7P/4K3 w - -").moveFor("e7e8x") shouldEqual Move.NONE
            position("7k/4P3/8/8/8/8/7P/4K3 w - -").moveFor("e7e8k") shouldEqual Move.NONE
        }

        test("a depth or a node count outside its range is brought into it") {
            Limits.parse("depth 0".split(" ")).depth shouldEqual Depth(1)
            Limits.parse("depth -5".split(" ")).depth shouldEqual Depth(1)
            Limits.parse("depth 1000".split(" ")).depth shouldEqual Search.MAX_DEPTH
            Limits.parse("nodes 0".split(" ")).nodes shouldEqual 1L
            Limits.parse("nodes -1".split(" ")).nodes shouldEqual 1L
            Limits.parse("wtime -100 btime -100".split(" ")).let {
                it.whiteMillis shouldEqual 1L
                it.blackMillis shouldEqual 1L
            }
        }

        test("a value that is not a number, or a keyword with no value after it, leaves the limit as it was") {
            val limits = Limits.parse("depth many nodes 5000 movetime soon winc 100 movestogo".split(" "))

            limits.depth shouldEqual Search.MAX_DEPTH
            limits.nodes shouldEqual 5000L
            limits.moveMillis shouldEqual 0L
            limits.whiteIncrement shouldEqual 100L
            limits.movesToGo shouldEqual 0
            limits.infinite shouldEqual false
        }

        test("a position with nothing said about it is the opening") {
            TestEngine().send("position moves e2e4").lines.any { it.startsWith("info string unknown") } shouldEqual
                false
            TestEngine().send("position moves e2e5").lines.any { it.startsWith("info string unknown") } shouldEqual
                true
            TestEngine().send("position startpos moves").lines.any { it.startsWith("info string") } shouldEqual false
        }

        test("an option with a value that is not a number is left as it was, and the engine goes on") {
            val engine = TestEngine().send("setoption name Hash value big", "setoption name RootMoveDelta value wide")

            engine.lines.any { it.contains("failed") } shouldEqual false
            engine.send("position fen $MATE_IN_ONE").think("go depth 2")
            engine.bestMove shouldEqual "a1a8"
        }
    })

internal class MoveOverheadTest :
    FunSpec({
        test("what is held back from a move is what the GUI asked, or thirty milliseconds unasked") {
            Limits.parse("movetime 1000".split(" ")).millisFor(Color.WHITE) shouldEqual 1000 - Limits.OVERHEAD_MILLIS
            Limits.parse("movetime 1000".split(" "), overheadMillis = 100).millisFor(Color.WHITE) shouldEqual 900L
            Limits.parse("wtime 60000 movestogo 20".split(" "), overheadMillis = 100)
                .millisFor(Color.WHITE) shouldEqual 60_000 / 20 * Limits.HARD_SHARES - 100L
        }

        test("a movetime of nought is a clock that has run out, not the lack of one") {
            Limits.parse("movetime 0".split(" ")).millisFor(Color.WHITE) shouldEqual 1L
            Limits.parse("movetime -5".split(" ")).millisFor(Color.WHITE) shouldEqual 1L
            Limits.parse("movetime soon".split(" ")).millisFor(Color.WHITE) shouldEqual Long.MAX_VALUE
        }
    })
