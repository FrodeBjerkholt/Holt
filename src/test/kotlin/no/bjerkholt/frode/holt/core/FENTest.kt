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
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.string.shouldContain

internal class FENTest :
    FunSpec({
        withTests(
            nameFn = {
                "Loading a position from FEN = $it and then converting back to FEM should be equal to the input"
            },
            listOf(
                FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"),
                FEN("rnbqkbnr/ppp1pppp/8/8/3pP3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 2"),
                FEN("rnbqkbnr/pp1ppppp/8/2p5/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 1 2"),
                FEN("8/PR4p1/5k2/7p/4p3/7P/r4PP1/5K2 w - - 0 42"),
                FEN("6k1/1pp3pp/p4p2/8/8/Pb2B3/1P3PPP/6K1 w - - 0 1"),
                FEN("8/5k2/6R1/4r2p/8/6KP/6P1/8 w - - 5 49"),
                FEN("8/pp4pp/2pn1k2/3p1p2/3P1K2/6PP/PPP1B1P1/8 w - - 0 24"),
                FEN("4n3/p3k3/1p4P1/2pK4/P2p4/1P6/2P1B3/8 w - - 0 49"),
                FEN("r7/pp5k/7p/3P1Np1/8/PP5P/1B5K/8 w - - 0 36"),
                FEN("8/8/1Q5p/5p1k/P7/5PP1/b6K/q7 w - - 0 45"),
                FEN("8/p5k1/6p1/n1p5/4B3/8/P5PP/5K2 w - - 0 1"),
                FEN("8/1p4p1/5p1p/1k3P2/6PP/3KP3/8/8 w - - 0 50"),
                FEN("8/8/1p1k4/5ppp/PPK1p3/6P1/5PP1/8 b - - 0 0"),
                FEN("8/5k2/4p2p/4P3/B1np1KP1/3b4/8/2B5 b - - 0 1"),
            ),
        ) { fen ->
            val position = DefaultPosition()
            position.load(fen)
            position.toFEN() shouldEqual fen
        }

        test("a board can be loaded over and over") {
            // Loading used to clear the squares a FEN says are empty but not the ones it says are
            // occupied, so a second position landed on top of the first and the board held both at
            // once.
            val position = DefaultPosition()

            val fens =
                listOf(
                    FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"),
                    FEN("r1bqk1r1/1p1p1n2/p1n2pN1/2p1b2Q/2P1Pp2/1PN5/PB4PP/R4RK1 w q - 0 1"),
                    FEN("8/5k2/4p2p/4P3/B1np1KP1/3b4/8/2B5 b - - 0 1"),
                    FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"),
                )

            fens.forEach { fen ->
                position.load(fen)

                position.toFEN() shouldEqual fen
                position.occupied.countOneBits() shouldEqual
                    (position.white.countOneBits() + position.black.countOneBits())
            }
        }

        test("a game reloaded is the game it was the first time") {
            // The Zobrist key is built up piece by piece as the board is filled, so a leftover
            // would show there even where the piece counts happened to agree.
            val chess = DefaultChess()
            val fen = FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1")

            chess.load(fen)
            val first = chess.zobristKey
            val moves = chess.legalMoves.map { it.toString() }

            chess.load(FEN("8/5k2/4p2p/4P3/B1np1KP1/3b4/8/2B5 b - - 0 1"))
            chess.load(fen)

            chess.zobristKey shouldEqual first
            chess.legalMoves.map { it.toString() } shouldEqual moves
        }
    })

/** The fields after the placement, and the two families of starting positions the FEN class can make up. */
internal class FENFieldsTest :
    FunSpec({
        fun position(fen: String): DefaultPosition {
            val position = DefaultPosition()
            position.load(FEN(fen))

            return position
        }

        test("every field is read into the position") {
            val position = position("r3k2r/8/8/8/8/8/8/R3K2R b Kq - 17 42")

            position.colorToMove shouldEqual Color.BLACK
            position.castlingAbilities shouldEqual
                CastlingAbilities.NONE + CastlingAbility.WHITE_KING_SIDE + CastlingAbility.BLACK_QUEEN_SIDE
            position.whiteKingSideRookSquare shouldEqual Square.h1
            position.whiteQueenSideRookSquare shouldEqual Square.NONE
            position.blackQueenSideRookSquare shouldEqual Square.a8
            position.enPassantSquare shouldEqual Square.NONE
            position.halfMoveClock shouldEqual 17
            position.fullMoveCount shouldEqual 42
        }

        test("the clocks left out start where a game starts, and the move count alone may be left out") {
            position("4k3/8/8/8/8/8/8/4K3 w - -").let {
                it.halfMoveClock shouldEqual 0
                it.fullMoveCount shouldEqual 1
            }
            position("4k3/8/8/8/8/8/8/4K3 w - - 7").let {
                it.halfMoveClock shouldEqual 7
                it.fullMoveCount shouldEqual 1
            }
        }

        test("the side to move is read in either case") {
            position("4k3/8/8/8/8/8/8/4K3 W - -").colorToMove shouldEqual Color.WHITE
            position("4k3/8/8/8/8/8/8/4K3 B - -").colorToMove shouldEqual Color.BLACK
        }

        test("an en passant square no pawn can use is not written back") {
            position("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1").toFEN() shouldEqual
                FEN("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1")
        }

        test("a placement with the wrong number of ranks, or a letter that is no piece, is refused") {
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/8/4K3 w - -") }
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/8/8/8/4K3 w - -") }
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/8/8/4X3 w - -") }
        }

        test(
            "a rank of more or fewer than eight squares is refused, saying which, rather than running into the next"
        ) {
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/8/8/4K4 w - -") }.message shouldContain
                "rank 1 of the FEN is 9 squares"
            shouldThrow<IllegalArgumentException> { position("4k2/8/8/8/8/8/8/4K3 w - -") }.message shouldContain
                "rank 8 of the FEN is 7 squares"
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/8/08/4K3 w - -") }
        }

        test("a FEN short of its fields, or with no side to move, is refused, saying what it lacks") {
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/8/8/4K3 w") }.message shouldContain
                "a FEN needs the placement, the side to move, castling and en passant"
            shouldThrow<IllegalArgumentException> { position("") }
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/8/8/4K3 x - -") }.message shouldContain
                "the side to move is w or b, not x"
        }

        test(
            "every Chess960 position has the king between its rooks, bishops on opposite colours and both sides alike"
        ) {
            val fens = (0 ..< FEN.CHESS960_POSITIONS).map { FEN.chess960(it) }

            fens.distinct().size shouldEqual FEN.CHESS960_POSITIONS

            for (fen in fens) {
                val ranks = fen.string.substringBefore(' ').split('/')
                val white = ranks[7]
                val black = ranks[0]

                black shouldEqual white.lowercase()
                white.length shouldEqual 8
                white.toList().sorted() shouldEqual "BBKNNQRR".toList()
                (white.indexOf('R') < white.indexOf('K') && white.indexOf('K') < white.lastIndexOf('R')) shouldEqual
                    true
                (white.indexOf('B') % 2 != white.lastIndexOf('B') % 2) shouldEqual true
                fen.string.substringAfter(' ').startsWith("w ") shouldEqual true
                fen.string.endsWith(" - 0 1") shouldEqual true
                // The rights are written for both rooks of both sides, in the letters the rooks'
                // files need.
                fen.string.split(' ')[2].length shouldEqual 4
            }
        }

        test("every Chess324 side is one of eighteen ranks with the king and the rooks where they always were") {
            val fens = (0 ..< FEN.CHESS324_POSITIONS).map { FEN.chess324(it) }

            fens.distinct().size shouldEqual FEN.CHESS324_POSITIONS

            val whites = fens.map { it.string.substringBefore(' ').split('/')[7] }
            val blacks = fens.map { it.string.substringBefore(' ').split('/')[0].uppercase() }

            whites.distinct().size shouldEqual 18
            blacks.distinct().size shouldEqual 18
            whites.distinct().sorted() shouldEqual blacks.distinct().sorted()

            for (rank in whites.distinct()) {
                rank[0] shouldEqual 'R'
                rank[4] shouldEqual 'K'
                rank[7] shouldEqual 'R'
                rank.toList().sorted() shouldEqual "BBKNNQRR".toList()
                (rank.indexOf('B') % 2 != rank.lastIndexOf('B') % 2) shouldEqual true
            }

            fens.all { it.string.split(' ')[2] == "KQkq" } shouldEqual true
        }

        test("a clock the state's field cannot hold is refused, saying the range, and one that just fits is kept") {
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/8/8/4K3 w - - 256 1") }.message shouldContain
                "the halfmove clock is 0 to 255, not 256"
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/8/8/4K3 w - - -1 1") }.message shouldContain
                "not -1"
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/8/8/4K3 w - - 0 8192") }
                .message shouldContain "the move number is 0 to 8191, not 8192"

            position("4k3/8/8/8/8/8/8/4K3 w - - 255 8191").let {
                it.halfMoveClock shouldEqual 255
                it.fullMoveCount shouldEqual 8191
                FEN(it).string shouldEqual "4k3/8/8/8/8/8/8/4K3 w - - 255 8191"
            }
        }

        test("a placement without one king a side is refused, saying so, before anything asks where the king is") {
            shouldThrow<IllegalArgumentException> { position("8/8/8/8/8/8/8/8 w - -") }.message shouldContain
                "one king a side"
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/8/8/4K2K w - -") }.message shouldContain
                "2 white and 1 black"
        }

        test("a pawn on the first or the last rank is refused, saying where, since no game puts one there") {
            // Taken on trust, the endgame tables were asked about a pawn they have no index
            // for, and a king and pawn against a king scored as a win in tablebase numbers.
            shouldThrow<IllegalArgumentException> { position("7P/8/8/8/8/2k5/8/K7 w - -") }.message shouldContain
                "a pawn on h8"
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/8/8/p3K3 w - -") }.message shouldContain
                "a pawn on a1"
        }

        test("more pieces than a side's pawns could have become is refused, saying so, since no game has them") {
            // Eleven queens can have more moves than the longest list of moves a position can need,
            // and the search failed on the move after the list was full. Here the black king stands
            // out of check behind its own men, so nothing but the count refuses the placement.
            shouldThrow<IllegalArgumentException> { position("6nk/6pp/8/8/8/8/QQQQQ3/QQQQQQK1 w - -") }
                .message shouldContain "white has 0 pawns and 10 pieces beyond the set it starts with"
            shouldThrow<IllegalArgumentException> { position("4k3/pppppppp/p7/8/8/8/8/4K3 w - -") }
                .message shouldContain "black has 9 pawns and 0 pieces"
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/8/PPPPPPP1/NNN1KN2 w - -") }
                .message shouldContain "white has 7 pawns and 2 pieces beyond the set it starts with"
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/8/PQQ5/QQQQKQQQ w - -") }
                .message shouldContain "white has 1 pawn and 8 pieces"

            // Nine queens, every pawn made one, or a third knight: a game can have either.
            position("4k3/8/8/8/8/8/QQ6/QQQQKQQQ w - -").legalMoves.isNotEmpty() shouldEqual true
            position("4k3/8/8/8/8/8/PPPPPPP1/1NN1K1N1 w - -").legalMoves.isNotEmpty() shouldEqual true
        }

        test("the position with the most moves known to be reached fills a list of moves exactly") {
            val most = position("R6R/3Q4/1Q4Q1/4Q3/2Q4Q/Q4Q2/pp1Q4/kBNN1KB1 w - - 0 1")

            most.legalMoves.size shouldEqual MoveList.MAX_MOVES
        }

        test("a placement with the side not to move in check is refused, saying so, since no game reaches it") {
            // Taken on trust, the search would capture the king and fail on the square of a king
            // that is no longer there.
            shouldThrow<IllegalArgumentException> { position("8/8/8/8/8/2k5/8/Q3K3 w - -") }.message shouldContain
                "the black king is in check with w to move"
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/5n2/8/4K3 b - -") }.message shouldContain
                "the white king is in check with b to move"

            // The side to move may stand in check: that is a position a game reaches every day.
            position("8/8/8/8/8/2k5/8/Q3K3 b - -").checkers.isNotEmpty() shouldEqual true
            position("4k3/8/8/8/8/5n2/8/4K3 w - -").checkers.isNotEmpty() shouldEqual true
        }

        test(
            "an en passant field that is no square, on the wrong rank, or behind no pawn that has pushed, is refused"
        ) {
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/8/8/4K3 w - z9") }.message shouldContain
                "not z9"
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/8/8/4K3 w - e") }.message shouldContain
                "not e:"
            // Taken on trust, the white pawn on f3 would take on e4 and remove a black pawn that is
            // not there.
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/5P2/8/4K3 w - e4") }.message shouldContain
                "rank 6 with w to move, not e4"
            shouldThrow<IllegalArgumentException> { position("4k3/8/8/8/8/8/8/4K3 w - e6") }.message shouldContain
                "no pawn has just pushed past e6"
            shouldThrow<IllegalArgumentException> { position("4k3/4p3/8/3P4/8/8/8/4K3 w - e6") }.message shouldContain
                "no pawn has just pushed past e6"

            // The pawn that pushed is there, so the square is read, for either side.
            position("4k3/8/8/3Pp3/8/8/8/4K3 w - e6").enPassantSquare shouldEqual Square.e6
            position("4k3/8/8/8/3pP3/8/8/4K3 b - e3").enPassantSquare shouldEqual Square.e3
        }

        test("a castling right for a king off its back rank is dropped, as one for a rook that is not there is") {
            // Kept, the right would have had the king castle from e4 and the pieces set down on g1
            // and f1, where castling always puts them.
            val white = position("4k3/8/8/8/4K2R/8/8/8 w K -")
            white.castlingAbilities shouldEqual CastlingAbilities.NONE
            white.legalMoves.none { it.type == MoveType.CASTLING } shouldEqual true

            // The other side's right is read as before.
            position("4k2r/8/8/8/4K2R/8/8/8 w Kk -").castlingAbilities shouldEqual
                position("4k2r/8/8/8/8/8/8/4K3 w k -").castlingAbilities
            position("4k2r/8/8/8/4K2R/8/8/8 w Kk -").castlingAbilities shouldEqual
                position("4k2r/8/8/8/4K2R/8/8/8 w Hh -").castlingAbilities
        }
    })
