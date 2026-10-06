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

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.equals.shouldEqual

internal class DefaultEvaluatorTest :
    FunSpec({
        /** A board loaded from [fen], for an evaluator to be built around. */
        fun board(fen: String): DefaultPosition = DefaultPosition().apply { load(FEN(fen)) }

        /**
         * An evaluator for whoever is to move on [board], reading the evaluation that was written down.
         *
         * An evaluator is built for a colour and answers for that colour, so a test wanting the same number the search
         * sees has to ask the one whose turn it is. [Evaluators.WRITTEN] is named rather than left to the default,
         * since the default is the network now and these are tests of the written terms.
         */
        fun mover(board: DefaultPosition, evaluators: Evaluators = Evaluators.WRITTEN): StaticEvaluator =
            if (board.isWhiteToMove()) evaluators.of(board, board.whiteSide, board.blackSide)
            else evaluators.of(board, board.blackSide, board.whiteSide)

        fun evaluate(fen: String): Int = board(fen).let { mover(it).evaluate().cp }

        fun pesto(fen: String): Int = board(fen).let { mover(it, Evaluators.PESTO).evaluate().cp }

        /**
         * What the added terms are worth on their own.
         *
         * Both evaluators read the same tables and blend them the same way, so the difference between them is mobility
         * and king safety and nothing else. Comparing that rather than the whole score is what keeps a test of these
         * terms from being answered by the material on the board.
         */
        fun added(fen: String): Int {
            val position = board(fen)

            return mover(position).evaluate() - mover(position, Evaluators.PESTO).evaluate()
        }

        /** The same position with the colours swapped and the board turned round, which must score the same. */
        fun mirror(fen: String): String {
            val parts = fen.split(" ")
            val board =
                parts[0].split("/").reversed().joinToString("/") { rank ->
                    rank.map { if (it.isUpperCase()) it.lowercaseChar() else it.uppercaseChar() }.joinToString("")
                }

            return (listOf(board, if (parts[1] == "w") "b" else "w") + parts.drop(2)).joinToString(" ")
        }

        test("the opening position is even") {
            evaluate("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -") shouldEqual 0
        }

        test("a position and its mirror are worth the same to whoever is to move") {
            listOf(
                    "r1bqk1r1/1p1p1n2/p1n2pN1/2p1b2Q/2P1Pp2/1PN5/PB4PP/R4RK1 w q -",
                    "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -",
                    "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -",
                    "4k3/8/8/3q4/4B3/8/4P3/4K3 w - -",
                )
                .forEach { fen -> evaluate(fen) shouldEqual evaluate(mirror(fen)) }
        }

        test("the same board is worth the opposite to the other side") {
            val board = "rnbq1rk1/pppp1ppp/5n2/2b1p3/2B1P3/5N2/PPPP1PPP/RNBQ1RK1"

            evaluate("$board w - -") shouldEqual -evaluate("$board b - -")
        }

        test("a knight with somewhere to go beats one with nowhere") {
            // Boxed into the corner behind its own pieces it has one square; in the open middle it
            // has eight.
            val boxed = added("4k3/8/8/8/8/8/PPP5/NK6 w - -")
            val free = added("4k3/8/8/4N3/8/8/PPP5/1K6 w - -")

            free shouldBeGreaterThan boxed
        }

        test("a rook on an open file beats one shut in behind its own pawns") {
            // The file that opens is the a file, away from the king on e1. Opening one beside the
            // king would be asking two questions at once: the rook gains a file and the king loses
            // a pawn from beside it, and once king safety is weighed at all the second answer can
            // drown the first. This position asks only about the rook.
            val shut = added("4k3/8/8/8/8/8/PPPPPPPP/R3K3 w - -")
            val open = added("4k3/8/8/8/8/8/1PPPPPPP/R3K3 w - -")

            open shouldBeGreaterThan shut
        }

        test("a square an enemy pawn covers is not somewhere to go") {
            // The knight on d4 reaches eight empty squares either way. In the second the pawns on
            // b7, d7 and f7 cover two of them, c6 and e6, which stop being squares it can use.
            val open = added("4k3/8/8/8/3N4/8/8/4K3 w - -")
            val covered = added("4k3/1p1p1p2/8/8/3N4/8/8/4K3 w - -")

            covered shouldBeLessThan open
        }

        test("a king that has kept its pawns beats one that has lost them") {
            // The same pieces and the same pawns on both sides. Black's three have simply stepped
            // off the squares beside its king, which is the only thing between the two positions.
            val sheltered = added("r2q1rk1/ppp2ppp/8/8/8/8/PPP2PPP/R2Q1RK1 w - -")
            val stripped = added("r2q1rk1/ppp5/5ppp/8/8/8/PPP2PPP/R2Q1RK1 w - -")

            stripped shouldBeGreaterThan sheltered
        }

        test("two pieces aimed at a king are an attack where one is a coincidence") {
            // The same black queen and rook either way, on squares with the same number of moves.
            // In the first the rook joins the queen in looking at the white king, in the second it
            // is doing something else.
            val attacked = added("6k1/ppp2ppp/8/8/8/5rq1/PPP2PPP/R2Q2K1 w - -")
            val alone = added("6k1/ppp2ppp/8/8/8/1r4q1/PPP2PPP/R2Q2K1 w - -")

            attacked shouldBeLessThan alone
        }

        test("what the tables already knew is still there") {
            // Every position PeSTO could order, this one orders the same way. The new terms break
            // ties, they do not overturn material.
            val positions =
                listOf(
                    "4k3/8/8/8/8/8/4P3/4K3 w - -" to "4k3/8/8/8/8/8/8/4K3 w - -",
                    "4k3/8/8/8/8/8/4Q3/4K3 w - -" to "4k3/8/8/8/8/8/4R3/4K3 w - -",
                    "4k3/8/8/8/8/8/4R3/4K3 w - -" to "4k3/8/8/8/8/8/4N3/4K3 w - -",
                )

            positions.forEach { (better, worse) ->
                evaluate(better) shouldBeGreaterThan evaluate(worse)
                pesto(better) shouldBeGreaterThan pesto(worse)
            }
        }

        test("the score stays in the range a search expects of it") {
            // Anything reaching a mate score would be read as a forced mate that was never proved.
            listOf(
                    "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -",
                    "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -",
                    "QQQQQQQQ/QQQQQQQQ/8/8/8/8/8/K6k w - -",
                    "qqqqqqqq/qqqqqqqq/8/8/8/8/8/K6k b - -",
                )
                .forEach { fen -> evaluate(fen).let { Score(it).isMate shouldEqual false } }
        }
    })

internal class KingDistanceTest :
    FunSpec({
        test("distance is counted in king moves, so a diagonal is one and not two") {
            Square.e4.distanceTo(Square.e4) shouldEqual 0
            Square.e4.distanceTo(Square.e5) shouldEqual 1
            Square.e4.distanceTo(Square.f5) shouldEqual 1
            Square.e4.distanceTo(Square.g6) shouldEqual 2
            Square.a1.distanceTo(Square.h8) shouldEqual 7
            Square.a1.distanceTo(Square.h1) shouldEqual 7
        }

        test("distance does not care which way round it is asked") {
            listOf(Square.a1 to Square.d7, Square.h4 to Square.b2, Square.e4 to Square.e4).forEach { (from, to) ->
                from.distanceTo(to) shouldEqual to.distanceTo(from)
            }
        }
    })

internal class KingActivityTest :
    FunSpec({
        /**
         * What the king activity term alone makes of a position.
         *
         * Taken as the difference between an evaluator that has the term and one that does not, so that the tables,
         * the mobility of everything else and the material are all subtracted away and only the term is left. The
         * middlegame and endgame weights are set together, which takes the phase blend out of it too: a term worth the
         * same in both is worth that whatever the blend.
         *
         * The weights are handed in rather than taken from [Weights.DEFAULT], so that these say what the term does and
         * not what the fit happened to set it to. A fit that sends a weight to nothing should turn the term off in the
         * engine, not turn these tests green.
         */
        fun activity(fen: String, freedom: Int = 0, nearness: Int = 0): Int {
            val position = DefaultPosition()
            position.load(FEN(fen))

            val weights = Weights()
            weights[Weights.KING_MIDDLEGAME] = freedom
            weights[Weights.KING_ENDGAME] = freedom
            weights[Weights.KING_TROPISM_MIDDLEGAME] = nearness
            weights[Weights.KING_TROPISM_ENDGAME] = nearness

            val own = position.whiteSide
            val enemy = position.blackSide

            return DefaultEvaluator(position, own, enemy, weights).evaluate() -
                DefaultEvaluator(position, own, enemy, weights, kingActivity = false).evaluate()
        }

        test("a term whose weights are nothing is worth nothing") {
            // What lets the term be added and left switched off until the fit has something to say
            // about it.
            listOf("8/8/4k3/8/8/3PPP2/8/4K3 w - -", "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -")
                .forEach { activity(it) shouldEqual 0 }
        }

        test("a king standing among the pawns beats one that has stayed at home") {
            // The same men either way, black's king out of the way on h8 in both. White's king has
            // walked to e4, a move from every pawn on the board, instead of sitting on e1 where it
            // is four from some of them.
            val walked = activity("7k/8/3ppp2/8/4K3/3PPP2/8/8 w - -", nearness = 1)
            val athome = activity("7k/8/3ppp2/8/8/3PPP2/8/4K3 w - -", nearness = 1)

            walked shouldBeGreaterThan athome
        }

        test("nearness counts the enemy pawns too, since attacking them is also being where the game is") {
            // Only black pawns on the board, so nothing here is about defending anything. The king
            // that has walked towards them still scores better than the one that has not.
            val towards = activity("7k/8/3ppp2/8/4K3/8/8/8 w - -", nearness = 1)
            val away = activity("7k/8/3ppp2/8/8/8/8/4K3 w - -", nearness = 1)

            towards shouldBeGreaterThan away
        }

        test("a king with somewhere to go beats one boxed in by its own men") {
            // The kings stand on the same square and the board holds the same pieces. In the first
            // they are packed around the king; in the second they are not.
            val boxed = activity("4k3/8/8/8/8/8/3RRR2/3RKR2 w - -", freedom = 1)
            val free = activity("4k3/8/8/8/3RRR2/3R1R2/8/4K3 w - -", freedom = 1)

            free shouldBeGreaterThan boxed
        }

        test("the term keeps the two colours worth the same") {
            // The whole evaluation is built to score a position and its mirror alike. A term that
            // measured one king and not the other, or counted a rank from the wrong end, would
            // show up here and nowhere else.
            fun mirrored(fen: String): String {
                val parts = fen.split(" ")
                val board =
                    parts[0].split("/").reversed().joinToString("/") { rank ->
                        rank.map { if (it.isUpperCase()) it.lowercaseChar() else it.uppercaseChar() }.joinToString("")
                    }

                return (listOf(board, if (parts[1] == "w") "b" else "w") + parts.drop(2)).joinToString(" ")
            }

            listOf("8/5ppp/8/4k3/3K4/8/PPP5/8 w - -", "8/2p2p2/3k4/8/8/4K3/2P2P2/8 b - -").forEach { fen ->
                activity(fen, freedom = 3, nearness = 2) shouldEqual activity(mirrored(fen), freedom = 3, nearness = 2)
            }
        }
    })

/** The switches and weights that turn the written terms off, and the blend and the caps they are added up under. */
internal class EvaluatorSwitchTest :
    FunSpec({
        fun board(fen: String): DefaultPosition = DefaultPosition().apply { load(FEN(fen)) }

        fun nothing(): Weights = Weights(IntArray(Weights().size))

        fun pesto(board: DefaultPosition): Int = PestoEvaluator(board, board.ownSide, board.enemySide).evaluate().cp

        test("with every term switched off and every weight at nothing, the written evaluation is the tables alone") {
            listOf(
                    "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -",
                    "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R b KQkq -",
                    "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - -",
                    "4k3/8/8/3q4/4B3/8/4P3/4K3 b - -",
                )
                .forEach { fen ->
                    val board = board(fen)
                    val bare =
                        DefaultEvaluator(
                            board,
                            board.ownSide,
                            board.enemySide,
                            nothing(),
                            mobility = false,
                            kingSafety = false,
                            kingActivity = false,
                        )

                    bare.evaluate().cp shouldEqual pesto(board)
                }
        }

        test("a term is worth the usual count less, so a piece with its usual moves is worth nothing") {
            // A knight on a1 has two squares, b3 and c2, whatever else is on an empty board.
            val board = board("7k/8/8/8/8/8/8/N6K w - -")

            fun mobility(usual: Int): Int {
                val weights = nothing()
                weights[Weights.KNIGHT_MOVES] = usual
                weights[Weights.KNIGHT_MIDDLEGAME] = 24
                weights[Weights.KNIGHT_ENDGAME] = 24

                return DefaultEvaluator(
                        board,
                        board.ownSide,
                        board.enemySide,
                        weights,
                        kingSafety = false,
                        kingActivity = false,
                    )
                    .evaluate()
                    .cp - pesto(board)
            }

            mobility(usual = 2) shouldEqual 0
            mobility(usual = 1) shouldEqual 24
            mobility(usual = 4) shouldEqual -48
        }

        test("a middlegame weight is blended in by the phase, all of it with the pieces on and none with them gone") {
            // A knight on d4 with eight squares, worth twenty four a square in the middlegame and
            // nothing in the endgame: what comes through is the phase in twenty fourths.
            fun blended(fen: String): Int {
                val board = board(fen)
                val weights = nothing()
                weights[Weights.KNIGHT_MIDDLEGAME] = 24

                return DefaultEvaluator(
                        board,
                        board.ownSide,
                        board.enemySide,
                        weights,
                        kingSafety = false,
                        kingActivity = false,
                    )
                    .evaluate()
                    .cp - pesto(board)
            }

            // A knight alone is one twenty fourth of the phase; a queen each side adds eight more.
            blended("7k/8/8/8/3N4/8/8/7K w - -") shouldEqual 8 * 1
            blended("q6k/8/8/8/3N4/8/8/Q6K w - -") shouldEqual 8 * 9
            // Every piece of the opening and more: the phase is held at its full twenty four.
            blended("rnbqkbnr/pppppppp/8/8/3N4/8/PPPPPPPP/RNBQKBNR w KQkq -").let { it % 8 shouldEqual 0 }
        }

        test("the king's danger needs the attackers the weights ask for, and is capped where they say") {
            // The queen on d5 and the rook on g1 both reach the squares round the black king, and
            // nothing of black's reaches the white king.
            val board = board("6k1/8/8/3Q4/8/8/8/6RK w - -")

            fun danger(needed: Int, cap: Int): Int {
                val weights = nothing()
                weights[Weights.QUEEN_ATTACK] = 10
                weights[Weights.ROOK_ATTACK] = 10
                weights[Weights.ATTACKERS_NEEDED] = needed
                weights[Weights.DANGER_SCALE] = 1
                weights[Weights.MAX_DANGER] = cap

                return DefaultEvaluator(
                        board,
                        board.ownSide,
                        board.enemySide,
                        weights,
                        mobility = false,
                        kingActivity = false,
                    )
                    .evaluate()
                    .cp - pesto(board)
            }

            // The phase is a queen and a rook, six of twenty four, so a middlegame term comes
            // through at a quarter.
            danger(needed = 3, cap = 2400) shouldEqual 0
            danger(needed = 2, cap = 2400) shouldEqual 2400 * 6 / 24
            danger(needed = 2, cap = 24) shouldEqual 24 * 6 / 24
            danger(needed = 1, cap = 24) shouldEqual 24 * 6 / 24
        }

        test("the pawns missing from beside the king are paid for whether or not anything is aimed there") {
            fun shelter(fen: String): Int {
                val board = board(fen)
                val weights = nothing()
                weights[Weights.SHELTER_PAWNS] = 3
                weights[Weights.SHELTER_PENALTY] = 24
                weights[Weights.ATTACKERS_NEEDED] = 9
                weights[Weights.DANGER_SCALE] = 1

                return DefaultEvaluator(
                        board,
                        board.ownSide,
                        board.enemySide,
                        weights,
                        mobility = false,
                        kingActivity = false,
                    )
                    .evaluate()
                    .cp - pesto(board)
            }

            // Kings and pawns only, so the whole of a middlegame term is blended away: the term is
            // read through a pair of rooks instead, four of twenty four.
            shelter("6k1/5ppp/8/8/8/8/5PPP/R5KR w - -") shouldEqual 0
            // White has lost one of its three, black none: a penalty of twenty four to white.
            shelter("6k1/5ppp/8/8/8/8/6PP/R5KR w - -") shouldEqual -24 * 4 / 24
            // Both have lost all three: the two cancel.
            shelter("6k1/8/8/8/8/8/8/R5KR w - -") shouldEqual 0
        }
    })
