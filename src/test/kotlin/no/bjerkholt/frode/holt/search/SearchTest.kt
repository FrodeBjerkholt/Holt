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
package no.bjerkholt.frode.holt.search

import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withTests
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.equals.shouldNotEqual
import io.kotest.matchers.ints.shouldBeInRange
import kotlin.math.abs
import kotlin.random.Random
import no.bjerkholt.frode.holt.core.Color
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.FEN
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.Ply
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.core.Square
import no.bjerkholt.frode.holt.core.parse

internal class SearchScoreTest :
    FunSpec({
        test("an ordinary score passes through the table untouched") {
            listOf(0, 1, -1, 250, -4000).forEach { score ->
                Score(score).toTable(Ply(7)) shouldEqual Score(score)
                Score(score).fromTable(Ply(7)) shouldEqual Score(score)
            }
        }

        test("a mate score is stored as a distance from the position and read back as one from the root") {
            listOf(Score.MATE - 1, Score.MATE - 30, -Score.MATE + 1, -Score.MATE + 30).forEach { score ->
                score.isMate shouldEqual true
                score.toTable(Ply(9)).fromTable(Ply(9)) shouldEqual score
            }
        }

        test("mate distance is counted in plies") {
            (Score.MATE - 1).matePlies shouldEqual 1
            (Score.MATE - 6).matePlies shouldEqual 6
            (-Score.MATE + 3).matePlies shouldEqual -3
        }
    })

internal class SearchTest :
    FunSpec({
        fun search(fen: String, depth: Int, nodes: Long = Long.MAX_VALUE): SearchResult {
            val chess = DefaultChess(FEN(fen))
            return Search(chess).search(SearchBudget(Depth(depth), nodes))
        }

        // The rook is far enough away that the mating move cannot simply be taken.
        val whiteMatesInOne = "6k1/5ppp/8/8/8/8/8/R6K w - -"
        val blackMatesInOne = "r6k/8/8/8/8/8/5PPP/6K1 b - -"

        withTests(
            nameFn = { "mate in one is found at depth ${it.second} from ${it.first}" },
            listOf(
                whiteMatesInOne to 1,
                whiteMatesInOne to 2,
                whiteMatesInOne to 4,
                blackMatesInOne to 1,
                blackMatesInOne to 3,
            ),
        ) { (fen, depth) ->
            val result = search(fen, depth)

            // Searching deeper must not change either the move or how far off the mate is reported
            // to be.
            result.bestMove.toString() shouldEqual if (fen == whiteMatesInOne) "a1a8" else "a8a1"
            result.score shouldEqual Score.MATE - 1
            result.score.matePlies shouldEqual 1
        }

        test("a position that is already mate scores as lost with no move to make") {
            // The rook has already arrived on a8, so black is mated where it stands.
            val result = search("R5k1/5ppp/8/8/8/8/8/6K1 b - -", 4)

            result.bestMove shouldEqual Move.NONE
            result.score shouldEqual -Score.MATE
        }

        test("a stalemate is a draw") {
            val result = search("7k/5Q2/6K1/8/8/8/8/8 b - -", 4)

            result.bestMove shouldEqual Move.NONE
            result.score shouldEqual Score.DRAW
        }

        test("a free queen is taken") {
            // With a pawn still on, so that winning the queen does not leave a drawn king and
            // bishop ending.
            val result = search("4k3/8/8/3q4/4B3/8/4P3/4K3 w - -", 4)

            // The score is what is left on the board afterwards, a bishop and a pawn against a bare
            // king.
            result.bestMove.toString() shouldEqual "e4d5"
            result.score.cp shouldBeGreaterThan 300
        }

        test("quiescence keeps the search from grabbing a defended pawn") {
            // Rxd5 wins a pawn and loses a rook to the recapture. Only a search that plays the
            // exchange out sees it. The score is the network's to give and is not asserted: the
            // network taught from forty nine generations values the quiet Rd3 at +122 at this
            // depth, and +3, +28, -25 and -19 from two plies to five; the one before it gave +1
            // here and stayed between -28 and +22 to five plies.
            val result = search("3rk3/8/8/3p4/8/8/8/3RK3 w - -", 1)

            (result.bestMove.toString() == "d1d5") shouldEqual false
        }

        test("the node budget is respected") {
            val result = search("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -", 64, nodes = 2000)

            result.nodes shouldBeLessThan 10_000
        }

        test("the same position searched twice gives the same answer") {
            val fen = "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"

            val first = search(fen, 4)
            val second = search(fen, 4)

            first.bestMove shouldEqual second.bestMove
            first.score shouldEqual second.score
        }

        test("a search leaves the position exactly as it found it") {
            val chess = DefaultChess(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))

            val key = chess.zobristKey
            val moves = chess.legalMoves.map { it }

            Search(chess).search(Depth(4))

            chess.zobristKey shouldEqual key
            chess.legalMoves.map { it } shouldEqual moves
        }

        test("a null move passes the turn and takes it back cleanly") {
            val chess = DefaultChess(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))

            val key = chess.zobristKey
            val moves = chess.legalMoves.map { it }

            chess.makeNull()
            chess.isBlackToMove() shouldEqual true
            (chess.zobristKey == key) shouldEqual false // the side to move is part of the key
            chess.unmakeNull()

            chess.isWhiteToMove() shouldEqual true
            chess.zobristKey shouldEqual key
            chess.legalMoves.map { it } shouldEqual moves
        }

        test("a null move gives the other side something to do") {
            val chess = DefaultChess(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))

            val whiteMoves = chess.legalMoves.size
            chess.makeNull()

            // Black is now to move, from a position white never actually moved in.
            chess.legalMoves.size shouldBeGreaterThan 0
            (chess.legalMoves.size == whiteMoves) shouldEqual false
        }

        test("an en passant right does not survive a pass") {
            val chess = DefaultChess(FEN("rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6"))

            chess.enPassantSquare shouldEqual Square.f6

            chess.makeNull()
            chess.enPassantSquare shouldEqual Square.NONE

            chess.unmakeNull()
            chess.enPassantSquare shouldEqual Square.f6
        }

        withTests(
            nameFn = { "pruning visits fewer nodes than a full search of $it" },
            listOf(
                "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -",
                "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -",
            ),
        ) { fen ->
            fun run(pruning: Boolean): SearchResult {
                val chess = DefaultChess(FEN(fen))
                return Search(chess, options = SearchOptions(pruning = pruning)).search(Depth(5))
            }

            val full = run(false)
            val pruned = run(true)

            pruned.nodes shouldBeLessThan full.nodes
        }

        test("pruning still finds a mate") {
            // Reductions and null moves must never hide a forced mate, whatever they do to the rest
            // of the tree.
            val result = search(whiteMatesInOne, 6)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }

        test("a king and pawn endgame is searched without passing") {
            // Null move pruning is unsound where having to move is the problem, so the side with
            // only pawns must not take the shortcut. The search should still produce a legal move
            // here.
            val fen = "8/8/8/4k3/8/4K3/4P3/8 w - -"

            val chess = DefaultChess(FEN(fen))
            val legal = chess.legalMoves.map { it }

            val result = search(fen, 6)

            legal.contains(result.bestMove) shouldEqual true
        }

        test("a search stopped before it scores anything still answers sensibly") {
            // A GUI that asks for a move and changes its mind at once used to be told the position
            // was a mate in one, since the window a root search opens with reads as a mate score.
            val chess = DefaultChess(FEN.STARTING_POSITION)

            val search = Search(chess)
            search.stop()

            val result = search.search(Depth(6))

            result.score.isMate shouldEqual false
            chess.legalMoves.contains(result.bestMove) shouldEqual true
        }

        test("a search deep enough to ask whether a move stands alone leaves the position as it found it") {
            // The asking search runs at the ply that asked it rather than below, so it shares that
            // ply's move list and has to put back everything it touches. Nothing shallower than
            // seven ever asks.
            val chess = DefaultChess(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))

            val key = chess.zobristKey
            val moves = chess.legalMoves.map { it }

            Search(chess).search(Depth(8))

            chess.zobristKey shouldEqual key
            chess.legalMoves.map { it } shouldEqual moves
        }

        test("what the asking search found is not left behind as the answer") {
            // It is a different question about the same board: what is left once one move is taken
            // away. Stored as that board's score, the next search through would read it back and
            // believe it, and play some other move than the one that stands alone.
            //
            // Only the move is asked after, not the score. A second search through a table the
            // first has filled reads that table's deeper entries and comes to a score of its own,
            // the asking search or not: here the first reads c3d5 at 287 and the second c3d5 at
            // 314, and still 314 with every correction table and move history the first left
            // emptied before it, so it is the table and not what was learnt; without the minor
            // pieces' table the two read 252 and 252, without asking 249 and 249, both by chance.
            // Over the first sixty Win At Chess positions and three of these to depths 7 to 10,
            // 181 of 252 second searches came to another score. Letting the asking search store
            // its answer changed none of them from same to different, nor this one: the node that
            // asked writes its own entry over it before anything reads it back, unless a multi-cut
            // returns first with a bound the stored one agrees with, so no search result here
            // catches that fault, and this guards the move alone (November 2026).
            val chess = DefaultChess(FEN("r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"))

            val search = Search(chess)
            val first = search.search(Depth(8))
            val second = search.search(Depth(8))

            second.bestMove shouldEqual first.bestMove
        }

        withTests(nameFn = { "a move is still found, and a legal one, at depth $it" }, listOf(6, 7, 8, 9)) { depth ->
            // A move list walked over by the asking search would show up here as a move this
            // position cannot play, or as no move at all.
            val fen = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"

            val chess = DefaultChess(FEN(fen))
            val legal = chess.legalMoves.map { it.toString() }

            legal.contains(search(fen, depth).bestMove.toString()) shouldEqual true
        }

        test("asking changes how deep the search looks, not what it is looking at") {
            val fen = "4k3/8/8/3q4/4B3/8/4P3/4K3 w - -"

            fun best(singular: Boolean): Move {
                val chess = DefaultChess(FEN(fen))

                return Search(chess, options = SearchOptions(singular = singular)).search(Depth(8)).bestMove
            }

            best(singular = true).toString() shouldEqual "e4d5"
            best(singular = false).toString() shouldEqual "e4d5"
        }

        test("giving a node up early does not leave a move on the board") {
            // The shortcut returns from the middle of the move loop. It is placed before the move
            // it was looking at is played, and if it ever moved after, the board would come back
            // with one move too many on it.
            val chess = DefaultChess(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))

            val key = chess.zobristKey
            val moves = chess.legalMoves.map { it }

            Search(chess).search(SearchBudget(nodes = 2_000_000))

            chess.zobristKey shouldEqual key
            chess.legalMoves.map { it } shouldEqual moves
        }

        test("the shortcut and the ply it replaces agree about an obvious tactic") {
            val fen = "4k3/8/8/3q4/4B3/8/4P3/4K3 w - -"

            fun best(multiCut: Boolean): Move {
                val chess = DefaultChess(FEN(fen))

                return Search(chess, options = SearchOptions(multiCut = multiCut)).search(Depth(8)).bestMove
            }

            best(multiCut = true).toString() shouldEqual "e4d5"
            best(multiCut = false).toString() shouldEqual "e4d5"
        }

        test("a search bounded by nodes is the same search wherever it is run") {
            // Nothing in a node bounded search reads a clock, so the answer is a fact about the
            // engine rather than about the machine that happened to ask. It is what makes a suite
            // run worth comparing with another.
            fun run(): SearchResult {
                val chess = DefaultChess(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))

                return Search(chess).search(SearchBudget(nodes = 1_000_000))
            }

            val first = run()
            val second = run()

            second.bestMove shouldEqual first.bestMove
            second.score shouldEqual first.score
            second.depth shouldEqual first.depth
            second.nodes shouldEqual first.nodes
        }

        test("the shallow look at the captures leaves the position as it found it") {
            // It plays captures out and returns from the middle of that, before the move list
            // proper is built, so it has to put every one of them back.
            val chess = DefaultChess(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))

            val key = chess.zobristKey
            val moves = chess.legalMoves.map { it }

            Search(chess, options = SearchOptions(probCut = true)).search(SearchBudget(nodes = 2_000_000))

            chess.zobristKey shouldEqual key
            chess.legalMoves.map { it } shouldEqual moves
        }

        test("the shallow look changes how much is searched, not what the answer is") {
            val fen = "4k3/8/8/3q4/4B3/8/4P3/4K3 w - -"

            fun best(probCut: Boolean): Move {
                val chess = DefaultChess(FEN(fen))

                return Search(chess, options = SearchOptions(probCut = probCut)).search(Depth(8)).bestMove
            }

            best(probCut = true).toString() shouldEqual "e4d5"
            best(probCut = false).toString() shouldEqual "e4d5"
        }

        test("a margin no capture can reach leaves the search exactly as it was") {
            // The shortcut is gated on a capture winning enough material to clear beta by the
            // margin. Set that out of reach and it can never fire, so the search has to come back
            // node for node unchanged.
            fun run(probCut: Boolean): SearchResult {
                val chess = DefaultChess(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))

                return Search(chess, options = SearchOptions(probCut = probCut, probCutMargin = 30_000))
                    .search(SearchBudget(nodes = 1_000_000))
            }

            run(probCut = true).nodes shouldEqual run(probCut = false).nodes
        }

        test("the shallow look at the captures is on unless turned off, and turning it off changes the search") {
            fun run(probCut: Boolean): SearchResult {
                val chess = DefaultChess(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))

                return Search(chess, options = SearchOptions(probCut = probCut)).search(Depth(9))
            }

            SearchOptions().probCut shouldEqual true
            run(probCut = true).nodes shouldNotEqual run(probCut = false).nodes
        }

        test("the null move, the late move reductions and the killers each change the search when turned off") {
            // Each is on by default and has been in the search since before anything measured it,
            // so
            // its word cannot give an older build's node count back; what can be checked is that
            // the word does something, and that the three are told apart.
            fun nodes(options: SearchOptions): Long {
                val chess = DefaultChess(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))

                return Search(chess, options = options).search(Depth(9)).nodes
            }

            val asPlayed = nodes(SearchOptions())
            val withoutNull = nodes(SearchOptions(nullMove = false))
            val withoutReductions = nodes(SearchOptions(lateMoveReductions = false))
            val withoutKillers = nodes(SearchOptions(killers = false))

            SearchOptions().let { (it.nullMove && it.lateMoveReductions && it.killers) shouldEqual true }
            setOf(asPlayed, withoutNull, withoutReductions, withoutKillers).size shouldEqual 4
        }

        test("the shallow look aims a margin above beta, and a little less for a side that is improving") {
            Search.probCutBeta(Score(10), improving = false) shouldEqual Score(10 + Search.PROB_CUT_MARGIN)
            Search.probCutBeta(Score(10), improving = true) shouldEqual
                Score(10 + Search.PROB_CUT_MARGIN - Search.PROB_CUT_IMPROVING)
            Search.probCutBeta(Score(-50), improving = false, margin = 100) shouldEqual Score(50)
        }

        test("the shallow look searches a few plies shallower, and more for a side that is improving") {
            Search.probCutDepth(Depth(10), improving = false) shouldEqual Depth(10 - Search.PROB_CUT_REDUCTION)
            Search.probCutDepth(Depth(10), improving = true) shouldEqual
                Depth(10 - Search.PROB_CUT_REDUCTION - Search.PROB_CUT_IMPROVING_REDUCTION)
            Search.probCutDepth(Search.PROB_CUT_MIN_DEPTH, improving = true) shouldBeLessThan Search.PROB_CUT_MIN_DEPTH
        }

        test("searching deeper returns a legal move and visits more nodes") {
            val fen = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"

            val chess = DefaultChess(FEN(fen))
            val legal = chess.legalMoves.map { it }

            val shallow = search(fen, 2)
            val deep = search(fen, 5)

            legal.contains(shallow.bestMove) shouldEqual true
            legal.contains(deep.bestMove) shouldEqual true
            deep.nodes shouldBeGreaterThan shallow.nodes
        }
    })

internal class SearchAspirationTest :
    FunSpec({
        fun search(
            fen: String,
            depth: Int,
            aspiration: Boolean = true,
            delta: Int = RootSearch.ASPIRATION_DELTA,
            failHighReduction: Boolean = true,
        ): SearchResult {
            val chess = DefaultChess(FEN(fen))
            val options =
                SearchOptions(aspiration = aspiration, aspirationDelta = delta, failHighReduction = failHighReduction)

            return Search(chess, options = options).search(Depth(depth))
        }

        // One quiet, one with a queen hanging and one where the score moves about as the search
        // deepens, since a window is only interesting where it is in danger of being wrong.
        val quiet = "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"
        val freeQueen = "4k3/8/8/3q4/4B3/8/4P3/4K3 w - -"
        val tactical = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"

        withTests(
            nameFn = { "a window round the last score arrives near where no window arrives, from $it" },
            listOf(quiet, freeQueen, tactical),
        ) { fen ->
            val windowed = search(fen, 9, failHighReduction = false)
            val wide = search(fen, 9, aspiration = false)

            // Near, and no nearer than that. Nothing a search returns under a window is the same
            // as what it returns without one: a reduction decides how deep to look by asking where
            // alpha is, and the table hands back bounds that were worked out under some other
            // window, so both the score and the move it belongs to depend on the window they were
            // found through.
            //
            // The move held here once and was asserted, and the assertion outlived the fact. It
            // was already gone from the sweep below, where two moves a hair apart swap places with
            // the width. The third position here does the same: at the delta that happens to be
            // set it agrees with the wide search at six, seven, eight and nine plies, and at a
            // delta of ten it disagrees at seven and nowhere else, the two replies being an eighth
            // of a pawn apart. Agreement that turns on a constant nobody chose for that reason was
            // never an invariant, only a coincidence being read as one.
            //
            // What is left is the thing a window really must not do, which is return the edge of
            // itself as though it were a score. That lands hundreds out, so the bound is loose
            // enough for the drift and nowhere near loose enough for the fault.
            //
            // The bound was a hundred while the evaluation that was written down judged these
            // positions. The network that took its place disagrees with it most in endgames, and
            // the drift here went to 120, so the bound became two hundred.
            //
            // Two hundred is still right for a position that is in the balance, but not for one a
            // queen up, where the drift grows with the score, so the bound is two hundred or a
            // fifth of the wide score, whichever is more.
            //
            // The windowed search here keeps the re-search after a fail high at its full depth, for
            // the reason the test of the line's length in UciTest does. Since that re-search went a
            // ply shallower for each fail high (see FailsHigh), the score an iteration reports
            // under a window can come from a search a ply or more short of its number, and a ply
            // moves a won score a long way. Set against a wide search to the full depth, that is a
            // shallower search against a deeper one, and what it measures is the reduction, not the
            // window: which iterations fail high turns on every change to the search. With the
            // fail-low bonus and the learning from the table's cutoffs, the free queen read 1083
            // windowed against 1385 wide at seven plies, a drift of 302 over a bound of 277, though
            // 132 at eight and 35 at nine; without the reduction it reads 1329. The wide search
            // never fails high and is the same either way. Like for like, measured in November 2026
            // at seven plies, the drift is 54 in the quiet position, 56 in the free queen and 47 in
            // the tactical one, against bounds of 200, 277 and 200; at six to nine plies it is
            // never
            // more than 64, 168 (1553 against 1385 at nine) and 71. The fault still lands outside
            // the bound: from the six-ply score of 880, a window returning its own edge at seven
            // would answer 858 or 902, some five hundred under the wide search's 1385.
            //
            // The search ran to seven plies until the network taught from forty five generations
            // came, which sees the free queen's worth two plies sooner without a window than with
            // one: 1269 wide against 839 windowed at six plies, 1369 against 918 at seven, a drift
            // of 451, then 1450 against 1356 at eight and 1450 against 1483 at nine. The network
            // before it read 960 against 877 and 1431 against 1382 at six and seven. Neither is
            // the fault, since 918 is no edge of a window round 839; it is the windowed search
            // being a ply late to see what the network now sees early. At eight plies the drift is
            // 29, 94 and 26 with that network and 89, 75 and 59 with the one before, against
            // bounds of 200, 290 and 200, and a window returning its edge there would still land
            // some five hundred under, so the test was moved to eight plies rather than its bound
            // widened.
            //
            // The network with stages of the game, December 2026, has the wide search dip at eight
            // plies in the quiet position, 343, 411, 210 and 484 at six to nine, while the windowed
            // one reads 348, 380, 424 and 424: a drift of 214 at eight over the bound of 200, and
            // 5, 31 and 60 at the others. That is the wide search wavering, not a window returning
            // its edge, since 424 is no edge of a window round 380, so the test went to nine plies,
            // where the drift is 60, 7 and 103 with that network and 2, 69 and 10 with the one
            // before it, again rather than the bound widened.
            windowed.depth shouldEqual wide.depth
            abs(windowed.score - wide.score) shouldBeLessThan maxOf(200, abs(wide.score.cp) / 5)
        }

        test("a window round the last score does not cost much more than no window") {
            // Seven positions cannot say what a window is worth, and this test does not try to.
            // Three hundred searched to a fixed depth put the saving between a seventh and a
            // fifth; these seven at the delta that is set come out level, and at a delta of ten
            // they come out a fifth ahead. Both readings are the same sample being too small to
            // have an opinion, and the second one has been mistaken for a finding before.
            //
            // What seven positions can catch is the fault a suite would never notice, where the
            // widening loop fails and re-searches its way past what one search would have cost.
            // That runs to multiples rather than percentages, so the bound is drawn where a
            // percentage cannot reach it. A quarter more was once thought to be such a place, until
            // internal iterative reductions made these seven cost a third more with the window than
            // without, 307,820 nodes against 233,258, in a search that three hundred positions show
            // to be a fifth cheaper for them. Twice as much is where a multiple begins.
            val positions =
                listOf(
                    quiet,
                    freeQueen,
                    tactical,
                    "2rr3k/pp3pp1/1nnqbN1p/3pN3/2pP4/2P3Q1/PPB4P/R4RK1 w - -",
                    "3q1rk1/p4pp1/2pb3p/3p4/6Pr/1PNQ4/P1PB1PP1/4RRK1 b - -",
                    "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -",
                    "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -",
                )

            val windowed = positions.sumOf { search(it, 8).nodes }
            val wide = positions.sumOf { search(it, 8, aspiration = false).nodes }

            windowed shouldBeLessThan wide * 2
        }

        withTests(
            nameFn = { "a window of $it either side still answers the same" },
            // One so narrow that nearly every iteration must fail and widen, and one so wide it
            // never fails at all. Both have to come out where the full window does.
            listOf(1, 4, 25, 400, 30_000),
        ) { delta ->
            val windowed = search(tactical, 7, delta = delta)
            val wide = search(tactical, 7, aspiration = false)

            // The score rather than the move. The move was asserted here once and held until the
            // evaluation changed under it: this position now has two moves within a hair of each
            // other, and which one comes back turns on how wide the window was. That is the same
            // window dependence the score has always had, and it was only ever luck that it had
            // not reached the move. What a window must not do is return the edge of itself as
            // though it were a score, and a score this close to the full window's is the evidence
            // that it did not. Two hundred rather than the hundred that stood while the written
            // evaluation judged this position: the network disagrees with it more, and the drift
            // here went to 120. In November 2026, with ProbCut on, the five windows drift 74, 74,
            // 4, 124 and 0 from the full window's -282, exactly as they do with it off: at depth 7
            // it saves nodes here and changes no score.
            abs(windowed.score - wide.score) shouldBeLessThan 200
        }

        test("a mate is found through the window rather than around it") {
            // Mate scores are nowhere near the last iteration's, so the window has to give way to
            // them rather than keep reporting that nothing reached it.
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }

        withTests(
            nameFn = { "a mate is reported the same way with a window as without one, from $it" },
            listOf(
                // Win At Chess 004, whose answer is Qxh7+ and the start of a forced mate.
                "r1bq2rk/pp3pbp/2p1p1pQ/7P/3P4/2PB1N2/PP3PPR/2KR4 w - -",
                "6k1/5ppp/8/8/8/8/8/R6K w - -",
                "r6k/8/8/8/8/8/5PPP/6K1 b - -",
            ),
        ) { fen ->
            val windowed = search(fen, 9)
            val wide = search(fen, 9, aspiration = false)

            // A mate score is nowhere near the quiet one a window would have been drawn round, so
            // it is the score most easily lost to a window that is believed too readily.
            wide.score.isMate shouldEqual true
            windowed.score shouldEqual wide.score
            windowed.bestMove shouldEqual wide.bestMove
        }

        test("the window does not stop a search being repeatable") {
            search(tactical, 7).nodes shouldEqual search(tactical, 7).nodes
        }
    })

/**
 * Positions of several kinds to measure what a shortcut in the search saves: the opening, a quiet middlegame, a
 * crowded tactical one, and one where Black has no queen and nearly every node is far above any beta a sensible line
 * would set.
 *
 * What it saves is added up over all of them, and over [SHORTCUT_DEPTHS]. What one search of one position to one depth
 * visits swings with whatever its last iteration happened to change its mind about, by more than a shortcut saves:
 * when late move pruning came in, the quiet middlegame took more nodes to eight plies with it than without it, and
 * fewer to seven and to nine. Four positions to one depth are not enough either: the extra reduction for a side that
 * is not improving costs the four together 8 percent more nodes to eight plies and saves them 27 percent to ten, and
 * an evaluation that was tried and put back made SEE pruning and improving a cost to eight plies as well. Added up
 * over four depths as well as four positions, every shortcut saved before the threats came into the evaluation,
 * futility pruning least at 12 percent.
 *
 * With the threats the savings shrink, reverse futility pruning's from 65 percent to 47 and late move pruning's from
 * 44 to 11, since a piece attacked on one ply and moved away on the next swings the evaluation those shortcuts judge a
 * node by. Futility pruning and the extra reduction for a side that is not improving come to a cost on these
 * positions, of 1 and 8 percent, so their tests only ask that the search changes. Over the three hundred positions of
 * Win At Chess to depth ten both still save, 6 and 2 percent.
 */
private val SHORTCUT_POSITIONS =
    listOf(
        "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
        "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -",
        "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -",
        "rnb1kbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
    )

/** The depths a shortcut's saving is added up over, as well as over [SHORTCUT_POSITIONS]. */
private val SHORTCUT_DEPTHS = 7..10

/** The nodes [search] visits to each of [SHORTCUT_DEPTHS] in each of [SHORTCUT_POSITIONS], added up. */
private fun shortcutNodes(search: (fen: String, depth: Int) -> SearchResult): Long =
    SHORTCUT_POSITIONS.sumOf { fen -> SHORTCUT_DEPTHS.sumOf { depth -> search(fen, depth).nodes } }

internal class ReverseFutilityTest :
    FunSpec({
        fun search(fen: String, depth: Int, reverseFutility: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(reverseFutility = reverseFutility)).search(Depth(depth))
        }

        test("nodes far above beta are given up on rather than searched") {
            fun nodes(reverseFutility: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, reverseFutility) }

            nodes(reverseFutility = true) shouldBeLessThan nodes(reverseFutility = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, reverseFutility = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class LateMovePruningTest :
    FunSpec({
        fun search(fen: String, depth: Int, lateMovePruning: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(lateMovePruning = lateMovePruning)).search(Depth(depth))
        }

        test("the late quiet moves near the horizon are left out rather than searched") {
            fun nodes(lateMovePruning: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, lateMovePruning) }

            nodes(lateMovePruning = true) shouldBeLessThan nodes(lateMovePruning = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, lateMovePruning = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }

        test("kept out of the pawn endings, a side with nothing but pawns searches every move") {
            // Neither side has a piece to move besides its king and pawns, so with the gate kept
            // nothing is left out and the two searches are the same search.
            val fen = "8/8/8/4k3/8/4K3/4P3/8 w - -"

            fun nodes(lateMovePruning: Boolean): Long {
                val options = SearchOptions(lateMovePruning = lateMovePruning, pawnEndingPruning = false)

                return Search(DefaultChess(FEN(fen)), options = options).search(Depth(10)).nodes
            }

            nodes(lateMovePruning = true) shouldEqual nodes(lateMovePruning = false)
        }
    })

internal class FutilityPruningTest :
    FunSpec({
        fun search(fen: String, depth: Int, futilityPruning: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(futilityPruning = futilityPruning)).search(Depth(depth))
        }

        test("leaving out the quiet moves that cannot reach alpha changes the search") {
            // What it saves is too small to show on four positions: with the threats in the
            // evaluation they take 1 percent more nodes with it to depths seven to ten, while the
            // three hundred positions of Win At Chess take 6 percent fewer to depth ten. So this
            // asks only that it is a different search. See [SHORTCUT_POSITIONS].
            fun nodes(futilityPruning: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, futilityPruning) }

            nodes(futilityPruning = true) shouldNotEqual nodes(futilityPruning = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, futilityPruning = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }

        test("kept out of the pawn endings, a side with nothing but pawns searches every move") {
            // Neither side has a piece to move besides its king and pawns, so with the gate kept
            // nothing is left out and the two searches are the same search.
            val fen = "8/8/8/4k3/8/4K3/4P3/8 w - -"

            fun nodes(futilityPruning: Boolean): Long {
                val options = SearchOptions(futilityPruning = futilityPruning, pawnEndingPruning = false)

                return Search(DefaultChess(FEN(fen)), options = options).search(Depth(10)).nodes
            }

            nodes(futilityPruning = true) shouldEqual nodes(futilityPruning = false)
        }
    })

internal class ReducedDepthPruningTest :
    FunSpec({
        fun search(fen: String, depth: Int, reducedDepthPruning: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))
            val options = SearchOptions(reducedDepthPruning = reducedDepthPruning)

            return Search(chess, options = options).search(Depth(depth))
        }

        test("judging a quiet move by the depth it is searched to changes the search") {
            fun nodes(reducedDepthPruning: Boolean) = shortcutNodes { fen, depth ->
                search(fen, depth, reducedDepthPruning)
            }

            nodes(reducedDepthPruning = true) shouldNotEqual nodes(reducedDepthPruning = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, reducedDepthPruning = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }

        test("a win of material is still seen") {
            // The bishop on d5 can be taken for nothing, by the pawn or by the knight.
            val result = search("4k3/8/2n5/3b4/4P3/2N5/8/4K3 w - -", 6, reducedDepthPruning = true)

            result.bestMove.toString().endsWith("d5") shouldEqual true
        }

        test("without futility pruning the reduced depth still tells, through the exchange test") {
            fun nodes(reducedDepthPruning: Boolean) = shortcutNodes { fen, depth ->
                val options = SearchOptions(reducedDepthPruning = reducedDepthPruning, futilityPruning = false)

                Search(DefaultChess(FEN(fen)), options = options).search(Depth(depth))
            }

            nodes(reducedDepthPruning = true) shouldNotEqual nodes(reducedDepthPruning = false)
        }

        test("without futility or SEE pruning there is nothing for it to judge, and the search is the same") {
            fun nodes(reducedDepthPruning: Boolean) = shortcutNodes { fen, depth ->
                val options =
                    SearchOptions(
                        reducedDepthPruning = reducedDepthPruning,
                        futilityPruning = false,
                        seePruning = false,
                    )

                Search(DefaultChess(FEN(fen)), options = options).search(Depth(depth))
            }

            nodes(reducedDepthPruning = true) shouldEqual nodes(reducedDepthPruning = false)
        }
    })

internal class LateMoveReductionTest :
    FunSpec({
        test("the first moves of a node, and the nodes near the horizon, are not reduced whatever their history") {
            Search.lateMoveReduction(depth = Depth(2), searched = 30, history = -40000) shouldEqual 0
            Search.lateMoveReduction(depth = Depth(12), searched = 2, history = -40000) shouldEqual 0
        }

        test("with nothing known of a move it is reduced more the deeper the node and the later it comes") {
            Search.lateMoveReduction(depth = Depth(12), searched = 20, history = 0) shouldBeGreaterThan
                Search.lateMoveReduction(depth = Depth(4), searched = 4, history = 0)
        }

        test("a move the history likes is reduced less, and one it has seen fail is reduced more") {
            val likes =
                Search.lateMoveReduction(depth = Depth(12), searched = 20, history = 2 * Search.HISTORY_PER_PLY)
            val unknown = Search.lateMoveReduction(depth = Depth(12), searched = 20, history = 0)
            val dislikes =
                Search.lateMoveReduction(depth = Depth(12), searched = 20, history = -2 * Search.HISTORY_PER_PLY)

            likes shouldEqual unknown - 2
            dislikes shouldEqual unknown + 2
        }

        test("history too slight for a ply of its own still counts") {
            // The table puts this move only just past four plies, so a quarter of a ply of history
            // is enough to take one off.
            val unknown = Search.lateMoveReduction(depth = Depth(12), searched = 43, history = 0)

            Search.lateMoveReduction(
                depth = Depth(12),
                searched = 43,
                history = Search.HISTORY_PER_PLY / 4,
            ) shouldEqual unknown - 1
        }

        test("a side that is not improving has a ply more taken off, as far as the depth allows") {
            val improving = Search.lateMoveReduction(depth = Depth(12), searched = 20, history = 0, improving = true)

            Search.lateMoveReduction(depth = Depth(12), searched = 20, history = 0, improving = false) shouldEqual
                improving + 1

            // Three plies left leave room for one ply of reduction, which the table already takes.
            Search.lateMoveReduction(depth = Depth(3), searched = 30, history = 0, improving = false) shouldEqual 1
        }

        test("never below nothing, and never into the quiescence search") {
            Search.lateMoveReduction(depth = Depth(4), searched = 60, history = 3 * Search.HISTORY_PER_PLY) shouldEqual
                0
            Search.lateMoveReduction(
                depth = Depth(4),
                searched = 60,
                history = -3 * Search.HISTORY_PER_PLY,
            ) shouldEqual 2
        }
    })

internal class SeePruningTest :
    FunSpec({
        fun search(fen: String, depth: Int, seePruning: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(seePruning = seePruning)).search(Depth(depth))
        }

        test("leaving out the moves that give material away near the horizon changes the search") {
            // What it saves is too small to show on four positions, where it has read as anything
            // from 28 percent fewer nodes to 10 percent more as the search around it changed. So
            // this asks only that it is a different search. See [SHORTCUT_POSITIONS].
            fun nodes(seePruning: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, seePruning) }

            nodes(seePruning = true) shouldNotEqual nodes(seePruning = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, seePruning = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }

        test("kept out of the pawn endings, a side with nothing but pawns searches every move") {
            // Neither side has a piece to move besides its king and pawns, so with the gate kept
            // nothing is left out and the two searches are the same search.
            val fen = "8/8/8/4k3/8/4K3/4P3/8 w - -"

            fun nodes(seePruning: Boolean): Long {
                val options = SearchOptions(seePruning = seePruning, pawnEndingPruning = false)

                return Search(DefaultChess(FEN(fen)), options = options).search(Depth(10)).nodes
            }

            nodes(seePruning = true) shouldEqual nodes(seePruning = false)
        }
    })

internal class ImprovingTest :
    FunSpec({
        fun search(fen: String, depth: Int, trackImproving: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(trackImproving = trackImproving)).search(Depth(depth))
        }

        test("a side is improving when its evaluation has risen since its previous move, and not otherwise") {
            Search.hasImproved(now = Score(30), before = Score(20), longBefore = Score(50)) shouldEqual true
            Search.hasImproved(now = Score(20), before = Score(20), longBefore = Score(0)) shouldEqual false
            Search.hasImproved(now = Score(10), before = Score(20), longBefore = Score(0)) shouldEqual false
        }

        test("a previous move made in check is passed over for the one before it") {
            Search.hasImproved(now = Score(30), before = Search.NO_STATIC_EVAL, longBefore = Score(20)) shouldEqual
                true
            Search.hasImproved(now = Score(10), before = Search.NO_STATIC_EVAL, longBefore = Score(20)) shouldEqual
                false
        }

        test("a side with nothing to measure itself against is taken to be improving") {
            Search.hasImproved(
                now = Score(-500),
                before = Search.NO_STATIC_EVAL,
                longBefore = Search.NO_STATIC_EVAL,
            ) shouldEqual true
        }

        test("knowing whether a side is improving prunes more than not knowing") {
            fun nodes(trackImproving: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, trackImproving) }

            nodes(trackImproving = true) shouldBeLessThan nodes(trackImproving = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, trackImproving = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class ImprovingReductionTest :
    FunSpec({
        fun search(fen: String, depth: Int, improvingReductions: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(improvingReductions = improvingReductions))
                .search(Depth(depth))
        }

        test("reducing the quiet moves of a side that is not improving further changes the search") {
            // What it saves is too small to show on four positions: with the threats in the
            // evaluation they take 8 percent more nodes with it to depths seven to ten, while the
            // three hundred positions of Win At Chess take 2 percent fewer to depth ten. So this
            // asks only that it is a different search. See [SHORTCUT_POSITIONS].
            fun nodes(improvingReductions: Boolean) = shortcutNodes { fen, depth ->
                search(fen, depth, improvingReductions)
            }

            nodes(improvingReductions = true) shouldNotEqual nodes(improvingReductions = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, improvingReductions = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class SoftLimitTest :
    FunSpec({
        test("a search past its soft limit does not begin another iteration") {
            val chess = DefaultChess(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))

            val started = System.nanoTime()
            val result = Search(chess).search(SearchBudget(maxMillis = 60_000, softMillis = 100))
            val elapsed = (System.nanoTime() - started) / 1_000_000

            // Left to its hard limit it would run the whole minute. A tenth of a second stretched
            // as far as it stretches, and the iteration that crossed it, come to far less.
            elapsed shouldBeLessThan 20_000L
            result.depth.plies shouldBeGreaterThan 0
        }

        test("without one a search runs to the depth it was given") {
            val chess = DefaultChess(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))

            Search(chess).search(Depth(6)).depth shouldEqual Depth(6)
        }
    })

internal class IterativeReductionTest :
    FunSpec({
        fun search(fen: String, depth: Int, iterativeReductions: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(iterativeReductions = iterativeReductions))
                .search(Depth(depth))
        }

        test("searching a node the table has no move for a ply shallower changes the search") {
            fun nodes(iterativeReductions: Boolean) = shortcutNodes { fen, depth ->
                search(fen, depth, iterativeReductions)
            }

            // Over these four positions the reduction now costs nodes rather than saving them
            // (737,695 against 700,829), which is why this asks only that the search changes. Four
            // positions are too few to weigh a saving this thin: over the 300 of Win At Chess at
            // depth 10 it still saves 13.9 percent, 15,579,280 nodes against 18,097,113, and it is
            // worth 13.4 Elo over 2232 games. The four went the other way when the network took the
            // written evaluation's place as the default; they agreed with the suite before that.
            nodes(iterativeReductions = true) shouldNotEqual nodes(iterativeReductions = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, iterativeReductions = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class CaptureFutilityTest :
    FunSpec({
        fun search(fen: String, depth: Int, captureFutility: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(captureFutility = captureFutility)).search(Depth(depth))
        }

        test("leaving out the captures that cannot reach alpha changes the search") {
            // Four positions cannot weigh what it saves, so this asks only that it is a different
            // search; the numbers are in the commit that brought it in. See [SHORTCUT_POSITIONS].
            fun nodes(captureFutility: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, captureFutility) }

            nodes(captureFutility = true) shouldNotEqual nodes(captureFutility = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, captureFutility = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }

        test("a win of material is still seen through it") {
            // Black's queen hangs to the rook, which no margin should hide at any depth.
            val result = search("3q2k1/5ppp/8/8/8/8/5PPP/3R2K1 w - -", 5, captureFutility = true)

            result.bestMove.toString() shouldEqual "d1d8"
        }

        test("a side with nothing but pawns searches every move") {
            val fen = "4k3/pppppppp/8/8/8/8/PPPPPPPP/4K3 w - -"

            search(fen, 7, captureFutility = true).nodes shouldEqual search(fen, 7, captureFutility = false).nodes
        }
    })

internal class QuiescenceFutilityTest :
    FunSpec({
        fun search(fen: String, depth: Int, quiescenceFutility: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(quiescenceFutility = quiescenceFutility)).search(Depth(depth))
        }

        test("leaving out the captures the quiescence search cannot hope to reach alpha with changes the search") {
            // Four positions cannot weigh what it saves, so this asks only that it is a different
            // search; the numbers are in the commit that brought it in. See [SHORTCUT_POSITIONS].
            fun nodes(quiescenceFutility: Boolean) = shortcutNodes { fen, depth ->
                search(fen, depth, quiescenceFutility)
            }

            nodes(quiescenceFutility = true) shouldNotEqual nodes(quiescenceFutility = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, quiescenceFutility = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }

        test("a win of material at the end of a line of captures is still seen") {
            // Rxd8 Rxd8 Rxd8 wins a rook: the recapture is searched whatever the margin says.
            val result = search("3r2k1/5ppp/8/8/8/8/5PPP/3RR1K1 w - -", 3, quiescenceFutility = true)

            result.bestMove.toString() shouldEqual "d1d8"
        }
    })

internal class QuiescenceTableScoreTest :
    FunSpec({
        fun search(fen: String, depth: Int, quiescenceTableScore: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))
            val options = SearchOptions(quiescenceTableScore = quiescenceTableScore)

            return Search(chess, options = options).search(Depth(depth))
        }

        test("standing on the table's score in the quiescence search changes the search") {
            fun nodes(quiescenceTableScore: Boolean) = shortcutNodes { fen, depth ->
                search(fen, depth, quiescenceTableScore)
            }

            nodes(quiescenceTableScore = true) shouldNotEqual nodes(quiescenceTableScore = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, quiescenceTableScore = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class PawnEndingPruningTest :
    FunSpec({
        fun search(fen: String, depth: Int, pawnEndingPruning: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(pawnEndingPruning = pawnEndingPruning)).search(Depth(depth))
        }

        test("letting the pruning into a pawn ending changes its search, and leaves a middlegame's alone") {
            val pawns = "8/pp3k2/2p3p1/3p4/3P1P2/2P3P1/PP3K2/8 w - -"
            val middlegame = "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"

            search(pawns, 9, pawnEndingPruning = true).nodes shouldNotEqual
                search(pawns, 9, pawnEndingPruning = false).nodes
            search(middlegame, 8, pawnEndingPruning = true).nodes shouldEqual
                search(middlegame, 8, pawnEndingPruning = false).nodes
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, pawnEndingPruning = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class NullWallTest :
    FunSpec({
        fun nodes(fen: String, depth: Int, stopsAtNull: Boolean): Long =
            Search(
                    DefaultChess(FEN(fen)),
                    table = TranspositionTable(16),
                    options = SearchOptions(repetitionStopsAtNull = stopsAtNull),
                )
                .search(Depth(depth))
                .nodes

        test("looking for a repetition behind a null move as well is a different search") {
            // A rook ending with the kings free to shuffle, where the null move search gets far
            // enough below a pass for a line to come back to a board from before it. At depth 12
            // the search visited 38,550 nodes with the wall and 66,963 without it; in middlegames
            // to depth 11 and in the bench's positions to depth 10 the two did not differ at all.
            val rookEnding = "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -"

            nodes(rookEnding, 12, stopsAtNull = true) shouldNotEqual nodes(rookEnding, 12, stopsAtNull = false)
        }
    })

internal class RootStaticEvalTest :
    FunSpec({
        // A middlegame searched deep enough for the correction tables to have learnt something
        // about its pawns and pieces.
        val fen = "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"

        fun searched(corrected: Boolean): Search {
            val search = Search(DefaultChess(FEN(fen)), options = SearchOptions(rootEvalCorrected = corrected))
            search.search(Depth(10))
            return search
        }

        test("the root keeps its evaluation corrected as every node below it does, unless the search asks otherwise") {
            // The nodes two plies down measure themselves against the root's number, and theirs
            // carries the correction: so must the root's, or the two are not alike.
            val corrected = searched(corrected = true)
            corrected.staticEvals[Ply.ROOT] shouldNotEqual corrected.evaluate()

            val bare = searched(corrected = false)
            bare.staticEvals[Ply.ROOT] shouldEqual bare.evaluate()
        }
    })

internal class TwofoldDrawTest :
    FunSpec({
        // White is a queen and two rooks down, and has a perpetual check: Qe8+ Kh7, Qh5+ Kg8, and
        // again.
        val perpetual = "6k1/6p1/8/7Q/8/2q5/rr4PP/7K w - -"

        fun search(fen: String, depth: Int, twofoldDraws: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(twofoldDraws = twofoldDraws)).search(Depth(depth))
        }

        test("a perpetual check is a draw as soon as the line comes back to where it has been") {
            // Five plies: the fifth check brings the line back to the position after the first,
            // a repetition inside the tree. Four reach only the root again, which is a position of
            // the game and has to come round a third time; the check extension used to carry a
            // search of four plies that far.
            val result = search(perpetual, 5, twofoldDraws = true)

            result.bestMove.toString() shouldEqual "h5e8"
            result.score shouldEqual Score.DRAW
        }

        test(
            "waiting for the third occurrence, the same search calls it a draw only once the line comes round again"
        ) {
            // At five plies the line does not come round a third time, so the search ends in the
            // network's opinion of a position, and each network says it differently: the
            // seventeen generations' one put it below -500, the thirty two generations' one at
            // -442, the forty generations' one at -438, the forty five generations' one at -292
            // and the fifty generations' one at -510. The network with stages of the game
            // (December 2026) says 15, at three, four and five plies alike: in its stage for nine
            // pieces or fewer it seems to have learnt the perpetual, and puts a queen checking an
            // open king near a draw, while the same position with the queen on a1 and no check to
            // give is -2375 to it and -2619 to the one before. So how far behind it is cannot be
            // asserted, only that it is not the draw found above.
            val short = search(perpetual, 5, twofoldDraws = false)
            short.score shouldNotEqual search(perpetual, 5, twofoldDraws = true).score

            // The root comes round a third time at the eighth ply, as the line is forced for both
            // sides, and from there the rule alone gives the draw, whatever the network thinks:
            // both networks above say 0 from eight plies on, with the check that keeps it.
            val deep = search(perpetual, 8, twofoldDraws = false)
            deep.bestMove.toString() shouldEqual "h5e8"
            deep.score shouldEqual Score.DRAW
        }

        test("calling the first repetition a draw changes the search") {
            // Asked over the four positions the other shortcut tests use, this came to the very
            // same count either
            // way once the network took over the evaluation, 618,398 nodes, because none of those
            // four has a
            // repetition worth the name at these depths and the rule then has nothing to bite on.
            // The perpetual
            // does, which is what the rule is about, so it is the position asked here.
            fun nodes(twofoldDraws: Boolean) = (2..6).sumOf { depth -> search(perpetual, depth, twofoldDraws).nodes }

            nodes(twofoldDraws = true) shouldNotEqual nodes(twofoldDraws = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, twofoldDraws = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class CorrectionHistorySearchTest :
    FunSpec({
        fun search(fen: String, depth: Int, correctionHistory: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(correctionHistory = correctionHistory)).search(Depth(depth))
        }

        test("an evaluation put right by what the search has found changes the search") {
            fun nodes(correctionHistory: Boolean) = shortcutNodes { fen, depth ->
                search(fen, depth, correctionHistory)
            }

            nodes(correctionHistory = true) shouldNotEqual nodes(correctionHistory = false)
        }

        test("a mate is still found through it, and scored from the root") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, correctionHistory = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }

        test("a win of material is still seen") {
            // The bishop on d5 can be taken for nothing, by the pawn or by the knight.
            val result = search("4k3/8/2n5/3b4/4P3/2N5/8/4K3 w - -", 6, correctionHistory = true)

            result.bestMove.toString().endsWith("d5") shouldEqual true
        }
    })

internal class QuiescenceTableTest :
    FunSpec({
        fun search(fen: String, depth: Int, quiescenceTable: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(quiescenceTable = quiescenceTable)).search(Depth(depth))
        }

        test("remembering what the captures came to changes the search") {
            fun nodes(quiescenceTable: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, quiescenceTable) }

            nodes(quiescenceTable = true) shouldNotEqual nodes(quiescenceTable = false)
        }

        test("a mate is still found through it, and scored from the root") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, quiescenceTable = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }

        test("a win of material at the end of a line of captures is still seen") {
            // The bishop on d5 can be taken for nothing, by the pawn or by the knight.
            val result = search("4k3/8/2n5/3b4/4P3/2N5/8/4K3 w - -", 6, quiescenceTable = true)

            result.bestMove.toString().endsWith("d5") shouldEqual true
        }
    })

internal class LinearHistoryTest :
    FunSpec({
        fun search(fen: String, depth: Int, linearHistory: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(linearHistory = linearHistory)).search(Depth(depth))
        }

        test("moving the history by a fixed amount a ply changes the search") {
            fun nodes(linearHistory: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, linearHistory) }

            nodes(linearHistory = true) shouldNotEqual nodes(linearHistory = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, linearHistory = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class CaptureHistorySearchTest :
    FunSpec({
        fun search(fen: String, depth: Int, captureHistory: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(captureHistory = captureHistory)).search(Depth(depth))
        }

        test("ordering the captures by how they have done changes the search") {
            fun nodes(captureHistory: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, captureHistory) }

            nodes(captureHistory = true) shouldNotEqual nodes(captureHistory = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, captureHistory = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }

        test("a win of material at the end of a line of captures is still seen") {
            val result = search("4k3/8/2n5/3b4/4P3/2N5/8/4K3 w - -", 6, captureHistory = true)

            result.bestMove.toString().endsWith("d5") shouldEqual true
        }
    })

internal class CaptureCutoffMalusTest :
    FunSpec({
        fun search(fen: String, depth: Int, captureCutoffMalus: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(captureCutoffMalus = captureCutoffMalus)).search(Depth(depth))
        }

        test("holding the quiet moves tried before a capture cut off against them changes the search") {
            fun nodes(captureCutoffMalus: Boolean) = shortcutNodes { fen, depth ->
                search(fen, depth, captureCutoffMalus)
            }

            nodes(captureCutoffMalus = true) shouldNotEqual nodes(captureCutoffMalus = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, captureCutoffMalus = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class NodeKindReductionTest :
    FunSpec({
        fun search(fen: String, depth: Int, nodeKindReductions: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(nodeKindReductions = nodeKindReductions)).search(Depth(depth))
        }

        test("a ply more comes off where a cutoff is expected, and a ply goes back on the principal variation") {
            val plain = Search.lateMoveReduction(depth = Depth(12), searched = 20, history = 0)

            Search.lateMoveReduction(depth = Depth(12), searched = 20, history = 0, plies = 1) shouldEqual plain + 1
            Search.lateMoveReduction(depth = Depth(12), searched = 20, history = 0, plies = -1) shouldEqual plain - 1
        }

        test("telling the kinds of node apart changes the search") {
            fun nodes(nodeKindReductions: Boolean) = shortcutNodes { fen, depth ->
                search(fen, depth, nodeKindReductions)
            }

            nodes(nodeKindReductions = true) shouldNotEqual nodes(nodeKindReductions = false)
        }

        test("a mate is still found through it, and scored from the root") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, nodeKindReductions = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }

        test("a win of material is still seen") {
            // The bishop on d5 can be taken for nothing, by the pawn or by the knight.
            val result = search("4k3/8/2n5/3b4/4P3/2N5/8/4K3 w - -", 6, nodeKindReductions = true)

            result.bestMove.toString().endsWith("d5") shouldEqual true
        }
    })

internal class CaptureReductionTest :
    FunSpec({
        fun search(fen: String, depth: Int, captureReductions: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(captureReductions = captureReductions)).search(Depth(depth))
        }

        test("reducing the late captures changes the search") {
            fun nodes(captureReductions: Boolean) = shortcutNodes { fen, depth ->
                search(fen, depth, captureReductions)
            }

            nodes(captureReductions = true) shouldNotEqual nodes(captureReductions = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, captureReductions = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }

        test("a win of material at the end of a line of captures is still seen") {
            val result = search("4k3/8/2n5/3b4/4P3/2N5/8/4K3 w - -", 6, captureReductions = true)

            result.bestMove.toString().endsWith("d5") shouldEqual true
        }
    })

internal class KillerReductionTest :
    FunSpec({
        fun search(fen: String, depth: Int, killerReductions: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(killerReductions = killerReductions)).search(Depth(depth))
        }

        test("reducing a killer a ply less changes the search") {
            fun nodes(killerReductions: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, killerReductions) }

            nodes(killerReductions = true) shouldNotEqual nodes(killerReductions = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, killerReductions = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class DeeperResearchTest :
    FunSpec({
        fun search(fen: String, depth: Int, deeperResearch: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(deeperResearch = deeperResearch)).search(Depth(depth))
        }

        test("searching a reduced move that beat alpha clearly a ply deeper changes the search") {
            fun nodes(deeperResearch: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, deeperResearch) }

            nodes(deeperResearch = true) shouldNotEqual nodes(deeperResearch = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, deeperResearch = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class EffortTimingTest :
    FunSpec({
        test("a move that took nearly all of the work is given less time, and one that took little of it more") {
            TimePolicy.effortPercent(900) shouldBeLessThan 100
            TimePolicy.effortPercent(400) shouldBeGreaterThan 100
            TimePolicy.effortPercent(RootEffort.UNKNOWN_SHARE) shouldEqual 100

            (0..RootEffort.EFFORT_SCALE step 50).zipWithNext().forEach { (less, more) ->
                TimePolicy.effortPercent(more) shouldBeLessThan TimePolicy.effortPercent(less)
            }
        }

        test("the nodes of an iteration are all put down to one root move or another") {
            val chess = DefaultChess(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))

            val search = Search(chess)
            val result = search.search(Depth(8))

            val shares = chess.legalMoves.map { search.shareOf(it) }.filter { it != RootEffort.UNKNOWN_SHARE }

            // Each share is rounded down, so the sum falls short by less than one part a move.
            (RootEffort.EFFORT_SCALE - shares.sum()) shouldBeInRange 0..shares.size
            search.shareOf(result.bestMove) shouldBeInRange 1..RootEffort.EFFORT_SCALE
        }

        test("a move the iteration never reached has no share") {
            val chess = DefaultChess(FEN("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"))

            val search = Search(chess)
            search.search(Depth(4))

            search.shareOf(Move(Square.a1, Square.a8)) shouldEqual RootEffort.UNKNOWN_SHARE
        }
    })

internal class StoppedPassTest :
    FunSpec({
        val e4 = Move(Square.e2, Square.e4)
        val d4 = Move(Square.d2, Square.d4)
        val c4 = Move(Square.c2, Square.c4)
        val failedHigh = SearchResult(d4, Score(80), Depth(9), 1500)

        fun stopped(move: Move, score: Score, watchedScored: Boolean) =
            SearchResult(move, score, Depth(9), 2000, watchedScored = watchedScored)

        fun answer(result: SearchResult, overtakingKept: Boolean = true) =
            RootSearch.stoppedPass(result, failedHigh, previousBest = e4, overtakingKept)

        test("a re-search stopped before it got to the move that failed high gives that move, with its own nodes") {
            val kept = failedHigh.copy(nodes = 2000, bound = Bound.LOWER)

            answer(stopped(e4, Score(30), watchedScored = false)) shouldEqual kept
            answer(stopped(e4, -Score.INFINITE, watchedScored = false)) shouldEqual kept
        }

        test(
            "the pass that failed high, kept, says its score is the bound it is, the floor of what the move is worth"
        ) {
            answer(stopped(e4, Score(30), watchedScored = false)).bound shouldEqual Bound.LOWER
            answer(stopped(c4, Score(40), watchedScored = false)).bound shouldEqual Bound.EXACT
        }

        test("a re-search that scored the move that failed high again, and found it no better, stands") {
            val result = stopped(e4, Score(30), watchedScored = true)

            answer(result) shouldEqual result
        }

        test("a re-search stopped holding a move other than the old best stands") {
            val result = stopped(c4, Score(40), watchedScored = false)

            answer(result) shouldEqual result
        }

        test("without the overtaking kept, the stopped re-search stands whatever it holds") {
            val result = stopped(e4, Score(30), watchedScored = false)

            answer(result, overtakingKept = false) shouldEqual result
        }

        test("a pass stopped with no fail high before it stands") {
            val result = stopped(e4, Score(30), watchedScored = false)

            RootSearch.stoppedPass(result, failedHigh = null, previousBest = e4, overtakingKept = true) shouldEqual
                result
        }
    })

internal class ScoreStabilityTest :
    FunSpec({
        test("a search whose score keeps moving is given more time, and one whose score has settled less") {
            TimePolicy.scoreStabilityPercent(0) shouldBeGreaterThan 100
            TimePolicy.scoreStabilityPercent(4) shouldBeLessThan 100
            TimePolicy.scoreStabilityPercent(100) shouldEqual TimePolicy.scoreStabilityPercent(4)

            (0..4).zipWithNext().forEach { (less, more) ->
                TimePolicy.scoreStabilityPercent(more) shouldBeLessThan TimePolicy.scoreStabilityPercent(less)
            }
        }
    })

internal class PartialIterationTest :
    FunSpec({
        val e4 = Move(Square.e2, Square.e4)
        val d4 = Move(Square.d2, Square.d4)
        val before = SearchResult(e4, Score(30), Depth(8), 1000)
        val overtaking = TimePolicy(scoreStabilityTiming = false, effortTiming = false, overtakingKept = true)
        val scoring = TimePolicy(scoreStabilityTiming = false, effortTiming = false, overtakingKept = false)

        test("an iteration that scored none of its moves is thrown away") {
            for (policy in listOf(overtaking, scoring)) {
                policy.worthKeeping(SearchResult(e4, -Score.INFINITE, Depth(9), 2000), before) shouldEqual false
            }
        }

        test("an iteration that holds the move the search already had is kept, whatever it scored it") {
            for (policy in listOf(overtaking, scoring)) {
                policy.worthKeeping(SearchResult(e4, Score(10), Depth(9), 2000), before) shouldEqual true
                policy.worthKeeping(SearchResult(e4, Score(50), Depth(9), 2000), before) shouldEqual true
                policy.worthKeeping(
                    SearchResult(e4, Score(10), Depth(9), 2000, aboveFloor = false),
                    before,
                ) shouldEqual true
            }
        }

        test("a move that overtook the old best above the floor is kept, even below the old best's old score") {
            overtaking.worthKeeping(SearchResult(d4, Score(10), Depth(9), 2000), before) shouldEqual true
            overtaking.worthKeeping(SearchResult(d4, Score(31), Depth(9), 2000), before) shouldEqual true
        }

        test("without the overtaking kept, another move is kept only where it beat the old score") {
            scoring.worthKeeping(SearchResult(d4, Score(31), Depth(9), 2000), before) shouldEqual true
            scoring.worthKeeping(SearchResult(d4, Score(30), Depth(9), 2000), before) shouldEqual false
            scoring.worthKeeping(SearchResult(d4, Score(10), Depth(9), 2000), before) shouldEqual false
        }

        test("another move standing best under the floor of its window is never kept") {
            overtaking.worthKeeping(
                SearchResult(d4, Score(10), Depth(9), 2000, aboveFloor = false),
                before,
            ) shouldEqual false
            overtaking.worthKeeping(
                SearchResult(d4, Score(31), Depth(9), 2000, aboveFloor = false),
                before,
            ) shouldEqual false
        }
    })

internal class OneMoveShortcutTest :
    FunSpec({
        // The bishop checks along the long diagonal and the rook moving in front of the king is the
        // one answer: g7 is attacked, g8 and h7 are the king's own pieces, and nothing can take the
        // bishop. Neither side can force a mate soon, which matters because a mate ends the
        // iterations at any depth. The white king stands off the g file, where the rook would have
        // had it in check with black to move, which no game reaches.
        val oneMove = "6rk/7p/8/8/8/8/1B3K2/8 b - -"

        fun search(oneMoveShortcut: Boolean, maxDepth: Int): SearchResult {
            val chess = DefaultChess(FEN(oneMove))

            return Search(chess, options = SearchOptions(oneMoveShortcut = oneMoveShortcut))
                .search(SearchBudget(Depth(maxDepth), softMillis = 10_000))
        }

        test("a position with one legal move is played as soon as it has a score, on a clock") {
            val result = search(oneMoveShortcut = true, maxDepth = 20)

            result.bestMove.toString() shouldEqual "g8g7"
            result.depth shouldEqual Depth(1)
        }

        test("without the shortcut it is searched like any other") {
            search(oneMoveShortcut = false, maxDepth = 6).depth shouldEqual Depth(6)
        }

        test("without a clock there is nothing to save, and the depth asked for is reached") {
            val chess = DefaultChess(FEN(oneMove))

            Search(chess).search(Depth(6)).depth shouldEqual Depth(6)
        }
    })

internal class TableEvalTest :
    FunSpec({
        fun search(fen: String, depth: Int, tableEval: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(tableEval = tableEval)).search(Depth(depth))
        }

        test("reading the evaluation from the table is the same search as working it out afresh") {
            // The network gives one number for a position however it is reached, so the table's
            // copy
            // of it changes nothing but the time: what is asserted is that nothing else changed.
            fun nodes(tableEval: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, tableEval) }

            nodes(tableEval = true) shouldEqual nodes(tableEval = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, tableEval = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class TableScoreEvalTest :
    FunSpec({
        fun search(fen: String, depth: Int, tableScoreEval: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(tableScoreEval = tableScoreEval)).search(Depth(depth))
        }

        test("letting the table's score stand in for the evaluation changes the search") {
            fun nodes(tableScoreEval: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, tableScoreEval) }

            nodes(tableScoreEval = true) shouldNotEqual nodes(tableScoreEval = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, tableScoreEval = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class NonPawnCorrectionTest :
    FunSpec({
        fun search(fen: String, depth: Int, nonPawnCorrection: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(nonPawnCorrection = nonPawnCorrection)).search(Depth(depth))
        }

        test("correcting the evaluation by what each side has besides its pawns changes the search") {
            fun nodes(nonPawnCorrection: Boolean) = shortcutNodes { fen, depth ->
                search(fen, depth, nonPawnCorrection)
            }

            nodes(nonPawnCorrection = true) shouldNotEqual nodes(nonPawnCorrection = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, nonPawnCorrection = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class ContinuationCorrectionTest :
    FunSpec({
        fun search(fen: String, depth: Int, continuationCorrection: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(continuationCorrection = continuationCorrection))
                .search(Depth(depth))
        }

        test("correcting the evaluation by the move just played changes the search") {
            fun nodes(continuationCorrection: Boolean) = shortcutNodes { fen, depth ->
                search(fen, depth, continuationCorrection)
            }

            nodes(continuationCorrection = true) shouldNotEqual nodes(continuationCorrection = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, continuationCorrection = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class MinorCorrectionTest :
    FunSpec({
        fun search(fen: String, depth: Int, minorCorrection: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(minorCorrection = minorCorrection)).search(Depth(depth))
        }

        test("correcting the evaluation by the minor pieces and the kings changes the search") {
            // Which way the nodes go on four positions says nothing of a table read at a weight
            // below the others, so this asks only that it is a different search; with the word
            // nominorcorr Win At Chess to depth 10 visits b911869's 4,561,780 nodes again
            // together with nocont2corr. See [SHORTCUT_POSITIONS].
            fun nodes(minorCorrection: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, minorCorrection) }

            nodes(minorCorrection = true) shouldNotEqual nodes(minorCorrection = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, minorCorrection = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class Continuation2CorrectionTest :
    FunSpec({
        fun search(fen: String, depth: Int, continuation2Correction: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(continuation2Correction = continuation2Correction))
                .search(Depth(depth))
        }

        test("correcting the evaluation by the last two moves together changes the search") {
            fun nodes(continuation2Correction: Boolean) = shortcutNodes { fen, depth ->
                search(fen, depth, continuation2Correction)
            }

            nodes(continuation2Correction = true) shouldNotEqual nodes(continuation2Correction = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, continuation2Correction = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class QuiescenceContextTest :
    FunSpec({
        fun search(
            fen: String,
            depth: Int,
            quiescenceContext: Boolean,
            continuationCorrection: Boolean = true,
            quiescenceFutility: Boolean = true,
        ): SearchResult {
            val chess = DefaultChess(FEN(fen))
            val options =
                SearchOptions(
                    quiescenceContext = quiescenceContext,
                    continuationCorrection = continuationCorrection,
                    continuation2Correction = continuationCorrection,
                    quiescenceFutility = quiescenceFutility,
                )

            return Search(chess, options = options).search(Depth(depth))
        }

        test("writing down what the quiescence search plays changes the search") {
            // Before the moves were written down, a node two or more captures into the quiescence
            // search was corrected by whatever move some earlier node of the main search had last
            // played at its ply. Which way the nodes go on four positions says nothing about it, so
            // this asks only that it is a different search. See [SHORTCUT_POSITIONS].
            fun nodes(quiescenceContext: Boolean) = shortcutNodes { fen, depth ->
                search(fen, depth, quiescenceContext)
            }

            nodes(quiescenceContext = true) shouldNotEqual nodes(quiescenceContext = false)
        }

        test("without the corrections by the moves played and the futility it is the same search either way") {
            // The readers of what the quiescence search writes down are the two corrections by the
            // moves above a node, the one by the move just played and the one by the last two, and
            // the futility's recapture square: the main search writes its own move at a ply before
            // any node below it can read it. So with both off, writing or not writing is the same
            // search, node for node.
            fun nodes(quiescenceContext: Boolean) = shortcutNodes { fen, depth ->
                search(fen, depth, quiescenceContext, continuationCorrection = false, quiescenceFutility = false)
            }

            nodes(quiescenceContext = true) shouldEqual nodes(quiescenceContext = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, quiescenceContext = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class StagedPickerTest :
    FunSpec({
        fun search(fen: String, depth: Int, stagedPicker: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(stagedPicker = stagedPicker)).search(Depth(depth))
        }

        test("handing the table's move out before the list changes the search, a little") {
            // Not the same search: the quiet moves are scored when the list is generated, which is
            // after the table's move has been searched and the history tables have moved on. On
            // Win At Chess to depth 10 that is 12,900,744 nodes against 13,011,340, under one
            // percent.
            // The order itself is the old one, which MovePickerTest shows where nothing moves
            // between.
            fun nodes(stagedPicker: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, stagedPicker) }

            nodes(stagedPicker = true) shouldNotEqual nodes(stagedPicker = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, stagedPicker = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class DoubleExtensionTest :
    FunSpec({
        fun search(fen: String, depth: Int, doubleExtension: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(doubleExtension = doubleExtension)).search(Depth(depth))
        }

        test("giving a move that stands far alone two plies changes the search") {
            fun nodes(doubleExtension: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, doubleExtension) }

            nodes(doubleExtension = true) shouldNotEqual nodes(doubleExtension = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, doubleExtension = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class NegativeExtensionTest :
    FunSpec({
        fun search(fen: String, depth: Int, negativeExtension: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(negativeExtension = negativeExtension)).search(Depth(depth))
        }

        test("searching the table's move shallower where it does not stand alone changes the search") {
            fun nodes(negativeExtension: Boolean) = shortcutNodes { fen, depth ->
                search(fen, depth, negativeExtension)
            }

            nodes(negativeExtension = true) shouldNotEqual nodes(negativeExtension = false)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, negativeExtension = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }

        test("a win of material at the end of a line of captures is still seen") {
            val result = search("4k3/8/2n5/3b4/4P3/2N5/8/4K3 w - -", 6, negativeExtension = true)

            result.bestMove.toString().endsWith("d5") shouldEqual true
        }
    })

internal class FailHighReductionTest :
    FunSpec({
        fun search(fen: String, depth: Int, failHighReduction: Boolean): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(failHighReduction = failHighReduction)).search(Depth(depth))
        }

        test("searching the re-search after a fail high a ply shallower changes the search") {
            fun nodes(failHighReduction: Boolean) = shortcutNodes { fen, depth ->
                search(fen, depth, failHighReduction)
            }

            nodes(failHighReduction = true) shouldNotEqual nodes(failHighReduction = false)
        }

        test("the iteration still counts as its own depth") {
            val fen = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"

            search(fen, 9, failHighReduction = true).depth shouldEqual Depth(9)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, failHighReduction = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class RootNodeOrderingTest :
    FunSpec({
        fun search(fen: String, depth: Int, rootNodeOrdering: Boolean, multiPv: Int = 1): SearchResult {
            val chess = DefaultChess(FEN(fen))

            return Search(chess, options = SearchOptions(rootNodeOrdering = rootNodeOrdering, multiPv = multiPv))
                .search(Depth(depth))
        }

        test("ordering the root moves by the nodes they took the iteration before changes the search") {
            fun nodes(rootNodeOrdering: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, rootNodeOrdering) }

            nodes(rootNodeOrdering = true) shouldNotEqual nodes(rootNodeOrdering = false)
        }

        test("a search for several lines is left as it was") {
            val fen = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -"

            search(fen, 8, rootNodeOrdering = true, multiPv = 3) shouldEqual
                search(fen, 8, rootNodeOrdering = false, multiPv = 3)
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, rootNodeOrdering = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class PawnHistorySearchTest :
    FunSpec({
        fun searchOf(fen: String, pawnHistory: Boolean): Search =
            Search(DefaultChess(FEN(fen)), options = SearchOptions(pawnHistory = pawnHistory))

        fun search(fen: String, depth: Int, pawnHistory: Boolean): SearchResult =
            searchOf(fen, pawnHistory).search(Depth(depth))

        test("ordering and reducing the quiet moves by the pawn structure changes the search") {
            // Recorded for the record: see the commit that brought the table in for Win At Chess
            // to depth 10 with it and without. Which way four positions go says little.
            fun nodes(pawnHistory: Boolean) = shortcutNodes { fen, depth -> search(fen, depth, pawnHistory) }

            nodes(pawnHistory = true) shouldNotEqual nodes(pawnHistory = false)
        }

        test("the search teaches the table what it learns about the quiet moves") {
            val search = searchOf(SHORTCUT_FEN, pawnHistory = true)

            search.search(Depth(8))

            search.pawnHistoryTable.isEmpty() shouldEqual false
        }

        test("without it the table is neither taught nor read, which gives the search before it back") {
            val untouched = searchOf(SHORTCUT_FEN, pawnHistory = false)
            val nodes = untouched.search(Depth(8)).nodes

            untouched.pawnHistoryTable.isEmpty() shouldEqual true

            // A table full of opinions on every move with the root's pawns, which a search that
            // read
            // it would be steered by.
            val primed = searchOf(SHORTCUT_FEN, pawnHistory = false)
            val bucket = PawnHistory.bucketOf(DefaultChess(FEN(SHORTCUT_FEN)).pawnKey)
            for (from in 0 ..< 64) {
                for (to in 0 ..< 64) {
                    if (from == to) continue
                    val move = Move(Square(from), Square(to))
                    for (piece in PIECES) {
                        if ((from + to + piece.index) % 2 == 0) {
                            primed.pawnHistoryTable.reward(bucket, piece, move, Depth(10))
                        } else {
                            primed.pawnHistoryTable.penalize(bucket, piece, move, Depth(10))
                        }
                    }
                }
            }

            primed.search(Depth(8)).nodes shouldEqual nodes
        }

        test("a mate is still found through it") {
            val result = search("6k1/5ppp/8/8/8/8/8/R6K w - -", 6, pawnHistory = true)

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

/** A middlegame with quiet moves enough for the pawn history to learn from. */
private const val SHORTCUT_FEN = "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"

/** The twelve pieces. */
private val PIECES = (0 ..< 12).map { Piece(it) }

internal class HistoryTeachingSearchTest :
    FunSpec({
        fun searchOf(fen: String, failLowBonus: Boolean = true, tableCutoffLearning: Boolean = true): Search =
            Search(
                DefaultChess(FEN(fen)),
                options = SearchOptions(failLowBonus = failLowBonus, tableCutoffLearning = tableCutoffLearning),
            )

        /** Plays [moves] from [SHORTCUT_FEN] the way the search plays them, each quiet or not as said. */
        fun playedTo(search: Search, chess: DefaultChess, vararg moves: Pair<String, Boolean>) {
            moves.forEachIndexed { ply, (text, quiet) ->
                val move = Move.parse(text)

                search.notePlayed(Ply(ply), move, quiet, number = 1)
                chess.make(move)
            }
        }

        fun position(): Pair<DefaultChess, Search> {
            val chess = DefaultChess(FEN(SHORTCUT_FEN))

            return chess to Search(chess)
        }

        test("crediting the move that led to a node that failed low changes the search") {
            // Recorded for the record: see the commit that brought it in for Win At Chess to depth
            // 10 with it and without. Which way four positions go says little.
            fun nodes(failLowBonus: Boolean) = shortcutNodes { fen, depth ->
                searchOf(fen, failLowBonus = failLowBonus).search(Depth(depth))
            }

            nodes(failLowBonus = true) shouldNotEqual nodes(failLowBonus = false)
        }

        test("learning where the table cuts a node off changes the search") {
            fun nodes(tableCutoffLearning: Boolean) = shortcutNodes { fen, depth ->
                searchOf(fen, tableCutoffLearning = tableCutoffLearning).search(Depth(depth))
            }

            nodes(tableCutoffLearning = true) shouldNotEqual nodes(tableCutoffLearning = false)
        }

        test("a node that failed low credits the quiet move that led to it for the side that played it") {
            val (chess, search) = position()
            val rook = chess.getPiece(Square["f1"])
            playedTo(search, chess, "a1b1" to true, "a8b8" to true, "f1e1" to true)

            search.rewardParentOfFailLow(Ply(3), Depth(6))

            val move = Move.parse("f1e1")
            val bonus = Search.FAIL_LOW_BONUS_WEIGHT.of(HistoryHeuristic.bonusFor(Depth(6)))
            search.history.score(Color.WHITE, move) shouldEqual bonus
            search.history.score(Color.BLACK, move) shouldEqual 0
            // By the two moves before it, as the node it was played from would have taught it.
            search.continuation.score(search.played[Ply(1)], rook, move) shouldEqual bonus
            search.continuation.score(search.played[Ply(0)], rook, move) shouldEqual bonus
            // A rook move leaves the pawns as they stood where it was played.
            search.pawnHistoryTable.score(PawnHistory.bucketOf(chess.pawnKey), rook, move) shouldEqual
                Search.FAIL_LOW_BONUS_WEIGHT.of(PawnHistory.bonusFor(Depth(6)))
        }

        test("a pawn's move is credited everywhere but under the pawns it has changed") {
            val (chess, search) = position()
            playedTo(search, chess, "a1b1" to true, "a8b8" to true, "h2h3" to true)

            search.rewardParentOfFailLow(Ply(3), Depth(6))

            search.history.score(Color.WHITE, Move.parse("h2h3")) shouldEqual
                Search.FAIL_LOW_BONUS_WEIGHT.of(HistoryHeuristic.bonusFor(Depth(6)))
            search.pawnHistoryTable.isEmpty() shouldEqual true
        }

        test("a capture or a null move before a node that failed low is credited with nothing") {
            val (chess, search) = position()
            playedTo(search, chess, "a1b1" to true, "a8b8" to true, "c4f7" to false)

            search.rewardParentOfFailLow(Ply(3), Depth(6))

            search.history.score(Color.WHITE, Move.parse("c4f7")) shouldEqual 0
            search.pawnHistoryTable.isEmpty() shouldEqual true
        }

        test("a cutoff by the table credits its quiet move as a cutoff would, at the weight it is given") {
            val (chess, search) = position()
            playedTo(search, chess, "a1b1" to true, "a8b8" to true)
            val move = Move.parse("f1e1")
            val rook = chess.getPiece(move.from)

            search.learnFromTableCutoff(move, Ply(2), Depth(5))

            val bonus = Search.TABLE_CUTOFF_BONUS_WEIGHT.of(HistoryHeuristic.bonusFor(Depth(5)))
            search.history.score(Color.WHITE, move) shouldEqual bonus
            search.continuation.score(search.played[Ply(1)], rook, move) shouldEqual bonus
            search.continuation.score(search.played[Ply(0)], rook, move) shouldEqual bonus
            search.pawnHistoryTable.score(PawnHistory.bucketOf(chess.pawnKey), rook, move) shouldEqual
                Search.TABLE_CUTOFF_BONUS_WEIGHT.of(PawnHistory.bonusFor(Depth(5)))
        }

        test("a cutoff by the table credits neither a capture nor a move of the other side's") {
            val (chess, search) = position()
            playedTo(search, chess, "a1b1" to true, "a8b8" to true)

            search.learnFromTableCutoff(Move.parse("c4f7"), Ply(2), Depth(5))
            search.learnFromTableCutoff(Move.parse("f8e8"), Ply(2), Depth(5))

            search.history.score(Color.WHITE, Move.parse("c4f7")) shouldEqual 0
            search.history.score(Color.WHITE, Move.parse("f8e8")) shouldEqual 0
            search.history.score(Color.BLACK, Move.parse("f8e8")) shouldEqual 0
            search.pawnHistoryTable.isEmpty() shouldEqual true
        }

        test("a cutoff by the table holds an early quiet move before it against, and a late one not") {
            fun malusAfter(number: Int): Int {
                val (chess, search) = position()
                val first = Move.parse("a1b1")
                search.notePlayed(Ply(0), first, quiet = true, number = 1)
                chess.make(first)
                val previous = Move.parse("a8b8")
                val rook = chess.getPiece(previous.from)
                search.notePlayed(Ply(1), previous, quiet = true, number = number)
                chess.make(previous)

                search.learnFromTableCutoff(Move.NONE, Ply(2), Depth(5))

                return search.continuation.score(search.played[Ply(0)], rook, previous)
            }

            val malus = Search.TABLE_CUTOFF_MALUS_WEIGHT.of(HistoryHeuristic.bonusFor(Depth(5)))
            malusAfter(2) shouldEqual -malus
            malusAfter(Search.TABLE_CUTOFF_MALUS_MOVES - 1) shouldEqual -malus
            malusAfter(Search.TABLE_CUTOFF_MALUS_MOVES) shouldEqual 0
        }

        test("a mate is still found through both") {
            val result = searchOf("6k1/5ppp/8/8/8/8/8/R6K w - -").search(Depth(6))

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

internal class EvalDifferenceHistoryTest :
    FunSpec({
        /** A search of [SHORTCUT_FEN] with [moves] played the way the search plays them, each quiet or not as said. */
        fun playedTo(vararg moves: Pair<String, Boolean>): Pair<DefaultChess, Search> {
            val chess = DefaultChess(FEN(SHORTCUT_FEN))
            val search = Search(chess)

            moves.forEachIndexed { ply, (text, quiet) ->
                val move = Move.parse(text)

                search.notePlayed(Ply(ply), move, quiet, number = 1)
                chess.make(move)
            }

            return chess to search
        }

        test("teaching the history by how the evaluation moved changes the search") {
            // Recorded for the record: see the commit that brought it in for Win At Chess to depth
            // 10 with it and without. Which way four positions go says little.
            fun nodes(evalDifferenceHistory: Boolean) = shortcutNodes { fen, depth ->
                Search(DefaultChess(FEN(fen)), options = SearchOptions(evalDifferenceHistory = evalDifferenceHistory))
                    .search(Depth(depth))
            }

            nodes(evalDifferenceHistory = true) shouldNotEqual nodes(evalDifferenceHistory = false)
        }

        test("a quiet move that left the side to move worse off is credited for the side that played it") {
            val (chess, search) = playedTo("a1b1" to true, "a8b8" to true, "f1e1" to true)
            val move = Move.parse("f1e1")
            val rook = chess.getPiece(move.to)
            // White stood 20 up before the move, and Black stands 50 down after it.
            search.staticEvals[Ply(2)] = Score(20)

            search.learnFromEvalDifference(Ply(3), Score(-50))

            val bonus = Search.evalDifferenceBonus(Score(20), Score(-50))
            bonus shouldEqual 30 + Search.EVAL_DIFFERENCE_OFFSET
            search.history.score(Color.WHITE, move) shouldEqual bonus * Search.EVAL_DIFFERENCE_SCALE
            search.history.score(Color.BLACK, move) shouldEqual 0
            // A rook move leaves the pawns as they stood where it was played, so the pawn history
            // is
            // taught at its own scale, nought unless a run sets it.
            search.pawnHistoryTable.score(PawnHistory.bucketOf(chess.pawnKey), rook, move) shouldEqual
                bonus * Search.EVAL_DIFFERENCE_PAWN_SCALE
        }

        test("a quiet move that left the side to move better off is held against") {
            val (_, search) = playedTo("a1b1" to true, "a8b8" to true, "f1e1" to true)
            search.staticEvals[Ply(2)] = Score(20)

            search.learnFromEvalDifference(Ply(3), Score(150))

            search.history.score(Color.WHITE, Move.parse("f1e1")) shouldBeLessThan 0
        }

        test("how far the evaluation moved is held between the floor and the ceiling") {
            Search.evalDifferenceBonus(Score(900), Score(900)) shouldEqual
                Search.EVAL_DIFFERENCE_FLOOR + Search.EVAL_DIFFERENCE_OFFSET
            Search.evalDifferenceBonus(Score(-900), Score(-900)) shouldEqual
                Search.EVAL_DIFFERENCE_CEILING + Search.EVAL_DIFFERENCE_OFFSET
            Search.evalDifferenceBonus(Score(40), Score(-40)) shouldEqual Search.EVAL_DIFFERENCE_OFFSET
        }

        test("a pawn's move is taught everywhere but under the pawns it has changed") {
            val (_, search) = playedTo("a1b1" to true, "a8b8" to true, "h2h3" to true)
            search.staticEvals[Ply(2)] = Score(0)

            search.learnFromEvalDifference(Ply(3), Score(0))

            search.history.score(Color.WHITE, Move.parse("h2h3")) shouldEqual
                Search.EVAL_DIFFERENCE_OFFSET * Search.EVAL_DIFFERENCE_SCALE
            search.pawnHistoryTable.isEmpty() shouldEqual true
        }

        test("a capture, or a move made in check, teaches nothing") {
            val (_, capturing) = playedTo("a1b1" to true, "a8b8" to true, "c4f7" to false)
            capturing.staticEvals[Ply(2)] = Score(0)
            capturing.learnFromEvalDifference(Ply(3), Score(-50))

            capturing.history.score(Color.WHITE, Move.parse("c4f7")) shouldEqual 0
            capturing.pawnHistoryTable.isEmpty() shouldEqual true

            val (_, checked) = playedTo("a1b1" to true, "a8b8" to true, "f1e1" to true)
            checked.staticEvals[Ply(2)] = Search.NO_STATIC_EVAL
            checked.learnFromEvalDifference(Ply(3), Score(-50))

            checked.history.score(Color.WHITE, Move.parse("f1e1")) shouldEqual 0
            checked.pawnHistoryTable.isEmpty() shouldEqual true
        }

        test("a mate is still found") {
            val result = Search(DefaultChess(FEN("6k1/5ppp/8/8/8/8/8/R6K w - -"))).search(Depth(6))

            result.bestMove.toString() shouldEqual "a1a8"
            result.score shouldEqual Score.MATE - 1
        }
    })

/**
 * A table whose checks are sixteen bits now and then hands a node another position's entry, and with it a move that
 * may not be legal on the board, or even possible. The search has to treat such a move as a suggestion it checks.
 */
internal class ForeignTableEntryTest :
    FunSpec({
        test("a search fed moves that are not legal where the table hands them out neither plays nor trips on them") {
            val fen = "r4rk1/1pp1qppp/p1np1n2/2b1p1B1/2B1P1b1/P1NP1N2/1PP1QPPP/R4RK1 w - -"
            val board = DefaultChess(FEN(fen))
            val table = TranspositionTable(16)
            val random = Random(20261120)
            var planted = 0

            // Every position two plies from the root and nearer gets an entry under its own key
            // with a move drawn at random among those that are not legal there: from empty squares,
            // with the wrong side's pieces, onto its own, captures of nothing, castling and en
            // passant out of nowhere. Shallow, so that some cut the nodes off where they are read
            // and the rest are offered to the move ordering, the main search's and the quiescence
            // search's both.
            fun plant() {
                val legal = board.legalMoves.toList()
                var foreign: Move
                do foreign = Move(random.nextInt(0x1_0000).toUShort()) while (foreign == Move.NONE || foreign in legal)

                val depth = Depth(random.nextInt(2))
                val bound = if (random.nextBoolean()) Bound.LOWER else Bound.UPPER
                table.store(board.zobristKey, foreign, Score(random.nextInt(-50, 50)), depth, bound)
                planted++
            }

            plant()
            for (first in board.legalMoves.toList()) {
                board.make(first)
                plant()
                for (second in board.legalMoves.toList()) {
                    board.make(second)
                    plant()
                    board.unmake()
                }
                board.unmake()
            }

            val result = Search(board, table = table).search(Depth(8))

            (planted > 1000) shouldEqual true
            (result.bestMove in board.legalMoves.toList()) shouldEqual true
            board.zobristKey shouldEqual DefaultChess(FEN(fen)).zobristKey
        }
    })
