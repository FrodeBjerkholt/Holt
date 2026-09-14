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

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withTests
import io.kotest.matchers.comparables.shouldBeLessThanOrEqualTo
import io.kotest.matchers.equals.shouldEqual
import java.nio.file.Files
import java.nio.file.Path
import kotlin.random.Random

/** Where the tests expect the 3-4-5 piece tables. Tests needing them are skipped where they are not. */
internal val SYZYGY_PATH: String = System.getenv("SYZYGY_PATH") ?: (System.getProperty("user.home") + "/syzygy")

internal val tablebasesPresent: Boolean =
    Files.isDirectory(Path.of(SYZYGY_PATH)) && Files.exists(Path.of(SYZYGY_PATH, "KRvK.rtbw"))

internal class SyzygyIndexTest :
    FunSpec({
        test("the two kings have 462 legal placings once mirrored") {
            SyzygyIndex.MAP_KK.maxOf { it.max() } shouldEqual 461
        }

        test("every pawn square is numbered once, a2 highest, since that is the pawn a table leads with") {
            val pawnSquares = (8..55).map { SyzygyIndex.MAP_PAWNS[it] }.sorted()

            pawnSquares shouldEqual (0..47).toList()
            SyzygyIndex.MAP_PAWNS[Square.a2.index] shouldEqual 47
        }

        test("three unique pieces are numbered in the 31332 ways the groups are sized for") {
            6L * 63 * 62 + 4 * 28 * 62 + 4 * 7 * 28 + 4 * 7 * 6 shouldEqual 31332L
        }
    })

internal class SyzygyProbeTest :
    FunSpec({
        val tablebases = if (tablebasesPresent) Tablebases.open(SYZYGY_PATH) else null

        afterSpec { tablebases?.close() }

        fun probe(fen: String): Pair<Int, Int> {
            val chess = DefaultChess().apply { load(FEN(fen)) }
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
                                    Integer.signum(probe.probeWdl()).also { probe.succeeded shouldEqual true }
                                }

                            chess.unmake()
                            -child
                        }
                    }

                withClue(chess.toFEN()) { Integer.signum(wdl) shouldEqual expected }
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

                withClue(chess.toFEN()) { Integer.signum(dtz) shouldEqual Integer.signum(wdl) }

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
                withClue(chess.toFEN()) { Math.abs(dtz - fastest) shouldBeLessThanOrEqualTo 1 }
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

    if (Math.abs(whiteKing / 8 - blackKing / 8) <= 1 && Math.abs(whiteKing % 8 - blackKing % 8) <= 1) return null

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
    val notToMove = if (toMove == "w") "b" else "w"

    // The side that has just moved cannot have left its own king in check.
    val other = DefaultChess().apply { load(FEN("$placement $notToMove - - 0 1")) }
    if (other.checkers.isNotEmpty()) return null

    return DefaultChess().apply { load(FEN("$placement $toMove - - 0 1")) }
}
