/*
                                * This file is part of Holt, an UCI chess engine written in Kotlin.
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
                                * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
                                * GNU General Public License for more details.
                                *
                                * You should have received a copy of the GNU General Public License
                                * along with this program.  If not, see <https://www.gnu.org/licenses/>.
                                */
package no.bjerkholt.frode.holt.domain

import io.kotest.engine.stable.IsStableType
import java.util.*

@JvmInline
@IsStableType
value class FEN(val string: String) : Comparable<FEN> {

    constructor(
        board: StatefulBoard
    ) : this(
        "${piecePlacement(board)} ${board.colorToMove.fen} ${castlingAbility(board.castlingAbilities)} ${board.enPassantSquare?.fen ?: "-"} ${board.halfMoveClock} ${board.fullMoveCount}"
    )

    fun fill(board: StatefulBoard) {
        val scanner = Scanner(string)
        piecePlacement(scanner.next(), board)
        board.colorToMove = Color.fromFen(scanner.next().lowercase(Locale.getDefault()))
        board.castlingAbilities = toCastlingAbilities(scanner.next())
        board.enPassantSquare = toEnPassantSquare(scanner.next())
        board.halfMoveClock = 0
        board.fullMoveCount = 1

        if (scanner.hasNextInt()) {
            board.halfMoveClock = scanner.nextInt()

            if (scanner.hasNextInt()) {
                board.fullMoveCount = scanner.nextInt()
            }
        }
    }

    override fun compareTo(other: FEN): Int = string.compareTo(other.string)

    override fun toString(): String {
        return Lichess.editorURI(this).toString()
    }

    companion object {
        val STARTING_POSITION = FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")

        private fun castlingAbility(castlingAbilities: CastlingAbilities): String {
            val sb = StringBuilder()
            if (castlingAbilities.contains(CastlingAbility.WHITE_KING_SIDE)) {
                sb.append(Piece.WHITE_KING.letter)
            }
            if (castlingAbilities.contains(CastlingAbility.WHITE_QUEEN_SIDE)) {
                sb.append(Piece.WHITE_QUEEN.letter)
            }
            if (castlingAbilities.contains(CastlingAbility.BLACK_KING_SIDE)) {
                sb.append(Piece.BLACK_KING.letter)
            }
            if (castlingAbilities.contains(CastlingAbility.BLACK_QUEEN_SIDE)) {
                sb.append(Piece.BLACK_QUEEN.letter)
            }

            if (sb.isEmpty()) {
                sb.append('-')
            }

            return sb.toString()
        }

        private fun piecePlacement(board: Board): String {
            val sb = StringBuilder()

            var emptySquareCount = 0

            for (square in Square.squaresFromTopLeft) {
                val piece = board.getPiece(square)

                if (piece != null) {
                    if (emptySquareCount != 0) {
                        sb.append(emptySquareCount)
                        emptySquareCount = 0
                    }
                    sb.append(piece.letter)
                } else {
                    ++emptySquareCount
                }

                if (square.file === File.H) {
                    if (emptySquareCount != 0) {
                        sb.append(emptySquareCount)
                        emptySquareCount = 0
                    }
                    sb.append('/')
                }
            }

            sb.setLength(sb.length - 1)

            return sb.toString()
        }

        private fun toEnPassantSquare(enPassantSquare: String): Square? {
            return if (enPassantSquare != "-") {
                Square.valueOf(enPassantSquare.uppercase(Locale.getDefault()))
            } else null
        }

        private fun toCastlingAbilities(castlingAbility: String): CastlingAbilities {
            var abilities = CastlingAbilities.NONE

            if (castlingAbility.indexOf(Piece.WHITE_KING.letter) != -1) {
                abilities = abilities plus CastlingAbility.WHITE_KING_SIDE
            }
            if (castlingAbility.indexOf(Piece.WHITE_QUEEN.letter) != -1) {
                abilities = abilities plus CastlingAbility.WHITE_QUEEN_SIDE
            }
            if (castlingAbility.indexOf(Piece.BLACK_KING.letter) != -1) {
                abilities = abilities plus CastlingAbility.BLACK_KING_SIDE
            }
            if (castlingAbility.indexOf(Piece.BLACK_QUEEN.letter) != -1) {
                abilities = abilities plus CastlingAbility.BLACK_QUEEN_SIDE
            }
            return abilities
        }

        private fun piecePlacement(squares: String, board: Board) {
            val fenRanks = squares.split("/".toRegex()).dropLastWhile { it.isEmpty() }.toTypedArray()

            require(fenRanks.size == 8) { "Expected 8 ranks, got " + fenRanks.size }

            for (rank in Rank.ranksReversed) {
                val fenRank = fenRanks[7 - rank.ordinal]
                var file = File.A
                for (c in fenRank.toCharArray()) {
                    if (Character.isDigit(c)) {
                        var count = c.digitToInt()
                        while (count-- > 0) {
                            val square = Square.from(file, rank)
                            board.getPiece(square)?.let { board.removePiece(it, square) }
                            file = file.right()
                        }
                    } else {
                        board.placePiece(Piece.fromLetter(c), Square.from(file, rank))
                        file = file.right()
                    }
                }
            }
        }
    }
}

fun StatefulBoard.load(fen: FEN) {
    fen.fill(this)
}

fun StatefulBoard.toFEN(): FEN {
    return FEN(this)
}
