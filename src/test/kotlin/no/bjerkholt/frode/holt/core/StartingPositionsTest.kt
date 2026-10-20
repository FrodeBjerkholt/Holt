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
import io.kotest.matchers.equals.shouldEqual

/** The numbered starting positions of Chess960 and of Chess324. */
internal class StartingPositionsTest :
    FunSpec({
        /** The first rank of [fen] as its eight letters, white's pieces, and the castling field. */
        fun firstRank(fen: FEN): String = fen.string.substringBefore(' ').substringAfterLast('/')

        fun eighthRank(fen: FEN): String = fen.string.substringBefore('/')

        fun castling(fen: FEN): String = fen.string.split(' ')[2]

        test("Chess960 number 518 is the ordinary starting position") {
            FEN.chess960(518) shouldEqual FEN.STARTING_POSITION
        }

        test("the first and last Chess960 positions are the ones the numbering names") {
            firstRank(FEN.chess960(0)) shouldEqual "BBQNNRKR"
            firstRank(FEN.chess960(959)) shouldEqual "RKRNNQBB"
        }

        test(
            "every Chess960 position is its own, mirrors black to white, has the king between its rooks and the bishops on different colours"
        ) {
            val seen = HashSet<String>()

            for (number in 0 ..< FEN.CHESS960_POSITIONS) {
                val fen = FEN.chess960(number)
                val rank = firstRank(fen)

                seen.add(rank) shouldEqual true
                eighthRank(fen) shouldEqual rank.lowercase()
                rank.count { it == 'R' } shouldEqual 2
                (rank.indexOf('R') < rank.indexOf('K') && rank.indexOf('K') < rank.lastIndexOf('R')) shouldEqual true
                (rank.indexOf('B') % 2 != rank.lastIndexOf('B') % 2) shouldEqual true
                castling(fen).length shouldEqual 4

                // And it sets up as a board that can castle both ways for both sides.
                val chess = DefaultChess().also { it.load(fen) }
                chess.castlingAbilities shouldEqual CastlingAbilities.ALL
            }

            seen.size shouldEqual FEN.CHESS960_POSITIONS
        }

        test("Chess324 number ${FEN.CHESS324_STANDARD} is the ordinary starting position") {
            FEN.chess324(FEN.CHESS324_STANDARD) shouldEqual FEN.STARTING_POSITION
        }

        test(
            "every Chess324 position is its own, keeps the kings, rooks and pawns at home, and castles as chess does"
        ) {
            val seen = HashSet<String>()

            for (number in 0 ..< FEN.CHESS324_POSITIONS) {
                val fen = FEN.chess324(number)
                val rank = firstRank(fen)

                seen.add(fen.string) shouldEqual true
                rank[0] shouldEqual 'R'
                rank[4] shouldEqual 'K'
                rank[7] shouldEqual 'R'
                (rank.indexOf('B') % 2 != rank.lastIndexOf('B') % 2) shouldEqual true
                castling(fen) shouldEqual "KQkq"
                fen.string.split(' ')[0].split('/')[1] shouldEqual "pppppppp"
            }

            seen.size shouldEqual FEN.CHESS324_POSITIONS
        }

        test("a Chess324 side is shuffled without regard to the other") {
            // White's ordinary rank against black's first, and the other way about.
            firstRank(FEN.chess324(13 * 18 + 0)) shouldEqual "RNBQKBNR"
            eighthRank(FEN.chess324(13 * 18 + 0)) shouldEqual eighthRank(FEN.chess324(0))
            eighthRank(FEN.chess324(0 * 18 + 13)) shouldEqual "rnbqkbnr"
            firstRank(FEN.chess324(0 * 18 + 13)) shouldEqual firstRank(FEN.chess324(0))
        }

        test("a number outside either range is refused") {
            for (number in listOf(-1, 960)) {
                runCatching { FEN.chess960(number) }.isFailure shouldEqual true
            }
            for (number in listOf(-1, 324)) {
                runCatching { FEN.chess324(number) }.isFailure shouldEqual true
            }
        }
    })
