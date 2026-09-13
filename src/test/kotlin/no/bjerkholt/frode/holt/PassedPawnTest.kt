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
import no.bjerkholt.frode.holt.piece.passedMask
import no.bjerkholt.frode.holt.piece.pawnAdvance

internal class PassedMaskTest :
    FunSpec({
        test("a pawn is passed when nothing stands ahead of it on its file or either file beside it") {
            // d5 for white: the mask is c, d and e from rank six upwards, and nothing below.
            val mask = Square.d5.passedMask(white = true)

            listOf(Square.d6, Square.d7, Square.c6, Square.e6, Square.c8, Square.e8).forEach {
                (mask contains it) shouldEqual true
            }

            // Its own square, anything behind it, and the files two away are no business of its.
            listOf(Square.d5, Square.d4, Square.c5, Square.e4, Square.b6, Square.f6).forEach {
                (mask contains it) shouldEqual false
            }
        }

        test("black's mask looks the other way") {
            val mask = Square.d4.passedMask(white = false)

            listOf(Square.d3, Square.c3, Square.e1).forEach { (mask contains it) shouldEqual true }
            listOf(Square.d4, Square.d5, Square.c5, Square.b3).forEach { (mask contains it) shouldEqual false }
        }

        test("a pawn on the edge has only two files to keep clear") {
            Square.a4.passedMask(white = true).countOneBits() shouldEqual 2 * 4
            Square.h4.passedMask(white = true).countOneBits() shouldEqual 2 * 4
            Square.d4.passedMask(white = true).countOneBits() shouldEqual 3 * 4
        }

        test("advancement is counted from the pawn's own side, and from one rather than from nothing") {
            // A pawn that has not moved is still passed if nothing stands ahead of it, so the
            // count starts at one: at nought the term would pay nothing for it until it stepped.
            Square.a2.pawnAdvance(white = true) shouldEqual 1
            Square.a7.pawnAdvance(white = true) shouldEqual 6
            Square.a7.pawnAdvance(white = false) shouldEqual 1
            Square.a2.pawnAdvance(white = false) shouldEqual 6
        }
    })

internal class PawnKeyTest :
    FunSpec({
        fun board(fen: String): DefaultChess = DefaultChess().apply { load(FEN(fen)) }

        test("the key is the pawns and nothing else") {
            // The same pawns with the pieces moved about. A key that noticed the pieces would make
            // the table useless, since it is only worth having because pawns stay put.
            val one = board("r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQkq -")
            val two = board("4k3/pppppppp/8/1n6/6N1/8/PPPPPPPP/4K3 w - -")

            one.pawnKey shouldEqual two.pawnKey
        }

        test("moving a pawn changes it and moving a piece does not") {
            val position = board("4k3/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQ -")
            val before = position.pawnKey

            position.make(position.moveFor("a1b1"))
            position.pawnKey shouldEqual before

            position.make(position.moveFor("e8d8"))
            position.pawnKey shouldEqual before

            position.make(position.moveFor("e2e4"))
            (position.pawnKey == before) shouldEqual false
        }

        test("the key comes back when the moves are taken back") {
            // It is carried along by exclusive or, which undoes itself, so a search needs to
            // remember nothing. A key that did not come back would poison every structure after it.
            val position = board("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq -")
            val before = position.pawnKey

            fun walk(depth: Int) {
                if (depth == 0) return

                position.legalMoves
                    .map { it }
                    .forEach { move ->
                        position.make(move)
                        walk(depth - 1)
                        position.unmake()
                    }
            }

            walk(3)

            position.pawnKey shouldEqual before
        }

        test("two different pawn structures do not share a key") {
            val one = board("4k3/pppppppp/8/8/8/8/PPPPPPPP/4K3 w - -")
            val two = board("4k3/pppppppp/8/8/4P3/8/PPPP1PPP/4K3 w - -")

            (one.pawnKey == two.pawnKey) shouldEqual false
        }
    })

internal class PassedPawnEvaluationTest :
    FunSpec({
        /**
         * What the passed pawn term alone makes of a position, from white's point of view.
         *
         * Taken as the difference between an evaluator that plays the term and one whose weights for it are nothing,
         * which is how the term is switched off. Middlegame and endgame are set together so the phase blend drops out.
         */
        fun passed(fen: String, advance: Int = 0, ownKing: Int = 0, enemyKing: Int = 0): Int {
            val position = DefaultChess().apply { load(FEN(fen)) }

            // Both sides of the comparison say what they mean about all four weights. Leaving the
            // silent one to [Weights] would have it carrying whatever the last fit happened to
            // settle on, which is what these tests exist to be independent of.
            fun evaluator(advance: Int, ownKing: Int, enemyKing: Int): DefaultEvaluator {
                val weights = Weights()
                weights[Weights.PASSED_MIDDLEGAME] = advance
                weights[Weights.PASSED_ENDGAME] = advance
                weights[Weights.PASSED_OWN_KING] = ownKing
                weights[Weights.PASSED_ENEMY_KING] = enemyKing

                return DefaultEvaluator(position, position.whiteSide, position.blackSide, weights)
            }

            return evaluator(advance, ownKing, enemyKing).evaluate() - evaluator(0, 0, 0).evaluate()
        }

        test("a term whose weights are nothing is worth nothing") {
            passed("4k3/8/8/8/8/4P3/8/4K3 w - -") shouldEqual 0
        }

        test("a pawn with nothing in front of it is passed and one with a pawn in front is not") {
            val free = passed("4k3/8/8/8/8/4P3/8/4K3 w - -", advance = 4)
            val blocked = passed("4k3/8/8/4p3/8/4P3/8/4K3 w - -", advance = 4)

            free shouldBeGreaterThan 0
            blocked shouldEqual 0
        }

        test("a pawn on the file beside it stops it just as well") {
            // Nothing on the e file either way. In the second an enemy pawn on d5 covers the
            // squares the e pawn has to walk past.
            val free = passed("4k3/8/8/8/8/4P3/8/4K3 w - -", advance = 4)
            val watched = passed("4k3/8/8/3p4/8/4P3/8/4K3 w - -", advance = 4)

            free shouldBeGreaterThan 0
            watched shouldEqual 0
        }

        test("an enemy pawn behind it does not stop it") {
            // White's e5 is passed: the black pawn on d4 is beside it but behind it, and a pawn
            // cannot go backwards to get in its way. The other two pawns, white d3 against black
            // d4, block each other and are neither of them passed, which leaves e5 alone on the
            // board and the score unambiguously white's.
            val position = passed("4k3/8/8/4P3/3p4/3P4/8/4K3 w - -", advance = 4)

            position shouldBeGreaterThan 0
        }

        test("a passer is worth more the further it has come") {
            val near = passed("4k3/8/8/8/8/4P3/8/4K3 w - -", advance = 4)
            val far = passed("4k3/4P3/8/8/8/8/8/4K3 w - -", advance = 4)

            far shouldBeGreaterThan near
        }

        test("the two colours are worth the same and cancel") {
            // The same structure mirrored. Neither side is ahead, so the term says nothing.
            passed("4k3/4p3/8/8/8/8/4P3/4K3 w - -", advance = 4) shouldEqual 0
        }

        test("a king in front of the enemy passer is worth having there") {
            // The same white passer either way. In the first black's king is beside it; in the
            // second it is in the far corner and cannot come back in time.
            val stopped = passed("8/8/4k3/4P3/8/8/8/4K3 w - -", advance = 0, enemyKing = 4)
            val racing = passed("7k/8/8/4P3/8/8/8/4K3 w - -", advance = 0, enemyKing = 4)

            racing shouldBeGreaterThan stopped
        }

        test("a king shepherding its own passer is worth having there") {
            val escorted = passed("8/8/8/4P3/4K3/8/8/7k w - -", advance = 0, ownKing = 4)
            val abandoned = passed("8/8/8/4P3/8/8/8/K6k w - -", advance = 0, ownKing = 4)

            escorted shouldBeGreaterThan abandoned
        }

        test("the table answers the same as working it out afresh") {
            // The second evaluator has never seen the position and so must compute it; the first
            // has and reads it back. A table that remembered the wrong thing would show up here.
            val position = DefaultChess().apply { load(FEN("8/2p2pp1/1p6/p3P3/P1P5/8/5PPP/4K2k w - -")) }

            val weights = Weights()
            weights[Weights.PASSED_MIDDLEGAME] = 6
            weights[Weights.PASSED_ENDGAME] = 6

            val evaluator = DefaultEvaluator(position, position.whiteSide, position.blackSide, weights)
            val first = evaluator.evaluate()

            repeat(3) { evaluator.evaluate() shouldEqual first }

            DefaultEvaluator(position, position.whiteSide, position.blackSide, weights).evaluate() shouldEqual first
        }
    })

internal class PawnStructureTest :
    FunSpec({
        /**
         * What one pawn structure term alone makes of a position, from white's point of view.
         *
         * Every weight is named on both sides of the comparison, so that what is measured is the term asked about and
         * not whatever the last fit left in [Weights]. Middlegame and endgame are set together to take the phase blend
         * out of it.
         */
        fun term(fen: String, index: Int, endgameIndex: Int, value: Int): Int {
            val position = DefaultChess().apply { load(FEN(fen)) }

            fun evaluator(set: Int): DefaultEvaluator {
                val weights = Weights()

                listOf(
                        Weights.PASSED_MIDDLEGAME,
                        Weights.PASSED_ENDGAME,
                        Weights.PASSED_OWN_KING,
                        Weights.PASSED_ENEMY_KING,
                        Weights.ISOLATED_MIDDLEGAME,
                        Weights.ISOLATED_ENDGAME,
                        Weights.DOUBLED_MIDDLEGAME,
                        Weights.DOUBLED_ENDGAME,
                        Weights.BACKWARD_MIDDLEGAME,
                        Weights.BACKWARD_ENDGAME,
                        Weights.CONNECTED_MIDDLEGAME,
                        Weights.CONNECTED_ENDGAME,
                    )
                    .forEach { weights[it] = 0 }

                weights[index] = set
                weights[endgameIndex] = set

                return DefaultEvaluator(position, position.whiteSide, position.blackSide, weights)
            }

            return evaluator(value).evaluate() - evaluator(0).evaluate()
        }

        fun isolated(fen: String) = term(fen, Weights.ISOLATED_MIDDLEGAME, Weights.ISOLATED_ENDGAME, 20)

        fun doubled(fen: String) = term(fen, Weights.DOUBLED_MIDDLEGAME, Weights.DOUBLED_ENDGAME, 20)

        fun backward(fen: String) = term(fen, Weights.BACKWARD_MIDDLEGAME, Weights.BACKWARD_ENDGAME, 20)

        fun connected(fen: String) = term(fen, Weights.CONNECTED_MIDDLEGAME, Weights.CONNECTED_ENDGAME, 10)

        test("a pawn with no friend on either neighbouring file is isolated") {
            // One white pawn against one black pawn, both alone, so the two penalties cancel.
            isolated("4k3/3p4/8/8/8/8/3P4/4K3 w - -") shouldEqual 0

            // Now white's has a neighbour and black's does not, so only black is paid for.
            isolated("4k3/3p4/8/8/8/8/2PP4/4K3 w - -") shouldBeGreaterThan 0
        }

        test("a neighbour counts wherever it stands on its file") {
            // The friend is far up the board and still keeps the pawn from being isolated: what
            // matters is that a pawn of its own could one day come across, not where it is now.
            isolated("4k3/2P5/8/8/8/8/3P4/4K3 w - -") shouldEqual isolated("4k3/8/8/8/8/8/2PP4/4K3 w - -")
        }

        test("two pawns on one file are doubled and are paid for once") {
            val single = doubled("4k3/8/8/8/8/8/3P4/4K3 w - -")
            val pair = doubled("4k3/8/8/8/3P4/8/3P4/4K3 w - -")
            val triple = doubled("4k3/8/8/3P4/3P4/8/3P4/4K3 w - -")

            single shouldEqual 0
            pair shouldBeLessThan single
            triple shouldBeLessThan pair
        }

        test("a pawn defended by one of its own is connected, and so is one standing level with it") {
            val alone = connected("4k3/8/8/8/8/8/3P4/4K3 w - -")
            val abreast = connected("4k3/8/8/8/8/8/2PP4/4K3 w - -")
            val defended = connected("4k3/8/8/8/8/3P4/2P5/4K3 w - -")

            abreast shouldBeGreaterThan alone
            defended shouldBeGreaterThan alone
        }

        test("a pawn that cannot advance and cannot be helped is backward") {
            // White's b2 is stuck: the square it wants, b3, is covered by black's pawn on c4, and
            // white has nothing on the a or c file level with it or behind it that could ever come
            // and defend b3. Black's c4 is not stuck in turn, because d5 defends it, which is what
            // keeps this position saying something about white alone.
            val stuck = backward("4k3/8/8/3p4/2p5/8/1P6/4K3 w - -")

            stuck shouldBeLessThan 0
        }

        test("a pawn with a friend behind it to defend the square is not backward") {
            // The same position with a white pawn added on a2. It can step to a3 and defend b4,
            // and that possibility is enough: the support mask asks whether a friend could ever
            // arrive, not whether one has.
            val helped = backward("4k3/8/8/3p4/2p5/8/PP6/4K3 w - -")
            val stuck = backward("4k3/8/8/3p4/2p5/8/1P6/4K3 w - -")

            helped shouldBeGreaterThan stuck
        }

        test("the terms are worth the same to both colours") {
            // A structure and its mirror. Anything that counted a rank from the wrong end, or
            // looked ahead for one colour and behind for the other, shows up here.
            listOf(
                    "4k3/1p1p2p1/8/8/8/8/1P1P2P1/4K3 w - -",
                    "4k3/3p4/2p5/8/8/5P2/4P3/4K3 w - -",
                    "4k3/pp4pp/8/3p4/3P4/8/PP4PP/4K3 w - -",
                )
                .forEach { fen ->
                    isolated(fen) shouldEqual 0
                    doubled(fen) shouldEqual 0
                    backward(fen) shouldEqual 0
                    connected(fen) shouldEqual 0
                }
        }
    })
