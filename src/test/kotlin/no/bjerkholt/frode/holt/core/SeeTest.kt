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

/**
 * Each case names the exchange and the material it wins, so the thresholds either side of that value pin the answer
 * down from both directions.
 */
internal class SeeTest :
    FunSpec({
        withTests(
            nameFn = { "${it.second} from ${it.first} should be worth ${it.third}" },
            listOf(
                // An undefended pawn is simply won.
                Triple(FEN("4k3/8/8/3p4/4B3/8/8/4K3 w - -"), "e4d5", 100),
                // The pawn on c6 recaptures, so the bishop is lost for a pawn.
                Triple(FEN("4k3/8/2p5/3p4/4B3/8/8/4K3 w - -"), "e4d5", 100 - 330),
                // Pawn takes pawn, recaptured by a pawn: an even trade.
                Triple(FEN("4k3/8/2p5/3p4/4P3/8/8/4K3 w - -"), "e4d5", 0),
                // Doubled rooks win the pawn: the second rook is only revealed once the first has
                // captured, so this fails unless the exchange sees through the battery.
                Triple(FEN("3rk3/8/8/3p4/8/8/3R4/3RK3 w - -"), "d2d5", 100),
                // A single rook taking the same defended pawn loses the exchange.
                Triple(FEN("3rk3/8/8/3p4/8/8/8/3RK3 w - -"), "d1d5", 100 - 500),
                // A quiet move that hangs the rook to a pawn is losing even though nothing is
                // captured.
                Triple(FEN("4k3/8/8/2p5/8/8/7R/4K3 w - -"), "h2d2", 0),
                Triple(FEN("4k3/8/8/2p5/8/3R4/8/4K3 w - -"), "d3d4", -500),
            ),
        ) { (fen, uci, value) ->
            val position = DefaultPosition()
            position.load(fen)
            val move = position.legalMoves.first { it.toString() == uci }

            // Built for whoever is to move, which is the side the exchange is being weighed for.
            val see = See(position, position.ownSide, position.enemySide)

            // Winning exactly `value` means clearing every threshold up to it, and none above it.
            see.greaterOrEqual(move, value) shouldEqual true
            see.greaterOrEqual(move, value + 1) shouldEqual false
        }
    })

/** The values the exchange is weighed with are the ones it is given, not the defaults it keeps for core's own use. */
internal class SeeValuesTest :
    FunSpec({
        test("the exchange is weighed with the values it is given") {
            // The bishop takes a knight defended by a pawn: ten centipawns down with the engine's
            // own values, an even trade once the knight is worth the bishop.
            val position = DefaultPosition().also { it.load(FEN("4k3/8/2p5/3n4/4B3/8/8/4K3 w - -")) }
            val move = position.legalMoves.first { it.toString() == "e4d5" }

            See(position, position.ownSide, position.enemySide).greaterOrEqual(move, 0) shouldEqual false
            See(position, position.ownSide, position.enemySide, PieceValues(knight = 330))
                .greaterOrEqual(move, 0) shouldEqual true
        }
    })

/**
 * The exchange at its edges: moves that capture nothing, thresholds met before anything is played out, and the king.
 */
internal class SeeEdgeTest :
    FunSpec({
        fun position(fen: String): DefaultPosition = DefaultPosition().also { it.load(FEN(fen)) }

        fun DefaultPosition.see(uci: String): (Int) -> Boolean {
            val move = legalMoves.first { it.toString() == uci }
            val see = See(this, ownSide, enemySide)

            return { threshold -> see.greaterOrEqual(move, threshold) }
        }

        /** Whether the exchange is worth exactly [value]: every threshold up to it is met and the one above is not. */
        fun ((Int) -> Boolean).worth(value: Int): Boolean = this(value) && !this(value + 1)

        test("a castle, an en passant capture and a promotion are taken as even trades") {
            position("r3k2r/8/8/8/8/8/8/R3K2R w KQkq -").see("e1g1").worth(0) shouldEqual true
            position("4k3/8/8/3pP3/8/8/8/4K3 w - d6").see("e5d6").worth(0) shouldEqual true
            position("7k/4P3/8/8/8/8/8/4K3 w - -").see("e7e8q").worth(0) shouldEqual true
            position("7k/4P3/8/8/8/8/8/4K3 w - -").see("e7e8q")(-1) shouldEqual true
        }

        test("a capture whose victim alone falls short of the threshold fails before anything is played out") {
            // The queen is free, and still not worth more than a queen.
            val take = position("4k3/8/8/3q4/2P5/8/8/4K3 w - -").see("c4d5")

            take(900) shouldEqual true
            take(901) shouldEqual false
        }

        test("a capture that clears the threshold even if the capturing piece is lost is not played out") {
            // The queen takes a pawn a pawn defends: worth a pawn less a queen, and no better.
            position("4k3/8/2p5/3p4/8/8/8/3QK3 w - -").see("d1d5").worth(100 - 900) shouldEqual true
        }

        test("a bishop lined up behind the one that captures is seen once the first has taken") {
            // Bxd5 cxd5 Bxd5: a pawn, a bishop given back, and a pawn again.
            position("4k3/8/2p5/3p4/4B3/5B2/8/4K3 w - -").see("e4d5").worth(100 - 330 + 100) shouldEqual true
            // Without the second bishop the first is simply lost for the pawn.
            position("4k3/8/2p5/3p4/4B3/8/8/4K3 w - -").see("e4d5").worth(100 - 330) shouldEqual true
        }

        test("a king may recapture only into a square nothing else attacks") {
            // Rxd7 with the bishop covering d7: the king may not take back, and the pawn is won.
            position("4k3/3p4/8/8/8/7B/8/3RK3 w - -").see("d1d7").worth(100) shouldEqual true
            // Without the bishop the king takes the rook.
            position("4k3/3p4/8/8/8/8/8/3RK3 w - -").see("d1d7").worth(100 - 500) shouldEqual true
            // The king may capture a piece nothing defends.
            position("4k3/8/8/8/8/8/3p4/4K3 w - -").see("e1d2").worth(100) shouldEqual true
        }

        test("the exchange is weighed for whichever side is to move") {
            // The same bishop for a pawn, seen from black's side of the board.
            position("4k3/8/8/4b3/3P4/2P5/8/4K3 b - -").see("e5d4").worth(100 - 330) shouldEqual true
            position("4k3/8/8/4b3/3P4/8/8/4K3 b - -").see("e5d4").worth(100) shouldEqual true
        }

        test("a quiet move to a square nothing attacks is worth nothing either way") {
            val move = position("4k3/8/8/8/8/8/8/R3K3 w - -").see("a1a4")

            move.worth(0) shouldEqual true
            move(-1000) shouldEqual true
        }
    })

/** The pair the search shares weighs an exchange for whichever side is to move, a pass in between or not. */
internal class ExchangesTest :
    FunSpec({
        test("the exchange is weighed for the side to move, and for the other side once a pass hands it the move") {
            // White's bishop takes a knight a pawn defends, ten centipawns down; once White passes,
            // Black's knight takes a pawn nothing defends.
            val chess = DefaultChess(FEN("4k3/8/2p5/3n4/4BP2/8/8/4K3 w - -"))
            val exchanges = Exchanges(chess)
            val bishopTakes = chess.legalMoves.first { it.toString() == "e4d5" }

            exchanges.greaterOrEqual(bishopTakes, -10) shouldEqual true
            exchanges.greaterOrEqual(bishopTakes, -9) shouldEqual false

            chess.makeNull()
            val knightTakes = chess.legalMoves.first { it.toString() == "d5f4" }

            exchanges.greaterOrEqual(knightTakes, 100) shouldEqual true
            exchanges.greaterOrEqual(knightTakes, 101) shouldEqual false
        }
    })
