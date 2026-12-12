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
package no.bjerkholt.frode.holt.syzygy

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withTests
import io.kotest.matchers.comparables.shouldBeLessThanOrEqualTo
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.equals.shouldNotEqual
import io.kotest.matchers.string.shouldContain
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.abs
import kotlin.math.sign
import kotlin.random.Random
import kotlin.time.Duration.Companion.seconds
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveList
import no.bjerkholt.frode.holt.core.MoveType
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.core.Square
import no.bjerkholt.frode.holt.core.load
import no.bjerkholt.frode.holt.core.toFEN
import no.bjerkholt.frode.holt.search.Search

/**
 * Two knights against a pawn with White to move, which the tables call won, and a line from it at the end of which the
 * board stands for the second time, the last four plies being a knight and a king each gone out and back.
 */
internal const val TWO_KNIGHTS_WON = "8/5k2/4N3/5p2/8/N7/2K5/8 w - - 0 1"

internal val TWO_KNIGHTS_ROUND_TRIP =
    "e6f4 f7f6 c2d3 f6g5 d3e3 g5g4 a3c4 g4h4 e3f3 h4g5 c4b2 g5f6 f4d5 f6f7 d5f4 f7f6".split(" ")

/** Where the tests expect the 3-4-5 piece tables. Tests needing them are skipped where they are not. */
internal val SYZYGY_PATH: String = System.getenv("SYZYGY_PATH") ?: (System.getProperty("user.home") + "/syzygy")

internal val tablebasesPresent: Boolean =
    Files.isDirectory(Path.of(SYZYGY_PATH)) && Files.exists(Path.of(SYZYGY_PATH, "KRvK.rtbw"))

internal class SyzygyIndexTest :
    FunSpec({
        test("the two kings have 462 legal placings once mirrored") {
            SyzygyIndex.MAP_KK.maxOf { it.max() } + 1 shouldEqual SyzygyIndex.KING_PAIR_PLACINGS.toInt()
        }

        test("every pawn square is numbered once, a2 highest, since that is the pawn a table leads with") {
            val pawnSquares = (8..55).map { SyzygyIndex.MAP_PAWNS[it] }.sorted()

            pawnSquares shouldEqual (0..47).toList()
            SyzygyIndex.MAP_PAWNS[Square.a2.index] shouldEqual 47
        }

        test("three unique pieces are numbered in the 31332 ways the groups are sized for") {
            6L * 63 * 62 + 4 * 28 * 62 + 4 * 7 * 28 + 4 * 7 * 6 shouldEqual SyzygyIndex.UNIQUE_TRIPLE_PLACINGS
        }

        test("a piece is numbered pawn 1 to king 6, with the black bit set for black") {
            SyzygyIndex.pieceCode(Piece.WHITE_PAWN) shouldEqual 1
            SyzygyIndex.pieceCode(Piece.WHITE_KING) shouldEqual 6
            SyzygyIndex.pieceCode(Piece.BLACK_PAWN) shouldEqual SyzygyIndex.BLACK + 1
            SyzygyIndex.pieceCode(Piece.BLACK_QUEEN) shouldEqual SyzygyIndex.BLACK + 5
        }

        test("the mirrors turn a square across the middle of the board, and the transpose across the long diagonal") {
            Square.a1.index xor SyzygyIndex.MIRROR_RANKS shouldEqual Square.a8.index
            Square.a1.index xor SyzygyIndex.MIRROR_FILES shouldEqual Square.h1.index
            SyzygyIndex.transposed(Square.b1.index) shouldEqual Square.a2.index
            SyzygyIndex.transposed(Square.d4.index) shouldEqual Square.d4.index
        }
    })

internal class SyzygyProbeTest :
    FunSpec({
        val tablebases = if (tablebasesPresent) Tablebases.open(SYZYGY_PATH) else null

        afterSpec { tablebases?.close() }

        fun probe(fen: String): Pair<Int, Int> {
            val chess = DefaultChess(FEN(fen))
            val probe = SyzygyProbe(tablebases!!, chess)

            val wdl = probe.probeWdl()
            probe.succeeded shouldEqual true

            val dtz = probe.probeDtz()
            probe.succeeded shouldEqual true

            return wdl to dtz
        }

        test("all 145 tables of up to five pieces are found").config(enabled = tablebasesPresent) {
            tablebases!!.count shouldEqual 145
            tablebases.largest shouldEqual 5
        }

        test("a queen against a bare king wins, for whichever side is to move").config(enabled = tablebasesPresent) {
            probe("8/8/8/4k3/8/8/8/3QK3 w - - 0 1").first shouldEqual SyzygyProbe.WIN
            probe("8/8/8/4k3/8/8/8/3QK3 b - - 0 1").first shouldEqual SyzygyProbe.LOSS
        }

        test("the same material the other way round is found through its colour-swapped key").config(
            enabled = tablebasesPresent
        ) {
            probe("3qk3/8/8/8/4K3/8/8/8 b - - 0 1").first shouldEqual SyzygyProbe.WIN
            probe("3qk3/8/8/8/4K3/8/8/8 w - - 0 1").first shouldEqual SyzygyProbe.LOSS
        }

        test("two knights cannot force mate and two kings alone are a draw").config(enabled = tablebasesPresent) {
            probe("8/8/8/4k3/8/8/8/1N1NK3 w - - 0 1").first shouldEqual SyzygyProbe.DRAW
            probe("8/8/8/4k3/8/8/8/4K3 w - - 0 1").first shouldEqual SyzygyProbe.DRAW
        }

        test("a king in front of its pawn on the sixth wins, and the rook's pawn does not").config(
            enabled = tablebasesPresent
        ) {
            probe("4k3/8/4K3/4P3/8/8/8/8 w - - 0 1").first shouldEqual SyzygyProbe.WIN
            probe("4k3/8/4K3/4P3/8/8/8/8 b - - 0 1").first shouldEqual SyzygyProbe.LOSS
            probe("k7/8/K7/P7/8/8/8/8 w - - 0 1").first shouldEqual SyzygyProbe.DRAW
        }

        test("a mated side has lost and is one ply from zeroing, and a stalemated one has drawn").config(
            enabled = tablebasesPresent
        ) {
            probe("7k/6Q1/6K1/8/8/8/8/8 b - - 0 1") shouldEqual (SyzygyProbe.LOSS to -1)
            probe("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1") shouldEqual (SyzygyProbe.DRAW to 0)
        }

        test("a mate in one is a win one ply from the end").config(enabled = tablebasesPresent) {
            probe("7k/8/6K1/8/8/8/8/5Q2 w - - 0 1") shouldEqual (SyzygyProbe.WIN to 1)
        }

        test("the wins of a root rank alike until a position has come up twice, and by their distance after").config(
            enabled = tablebasesPresent
        ) {
            fun ranksOf(chess: DefaultChess): List<Int> {
                val moves = chess.legalMoves
                val ranks = IntArray(moves.size)

                SyzygyProbe(tablebases!!, chess).rankRootMoves(moves, moves.size, ranks) shouldEqual
                    TableRanking.BY_DTZ

                return ranks.toList()
            }

            // Two knights against a pawn, won, sixteen plies since the pawn last moved, and the
            // position on the board for the second time: the knight went to d5 and back while
            // the king went to f7 and back.
            val game = DefaultChess(FEN(TWO_KNIGHTS_WON))
            TWO_KNIGHTS_ROUND_TRIP.forEach { uci -> game.make(game.legalMoves.first { it.toString() == uci }) }

            game.hasRepeated() shouldEqual true

            val wins = ranksOf(game).filter { it > 0 }

            // No win is called sure any more, and they stand apart by how soon each gets on.
            wins.none { it == SyzygyProbe.MAX_DTZ } shouldEqual true
            (wins.distinct().size > 1) shouldEqual true
            wins.all { it > SyzygyProbe.MAX_DTZ - 100 } shouldEqual true

            // The same board with no game behind it: every win the rule leaves alone ranks top.
            val fresh = DefaultChess(FEN(game.toFEN().string))

            fresh.hasRepeated() shouldEqual false
            (ranksOf(fresh).count { it == SyzygyProbe.MAX_DTZ } > 1) shouldEqual true
        }

        test("a move that brings a position up for the third time ranks as a draw where only results are held").config(
            enabled = tablebasesPresent
        ) {
            // The rook table alone, without its distances, so the root is ranked by result.
            val directory = Files.createTempDirectory("holt-wdl-only")
            Files.copy(Path.of(SYZYGY_PATH, "KRvK.rtbw"), directory.resolve("KRvK.rtbw"))

            // The rook and the king have each gone out and back twice but for the king's last
            // step home, which would bring the starting position up for the third time. Black
            // has lost by the table whatever it plays, and that step is a draw all the same.
            val chess = DefaultChess(FEN("8/8/8/4k3/8/8/8/R3K3 w - - 0 1"))
            "a1a2 e5e6 a2a1 e6e5 a1a2 e5e6 a2a1".split(" ").forEach { uci ->
                chess.make(chess.legalMoves.first { it.toString() == uci })
            }

            Tablebases.open(directory.toString()).use { tables ->
                val moves = chess.legalMoves
                val ranks = IntArray(moves.size)

                SyzygyProbe(tables, chess).rankRootMoves(moves, moves.size, ranks) shouldEqual TableRanking.BY_WDL

                for (i in 0 ..< moves.size) {
                    withClue(moves[i].toString()) {
                        ranks[i] shouldEqual (if (moves[i].toString() == "e6e5") 0 else -SyzygyProbe.MAX_DTZ)
                    }
                }
            }

            directory.toFile().deleteRecursively()
        }
    })

/**
 * The tables checked against themselves, without needing anyone else's answers.
 *
 * Whatever a position is worth to the side to move has to be the best of what its moves leave, each seen from the
 * other side. That holds exactly for the result the game has without the fifty move rule, which is a cursed win
 * counted as a win and a blessed loss as a loss, so it is the sign of each result that is compared.
 *
 * A mistake anywhere in building an index or reading a block would give a position some other position's value, and
 * across thousands of random positions that cannot keep agreeing with the values of the positions around it. Each
 * material set is chosen for a different part of the index: pawns on one side and on both, the files a pawn table is
 * split by, tables holding both sides to move, tables where both sides have the same pieces, and lead groups of kings
 * alone or with a unique piece.
 */
internal class SyzygyConsistencyTest :
    FunSpec({
        val tablebases = if (tablebasesPresent) Tablebases.open(SYZYGY_PATH) else null

        afterSpec { tablebases?.close() }

        val materials =
            listOf(
                "KQvK",
                "KPvK",
                "KRvKN",
                "KQvKP",
                "KRvKR",
                "KPvKP",
                "KBNvK",
                "KBBvKN",
                "KRPvKR",
                "KPPvKP",
                "KNPvKB",
                "KQPvKQ",
                "KRBvKR",
                "KNNvKP",
                "KQvKRP",
                "KPPvKR",
            )

        withTests(nameFn = { "win, draw and loss agree with the moves in $it positions" }, materials) { material ->
            if (!tablebasesPresent) return@withTests

            val random = Random(material.hashCode())
            var checked = 0

            while (checked < 150) {
                val chess = randomPosition(material, random) ?: continue
                val probe = SyzygyProbe(tablebases!!, chess)

                val wdl = probe.probeWdl()
                probe.succeeded shouldEqual true

                val moves = chess.legalMoves.toList()
                val expected =
                    if (moves.isEmpty()) {
                        if (chess.checkers.isNotEmpty()) -1 else 0
                    } else {
                        moves.maxOf { move ->
                            chess.make(move)

                            val child =
                                if (chess.legalMoves.isEmpty()) {
                                    if (chess.checkers.isNotEmpty()) -1 else 0
                                } else {
                                    probe.probeWdl().sign.also { probe.succeeded shouldEqual true }
                                }

                            chess.unmake()
                            -child
                        }
                    }

                withClue(chess.toFEN()) { wdl.sign shouldEqual expected }
                checked++
            }
        }

        withTests(nameFn = { "distance to zeroing agrees with the best move in $it positions" }, materials) { material
            ->
            if (!tablebasesPresent) return@withTests

            val random = Random(material.hashCode() + 1)
            var checked = 0

            while (checked < 60) {
                val chess = randomPosition(material, random) ?: continue
                val probe = SyzygyProbe(tablebases!!, chess)

                val wdl = probe.probeWdl()
                val dtz = probe.probeDtz()
                probe.succeeded shouldEqual true

                withClue(chess.toFEN()) { dtz.sign shouldEqual wdl.sign }

                // Only plain wins are followed, since a win the fifty move rule takes away is
                // counted from a hundred and is not a distance anything else is measured in.
                if (wdl != SyzygyProbe.WIN || dtz > 100) {
                    checked++
                    continue
                }

                var fastest = Int.MAX_VALUE

                for (move in chess.legalMoves.toList()) {
                    val zeroing =
                        move.type == MoveType.EN_PASSANT ||
                            chess.getPiece(move.to) != Piece.NONE ||
                            chess.getPiece(move.from).type == PieceType.PAWN

                    chess.make(move)

                    val cost =
                        when {
                            chess.legalMoves.isEmpty() && chess.checkers.isNotEmpty() -> 1
                            zeroing -> if (probe.probeWdl() == SyzygyProbe.LOSS) 1 else Int.MAX_VALUE
                            else -> probe.probeDtz().let { if (it < 0 && it >= -100) 1 - it else Int.MAX_VALUE }
                        }

                    chess.unmake()

                    fastest = minOf(fastest, cost)
                }

                // The tables are allowed to read a ply short, and the moves' distances were read
                // from the same tables, so the two can differ by one and no more.
                withClue(chess.toFEN()) { abs(dtz - fastest) shouldBeLessThanOrEqualTo 1 }
                checked++
            }
        }
    })

/**
 * A legal position holding [material], written as a table name with white's pieces first, and nothing else on the
 * board. Null when the random placing turned out illegal, which the caller simply tries again.
 */
internal fun randomPosition(material: String, random: Random): DefaultChess? {
    val (white, black) = material.split('v')
    val board = CharArray(64) { ' ' }

    fun place(letter: Char): Int {
        while (true) {
            val square = if (letter.lowercaseChar() == 'p') random.nextInt(8, 56) else random.nextInt(64)
            if (board[square] == ' ') {
                board[square] = letter
                return square
            }
        }
    }

    val whiteKing = place('K')
    val blackKing = place('k')

    if (abs(whiteKing / 8 - blackKing / 8) <= 1 && abs(whiteKing % 8 - blackKing % 8) <= 1) return null

    white.drop(1).forEach { place(it) }
    black.drop(1).forEach { place(it.lowercaseChar()) }

    val placement =
        (7 downTo 0).joinToString("/") { rank ->
            val row = StringBuilder()
            var empty = 0

            for (file in 0..7) {
                val letter = board[rank * 8 + file]

                if (letter == ' ') {
                    empty++
                } else {
                    if (empty > 0) row.append(empty)
                    row.append(letter)
                    empty = 0
                }
            }

            if (empty > 0) row.append(empty)
            row.toString()
        }

    val toMove = if (random.nextBoolean()) "w" else "b"

    // The side that has just moved cannot have left its own king in check, and a FEN that has it
    // so is refused.
    return try {
        DefaultChess(FEN("$placement $toMove - - 0 1"))
    } catch (_: IllegalArgumentException) {
        null
    }
}

/**
 * What can be said of the tables without any: how they are found, named and keyed, and how a probe fails without them.
 */
internal class SyzygyFilesTest :
    FunSpec({
        fun emptyDirectory(): Path = Files.createTempDirectory("holt-syzygy").also { it.toFile().deleteOnExit() }

        fun tableFiles(directory: Path, vararg names: String, bytes: Int = 0) =
            names.forEach { Files.write(directory.resolve(it), ByteArray(bytes)).toFile().deleteOnExit() }

        fun tableFile(directory: Path, name: String, hex: String) =
            Files.write(directory.resolve(name), hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
                .toFile()
                .deleteOnExit()

        // The 272 bytes of KQvK.rtbw: the header, the one sparse index entry, the block lengths,
        // the
        // pair table of seventeen symbols from byte 38, and from byte 128 the two blocks of values.
        val wholeKQvK =
            "71e8235d3100ee566500800400060f000200000007010f000f000f000b00" +
                "05000200000011000bb0000330000d10000ee00010000100000009900008" +
                "10000110000440000230000dd00004000102f0ff00f0ff06600008800000" +
                "000000000040295e391c0000000000000000000000000000000000000000" +
                "0000000000000000e30c09dc1463295d3ffc6629d8660c8e76ab9dc14630" +
                "65739dd1bffc6629d8660c8e76ab9dc1463065739dd1bffffffffffffff2" +
                "04210842108023291d948eca23b291d8c509d2a05066502120d4a8652849" +
                "fffffea47000000000000000000000000000000000000000000000000000" +
                "00000000000000000000000000000000af0d561da4523cb21a8cf05e9bc5" +
                "cc6e"

        // The first 144 bytes, as a download that stopped short leaves them: of the two blocks of
        // values only the first sixteen bytes of the first.
        val cutShortKQvK = wholeKQvK.take(2 * 144)

        // Symbol 13, which stands for the value 2 (bytes 77 to 79 read 02 f0 ff: the left half 2,
        // the right NO_SYMBOL), written over as the pair of itself and itself, 0d d0 00.
        val cyclicKQvK = wholeKQvK.replaceRange(2 * 77, 2 * 80, "0dd000")

        fun table(name: String): TablebaseFile = TablebaseFile(name, Path.of(name), dtz = false)

        val rook = "4k3/8/8/8/8/8/8/R3K3 w - -"

        test("a directory that is not there, or holds no tables, gives an empty set rather than an error") {
            Tablebases.open("/no/such/directory/holt-syzygy").use {
                it.count shouldEqual 0
                it.largest shouldEqual 0
                it.toString() shouldEqual "0 tablebases of up to 0 pieces"
            }
            Tablebases.open(emptyDirectory().toString()).use { it.count shouldEqual 0 }
            Tablebases.open("").use { it.count shouldEqual 0 }
            Tablebases.open("~/no-such-directory-holt-syzygy").use { it.count shouldEqual 0 }
        }

        test("the tables are known by their names, and a name that is not a table's is passed over") {
            val directory = emptyDirectory()
            tableFiles(
                directory,
                "KRvK.rtbw",
                "KRvK.rtbz",
                "KQvK.rtbw",
                "KQRRvKQRR.rtbw",
                "notatable.rtbw",
                "KRvK.txt",
            )

            Tablebases.open(directory.toString()).use { tables ->
                tables.count shouldEqual 2
                tables.largest shouldEqual 3
                tables.toString() shouldEqual "2 tablebases of up to 3 pieces"
                tables.wdl(table("KRvK").key)!!.name shouldEqual "KRvK"
                // The same material the other way round is the same file.
                tables.wdl(table("KRvK").swappedKey)!!.name shouldEqual "KRvK"
                tables.dtz(table("KRvK").key)!!.dtz shouldEqual true
                tables.wdl(table("KQvK").key)!!.name shouldEqual "KQvK"
                tables.dtz(table("KQvK").key) shouldEqual null
                tables.wdl(table("KBvK").key) shouldEqual null
            }
        }

        test("several directories are searched, separated as the platform separates paths") {
            val first = emptyDirectory()
            val second = emptyDirectory()
            tableFiles(first, "KRvK.rtbw")
            tableFiles(second, "KRvK.rtbw", "KRvK.rtbz", "KNvK.rtbw")

            val paths =
                listOf(first.toString(), "/no/such/directory", second.toString()).joinToString(File.pathSeparator)

            Tablebases.open(paths).use { tables ->
                tables.count shouldEqual 2
                tables.wdl(table("KRvK").key) shouldNotEqual null
                tables.dtz(table("KRvK").key) shouldNotEqual null
                tables.wdl(table("KNvK").key) shouldNotEqual null
            }
        }

        test("a table's name says what it holds and which side leads") {
            table("KRPvKP").let {
                it.pieceCount shouldEqual 5
                it.hasPawns shouldEqual true
                it.hasUniquePieces shouldEqual true
                it.pawnCount.toList() shouldEqual listOf(1, 1)
                it.key shouldNotEqual it.swappedKey
            }
            // The side with fewer pawns leads, whichever colour it is.
            table("KPPvKP").pawnCount.toList() shouldEqual listOf(1, 2)
            table("KPvKPP").pawnCount.toList() shouldEqual listOf(1, 2)
            table("KQvK").let {
                it.pieceCount shouldEqual 3
                it.hasPawns shouldEqual false
                it.key shouldNotEqual it.swappedKey
                it.key shouldEqual MaterialKey(white = Tablebases.pack(intArrayOf(0, 0, 0, 0, 1)), black = 0)
                it.swappedKey shouldEqual MaterialKey(white = 0, black = Tablebases.pack(intArrayOf(0, 0, 0, 0, 1)))
            }
            table("KQvKQ").let { it.key shouldEqual it.swappedKey }
            table("KNNvK").hasUniquePieces shouldEqual false
            Tablebases.pack(intArrayOf(1, 2, 3, 4, 5)) shouldEqual 0x54321L
        }

        test("the material key of a board is the key of the table that holds it") {
            val chess = DefaultChess(FEN(rook))
            Tablebases.materialKey(chess) shouldEqual table("KRvK").key

            chess.load(FEN("r3k3/8/8/8/8/8/8/4K3 w - -"))
            Tablebases.materialKey(chess) shouldEqual table("KRvK").swappedKey

            chess.load(FEN.STARTING_POSITION)
            val side = Tablebases.pack(intArrayOf(8, 2, 2, 2, 1))
            Tablebases.materialKey(chess) shouldEqual MaterialKey(white = side, black = side)
        }

        test("a probe against an empty set fails rather than answers, and ranks nothing") {
            Tablebases.open(emptyDirectory().toString()).use { tables ->
                val chess = DefaultChess(FEN(rook))
                val probe = SyzygyProbe(tables, chess)

                probe.probeWdl() shouldEqual SyzygyProbe.DRAW
                probe.succeeded shouldEqual false
                probe.probeDtz() shouldEqual 0
                probe.succeeded shouldEqual false

                val ranks = IntArray(MoveList.MAX_MOVES)

                probe.rankRootMoves(chess.legalMoves, chess.legalMoves.size, ranks) shouldEqual TableRanking.NONE
                FEN(chess) shouldEqual FEN("4k3/8/8/8/8/8/8/R3K3 w - - 0 1")
            }
        }

        test("a file that is no Syzygy file is not mapped, and says why, once") {
            val directory = emptyDirectory()
            tableFiles(directory, "KRvK.rtbw", bytes = 64 + 16) // the length a file has, but not its magic
            tableFiles(directory, "KQvK.rtbw", bytes = 100) // no Syzygy file is this long
            val reported = mutableListOf<String>()

            Tablebases.open(directory.toString()) { reported += it }
                .use { tables ->
                    val notMagic = tables.wdl(table("KRvK").key)!!
                    val wrongLength = tables.wdl(table("KQvK").key)!!

                    tables.segment(notMagic) shouldEqual null
                    notMagic.failure!! shouldContain "is not a Syzygy file"
                    tables.segment(notMagic) shouldEqual null
                    tables.segment(wrongLength) shouldEqual null
                    wrongLength.failure!! shouldContain "which no Syzygy file is"

                    reported shouldEqual listOf(notMagic.failure, wrongLength.failure)
                    reported[0] shouldContain "KRvK.rtbw"
                    reported[1] shouldContain "KQvK.rtbw"
                }
        }

        test(
            "a file cut short past its header is given up at the probe that falls off it, said once, and the search goes on"
        ) {
            val directory = emptyDirectory()
            tableFile(directory, "KQvK.rtbw", cutShortKQvK)
            val reported = mutableListOf<String>()
            val queenDown = "8/8/8/4k3/8/8/8/3QK3 b - - 0 1"

            Tablebases.open(directory.toString()) { reported += it }
                .use { tables ->
                    val file = tables.wdl(table("KQvK").key)!!
                    tables.segment(file) shouldNotEqual null // the header reads as a table's

                    val probe = SyzygyProbe(tables, DefaultChess(FEN(queenDown)))
                    probe.probeWdl() shouldEqual SyzygyProbe.DRAW
                    probe.succeeded shouldEqual false

                    file.failure!! shouldContain "cut short or written over"
                    tables.segment(file) shouldEqual null
                    reported shouldEqual listOf(file.failure)
                    reported[0] shouldContain "KQvK.rtbw"

                    probe.probeWdl() shouldEqual SyzygyProbe.DRAW
                    probe.succeeded shouldEqual false
                    reported.size shouldEqual 1

                    val result = Search(DefaultChess(FEN(queenDown)), tablebases = tables).search(Depth(6))
                    result.bestMove shouldNotEqual Move.NONE
                    result.tablebaseHits shouldEqual 0L
                }
        }

        test("a file whose pair table leads back to itself is given up when it is mapped, and the probe goes on")
            .config(timeout = 20.seconds) {
                // A symbol that is a pair of itself has no end to be taken apart to, and before
                // the check a probe whose index led into it never came back: this position's did,
                // found by probing every KQvK position with black to move. The timeout is for that.
                val directory = emptyDirectory()
                tableFile(directory, "KQvK.rtbw", cyclicKQvK)
                val reported = mutableListOf<String>()
                val hung = "k7/8/8/8/8/8/8/KQ6 b - - 0 1"

                Tablebases.open(directory.toString()) { reported += it }
                    .use { tables ->
                        val file = tables.wdl(table("KQvK").key)!!
                        tables.segment(file) shouldEqual null
                        file.failure!! shouldContain "symbol 13 of a pair table leads back to itself"
                        reported shouldEqual listOf(file.failure)
                        reported[0] shouldContain "KQvK.rtbw"

                        val probe = SyzygyProbe(tables, DefaultChess(FEN(hung)))
                        probe.probeWdl() shouldEqual SyzygyProbe.DRAW
                        probe.succeeded shouldEqual false
                        reported.size shouldEqual 1
                    }
            }

        test("a search with an empty set of tables is the search with none, node for node") {
            val fen = "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"
            val without = Search(DefaultChess(FEN(fen))).search(Depth(7))

            Tablebases.open(emptyDirectory().toString()).use { tables ->
                val with = Search(DefaultChess(FEN(fen)), tablebases = tables).search(Depth(7))

                with.bestMove shouldEqual without.bestMove
                with.nodes shouldEqual without.nodes
                with.tablebaseHits shouldEqual 0L
            }
        }
    })
