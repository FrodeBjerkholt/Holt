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
package no.bjerkholt.frode.holt.uci

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveType
import no.bjerkholt.frode.holt.core.Square

/**
 * The Polyglot book reader, exercised with books written here rather than with one downloaded from anywhere, so that
 * the test says what it means: these are the records, this is the move that must come back.
 */
internal class BookTest :
    FunSpec({
        /** A board at [fen], or at the opening position when none is named. */
        fun board(fen: String = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"): DefaultChess =
            DefaultChess(FEN(fen))

        /** The move [from]-[to] as Polyglot writes it: three bits a file and three a rank, the target first. */
        fun bits(from: String, to: String, promotion: Int = 0): Int {
            val square = { name: String -> Square[name] }
            val f = square(from)
            val t = square(to)

            return (promotion shl 12) or
                (f.rank.index shl 9) or
                (f.file.index shl 6) or
                (t.rank.index shl 3) or
                t.file.index
        }

        /** Writes a book of [records], each a key, a move and a weight, in the order the format wants them. */
        fun bookOf(vararg records: Triple<Long, Int, Int>): Book {
            val sorted = records.sortedWith { a, b -> a.first.toULong().compareTo(b.first.toULong()) }
            val buffer = ByteBuffer.allocate(sorted.size * Book.ENTRY_BYTES).order(ByteOrder.BIG_ENDIAN)

            sorted.forEach { (key, move, weight) ->
                buffer.putLong(key)
                buffer.putShort(move.toShort())
                buffer.putShort(weight.toShort())
                buffer.putInt(0)
            }

            val file = File.createTempFile("book", ".bin").also { it.deleteOnExit() }
            file.writeBytes(buffer.array())

            return Book.read(file) { error(it) } ?: error("the book just written could not be read")
        }

        test("a move the book holds for the position is the move it answers with") {
            val chess = board()
            val book = bookOf(Triple(chess.zobristKey.key, bits("e2", "e4"), 100))

            book.moveFor(chess).toString() shouldBe "e2e4"
        }

        test("the opening position hashes to what Polyglot says, which is why a published book fits") {
            // The same constant PolyglotTest asserts. Without it a book would simply never be
            // found.
            board().zobristKey.key shouldBe 0x463b96181691fc9c
        }

        test("a position the book does not hold leaves the engine to search") {
            val chess = board()
            val book = bookOf(Triple(chess.zobristKey.key + 1, bits("e2", "e4"), 100))

            book.moveFor(chess) shouldBe Move.NONE
        }

        test("a move that is not legal in the position is passed over rather than played") {
            val chess = board()
            // A rook from a1 to a5 through its own pawn: a record like this can only be a book
            // written for another
            // position that happens to share the key.
            val book = bookOf(Triple(chess.zobristKey.key, bits("a1", "a5"), 100))

            book.moveFor(chess) shouldBe Move.NONE
        }

        test("all the moves the book holds come up, which is the variety a book is for") {
            val chess = board()
            val book =
                bookOf(
                    Triple(chess.zobristKey.key, bits("e2", "e4"), 100),
                    Triple(chess.zobristKey.key, bits("d2", "d4"), 100),
                    Triple(chess.zobristKey.key, bits("g1", "f3"), 100),
                )

            val random = Random(1)
            val seen = (1..200).map { book.moveFor(chess, random).toString() }.toSet()

            seen shouldBe setOf("e2e4", "d2d4", "g1f3")
        }

        test("a move of ten times the weight is picked far more often than one of a tenth") {
            val chess = board()
            val book =
                bookOf(
                    Triple(chess.zobristKey.key, bits("e2", "e4"), 1000),
                    Triple(chess.zobristKey.key, bits("h2", "h3"), 10),
                )

            val random = Random(7)
            val king = (1..1000).count { book.moveFor(chess, random).toString() == "e2e4" }

            // The shares are 1000 to 10, so about 990 of a thousand; a wide band, since this is a
            // draw and not a sum.
            (king > 940) shouldBe true
        }

        test("castling is read although the format writes it as the king taking its own rook") {
            val chess = board("r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQkq - 0 1")
            val book = bookOf(Triple(chess.zobristKey.key, bits("e1", "h1"), 100))

            book.moveFor(chess).toString() shouldBe "e1g1"
        }

        test("castling the other way, and for the other colour") {
            val white = board("r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQkq - 0 1")
            bookOf(Triple(white.zobristKey.key, bits("e1", "a1"), 100)).moveFor(white).toString() shouldBe "e1c1"

            val black = board("r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R b KQkq - 0 1")
            bookOf(Triple(black.zobristKey.key, bits("e8", "h8"), 100)).moveFor(black).toString() shouldBe "e8g8"
        }

        test("a promotion is read with the piece it promotes to") {
            val chess = board("8/4P3/8/8/8/8/8/k5K1 w - - 0 1")
            val book = bookOf(Triple(chess.zobristKey.key, bits("e7", "e8", promotion = 4), 100))

            book.moveFor(chess).toString() shouldBe "e7e8q"
        }

        test("a file that is not a whole number of records is refused with a word about it") {
            val file = File.createTempFile("book", ".bin").also { it.deleteOnExit() }
            file.writeBytes(ByteArray(Book.ENTRY_BYTES + 3))

            var complaint = ""
            Book.read(file) { complaint = it } shouldBe null
            complaint.contains("Polyglot") shouldBe true
        }

        test("a book that is not there is refused with a word about it") {
            var complaint = ""
            Book.read(File("no-such-book.bin")) { complaint = it } shouldBe null
            complaint.contains("no book") shouldBe true
        }

        test("the records are found by halving, so a book of many keys still answers") {
            val chess = board()
            val records =
                (1..5000).map { Triple(chess.zobristKey.key + it, bits("a2", "a3"), 100) } +
                    Triple(chess.zobristKey.key, bits("e2", "e4"), 100)

            bookOf(*records.toTypedArray()).moveFor(chess).toString() shouldBe "e2e4"
        }

        test("a book is asked for either colour, since it knows nothing of whose turn it is") {
            val black = board("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1")
            val book = bookOf(Triple(black.zobristKey.key, bits("c7", "c5"), 100))

            book.moveFor(black).toString() shouldBe "c7c5"
        }
    })

/** The book reached through the engine's own options, which is how a GUI will meet it. */
internal class UciBookTest :
    FunSpec({
        fun bookFile(key: Long, from: String, to: String): File {
            val f = Square[from]
            val t = Square[to]
            val move = (f.rank.index shl 9) or (f.file.index shl 6) or (t.rank.index shl 3) or t.file.index

            val buffer = ByteBuffer.allocate(Book.ENTRY_BYTES).order(ByteOrder.BIG_ENDIAN)
            buffer.putLong(key)
            buffer.putShort(move.toShort())
            buffer.putShort(100)
            buffer.putInt(0)

            return File.createTempFile("book", ".bin").also {
                it.deleteOnExit()
                it.writeBytes(buffer.array())
            }
        }

        /** Runs [commands] through a fresh engine and gives back everything it said. */
        fun engine(vararg commands: String): List<String> {
            val said = mutableListOf<String>()
            Uci((commands.joinToString("\n") + "\nquit\n").reader().buffered(), { said.add(it) }).run()
            return said
        }

        val startKey = 0x463b96181691fc9cL

        test("with OwnBook on and a book naming a move, the move is played without a search") {
            val file = bookFile(startKey, "e2", "e4")

            val said =
                engine(
                    "setoption name BookFile value ${file.absolutePath}",
                    "setoption name OwnBook value true",
                    "position startpos",
                    "go depth 30",
                )

            said.last { it.startsWith("bestmove") } shouldBe "bestmove e2e4"
            // Nothing was searched, so there is no report of a depth reached.
            said.none { it.startsWith("info depth") } shouldBe true
        }

        test("a go that fails before its search is started still answers, with no move") {
            // The GUI has no other way of learning that no move is coming. The book's line is the
            // one thing a `go` says from the thread that reads the commands before its search is
            // under way, so that is where a test can make the failure happen; in a game it is the
            // memory running out while the searches are built, see UciCommandTest.
            val file = bookFile(startKey, "e2", "e4")
            val said = mutableListOf<String>()
            val commands =
                listOf(
                    "setoption name BookFile value ${file.absolutePath}",
                    "setoption name OwnBook value true",
                    "position startpos",
                    "go depth 30",
                    "isready",
                    "quit",
                )

            Uci(
                    commands.joinToString("\n", postfix = "\n").reader().buffered(),
                    { line ->
                        if (line.startsWith("info string book move")) throw OutOfMemoryError("pretended")
                        said.add(line)
                    },
                )
                .run()

            // The first line is the book's, said when it was opened.
            said.drop(1) shouldBe listOf("info string go failed: pretended", "bestmove (none)", "readyok")
        }

        test("with OwnBook left off the book is not asked, and the engine searches as before") {
            val file = bookFile(startKey, "a2", "a3")

            val said = engine("setoption name BookFile value ${file.absolutePath}", "position startpos", "go depth 4")

            said.any { it.startsWith("info depth") } shouldBe true
            said.last { it.startsWith("bestmove") } shouldNotBe "bestmove a2a3"
        }

        test("a book that does not know the position leaves the search to answer") {
            val file = bookFile(startKey + 1, "e2", "e4")

            val said =
                engine(
                    "setoption name BookFile value ${file.absolutePath}",
                    "setoption name OwnBook value true",
                    "position startpos",
                    "go depth 4",
                )

            said.any { it.startsWith("info depth") } shouldBe true
        }

        test("the engine says how large a book it has read, and complains about one it cannot") {
            val file = bookFile(startKey, "e2", "e4")

            engine("setoption name BookFile value ${file.absolutePath}").any {
                it.startsWith("info string book") && it.contains("1 moves")
            } shouldBe true

            engine("setoption name BookFile value no-such-book.bin").any { it.contains("no book at") } shouldBe true
        }

        test("a book is offered as an option, so a GUI knows it is there") {
            val said = engine("uci")

            said.any { it == "option name OwnBook type check default false" } shouldBe true
            said.any { it == "option name BookFile type string default <empty>" } shouldBe true
        }
    })

/** The edges of a book: records of no weight, keys above the signed range, an empty file, and a seeded draw. */
internal class BookEdgeTest :
    FunSpec({
        fun board(): DefaultChess = DefaultChess(FEN.STARTING_POSITION)

        fun bits(from: Square, to: Square): Int =
            (from.rank.index shl 9) or (from.file.index shl 6) or (to.rank.index shl 3) or to.file.index

        fun bookFile(records: List<Triple<Long, Int, Int>>): File {
            val sorted = records.sortedWith { a, b -> a.first.toULong().compareTo(b.first.toULong()) }
            val buffer = ByteBuffer.allocate(sorted.size * Book.ENTRY_BYTES).order(ByteOrder.BIG_ENDIAN)

            sorted.forEach { (key, move, weight) ->
                buffer.putLong(key)
                buffer.putShort(move.toShort())
                buffer.putShort(weight.toShort())
                buffer.putInt(0)
            }

            return File.createTempFile("book", ".bin").also {
                it.deleteOnExit()
                it.writeBytes(buffer.array())
            }
        }

        fun bookOf(records: List<Triple<Long, Int, Int>>): Book =
            Book.read(bookFile(records)) { error(it) } ?: error("the book just written could not be read")

        test("a record of no weight is passed over, and a book of nothing but them answers nothing") {
            val chess = board()
            val key = chess.zobristKey.key
            val book =
                bookOf(listOf(Triple(key, bits(Square.e2, Square.e4), 0), Triple(key, bits(Square.d2, Square.d4), 5)))

            repeat(20) { book.moveFor(chess, Random(it.toLong())).toString() shouldBe "d2d4" }
            bookOf(listOf(Triple(key, bits(Square.e2, Square.e4), 0))).moveFor(chess) shouldBe Move.NONE
        }

        test("a key above the signed range is found, since the keys are ordered unsigned") {
            // Played on until a position's key has its top bit set, which as a signed number is
            // below every key without it.
            val chess = board()
            val random = Random(5)

            while (chess.zobristKey.key >= 0) {
                val moves = chess.legalMoves
                chess.make(moves[random.nextInt(moves.size)])
            }

            val move = chess.legalMoves.first { it.type == MoveType.NORMAL }
            val filler =
                (1..200).map { Triple(it.toLong() * 0x0123456789ABL, bits(Square.a2, Square.a3), 100) } +
                    (1..200).map { Triple(Long.MIN_VALUE + it * 0x1234567L, bits(Square.a2, Square.a3), 100) }

            bookOf(filler + Triple(chess.zobristKey.key, bits(move.from, move.to), 100)).moveFor(chess) shouldBe move
        }

        test("the number of records is the size of the book, and an empty file is refused with a word") {
            val chess = board()
            val records = (1..3).map { Triple(chess.zobristKey.key + it, bits(Square.e2, Square.e4), 100) }

            bookOf(records).size shouldBe 3

            var said = ""
            Book.read(bookFile(listOf())) { said = it } shouldBe null
            said shouldContain "0 bytes"
        }

        test("the same seed draws the same moves, and another seed another line") {
            val chess = board()
            val key = chess.zobristKey.key
            val book =
                bookOf(
                    listOf(
                        Triple(key, bits(Square.e2, Square.e4), 40),
                        Triple(key, bits(Square.d2, Square.d4), 30),
                        Triple(key, bits(Square.c2, Square.c4), 20),
                        Triple(key, bits(Square.g1, Square.f3), 10),
                    )
                )

            fun drawn(seed: Long): List<String> = (1..30).map { book.moveFor(chess, Random(seed + it)).toString() }

            drawn(3) shouldBe drawn(3)
            drawn(3).toSet().size shouldBe 4
            drawn(3) shouldNotBe drawn(4)
        }
    })
