package no.bjerkholt.frode.holt.domain

enum class Piece(val color: Color, val type: PieceType, val fan: Char, val fen: Char) {
    WHITE_PAWN(Color.WHITE, PieceType.PAWN, '♙', 'P'),
    WHITE_KNIGHT(Color.WHITE, PieceType.KNIGHT, '♘', 'N'),
    WHITE_BISHOP(Color.WHITE, PieceType.BISHOP, '♗', 'B'),
    WHITE_ROOK(Color.WHITE, PieceType.ROOK, '♖', 'R'),
    WHITE_QUEEN(Color.WHITE, PieceType.QUEEN, '♕', 'Q'),
    WHITE_KING(Color.WHITE, PieceType.KING, '♔', 'K'),
    BLACK_PAWN(Color.BLACK, PieceType.PAWN, '♟', 'p'),
    BLACK_KNIGHT(Color.BLACK, PieceType.KNIGHT, '♞', 'n'),
    BLACK_BISHOP(Color.BLACK, PieceType.BISHOP, '♝', 'b'),
    BLACK_ROOK(Color.BLACK, PieceType.ROOK, '♜', 'r'),
    BLACK_QUEEN(Color.BLACK, PieceType.QUEEN, '♛', 'q'),
    BLACK_KING(Color.BLACK, PieceType.KING, '♚', 'k');

    val isWhite: Boolean
        get() = color === Color.WHITE

    companion object {
        private val PIECES = entries.toTypedArray()

        fun of(color: Color, pieceType: PieceType): Piece {
            return PIECES[6 * color.ordinal + pieceType.ordinal]
        }

        fun fromOrdinal(ordinal: Int): Piece {
            return PIECES[ordinal]
        }

        fun fromFen(c: Char): Piece {
            for (p in PIECES) {
                if (p.fen == c) {
                    return p
                }
            }

            throw IllegalArgumentException("No such piece: $c")
        }
    }
}
