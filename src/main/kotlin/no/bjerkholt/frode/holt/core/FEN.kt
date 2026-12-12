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

@JvmInline
value class FEN(val string: String) : Comparable<FEN> {

    constructor(
        position: Position
    ) : this(
        "${piecePlacement(position)} ${position.colorToMove.fen} ${castlingAbility(position)} ${position.enPassantSquare} ${position.halfMoveClock} ${position.fullMoveCount}"
    )

    /**
     * Sets [position] up as this FEN describes it.
     *
     * The placement, the side to move, the castling and the en passant square have to be there and make sense, and a
     * FEN that is not so is refused with a message saying what is wrong with it, rather than failing somewhere inside
     * the reading with a message about an index. The two clocks may be left out, as an EPD record leaves them, and are
     * then nought and one; given, each has to fit the field the state keeps it in, rather than be cut to it in
     * silence.
     */
    fun fill(position: Position) {
        val fields = string.trim().split(WHITESPACE)

        require(fields.size >= 4) { "a FEN needs the placement, the side to move, castling and en passant: $string" }
        require(fields[1].lowercase() in setOf("w", "b")) { "the side to move is w or b, not ${fields[1]}: $string" }

        piecePlacement(fields[0], position)
        requireKings(position)
        requirePawnsOffBackRanks(position)
        requireMaterial(position)
        position.colorToMove = Color.fromFen(fields[1].lowercase())
        castling(fields[2], position)
        position.enPassantSquare = toEnPassantSquare(fields[3], position)
        val halfMoveClock = fields.getOrNull(4)?.toIntOrNull()
        val fullMoveCount = halfMoveClock?.let { fields.getOrNull(5)?.toIntOrNull() }

        require(halfMoveClock == null || halfMoveClock in 0..StateValue.HALF_MOVE_CLOCK_MAX) {
            "the halfmove clock is 0 to ${StateValue.HALF_MOVE_CLOCK_MAX}, not $halfMoveClock: $string"
        }
        require(fullMoveCount == null || fullMoveCount in 0..StateValue.FULL_MOVE_COUNT_MAX) {
            "the move number is 0 to ${StateValue.FULL_MOVE_COUNT_MAX}, not $fullMoveCount: $string"
        }

        position.halfMoveClock = halfMoveClock ?: 0
        position.fullMoveCount = fullMoveCount ?: 1

        position.afterSetup()
        requireOtherKingSafe(position)
    }

    /**
     * Refuses a position with the king of the side not to move in check. No game reaches one, since the side that has
     * just moved would have had to leave its own king in check; set up all the same, the search finds the capture of
     * the king among its moves and fails on the square of a king that is no longer there. The side to move may stand
     * in check, as it does in any game. Asked after the position has been set up, since that is when its attacks can
     * be read.
     */
    private fun requireOtherKingSafe(position: Position) {
        val king = position.enemySide.kingSquare
        val attacked = (position.attackersTo(king, position.occupied) and position.ownSide.pieces).isNotEmpty()

        require(!attacked) {
            val sideToMove = Color.fromFen(string.trim().split(WHITESPACE)[1].lowercase())
            "the ${if (sideToMove == Color.WHITE) "black" else "white"} king is in check with " +
                "${if (sideToMove == Color.WHITE) "w" else "b"} to move, which no game reaches: $string"
        }
    }

    /**
     * Refuses a placement without one king a side. Everything the position works out from its kings, the checks and
     * the pins first, would otherwise fail on the square of a king that is not there, with a message about an index.
     */
    private fun requireKings(position: Position) {
        val white = position.whiteKing.countOneBits()
        val black = position.blackKing.countOneBits()

        require(white == 1 && black == 1) {
            "a position has one king a side, and this one has $white white and $black black: $string"
        }
    }

    /**
     * Refuses a pawn on the first or the last rank. A pawn never stands on its own first rank, and on reaching the
     * last it becomes another piece, so no game has one on either. Taken on trust, a pawn there would be asked to step
     * off the board, and the endgame tables, which have no index for such a pawn, scored a king and pawn against a
     * king as a win in tablebase numbers.
     */
    private fun requirePawnsOffBackRanks(position: Position) {
        val backRanks = Rank.ONE.toBitboard() or Rank.EIGHT.toBitboard()
        val stranded = (position.whitePawns or position.blackPawns) and backRanks

        require(stranded.isEmpty()) {
            "no game has a pawn on the first or the last rank, and this one has a pawn on " +
                "${stranded.square}: $string"
        }
    }

    /**
     * Refuses more pieces than a side's pawns could have become. A side starts with eight pawns, a queen and two each
     * of rooks, bishops and knights, and every piece beyond those is a pawn that has promoted, so the pawns left and
     * the pieces beyond the set come to eight at most. A placement with more is how a position comes by more moves
     * than [MoveList.MAX_MOVES], the most any position a game reaches is known to have, and the search failed on the
     * move after the list was full. The rule narrows the way there rather than closing it: a placement within it that
     * no game reaches has not been shown to stay under the count, and the search would fail on one that did not, as
     * before.
     */
    private fun requireMaterial(position: Position) {
        requireMaterial(
            "white",
            position.whitePawns,
            position.whiteKnights,
            position.whiteBishops,
            position.whiteRooks,
            position.whiteQueens,
        )
        requireMaterial(
            "black",
            position.blackPawns,
            position.blackKnights,
            position.blackBishops,
            position.blackRooks,
            position.blackQueens,
        )
    }

    private fun requireMaterial(
        side: String,
        pawns: Bitboard,
        knights: Bitboard,
        bishops: Bitboard,
        rooks: Bitboard,
        queens: Bitboard,
    ) {
        val pawnCount = pawns.countOneBits()
        val beyond =
            (knights.countOneBits() - 2).coerceAtLeast(0) +
                (bishops.countOneBits() - 2).coerceAtLeast(0) +
                (rooks.countOneBits() - 2).coerceAtLeast(0) +
                (queens.countOneBits() - 1).coerceAtLeast(0)

        require(pawnCount + beyond <= PAWNS) {
            "$side has ${counted(pawnCount, "pawn")} and ${counted(beyond, "piece")} beyond the set it starts with, " +
                "and the two together come to eight at most: $string"
        }
    }

    /** A count and its noun, the noun taking an s for any count but one, as "1 pawn" and "0 pawns". */
    private fun counted(count: Int, noun: String): String = if (count == 1) "1 $noun" else "$count ${noun}s"

    /**
     * The en passant field: `-`, or the square the pawn of the side that has just moved pushed past, on the sixth rank
     * with white to move and the third with black, with that pawn ahead of it and nothing on it or behind it. Anything
     * else is refused: a square taken on trust would have a capture generated that takes a pawn that is not there, and
     * the key and the sums would be moved for it. Whether a pawn stands ready to take is for the position to say, see
     * [Position.enPassantSquare].
     */
    private fun toEnPassantSquare(field: String, position: Position): Square {
        if (field == "-") return Square.NONE

        val white = position.colorToMove == Color.WHITE
        val rank = if (white) '6' else '3'

        require(field.length == 2 && field[0] in 'a'..'h' && field[1] == rank) {
            "the en passant square is - or a square on rank $rank with ${position.colorToMove.fen} to move, not $field: $string"
        }

        val square = Square[field]
        val pushedTo = if (white) square.blackPawnForward else square.whitePawnForward
        val pushedFrom = if (white) square.whitePawnForward else square.blackPawnForward
        val pawn = if (white) Piece.BLACK_PAWN else Piece.WHITE_PAWN

        require(
            position.getPiece(square) == Piece.NONE &&
                position.getPiece(pushedFrom) == Piece.NONE &&
                position.getPiece(pushedTo) == pawn
        ) {
            "no pawn has just pushed past $field: $string"
        }

        return square
    }

    override fun compareTo(other: FEN): Int = string.compareTo(other.string)

    override fun toString(): String {
        return PlayPage.uri(this)
    }

    companion object {
        /** The pawns a side starts with, and so the most pieces beyond its set it can come by. */
        private const val PAWNS = 8

        /** The position every game starts from. */
        val STARTING_POSITION = FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1")

        /** How many starting positions Chess960 has, and how many Chess324 has. */
        const val CHESS960_POSITIONS = 960
        const val CHESS324_POSITIONS = 324

        /** The Chess324 number of the ordinary starting position: the thirteenth back rank for both sides. */
        const val CHESS324_STANDARD = 13 * 18 + 13

        /**
         * The Chess960 starting position numbered [number], nought to 959, in Reinhard Scharnagl's numbering, which is
         * the one in general use: the number is unpacked, least significant part first, into the light bishop's file,
         * the dark bishop's, the queen's place among the squares still free, and one of the ten ways of putting two
         * knights on the five free after that, and the king goes between its rooks on the three that remain. Number
         * 518 is the ordinary starting position. Black's rank mirrors white's, as the variant has it.
         */
        fun chess960(number: Int): FEN {
            require(number in 0 ..< CHESS960_POSITIONS) { "no Chess960 position is numbered $number" }

            val rank = CharArray(8) { ' ' }
            var n = number

            rank[1 + 2 * (n % 4)] = 'B'
            n /= 4
            rank[2 * (n % 4)] = 'B'
            n /= 4
            placeOnFree(rank, n % 6, 'Q')
            n /= 6

            val knights = KNIGHTS[n]
            placeOnFree(rank, knights.first, 'N')
            placeOnFree(rank, knights.second - 1, 'N')

            for (piece in "RKR") placeOnFree(rank, 0, piece)

            return fromBackRanks(String(rank), String(rank))
        }

        /**
         * The Chess324 starting position numbered [number], nought to 323.
         *
         * Chess324 is Larry Kaufman's variant: the kings, rooks and pawns stand where chess puts them, and each side's
         * queen, bishops and knights are shuffled on the five squares between, the bishops on squares of different
         * colours, without either side's arrangement depending on the other's. That is eighteen back ranks a side and
         * 324 positions, all of which are chess as far as castling goes. No numbering is published, so this is Holt's
         * own: [number] is white's back rank, nought to seventeen, times eighteen, plus black's, and a back rank is
         * counted with the light bishop on b, d or f, the dark on c or g, and the queen on the first, second or third
         * of the three squares left, the knights taking the other two. [CHESS324_STANDARD] is the ordinary game.
         */
        fun chess324(number: Int): FEN {
            require(number in 0 ..< CHESS324_POSITIONS) { "no Chess324 position is numbered $number" }

            return fromBackRanks(kaufmanRank(number / 18), kaufmanRank(number % 18))
        }

        /** One of the eighteen back ranks of Chess324, numbered [index] as [chess324] counts them. */
        private fun kaufmanRank(index: Int): String {
            val rank = "R   K  R".toCharArray()

            rank[intArrayOf(1, 3, 5)[index / 6]] = 'B'
            rank[intArrayOf(2, 6)[index / 3 % 2]] = 'B'
            placeOnFree(rank, index % 3, 'Q')
            placeOnFree(rank, 0, 'N')
            placeOnFree(rank, 0, 'N')

            return String(rank)
        }

        /** Puts [piece] on the [at]th empty square of [rank], counting from nought. */
        private fun placeOnFree(rank: CharArray, at: Int, piece: Char) {
            var free = 0

            for (i in rank.indices) {
                if (rank[i] != ' ') continue
                if (free == at) {
                    rank[i] = piece
                    return
                }
                free++
            }

            throw IllegalArgumentException("no ${at}th free square in ${String(rank)}")
        }

        /**
         * The ten ways of putting two knights on five squares, as pairs of the squares' places, in the order
         * Scharnagl's numbering counts them: NNRKR first and RKRNN last.
         */
        private val KNIGHTS = listOf(0 to 1, 0 to 2, 0 to 3, 0 to 4, 1 to 2, 1 to 3, 1 to 4, 2 to 3, 2 to 4, 3 to 4)

        /**
         * A starting position with [white]'s pieces on the first rank and [black]'s on the eighth, both given in
         * white's letters, every castling right there is, and the castling field written as [FEN] writes it back: set
         * up on a board and read off again, so that what this returns is what a board of it would say.
         */
        private fun fromBackRanks(white: String, black: String): FEN {
            val rights = "${rightsOf(white, upper = true)}${rightsOf(black, upper = false)}".ifEmpty { "-" }
            val placement = "${black.lowercase()}/pppppppp/8/8/8/8/PPPPPPPP/$white w $rights - 0 1"

            return DefaultChess(FEN(placement)).toFEN()
        }

        /** The castling letters of a back rank, the king's side's rook first, as Shredder-FEN writes them. */
        private fun rightsOf(rank: String, upper: Boolean): String {
            val king = rank.indexOf('K')
            val rooks = rank.indices.filter { rank[it] == 'R' }
            val letters = listOfNotNull(rooks.lastOrNull { it > king }, rooks.firstOrNull { it < king })

            return letters.joinToString("") { ('a' + it).let { c -> if (upper) c.uppercaseChar() else c }.toString() }
        }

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

        /**
         * Reads the castling field and hands [position] both the rights it names and the rooks it means.
         *
         * `K`, `Q`, `k` and `q` name a side of the king. The rook meant is the one in that corner where a rook of the
         * colour stands there, as in chess, and otherwise the outermost rook of the colour on that side of the king
         * along its rank, which is how X-FEN names a Chess960 rook. A file letter, `A` to `H` or `a` to `h`, names the
         * rook's file outright, as Shredder-FEN does. A right whose rook is not there is dropped rather than kept for
         * a rook that cannot castle, and so is one for a side with no king or with its king off its back rank.
         */
        private fun castling(field: String, position: Position) {
            var abilities = CastlingAbilities.NONE
            var whiteKingSide = Square.NONE
            var whiteQueenSide = Square.NONE
            var blackKingSide = Square.NONE
            var blackQueenSide = Square.NONE

            for (letter in field) {
                val white = letter.isUpperCase()
                val color = Color(white)
                val king = if (white) position.whiteKing.square else position.blackKing.square
                if (king == Square.NONE) continue

                // A king off its back rank cannot castle, and a right kept for it would have the
                // castling set the pieces down on the rank's own squares from wherever it stood.
                if (king.rank != (if (white) Rank.ONE else Rank.EIGHT)) continue

                val rook =
                    when (val lower = letter.lowercaseChar()) {
                        'k' -> rookFor(position, color, king, kingSide = true)
                        'q' -> rookFor(position, color, king, kingSide = false)
                        in 'a'..'h' -> rookOn(position, color, Square((king.index and 56) + (lower - 'a')))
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

        /** [square] if a rook of [color] stands on it, else [Square.NONE]. */
        private fun rookOn(position: Position, color: Color, square: Square): Square =
            if (position.getPiece(square) == (PieceType.ROOK color color)) square else Square.NONE

        /**
         * The rook [color] castles with on one side of its king on [king]: the one in that corner if a rook of that
         * colour stands there, else the outermost rook of that colour between the corner and the king.
         */
        private fun rookFor(position: Position, color: Color, king: Square, kingSide: Boolean): Square {
            val corner = (king.index and 56) + (if (kingSide) 7 else 0)
            val step = if (kingSide) -1 else 1
            var index = corner

            while (index != king.index) {
                val found = rookOn(position, color, Square(index))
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

                // Counted before anything is placed: a rank of more than eight squares would
                // otherwise run on into the next one without a word.
                val width = fenRank.sumOf { if (it.isDigit()) it.digitToInt() else 1 }
                require(width == 8 && '0' !in fenRank) {
                    "rank ${r + 1} of the FEN is $width squares, not eight: $squares"
                }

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
