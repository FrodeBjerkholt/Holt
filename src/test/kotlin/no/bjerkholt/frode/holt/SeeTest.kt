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
