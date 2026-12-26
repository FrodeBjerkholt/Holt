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
package no.bjerkholt.frode.holt.eval

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.equals.shouldEqual
import kotlin.random.Random
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.MoveType
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.search.Search

internal class AccumulatorTest :
    FunSpec({
        val kiwipete = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"

        /** Checks the sums the board keeps against sums built from nothing for the board as it stands. */
        fun checkSums(chess: DefaultChess, network: Network) {
            val kept = chess.accumulator!!
            kept.freshen(chess)
            val fresh = Accumulator(network, refreshCache = false, stacked = false).also { it.refresh(chess) }

            kept.white.toList() shouldEqual fresh.white.toList()
            kept.black.toList() shouldEqual fresh.black.toList()
        }

        /** Plays every line of [plies] moves and checks the sums at its end, and at each ply on the way back down. */
        fun checkEveryLine(chess: DefaultChess, network: Network, plies: Int) {
            if (plies > 0) {
                chess.legalMoves.toList().forEach { move ->
                    chess.make(move)
                    checkEveryLine(chess, network, plies - 1)
                    chess.unmake()
                }
            }

            checkSums(chess, network)
        }

        /** Castling is held as the king going to its rook's square, so that a piece there does not make a capture. */
        fun firstCapture(chess: DefaultChess) =
            chess.legalMoves.toList().first { it.type != MoveType.CASTLING && chess.getPiece(it.to) != Piece.NONE }

        test("without the stack, a move taken back is nothing to do, as a move made is") {
            val network = randomNetwork()
            val chess = DefaultChess(FEN(kiwipete))
            val flat = Accumulator(network, refreshCache = false, stacked = false).also { it.refresh(chess) }
            val fresh = Accumulator(network, refreshCache = false, stacked = false).also { it.refresh(chess) }

            flat.push()
            flat.pop()
            // Taken back below the position set up, which with the stack asks for the sums to be
            // built again, and without it has nothing to ask.
            flat.pop()

            flat.white.toList() shouldEqual fresh.white.toList()
            flat.black.toList() shouldEqual fresh.black.toList()
        }

        listOf(1, 4).forEach { buckets ->
            listOf(true, false).forEach { stacked ->
                test(
                    "sums kept through captures from one stage of the game into the next are the sums built from " +
                        "nothing, $buckets buckets, by ply $stacked"
                ) {
                    val network = randomBucketNetwork(kingBuckets = buckets, phases = 4)
                    val chess = DefaultChess(FEN(kiwipete))
                    Evaluators.of(network, stacked = stacked).of(chess)
                    val random = Random(29)
                    val stages = mutableSetOf<Int>()
                    val nulls = ArrayDeque<Boolean>()
                    var deepest = 0

                    repeat(3000) {
                        if (chess.gameState.finished || (nulls.isNotEmpty() && random.nextInt(5) == 0)) {
                            if (nulls.removeLast()) chess.unmakeNull() else chess.unmake()
                        } else if (chess.checkers.isEmpty() && random.nextInt(10) == 0) {
                            chess.makeNull()
                            nulls.addLast(true)
                        } else {
                            val moves = chess.legalMoves.toList()
                            // Captures more often than chance would, so that the board goes down
                            // through every stage, and back up as they are taken back.
                            val captures = moves.filter { chess.getPiece(it.to) != Piece.NONE }
                            val move =
                                if (captures.isNotEmpty() && random.nextInt(2) == 0)
                                    captures[random.nextInt(captures.size)]
                                else moves[random.nextInt(moves.size)]
                            chess.make(move)
                            nulls.addLast(false)
                        }

                        stages += network.shape.phase(chess.occupied.countOneBits())
                        // Plies of the stack, which a null move does not take.
                        deepest = maxOf(deepest, nulls.count { !it })

                        // Asked for as an evaluation asks, only where the sums say they are stale.
                        if (random.nextInt(3) == 0) {
                            val kept = chess.accumulator!!
                            if (kept.stale) kept.freshen(chess)
                            val fresh =
                                Accumulator(network, refreshCache = false, stacked = false).also { it.refresh(chess) }

                            kept.white.toList() shouldEqual fresh.white.toList()
                            kept.black.toList() shouldEqual fresh.black.toList()
                        }
                    }

                    stages shouldEqual setOf(0, 1, 2, 3)
                    // Deeper than the plies the stack holds to begin with, so that it has grown.
                    (deepest > 128) shouldEqual true
                }
            }
        }

        test("a capture taken back from before the sums were set up has them built again in its own stage") {
            // Twenty four pieces, so that the first capture takes the board into the stage below,
            // and taking it back brings it up again.
            val network = randomBucketNetwork(phases = 4)
            val chess = DefaultChess(FEN("r3kb1r/ppp2ppp/2n5/3q4/3Q4/2N5/PPP2PPP/R3KB1R w KQkq -"))
            val plies = 6

            // Captures where there are any, so that the plies taken back cross from one stage to
            // another, made before the sums are set up, so that the counts below them are not
            // known.
            repeat(plies) {
                val moves = chess.legalMoves.toList()
                chess.make(moves.firstOrNull { chess.getPiece(it.to) != Piece.NONE } ?: moves.first())
            }
            Evaluators.of(network).of(chess)

            repeat(plies) {
                chess.unmake()
                checkSums(chess, network)
            }
        }

        test("moves made after one taken back from before the sums were set up, unasked, come out right") {
            // As above, but the plies above the one taken back are made without the sums being
            // asked for, so that the count left wrong at the bottom is carried up through them.
            val network = randomBucketNetwork(phases = 4)
            val chess = DefaultChess(FEN("r3kb1r/ppp2ppp/2n5/3q4/3Q4/2N5/PPP2PPP/R3KB1R w KQkq -"))

            fun captureOrFirst() {
                val moves = chess.legalMoves.toList()
                chess.make(moves.firstOrNull { chess.getPiece(it.to) != Piece.NONE } ?: moves.first())
            }

            repeat(4) { captureOrFirst() }
            Evaluators.of(network).of(chess)
            chess.unmake()
            chess.unmake()
            repeat(3) { captureOrFirst() }

            checkSums(chess, network)
        }

        test("every line after a king's move taken back from before the sums were set up comes out right") {
            // As above, with a king's move taken back: the ply at the bottom is left with the key
            // of the bucket the king had gone to, and the plies above it take theirs from it.
            val network = randomBucketNetwork()
            val chess = DefaultChess(FEN(kiwipete))

            chess.make(chess.legalMoves.toList().first { it.type == MoveType.CASTLING })
            Evaluators.of(network).of(chess)
            chess.unmake()

            checkEveryLine(chess, network, plies = 2)
        }

        test("every line after captures taken back from before the sums were set up comes out right, in stages") {
            // The ply at the bottom is left with the count of pieces from after the captures, two
            // short, and the plies above it count on from there. With eighteen pieces the count is
            // wrong and the stage right, and with sixteen the stage is wrong too.
            listOf(
                    "r3k2r/pp3pp1/2n5/3q4/3Q4/2N5/PP3PP1/R3K2R w KQkq -",
                    "r3k2r/pp3p2/2n5/3q4/3Q4/2N5/PP3P2/R3K2R w KQkq -",
                )
                .forEach { fen ->
                    val network = randomBucketNetwork(phases = 4)
                    val chess = DefaultChess(FEN(fen))

                    repeat(2) { chess.make(firstCapture(chess)) }
                    Evaluators.of(network).of(chess)
                    repeat(2) { chess.unmake() }

                    checkEveryLine(chess, network, plies = 3)
                }
        }

        // Kings that may castle or cross the middle, so that many lines have a ply to be built
        // again with others above it. The first has sixteen pieces, so that the first capture takes
        // the board into the next stage down, and the second a promotion and a pawn to take en
        // passant.
        listOf("r3k2r/pp3p2/2n5/3q4/3Q4/2N5/PP3P2/R3K2R w KQkq -", "4k3/1P4p1/8/5pP1/8/8/3r4/R3K2R w KQ f6").forEach {
            fen ->
            test("sums built again at a ply further down are those built from nothing, there and above: $fen") {
                val network = randomBucketNetwork(phases = 4)
                val chess = DefaultChess(FEN(fen))
                Evaluators.of(network).of(chess)

                checkEveryLine(chess, network, plies = 3)
            }
        }

        test("sums built from the cache are those built from nothing, however many pieces have come and gone") {
            val network = randomBucketNetwork(kingBuckets = 4)
            val elsewhere = DefaultChess(FEN("8/8/4k3/8/8/4K3/8/8 w - -"))

            fun rankOf(piece: Char, count: Int) = "$piece".repeat(count) + if (count < 8) "${8 - count}" else ""

            // The white pawns go and the black knights come while the kings stand still, so that a
            // side's cached sum has just so many rows to take away and to add. Then the kings go
            // elsewhere and come back, to a cached sum with nothing to add, which has only to be
            // copied.
            for (pawns in 0..8) {
                for (knights in 0..8) {
                    val before = DefaultChess(FEN("4k3/8/8/8/8/8/${rankOf('P', pawns)}/4K3 w - -"))
                    val after = DefaultChess(FEN("4k3/8/${rankOf('n', knights)}/8/8/8/8/4K3 w - -"))
                    val cached = Accumulator(network)

                    listOf(before, after, elsewhere, after).forEach { chess ->
                        val fresh = Accumulator(network, refreshCache = false).also { it.refresh(chess) }
                        cached.refresh(chess)

                        withClue("$pawns pawns gone and $knights knights come") {
                            cached.white.toList() shouldEqual fresh.white.toList()
                            cached.black.toList() shouldEqual fresh.black.toList()
                        }
                    }
                }
            }
        }

        test("a search visits the same nodes with the sums kept by ply or move by move, cache or none, in stages") {
            // Sixteen pieces, so that the first capture takes the board into the next stage down.
            val fen = "r3k2r/pp3p2/2n5/3q4/3Q4/2N5/PP3P2/R3K2R w KQkq -"
            val network = randomBucketNetwork(phases = 4)

            fun nodes(stacked: Boolean, refreshCache: Boolean): Long =
                Search(DefaultChess(FEN(fen)), Evaluators.of(network, refreshCache, stacked)).search(Depth(7)).nodes

            val byPly = nodes(stacked = true, refreshCache = true)
            nodes(stacked = false, refreshCache = true) shouldEqual byPly
            nodes(stacked = true, refreshCache = false) shouldEqual byPly
            nodes(stacked = false, refreshCache = false) shouldEqual byPly
        }

        listOf(1, 4, 8).forEach { buckets ->
            test(
                "sums kept by ply and worked out only when asked for are the sums built from nothing, $buckets buckets"
            ) {
                val network = randomBucketNetwork(kingBuckets = buckets)
                val chess = DefaultChess(FEN(kiwipete))
                Evaluators.of(network).of(chess)
                val random = Random(17)
                val nulls = ArrayDeque<Boolean>()

                chess.accumulator!!.stacked shouldEqual true

                repeat(2000) {
                    if (chess.gameState.finished || (nulls.isNotEmpty() && random.nextInt(3) == 0)) {
                        if (nulls.removeLast()) chess.unmakeNull() else chess.unmake()
                    } else if (chess.checkers.isEmpty() && random.nextInt(10) == 0) {
                        chess.makeNull()
                        nulls.addLast(true)
                    } else {
                        val moves = chess.legalMoves
                        // Kings are moved more often than chance would, since a king crossing into
                        // another bucket is what makes a ply to be built again.
                        val kingMoves = moves.toList().filter { chess.getPiece(it.from).type == PieceType.KING }
                        val move =
                            if (kingMoves.isNotEmpty() && random.nextInt(3) == 0)
                                kingMoves[random.nextInt(kingMoves.size)]
                            else moves[random.nextInt(moves.size)]
                        chess.make(move)
                        nulls.addLast(false)
                    }

                    // Asked for now and then, as a search asks, so that plies are left waiting and
                    // worked out several at a time, or not at all.
                    if (random.nextInt(4) == 0) checkSums(chess, network)
                }
            }
        }

        test("a move taken back from before the sums were set up has them built again from the board") {
            val network = randomBucketNetwork()
            val chess = DefaultChess(FEN(kiwipete))
            val plies = 6

            // King moves where there are any, castling among them, so that the plies taken back
            // cross from one bucket to another.
            repeat(plies) {
                val moves = chess.legalMoves.toList()
                chess.make(moves.firstOrNull { chess.getPiece(it.from).type == PieceType.KING } ?: moves.first())
            }
            Evaluators.of(network).of(chess)

            repeat(plies) {
                chess.unmake()
                checkSums(chess, network)
            }
        }

        listOf(1, 4).forEach { buckets ->
            test(
                "a search keeping the sums by ply visits the very nodes it visits keeping them move by move, $buckets"
            ) {
                val network = randomBucketNetwork(kingBuckets = buckets)

                fun nodes(stacked: Boolean): Long =
                    Search(DefaultChess(FEN(kiwipete)), Evaluators.of(network, stacked = stacked))
                        .search(Depth(7))
                        .nodes

                nodes(stacked = true) shouldEqual nodes(stacked = false)
            }
        }

        test("the accumulator passes points of view and keys as the numbers they are") {
            val boxed = setOf(View::class.java, ViewKey::class.java, PieceChange::class.java)

            listOf("bringUp", "rebuildBelow", "sumPly", "rebuildInto", "refreshFromCache").forEach { name ->
                val methods = Accumulator::class.java.declaredMethods.filter { it.name.startsWith(name) }

                methods.shouldNotBeEmpty()
                methods.forEach { method ->
                    (method.parameterTypes.toList() + method.returnType).filter { it in boxed } shouldEqual emptyList()
                }
            }
        }
    })
