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

import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withTests
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.equals.shouldNotEqual
import kotlin.random.Random
import no.bjerkholt.frode.holt.search.Search

/**
 * A game is a position that knows whether it is over and keeps a Zobrist key of itself. The key is built up move by
 * move, so it is checked here against the key of the same position set up from scratch, and the ways a game ends are
 * checked for what they say and for which of them is said first.
 */
internal class ChessTest :
    FunSpec({
        fun chess(fen: String): DefaultChess {
            val chess = DefaultChess(FEN(fen))

            return chess
        }

        fun DefaultChess.play(vararg moves: String) {
            for (uci in moves) {
                make(legalMoves.firstOrNull { it.toString() == uci } ?: error("$uci is not legal in ${FEN(this)}"))
            }
        }

        test("a game that has just begun is not over, has no result and no reason to have one") {
            val state = chess(FEN.STARTING_POSITION.string).gameState

            state.finished shouldEqual false
            state.result shouldEqual null
            state.endReason shouldEqual null
            state shouldEqual DefaultGameState.ONGOING
        }

        withTests(
            nameFn = { "${it.first} is ${it.second}" },
            listOf(
                // Fool's mate: white has no move and is in check.
                Triple(
                    "white mated",
                    DefaultGameState.BLACK_WIN,
                    "rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq -",
                ),
                Triple("black mated on the back rank", DefaultGameState.WHITE_WIN, "R5k1/5ppp/8/8/8/8/8/6K1 b - -"),
                Triple("black stalemated in the corner", DefaultGameState.STALEMATE, "7k/5Q2/6K1/8/8/8/8/8 b - -"),
                Triple("white stalemated in the corner", DefaultGameState.STALEMATE, "8/8/8/8/8/1k6/2q5/K7 w - -"),
            ),
        ) { (_, expected, fen) ->
            val state = chess(fen).gameState

            state shouldEqual expected
            state.finished shouldEqual true
        }

        test("a mate or a stalemate is the end whatever the clock or the material says") {
            // The clock has run out too, and the material would be dead but for the mate.
            chess("R5k1/5ppp/8/8/8/8/8/6K1 b - - 100 80").gameState shouldEqual DefaultGameState.WHITE_WIN
            chess("7k/5Q2/6K1/8/8/8/8/8 b - - 100 80").gameState shouldEqual DefaultGameState.STALEMATE
            chess("7k/8/6KB/8/8/8/8/8 b - - 100 80").gameState shouldEqual DefaultGameState.MOVE_CLOCK_RULE
        }

        withTests(
            nameFn = { "random games from $it, passes among the moves, come back key by key as they are taken back" },
            listOf(
                FEN.STARTING_POSITION.string,
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -",
                "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -",
                "1rqbkrbn/1ppppp1p/1n6/p1N3p1/8/2P4P/PP1PPPP1/1RQBKRBN w FBfb - 0 9",
            ),
        ) { fen ->
            fun DefaultChess.keys() =
                listOf(
                    zobristKey.key,
                    pawnKey.key,
                    whiteNonPawnKey.key,
                    blackNonPawnKey.key,
                    minorKey.key,
                    white.toLong(),
                    black.toLong(),
                    pawns.toLong(),
                    king.toLong(),
                )

            val chess = chess(fen)
            val random = Random(fen.hashCode())

            repeat(20) {
                val seen = mutableListOf(FEN(chess) to chess.keys())
                val passes = mutableListOf<Boolean>()

                while (passes.size < 60 && chess.legalMoves.size > 0) {
                    val pass = chess.checkers.isEmpty() && random.nextInt(8) == 0
                    if (pass) chess.makeNull() else chess.make(chess.legalMoves[random.nextInt(chess.legalMoves.size)])
                    passes.add(pass)
                    seen.add(FEN(chess) to chess.keys())
                }

                while (passes.isNotEmpty()) {
                    if (passes.removeLast()) chess.unmakeNull() else chess.unmake()
                    seen.removeLast()
                    (FEN(chess) to chess.keys()) shouldEqual seen.last()
                }
            }
        }

        withTests(
            nameFn = { "in Chess960 a castle where king and rook trade squares is taken back whole, from $it" },
            listOf("4k3/8/8/8/8/8/8/5KR1 w K - 0 1", "4k3/8/8/8/8/8/8/2RK4 w Q - 0 1"),
        ) { fen ->
            val chess = chess(fen)
            val keys = listOf(chess.zobristKey.key, chess.minorKey.key, chess.whiteNonPawnKey.key)

            chess.make(chess.legalMoves.first { it.type == MoveType.CASTLING })
            chess.unmake()

            FEN(chess) shouldEqual FEN(chess(fen))
            listOf(chess.zobristKey.key, chess.minorKey.key, chess.whiteNonPawnKey.key) shouldEqual keys
        }

        withTests(
            nameFn = { "${it.second} played from ${it.first} and taken back gives every key back" },
            listOf(
                "4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1" to "e5d6",
                "1r2k3/P7/8/8/8/8/8/4K3 w - - 0 1" to "a7b8q",
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -" to "e1g1",
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -" to "e1c1",
            ),
        ) { (fen, move) ->
            val chess = chess(fen)
            val fresh = chess(fen)

            chess.play(move)
            chess.unmake()

            FEN(chess) shouldEqual FEN(fresh)
            chess.zobristKey shouldEqual fresh.zobristKey
            chess.pawnKey shouldEqual fresh.pawnKey
            chess.whiteNonPawnKey shouldEqual fresh.whiteNonPawnKey
            chess.blackNonPawnKey shouldEqual fresh.blackNonPawnKey
            chess.minorKey shouldEqual fresh.minorKey
        }

        test("a game longer than the board first had room for is played on, searched from and taken back") {
            val chess = chess(FEN.STARTING_POSITION.string)

            // The knights out and back until three plies short of the room a board is made with,
            // and then a pawn move, so that the fifty move rule has not ended the game and the
            // search that follows has to make the board grow under it.
            repeat((PLIES_HELD - 4) / 4) { chess.play("g1f3", "g8f6", "f3g1", "f6g8") }
            chess.repeats(Ply(0)) shouldEqual true
            chess.play("e2e4")

            val played = chess.pliesPlayed
            played shouldEqual PLIES_HELD - 3

            Search(chess).search(Depth(6)).bestMove shouldNotEqual Move.NONE
            chess.history.storage.size shouldEqual 2 * PLIES_HELD
            chess.pliesPlayed shouldEqual played

            repeat(played) { chess.unmake() }

            FEN(chess) shouldEqual FEN.STARTING_POSITION
            val fresh = chess(FEN.STARTING_POSITION.string)
            chess.zobristKey shouldEqual fresh.zobristKey
            chess.pawnKey shouldEqual fresh.pawnKey
            chess.whiteNonPawnKey shouldEqual fresh.whiteNonPawnKey
            chess.blackNonPawnKey shouldEqual fresh.blackNonPawnKey
            chess.minorKey shouldEqual fresh.minorKey
        }

        test("a search is told only whether the game goes on, the side to move is mated, or it is drawn") {
            chess(FEN.STARTING_POSITION.string).ending(Ply(0), twofold = true) shouldEqual Ending.ONGOING
            chess("R5k1/5ppp/8/8/8/8/8/6K1 b - -").ending(Ply(0), twofold = true) shouldEqual Ending.MATED
            chess("7k/5Q2/6K1/8/8/8/8/8 b - -").ending(Ply(0), twofold = true) shouldEqual Ending.DRAWN
            chess("7k/8/6KB/8/8/8/8/8 b - - 100 80").ending(Ply(0), twofold = false) shouldEqual Ending.DRAWN
            chess("7k/8/6K1/8/8/8/8/8 b - -").ending(Ply(0), twofold = false) shouldEqual Ending.DRAWN
        }

        test("the one question a search asks of the ending answers as the state and the repetition asked apart do") {
            // What the search asked before ending did both in one scan: the rules' state first,
            // then the twofold repetition. Asked here at every position of lines that repeat and of
            // games played at random, where the search once measured the two ways the same.
            fun DefaultChess.answersAsBefore(ply: Ply) {
                for (twofold in listOf(true, false)) {
                    val state = gameState
                    val before =
                        when {
                            state.finished && state.result != GameResult.DRAW -> Ending.MATED
                            state.finished -> Ending.DRAWN
                            twofold && repeats(ply) -> Ending.DRAWN
                            else -> Ending.ONGOING
                        }

                    ending(ply, twofold) shouldEqual before
                }
            }

            val shuffling = chess(FEN.STARTING_POSITION.string)
            repeat(12) { ply ->
                shuffling.answersAsBefore(Ply(ply))
                shuffling.play(listOf("g1f3", "g8f6", "f3g1", "f6g8")[ply % 4])
            }

            val random = Random(5)
            for (fen in
                listOf(
                    FEN.STARTING_POSITION.string,
                    "6k1/6p1/8/7Q/8/2q5/rr4PP/7K w - -",
                    "8/8/4k3/8/8/4K3/8/R7 w - -",
                )) {
                val game = chess(fen)

                for (ply in 0 ..< 300) {
                    game.answersAsBefore(Ply(ply))
                    if (game.gameState.finished) break

                    game.make(game.legalMoves[random.nextInt(game.legalMoves.size)])
                }
            }
        }

        test("the state is worked out once and forgotten when the game moves on") {
            val chess = chess(FEN.STARTING_POSITION.string)
            val first = chess.gameState

            (chess.gameState === first) shouldEqual true

            chess.play("f2f3", "e7e5", "g2g4")

            chess.gameState shouldEqual DefaultGameState.ONGOING

            chess.play("d8h4")

            chess.gameState shouldEqual DefaultGameState.BLACK_WIN

            chess.unmake()

            chess.gameState shouldEqual DefaultGameState.ONGOING
            chess.gameState.finished shouldEqual false
        }

        test("a game says whether any position has come up twice since the last capture or pawn move") {
            val chess = chess(FEN.STARTING_POSITION.string)

            chess.hasRepeated() shouldEqual false

            // Out and home: the starting position stands for the second time.
            chess.play("g1f3", "g8f6", "f3g1")
            chess.hasRepeated() shouldEqual false
            chess.play("f6g8")
            chess.hasRepeated() shouldEqual true

            // The game goes somewhere new, and the repetition is still behind it.
            chess.play("b1c3", "b8c6")
            chess.hasRepeated() shouldEqual true

            // A pawn move, and nothing before it can come up again.
            chess.play("e2e4")
            chess.hasRepeated() shouldEqual false

            // Taken back, the game is as it was.
            chess.unmake()
            chess.hasRepeated() shouldEqual true
        }

        test("the key kept move by move is the key of the same position set up from scratch") {
            // The line the Polyglot book format's specification works its examples on.
            val chess = chess(FEN.STARTING_POSITION.string)
            val line =
                listOf(
                    "e2e4" to "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1",
                    "d7d5" to "rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR w KQkq d6 0 2",
                    "e4e5" to "rnbqkbnr/ppp1pppp/8/3pP3/8/8/PPPP1PPP/RNBQKBNR b KQkq - 0 2",
                    "f7f5" to "rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6 0 3",
                    "e1e2" to "rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPPKPPP/RNBQ1BNR b kq - 1 3",
                    "e8f7" to "rnbq1bnr/ppp1pkpp/8/3pPp2/8/8/PPPPKPPP/RNBQ1BNR w - - 2 4",
                )
            val keys = mutableListOf(chess.zobristKey)

            for ((move, fen) in line) {
                chess.play(move)
                keys += chess.zobristKey

                chess.zobristKey shouldEqual chess(fen).zobristKey
            }

            keys.distinct().size shouldEqual keys.size

            for (index in line.indices.reversed()) {
                chess.unmake()
                chess.zobristKey shouldEqual keys[index]
            }
        }

        test("a pass changes the key by the side to move and the en passant square it forfeits") {
            val chess = chess("rnbqkbnr/ppp1pppp/8/3pP3/8/8/PPPP1PPP/RNBQKBNR w KQkq d6 0 3")
            val before = chess.zobristKey

            chess.makeNull()

            chess.zobristKey shouldEqual
                chess("rnbqkbnr/ppp1pppp/8/3pP3/8/8/PPPP1PPP/RNBQKBNR b KQkq - 1 3").zobristKey

            chess.unmakeNull()

            chess.zobristKey shouldEqual before
        }

        test("a capture, a promotion and a castle all keep the key in step") {
            val chess = chess("r3k2r/6P1/8/8/8/8/8/R3K2R w KQkq - 0 1")
            val start = chess.zobristKey

            chess.play("g7h8n")
            chess.zobristKey shouldEqual chess("r3k2N/8/8/8/8/8/8/R3K2R b KQq - 0 1").zobristKey

            chess.play("e8c8")
            chess.zobristKey shouldEqual chess("2kr3N/8/8/8/8/8/8/R3K2R w KQ - 1 2").zobristKey

            chess.play("e1g1")
            chess.zobristKey shouldEqual chess("2kr3N/8/8/8/8/8/8/R4RK1 b - - 2 2").zobristKey

            repeat(3) { chess.unmake() }

            chess.zobristKey shouldEqual start
        }

        test("a game with a pass in it is followed pass and all, and the original keeps its pass") {
            // A pass is written down as no move, and no move reads as a1 to a1: unmade and made as
            // a move it would move the rook on a1 onto itself and take white's queen-side right
            // with it, or read the piece of an empty a1.
            for (fen in listOf("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1", "4k3/8/8/8/8/8/8/4K2R w K - 0 1")) {
                val original = chess(fen)
                original.play("h1h2")
                original.makeNull()
                original.play("h2h3")

                val replica = original.replica()

                replica.toFEN() shouldEqual original.toFEN()
                replica.zobristKey shouldEqual original.zobristKey
                replica.pliesPlayed shouldEqual 3
                replica.history[1].move shouldEqual Move.NONE
                original.pliesPlayed shouldEqual 3
                original.history[1].move shouldEqual Move.NONE
                original.toFEN() shouldEqual
                    chess(fen)
                        .apply {
                            play("h1h2")
                            makeNull()
                            play("h2h3")
                        }
                        .toFEN()
                original.legalMoves.map { it.toString() } shouldContainExactly replica.legalMoves.map { it.toString() }
            }
        }

        test("a replica is the same game, played from the same opening, and then goes its own way") {
            val original = chess("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1")
            original.play("e1g1", "e8c8", "d5e6")

            val replica = original.replica()

            replica.toFEN() shouldEqual original.toFEN()
            replica.zobristKey shouldEqual original.zobristKey
            replica.pliesPlayed shouldEqual 3
            (0 ..< 3).map { replica.history[it].move } shouldContainExactly (0 ..< 3).map { original.history[it].move }
            // Making the replica did not disturb what the original had played.
            original.pliesPlayed shouldEqual 3
            original.legalMoves.map { it.toString() } shouldContainExactly replica.legalMoves.map { it.toString() }

            replica.play("d7e6")

            replica.pliesPlayed shouldEqual 4
            original.pliesPlayed shouldEqual 3
            (replica.zobristKey == original.zobristKey) shouldEqual false

            // Taken all the way back, the replica is at the original's opening, not at its own old
            // one.
            repeat(4) { replica.unmake() }

            replica.toFEN() shouldEqual FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1")
        }

        test("the table of moves that can be taken back holds every such move of every piece, both ways as one") {
            // Stockfish's count for the same pieces and squares: knights 336, bishops 560, rooks
            // 896,
            // queens 1456 and kings 420, for both colours.
            Cuckoo.count shouldEqual 3668
        }

        test("a move that brings back a position of the line is seen before it is played") {
            // White's knight goes out and back; Black's knight, out, can go back as well, to the
            // starting position, three plies up the line.
            val chess = chess(FEN.STARTING_POSITION.string)
            chess.play("g1f3", "g8f6", "f3g1")

            chess.upcomingRepetition(Ply(4)) shouldEqual true
        }

        test("a position at the root or before it has to have come up twice, as for a repetition itself") {
            val chess = chess(FEN.STARTING_POSITION.string)
            chess.play("g1f3", "g8f6", "f3g1")
            chess.upcomingRepetition(Ply(0)) shouldEqual false

            chess.play("f6g8", "g1f3", "g8f6", "f3g1")
            chess.upcomingRepetition(Ply(0)) shouldEqual true
        }

        test("a move back is no repetition where a piece stands in its way, or the other side has not come back") {
            // Black's rook goes round from a8 to a5 while White's king walks out and home again,
            // so that only the start is the board the rook could go back to, straight up the file.
            fun walked(fen: String): DefaultChess =
                chess(fen).also { it.play("h1g1", "a8b8", "g1f1", "b8b5", "f1g1", "b5a5", "g1h1") }

            walked("r6k/8/8/8/8/8/8/7K w - - 0 1").upcomingRepetition(Ply(8)) shouldEqual true
            walked("r6k/8/p7/8/8/8/8/7K w - - 0 1").upcomingRepetition(Ply(8)) shouldEqual false

            // The king ends a square from home, so no board since has White's pieces where they
            // stand now.
            val astray = chess("r6k/8/8/8/8/8/8/7K w - - 0 1")
            astray.play("h1g1", "a8b8", "g1f1", "b8b5", "f1g1", "b5a5", "g1h2")
            astray.upcomingRepetition(Ply(8)) shouldEqual false
        }

        test("wherever a move on the board repeats a position, the look ahead has seen it coming") {
            // Pieces that wander back and forth, so that repetitions come up often. The look ahead
            // may answer yes for a move the board does not allow, a pinned piece's, so only this
            // way round is asserted.
            val random = Random(13)
            var found = 0
            for (fen in listOf("r3k2n/8/8/8/8/8/8/N2K3R w - - 0 1", "4k3/8/3q4/8/8/3Q4/8/4K3 w - - 0 1")) {
                val game = chess(fen)

                for (played in 0 ..< 400) {
                    if (game.gameState.finished) break
                    val ply = Ply(random.nextInt(0, 12))
                    val repeating =
                        game.legalMoves.any { move ->
                            game.make(move)
                            val repeats = game.halfMoveClock > 0 && game.repeats(ply + 1)
                            game.unmake()
                            repeats
                        }
                    if (repeating) {
                        found++
                        game.upcomingRepetition(ply) shouldEqual true
                    }

                    game.make(game.legalMoves[random.nextInt(game.legalMoves.size)])
                }
            }

            // Fourteen such positions come up in these two games, so the test does not pass for
            // want
            // of any.
            (found >= 10) shouldEqual true
        }
    })
