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
import io.kotest.matchers.equals.shouldEqual

internal class PawnFilesTest :
    FunSpec({
        fun files(fen: String): Int {
            val position = DefaultChess().apply { load(FEN(fen)) }

            return PawnTable.filesOf(position.whiteSide.pawns)
        }

        test("no pawns occupy no files") { files("4k3/8/8/8/8/8/8/4K3 w - -") shouldEqual 0b00000000 }

        test("a pawn on the a file sets the lowest bit") { files("4k3/8/8/8/8/8/P7/4K3 w - -") shouldEqual 0b00000001 }

        test("a pawn on the h file sets the highest bit") {
            files("4k3/8/8/8/8/8/7P/4K3 w - -") shouldEqual 0b10000000
        }

        test("a full rank folds down to the whole byte") {
            files("4k3/8/8/8/8/8/PPPPPPPP/4K3 w - -") shouldEqual 0b11111111
        }

        test("two pawns on one file set one bit, since what is counted is whether and not how many") {
            // a2 and a4, which is what a fold rather than a count is for.
            files("4k3/8/8/8/P7/8/P7/4K3 w - -") shouldEqual 0b00000001
        }

        test("pawns anywhere on a file set its bit, whatever rank they stand on") {
            // b7 and g3, which the fold has to bring down seven ranks and two.
            files("4k3/1P6/8/8/8/6P1/8/4K3 w - -") shouldEqual 0b01000010
        }
    })

internal class RookFileTest :
    FunSpec({
        /**
         * What the rook file term alone makes of a position, from white's point of view.
         *
         * The difference between an evaluator playing the term and one whose weights for it are nothing, which is how
         * a term is switched off. Middlegame and endgame are given the same number so the phase blend drops out and
         * the answer is the number itself.
         */
        fun rookFiles(fen: String, open: Int, semiOpen: Int): Int {
            val position = DefaultChess().apply { load(FEN(fen)) }

            // Both sides of the comparison state all four weights. Leaving the silent one to
            // [Weights] would have it carrying whatever the last fit settled on, which is what
            // these tests exist to be independent of.
            fun evaluator(open: Int, semiOpen: Int): DefaultEvaluator {
                val weights = Weights()
                weights[Weights.ROOK_OPEN_MIDDLEGAME] = open
                weights[Weights.ROOK_OPEN_ENDGAME] = open
                weights[Weights.ROOK_SEMI_OPEN_MIDDLEGAME] = semiOpen
                weights[Weights.ROOK_SEMI_OPEN_ENDGAME] = semiOpen

                return DefaultEvaluator(position, position.whiteSide, position.blackSide, weights)
            }

            return evaluator(open, semiOpen).evaluate() - evaluator(0, 0).evaluate()
        }

        test("a term whose weights are nothing is worth nothing") {
            rookFiles("4k3/8/8/8/8/8/8/R3K3 w - -", open = 0, semiOpen = 0) shouldEqual 0
        }

        test("a rook on a file with no pawn on it at all is paid the open rate") {
            rookFiles("4k3/8/8/8/8/8/8/R3K3 w - -", open = 30, semiOpen = 7) shouldEqual 30
        }

        test("a rook behind its own pawn is paid nothing, which is the point of the term") {
            rookFiles("4k3/8/8/8/8/8/P7/R3K3 w - -", open = 30, semiOpen = 7) shouldEqual 0
        }

        test("a rook facing an enemy pawn and none of its own is paid the semi-open rate") {
            rookFiles("4k3/p7/8/8/8/8/8/R3K3 w - -", open = 30, semiOpen = 7) shouldEqual 7
        }

        test("its own pawn shuts the file whether or not the enemy has one there too") {
            // Both colours on the a file: not open, and not semi-open either, since what makes a
            // file semi-open is the absence of its own rather than the presence of the other's.
            rookFiles("4k3/p7/8/8/8/8/P7/R3K3 w - -", open = 30, semiOpen = 7) shouldEqual 0
        }

        test("two rooks doubled on one open file are paid twice, being worth more than one rook there") {
            rookFiles("4k3/8/8/8/8/8/8/RR2K3 w - -", open = 30, semiOpen = 7) shouldEqual 60
        }

        test("two rooks on two open files are paid the same as two doubled on one") {
            rookFiles("4k3/8/8/8/8/8/8/R3K2R w - -", open = 30, semiOpen = 7) shouldEqual 60
        }

        test("an enemy rook on an open file is taken away rather than added") {
            rookFiles("r3k3/8/8/8/8/8/8/4K3 w - -", open = 30, semiOpen = 7) shouldEqual -30
        }

        test("one pawn can shut a file for its own rook and leave it open for the other's") {
            // White's pawn on a2 shuts the a file for white's rook and leaves it semi-open for
            // black's, so the term reads minus the semi-open rate and nothing else.
            rookFiles("r3k3/8/8/8/8/8/P7/R3K3 w - -", open = 30, semiOpen = 7) shouldEqual -7
        }

        test("rooks facing each other on a file neither side has a pawn on cancel out") {
            rookFiles("r3k3/8/8/8/8/8/8/R3K3 w - -", open = 30, semiOpen = 7) shouldEqual 0
        }
    })

internal class BishopPairTest :
    FunSpec({
        /** What the bishop pair term alone makes of a position, from white's point of view. See [RookFileTest]. */
        fun bishopPair(fen: String, worth: Int): Int {
            val position = DefaultChess().apply { load(FEN(fen)) }

            fun evaluator(worth: Int): DefaultEvaluator {
                val weights = Weights()
                weights[Weights.BISHOP_PAIR_MIDDLEGAME] = worth
                weights[Weights.BISHOP_PAIR_ENDGAME] = worth

                return DefaultEvaluator(position, position.whiteSide, position.blackSide, weights)
            }

            return evaluator(worth).evaluate() - evaluator(0).evaluate()
        }

        test("a term whose weights are nothing is worth nothing") {
            bishopPair("4k3/8/8/8/8/8/8/2B1KB2 w - -", worth = 0) shouldEqual 0
        }

        test("two bishops on opposite coloured squares are a pair") {
            // c1 and f1, which are not the same colour as each other.
            bishopPair("4k3/8/8/8/8/8/8/2B1KB2 w - -", worth = 40) shouldEqual 40
        }

        test("two bishops on the same coloured squares are not a pair") {
            // c1 and g1, both of them the colour a1 is. They cover one colour between them and are
            // worth no more than one bishop and a spare, which is what asking by square colour
            // rather than by counting to two is for.
            bishopPair("4k3/8/8/8/8/8/8/2B1K1B1 w - -", worth = 40) shouldEqual 0
        }

        test("one bishop is not a pair") { bishopPair("4k3/8/8/8/8/8/8/2B1K3 w - -", worth = 40) shouldEqual 0 }

        test("three bishops are a pair once rather than twice") {
            // c1, f1 and g1. Both colours are covered, which is the whole of what the term asks,
            // and the third bishop adds nothing to the answer.
            bishopPair("4k3/8/8/8/8/8/8/2B1KBB1 w - -", worth = 40) shouldEqual 40
        }

        test("the enemy pair is taken away rather than added") {
            bishopPair("2b1kb2/8/8/8/8/8/8/4K3 w - -", worth = 40) shouldEqual -40
        }

        test("a pair each cancels out") { bishopPair("2b1kb2/8/8/8/8/8/8/2B1KB2 w - -", worth = 40) shouldEqual 0 }
    })
