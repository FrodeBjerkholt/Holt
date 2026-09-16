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

/** Every weight [DefaultEvaluator.threatened] reads, so that a test can say exactly which of them it is playing. */
private val THREAT_WEIGHTS =
    intArrayOf(
        Weights.THREAT_PAWN_MIDDLEGAME,
        Weights.THREAT_PAWN_ENDGAME,
        Weights.THREAT_MINOR_MIDDLEGAME,
        Weights.THREAT_MINOR_ENDGAME,
        Weights.THREAT_ROOK_MIDDLEGAME,
        Weights.THREAT_ROOK_ENDGAME,
        Weights.HANGING_MIDDLEGAME,
        Weights.HANGING_ENDGAME,
    )

private val BY_PAWN = intArrayOf(Weights.THREAT_PAWN_MIDDLEGAME, Weights.THREAT_PAWN_ENDGAME)
private val BY_MINOR = intArrayOf(Weights.THREAT_MINOR_MIDDLEGAME, Weights.THREAT_MINOR_ENDGAME)
private val BY_ROOK = intArrayOf(Weights.THREAT_ROOK_MIDDLEGAME, Weights.THREAT_ROOK_ENDGAME)
private val HANGING = intArrayOf(Weights.HANGING_MIDDLEGAME, Weights.HANGING_ENDGAME)

internal class ThreatTest :
    FunSpec({
        /**
         * What the threat weights named in [played] make of a position, from white's point of view.
         *
         * The difference between an evaluator playing them at ten apiece and one playing none of the eight. Each is
         * given the same number in the middlegame and the endgame, so the phase blend drops out and the answer is ten
         * for every threat against black, less ten for every one against white. Every position here leaves one side
         * well ahead on material, which keeps the blend's rounding from moving that by a point.
         */
        fun threats(fen: String, vararg played: IntArray): Int {
            val position = DefaultChess().apply { load(FEN(fen)) }

            fun evaluator(value: Int): DefaultEvaluator {
                val weights = Weights()
                THREAT_WEIGHTS.forEach { weights[it] = 0 }
                played.forEach { pair -> pair.forEach { weights[it] = value } }

                return DefaultEvaluator(position, position.whiteSide, position.blackSide, weights)
            }

            return evaluator(10).evaluate() - evaluator(0).evaluate()
        }

        test("nothing is paid where nothing is threatened") {
            threats(
                "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -",
                BY_PAWN,
                BY_MINOR,
                BY_ROOK,
                HANGING,
            ) shouldEqual 0
        }

        test("a piece attacked by a pawn is paid for by its own side") {
            // Black's pawn on c6 attacks the white knight on d5.
            threats("4k3/8/2p5/3N4/8/8/8/4K3 w - -", BY_PAWN) shouldEqual -10
        }

        test("and one of the other side's is paid for by the other side") {
            // White's pawn on c4 attacks the black knight on d5.
            threats("4k3/8/8/3n4/2P5/8/8/4K3 w - -", BY_PAWN) shouldEqual 10
        }

        test("a rook or a queen attacked by a knight or a bishop is attacked by a lesser piece") {
            // The bishop on f6 against the rook on d4, and the knight on c6 against the queen.
            threats("4k3/8/5b2/8/3R4/8/8/4K3 w - -", BY_MINOR) shouldEqual -10
            threats("4k3/8/2n5/8/3Q4/8/8/4K3 w - -", BY_MINOR) shouldEqual -10
        }

        test("a queen attacked by a rook is attacked by a lesser piece, and a rook attacked by a queen is not") {
            // The rook on d8 and the queen on d4 attack each other down the d file.
            threats("3rk3/8/8/8/3Q4/8/8/4K3 w - -", BY_ROOK) shouldEqual -10
        }

        test("a minor piece attacked by a rook is no threat of the lesser piece kind") {
            threats("3rk3/8/8/8/3N4/8/8/4K3 w - -", BY_PAWN, BY_MINOR, BY_ROOK) shouldEqual 0
        }

        test("a piece attacked and defended by nothing is hanging") {
            // The rook on d8 attacks the knight on d4, and nothing of white's covers it.
            threats("3rk3/8/8/8/3N4/8/8/4K3 w - -", HANGING) shouldEqual -10
        }

        test("a pawn or the king standing beside it keeps it from hanging") {
            threats("3rk3/8/8/8/3N4/4P3/8/4K3 w - -", HANGING) shouldEqual 0
            threats("3rk3/8/8/8/8/8/3N4/4K3 w - -", HANGING) shouldEqual 0
        }

        test("a hanging piece of the other side's is paid for by the other side") {
            // The rook on d1 attacks the black knight on d5, which nothing of black's covers.
            threats("4k3/8/8/3n4/8/8/8/3RK3 w - -", HANGING) shouldEqual 10
        }

        test("one piece can be paid for under two of them") {
            // The knight on d5 is attacked by a pawn and defended by nothing.
            threats("4k3/8/2p5/3N4/8/8/8/4K3 w - -", BY_PAWN, HANGING) shouldEqual -20
        }
    })
