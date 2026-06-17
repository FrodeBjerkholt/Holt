package no.bjerkholt.frode.holt.domain

enum class Piece(val color: Color, val type: PieceType, val symbol: Char, val letter: Char) {
    BLACK_PAWN(Color.BLACK, PieceType.PAWN, '♟', 'p'),
    WHITE_PAWN(Color.WHITE, PieceType.PAWN, '♙', 'P'),
    BLACK_KNIGHT(Color.BLACK, PieceType.KNIGHT, '♞', 'n'),
    WHITE_KNIGHT(Color.WHITE, PieceType.KNIGHT, '♘', 'N'),
    BLACK_BISHOP(Color.BLACK, PieceType.BISHOP, '♝', 'b'),
    WHITE_BISHOP(Color.WHITE, PieceType.BISHOP, '♗', 'B'),
    BLACK_ROOK(Color.BLACK, PieceType.ROOK, '♜', 'r'),
    WHITE_ROOK(Color.WHITE, PieceType.ROOK, '♖', 'R'),
    BLACK_QUEEN(Color.BLACK, PieceType.QUEEN, '♛', 'q'),
    WHITE_QUEEN(Color.WHITE, PieceType.QUEEN, '♕', 'Q'),
    BLACK_KING(Color.BLACK, PieceType.KING, '♚', 'k'),
    WHITE_KING(Color.WHITE, PieceType.KING, '♔', 'K');

    val isWhite: Boolean
        get() = color === Color.WHITE

    companion object {
        private val PIECES = entries.toTypedArray()

        fun of(color: Color, pieceType: PieceType): Piece {
            return PIECES[2 * pieceType.ordinal + color.ordinal]
        }

        operator fun get(index: Int): Piece {
            return PIECES[index]
        }

        fun fromLetter(c: Char): Piece {
            for (p in PIECES) {
                if (p.letter == c) {
                    return p
                }
            }

            throw IllegalArgumentException("No such piece: $c")
        }
    }
}
