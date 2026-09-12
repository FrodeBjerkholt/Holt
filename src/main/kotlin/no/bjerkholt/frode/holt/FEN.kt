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

@JvmInline
value class FEN(val string: String) : Comparable<FEN> {

    constructor(
        position: Position
    ) : this(
        "${piecePlacement(position)} ${position.colorToMove.fen} ${castlingAbility(position.castlingAbilities)} ${position.enPassantSquare} ${position.halfMoveClock} ${position.fullMoveCount}"
    )

    fun fill(position: Position) {
        val scanner = Scanner(string)
        piecePlacement(scanner.next(), position)
        position.colorToMove = Color.fromFen(scanner.next().lowercase())
        position.castlingAbilities = toCastlingAbilities(scanner.next())
        position.enPassantSquare = toEnPassantSquare(scanner.next())
        position.halfMoveClock = 0
        position.fullMoveCount = 1

        if (scanner.hasNextInt()) {
            position.halfMoveClock = scanner.nextInt()

            if (scanner.hasNextInt()) {
                position.fullMoveCount = scanner.nextInt()
            }
        }

        position.afterSetup()
    }

    override fun compareTo(other: FEN): Int = string.compareTo(other.string)

    override fun toString(): String {
        return Lichess.editorURI(this)
    }

    companion object {
        /** The position every game starts from. */
        val STARTING_POSITION = FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")

        private fun castlingAbility(castlingAbilities: CastlingAbilities): String {
            val sb = StringBuilder()
            if (castlingAbilities.contains(CastlingAbility.WHITE_KING_SIDE)) {
                sb.append(Piece.WHITE_KING)
            }
            if (castlingAbilities.contains(CastlingAbility.WHITE_QUEEN_SIDE)) {
                sb.append(Piece.WHITE_QUEEN)
            }
            if (castlingAbilities.contains(CastlingAbility.BLACK_KING_SIDE)) {
                sb.append(Piece.BLACK_KING)
            }
            if (castlingAbilities.contains(CastlingAbility.BLACK_QUEEN_SIDE)) {
                sb.append(Piece.BLACK_QUEEN)
            }

            if (sb.isEmpty()) {
                sb.append('-')
            }

            return sb.toString()
        }

        private fun piecePlacement(board: Board): String {
            val sb = StringBuilder()

            var emptySquareCount = 0

            for (r in 7 downTo 0) {
                for (f in 0 until 8) {
                    val square = Square.from(File[f], Rank[r])
                    val piece = board.getPiece(square)

                    if (piece != Piece.NONE) {
                        if (emptySquareCount != 0) {
                            sb.append(emptySquareCount)
                            emptySquareCount = 0
                        }
                        sb.append(piece)
                    } else {
                        ++emptySquareCount
                    }

                    if (square.file == File.H) {
                        if (emptySquareCount != 0) {
                            sb.append(emptySquareCount)
                            emptySquareCount = 0
                        }
                        sb.append('/')
                    }
                }
            }

            sb.setLength(sb.length - 1)

            return sb.toString()
        }

        private fun toEnPassantSquare(enPassantSquare: String): Square {
            return if (enPassantSquare != "-") {
                Square[enPassantSquare]
            } else Square.NONE
        }

        private fun toCastlingAbilities(castlingAbility: String): CastlingAbilities {
            var abilities = CastlingAbilities.NONE

            if (castlingAbility.indexOf("K") != -1) {
                abilities = abilities plus CastlingAbility.WHITE_KING_SIDE
            }
            if (castlingAbility.indexOf("Q") != -1) {
                abilities = abilities plus CastlingAbility.WHITE_QUEEN_SIDE
            }
            if (castlingAbility.indexOf("k") != -1) {
                abilities = abilities plus CastlingAbility.BLACK_KING_SIDE
            }
            if (castlingAbility.indexOf("q") != -1) {
                abilities = abilities plus CastlingAbility.BLACK_QUEEN_SIDE
            }
            return abilities
        }

        private fun piecePlacement(squares: String, board: Board) {
            val fenRanks = squares.split("/".toRegex()).dropLastWhile { it.isEmpty() }.toTypedArray()

            require(fenRanks.size == 8) { "Expected 8 ranks, got " + fenRanks.size }

            for (r in 7 downTo 0) {
                val fenRank = fenRanks[7 - r]
                var file = File.A
                val rank = Rank[r]
                for (c in fenRank.toCharArray()) {
                    if (c.isDigit()) {
                        var count = c.digitToInt()
                        while (count-- > 0) {
                            val square = Square.from(file, rank)
                            val piece = board.getPiece(square)
                            if (piece != Piece.NONE) {
                                board.removePiece(piece, square)
                            }
                            file += 1
                        }
                    } else {
                        val square = Square.from(file, rank)
                        val piece = board.getPiece(square)

                        // Cleared first, exactly as an empty square is. Without this a board is
                        // only loadable once:
                        // a square already holding something would end up holding both pieces at
                        // once.
                        if (piece != Piece.NONE) {
                            board.removePiece(piece, square)
                        }

                        board.placePiece(Piece.fromLetter(c), square)
                        file += 1
                    }
                }
            }
        }
    }
}

fun Position.load(fen: FEN) {
    fen.fill(this)
}

fun Position.toFEN(): FEN {
    return FEN(this)
}
