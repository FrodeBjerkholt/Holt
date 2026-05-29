package no.bjerkholt.frode.holt.domain

enum class PieceType(val lan: String) {
    PAWN(""),
    KNIGHT("N"),
    BISHOP("B"),
    ROOK("R"),
    QUEEN("Q"),
    KING("K");

    inline val white: Piece get() = Piece[this.ordinal * 2 + 1]
    inline val black: Piece get() = Piece[this.ordinal * 2]

    inline infix fun color(color: Color): Piece = if (color == Color.WHITE) this.white else this.black

    companion object {
        private val values = entries.toTypedArray()
        private val map = values.associateBy(PieceType::lan)

        operator fun get(index: Int): PieceType {
            return values[index]
        }

        fun fromLan(lan: String?): PieceType? {
            return if (lan == null) null else map[lan.lowercase()];
        }

    }
}
