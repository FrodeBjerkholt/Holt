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
        "${piecePlacement(position)} ${position.colorToMove.fen} ${castlingAbility(position)} ${position.enPassantSquare} ${position.halfMoveClock} ${position.fullMoveCount}"
    )

    fun fill(position: Position) {
        val scanner = Scanner(string)
        piecePlacement(scanner.next(), position)
        position.colorToMove = Color.fromFen(scanner.next().lowercase())
        castling(scanner.next(), position)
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

        /**
         * The castling field: `KQkq` where the rook is in its corner and the king on the e file, as chess writes it,
         * and the rook's file as a letter otherwise, as Shredder-FEN writes Chess960, so that a position reads back
         * with the same rooks castling.
         */
        private fun castlingAbility(position: Position): String {
            val sb = StringBuilder()

            fun right(ability: CastlingAbility, king: Square, rook: Square, corner: Square, plain: Char) {
                if (!position.castlingAbilities.contains(ability)) return

                val letter = if (rook == corner && king.file == File.E) plain else rook.file.toString()[0]

                sb.append(if (plain.isUpperCase()) letter.uppercaseChar() else letter.lowercaseChar())
            }

            right(
                CastlingAbility.WHITE_KING_SIDE,
                position.whiteKingStartingSquare,
                position.whiteKingSideRookSquare,
                Square.h1,
                'K',
            )
            right(
                CastlingAbility.WHITE_QUEEN_SIDE,
                position.whiteKingStartingSquare,
                position.whiteQueenSideRookSquare,
                Square.a1,
                'Q',
            )
            right(
                CastlingAbility.BLACK_KING_SIDE,
                position.blackKingStartingSquare,
                position.blackKingSideRookSquare,
                Square.h8,
                'k',
            )
            right(
                CastlingAbility.BLACK_QUEEN_SIDE,
                position.blackKingStartingSquare,
                position.blackQueenSideRookSquare,
                Square.a8,
                'q',
            )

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

        /**
         * Reads the castling field and hands [position] both the rights it names and the rooks it means.
         *
         * `K`, `Q`, `k` and `q` name a side of the king. The rook meant is the one in that corner where a rook of the
         * colour stands there, as in chess, and otherwise the outermost rook of the colour on that side of the king
         * along its rank, which is how X-FEN names a Chess960 rook. A file letter, `A` to `H` or `a` to `h`, names the
         * rook's file outright, as Shredder-FEN does. A right whose rook is not there is dropped rather than kept for
         * a rook that cannot castle, and so is one for a side with no king.
         */
        private fun castling(field: String, position: Position) {
            var abilities = CastlingAbilities.NONE
            var whiteKingSide = Square.NONE
            var whiteQueenSide = Square.NONE
            var blackKingSide = Square.NONE
            var blackQueenSide = Square.NONE

            for (letter in field) {
                val white = letter.isUpperCase()
                val king = if (white) position.whiteKing.square else position.blackKing.square
                if (king == Square.NONE) continue

                val rook =
                    when (val lower = letter.lowercaseChar()) {
                        'k' -> rookFor(position, white, king, kingSide = true)
                        'q' -> rookFor(position, white, king, kingSide = false)
                        in 'a'..'h' -> rookOn(position, white, Square((king.index and 56) + (lower - 'a')))
                        else -> Square.NONE
                    }
                if (rook == Square.NONE) continue

                val kingSide = rook.index > king.index

                when {
                    white && kingSide -> {
                        whiteKingSide = rook
                        abilities = abilities plus CastlingAbility.WHITE_KING_SIDE
                    }
                    white -> {
                        whiteQueenSide = rook
                        abilities = abilities plus CastlingAbility.WHITE_QUEEN_SIDE
                    }
                    kingSide -> {
                        blackKingSide = rook
                        abilities = abilities plus CastlingAbility.BLACK_KING_SIDE
                    }
                    else -> {
                        blackQueenSide = rook
                        abilities = abilities plus CastlingAbility.BLACK_QUEEN_SIDE
                    }
                }
            }

            position.setCastlingRooks(whiteKingSide, whiteQueenSide, blackKingSide, blackQueenSide)
            position.castlingAbilities = abilities
        }

        /** [square] if a rook of the side stands on it, else [Square.NONE]. */
        private fun rookOn(position: Position, white: Boolean, square: Square): Square =
            if (position.getPiece(square) == (if (white) Piece.WHITE_ROOK else Piece.BLACK_ROOK)) square
            else Square.NONE

        /**
         * The rook a side castles with on one side of its king on [king]: the one in that corner if a rook of the
         * side's stands there, else the outermost rook of the side's between the corner and the king.
         */
        private fun rookFor(position: Position, white: Boolean, king: Square, kingSide: Boolean): Square {
            val corner = (king.index and 56) + (if (kingSide) 7 else 0)
            val step = if (kingSide) -1 else 1
            var index = corner

            while (index != king.index) {
                val found = rookOn(position, white, Square(index))
                if (found != Square.NONE) return found
                index += step
            }

            return Square.NONE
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
                        // only loadable once: a square already holding something would end up
                        // holding both pieces at once.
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
