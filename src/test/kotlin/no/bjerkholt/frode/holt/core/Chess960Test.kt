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
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.uci.moveFor

/**
 * Chess960: the king and the rooks start anywhere on the back rank, and castling still puts the king on g or c with
 * the rook beside it, which is what everything below turns on.
 */
internal class Chess960Test :
    FunSpec({
        fun board(fen: String): DefaultChess = DefaultChess(FEN(fen))

        fun castlingMoves(chess: DefaultChess): List<Move> =
            chess.legalMoves.toList().filter { it.type == MoveType.CASTLING }

        // Andrew Grant's Chess960 perft positions, made for Ethereal by playing eight moves at
        // random from each starting position, as the Chess Programming Wiki lists them: the first
        // eight, to depth five. Every count has to come out, and the hash has to come back.
        val perfts =
            listOf(
                "bqnb1rkr/pp3ppp/3ppn2/2p5/5P2/P2P4/NPP1P1PP/BQ1BNRKR w HFhf - 2 9" to
                    listOf(21L, 528L, 12_189L, 326_672L, 8_146_062L),
                "2nnrbkr/p1qppppp/8/1ppb4/6PP/3PP3/PPP2P2/BQNNRBKR w HEhe - 1 9" to
                    listOf(21L, 807L, 18_002L, 667_366L, 16_253_601L),
                "b1q1rrkb/pppppppp/3nn3/8/P7/1PPP4/4PPPP/BQNNRKRB w GE - 1 9" to
                    listOf(20L, 479L, 10_471L, 273_318L, 6_417_013L),
                "qbbnnrkr/2pp2pp/p7/1p2pp2/8/P3PP2/1PPP1KPP/QBBNNR1R w hf - 0 9" to
                    listOf(22L, 593L, 13_440L, 382_958L, 9_183_776L),
                "1nbbnrkr/p1p1ppp1/3p4/1p3P1p/3Pq2P/8/PPP1P1P1/QNBBNRKR w HFhf - 0 9" to
                    listOf(28L, 1_120L, 31_058L, 1_171_749L, 34_030_312L),
                "qnbnr1kr/ppp1b1pp/4p3/3p1p2/8/2NPP3/PPP1BPPP/QNB1R1KR w HEhe - 1 9" to
                    listOf(29L, 899L, 26_578L, 824_055L, 24_851_983L),
                "q1bnrkr1/ppppp2p/2n2p2/4b1p1/2NP4/8/PPP1PPPP/QNB1RRKB w ge - 1 9" to
                    listOf(30L, 860L, 24_566L, 732_757L, 21_093_346L),
                "qbn1brkr/ppp1p1p1/2n4p/3p1p2/P7/6PP/QPPPPP2/1BNNBRKR w HFhf - 0 9" to
                    listOf(25L, 635L, 17_054L, 465_806L, 13_203_304L),
            )

        withTests(
            nameFn = { "Chess960 perft of ${it.first} at depth ${it.second} is ${it.third}" },
            perfts.flatMap { (fen, counts) -> counts.mapIndexed { i, nodes -> Triple(fen, i + 1, nodes) } },
        ) { (fen, depth, nodes) ->
            val perft = ChessPerft()
            perft.load(FEN(fen))
            val key = perft.zobristKey

            perft.run(depth) shouldEqual nodes
            perft.zobristKey shouldEqual key
        }

        test("a Shredder castling field names the rooks by file, and is written back as it was read") {
            val fen = "bqnb1rkr/pp3ppp/3ppn2/2p5/5P2/P2P4/NPP1P1PP/BQ1BNRKR w HFhf - 2 9"
            val chess = board(fen)

            chess.whiteKingSideRookSquare shouldEqual Square.h1
            chess.whiteQueenSideRookSquare shouldEqual Square.f1
            chess.blackKingSideRookSquare shouldEqual Square.h8
            chess.blackQueenSideRookSquare shouldEqual Square.f8
            chess.toFEN().string shouldEqual fen
        }

        test("an X-FEN castling field means the outermost rook on that side of the king, and is written as files") {
            val chess = board("bqnb1rkr/pp3ppp/3ppn2/2p5/5P2/P2P4/NPP1P1PP/BQ1BNRKR w KQkq - 2 9")

            chess.whiteKingSideRookSquare shouldEqual Square.h1
            chess.whiteQueenSideRookSquare shouldEqual Square.f1
            chess.toFEN().string shouldEqual "bqnb1rkr/pp3ppp/3ppn2/2p5/5P2/P2P4/NPP1P1PP/BQ1BNRKR w HFhf - 2 9"
        }

        test("chess writes its castling as it always did") {
            for (fen in
                listOf(
                    "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
                    "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1",
                    "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R b Kq - 0 1",
                )) {
                board(fen).toFEN().string shouldEqual fen
            }
        }

        test("a right whose rook is not there is dropped") {
            val chess = board("4k3/8/8/8/8/8/8/4K2R w KQkq - 0 1")

            chess.castlingAbilities.contains(CastlingAbility.WHITE_KING_SIDE) shouldEqual true
            chess.castlingAbilities.contains(CastlingAbility.WHITE_QUEEN_SIDE) shouldEqual false
            chess.castlingAbilities.contains(CastlingAbility.BLACK_KING_SIDE) shouldEqual false
            chess.toFEN().string shouldEqual "4k3/8/8/8/8/8/8/4K2R w K - 0 1"
        }

        test(
            "castling is held as the king onto its rook, written as the king's two squares where it goes further, and made"
        ) {
            // The king on g1 castles to the king's side without moving: only the rook goes, to f1.
            // The king's two squares would be g1g1, which names no move, so it is written onto its
            // rook; to the queen's side the king goes four squares, and they name it.
            val chess = board("r3k2r/8/8/8/8/8/8/R5KR w KQkq - 0 1")
            val castling = castlingMoves(chess)

            castling.map { it.toString() }.toSet() shouldEqual setOf("g1h1", "g1c1")

            val short = castling.first { it.castlesKingSide }
            short.from shouldEqual Square.g1
            short.to shouldEqual Square.h1
            short.toSAN(chess).toString() shouldEqual "O-O"

            chess.make(short)
            chess.getPiece(Square.g1) shouldEqual Piece.WHITE_KING
            chess.getPiece(Square.f1) shouldEqual Piece.WHITE_ROOK
            chess.getPiece(Square.h1) shouldEqual Piece.NONE
            chess.unmake()
            chess.getPiece(Square.g1) shouldEqual Piece.WHITE_KING
            chess.getPiece(Square.h1) shouldEqual Piece.WHITE_ROOK
            chess.getPiece(Square.f1) shouldEqual Piece.NONE

            val long = castling.first { !it.castlesKingSide }
            long.to shouldEqual Square.a1
            long.toSAN(chess).toString() shouldEqual "O-O-O"

            chess.make(long)
            chess.getPiece(Square.c1) shouldEqual Piece.WHITE_KING
            chess.getPiece(Square.d1) shouldEqual Piece.WHITE_ROOK
            chess.getPiece(Square.a1) shouldEqual Piece.NONE
            chess.getPiece(Square.g1) shouldEqual Piece.NONE
            chess.unmake()
            // Written back with white's rooks as files, since white's king is not on e: a Chess960
            // setup, whatever black's is.
            chess.toFEN().string shouldEqual "r3k2r/8/8/8/8/8/8/R5KR w HAkq - 0 1"
        }

        test("the king may not castle through or into attack, but the rook may pass an attacked square") {
            // The king goes g1 to c1 over f, e and d; the rook goes a1 to d1 over b and c.
            castlingMoves(board("1r2k3/8/8/8/8/8/8/R5KR w KQ - 0 1")).size shouldEqual 2
            castlingMoves(board("3rk3/8/8/8/8/8/8/R5KR w KQ - 0 1")).map { it.castlesKingSide } shouldEqual
                listOf(true)
            // A rook on f attacks where white's rook lands, which is allowed, and where the king
            // passes on its way to c, which is not. A rook on c attacks where the king lands on
            // the queen's side and nothing the short castling uses. A rook on g attacks where
            // this king stands, which is check and no castling at all; against a king on e it is
            // where the king would land, which stops the short castling and not the long.
            castlingMoves(board("4kr2/8/8/8/8/8/8/R5KR w KQ - 0 1")).map { it.castlesKingSide } shouldEqual
                listOf(true)
            castlingMoves(board("2r1k3/8/8/8/8/8/8/R5KR w KQ - 0 1")).map { it.castlesKingSide } shouldEqual
                listOf(true)
            castlingMoves(board("4k1r1/8/8/8/8/8/8/R5KR w KQ - 0 1")) shouldEqual emptyList()
            castlingMoves(board("4k1r1/8/8/8/8/8/8/R3K2R w KQ - 0 1")).map { it.castlesKingSide } shouldEqual
                listOf(false)
        }

        test("a castling rook pinned along the back rank keeps the king from castling") {
            // Only Chess960 can pin a castling rook: a queen on a1 holds the rook on b1 to the king
            // on e1. Castling would put the king on c1 and the rook on d1, and open the queen's
            // line to c1. With the rook still on b1 the line is shut, so the king's landing square
            // does not look attacked, and it is the pin that has to say no. The same for black,
            // and for a king on c1 that castles without moving.
            castlingMoves(board("4k3/8/8/8/8/8/8/qR2K3 w Q - 0 1")) shouldEqual emptyList()
            castlingMoves(board("4k3/8/8/8/8/8/8/qRK5 w Q - 0 1")) shouldEqual emptyList()
            castlingMoves(board("Qr2k3/8/8/8/8/8/8/4K3 b q - 0 1")) shouldEqual emptyList()
            // Without the queen the same castling is open, and a rook pinned by nothing more than
            // a queen that no longer stands on the rank is no pin at all.
            castlingMoves(board("4k3/8/8/8/8/8/8/1R2K3 w Q - 0 1")).map { it.toString() } shouldEqual listOf("e1c1")
            castlingMoves(board("4k3/8/8/8/8/8/8/1RK5 w Q - 0 1")).map { it.toString() } shouldEqual listOf("c1b1")
            // A queen that pins a rook on d1 from b1 attacks the landing square outright, and was
            // refused before the pin was asked.
            castlingMoves(board("4k3/8/8/8/8/8/8/1q1RK3 w Q - 0 1")) shouldEqual emptyList()
        }

        test("a piece in the rook's way stops castling, though the king would not pass it") {
            castlingMoves(board("4k3/8/8/8/8/8/8/RN4KR w KQ - 0 1")).map { it.castlesKingSide } shouldEqual
                listOf(true)
        }

        test(
            "a king with both a step and a castling to the same square is read as stepping, unless the rook is named"
        ) {
            val chess = board("4k3/8/8/8/8/8/8/1R1K4 w Q - 0 1")

            chess.moveFor("d1c1").type shouldEqual MoveType.NORMAL
            chess.moveFor("d1b1").type shouldEqual MoveType.CASTLING
            // So the castling is written with the rook named, which reads back as itself.
            chess.moveFor("d1b1").toString() shouldEqual "d1b1"
        }

        test("a board that follows another keeps its castling") {
            val chess = board("r3k2r/8/8/8/8/8/8/R5KR w KQkq - 0 1")
            chess.make(chess.moveFor("a1a2"))

            val replica = chess.replica()

            replica.toFEN().string shouldEqual chess.toFEN().string
            castlingMoves(replica).map { it.toString() } shouldEqual castlingMoves(chess).map { it.toString() }
        }
    })
