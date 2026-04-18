package no.bjerkholt.frode.holt.domain

enum class PieceType(val lan: String) {
    PAWN(""),
    KNIGHT("N"),
    BISHOP("B"),
    ROOK("R"),
    QUEEN("Q"),
    KING("K");

    companion object {
        private val values = entries.toTypedArray()
        private val map = values.associateBy(PieceType::lan)

        fun fromOrdinal(ordinal: Int): PieceType {
            return values[ordinal]
        }

        fun fromLan(lan: String?): PieceType? {
            return if (lan == null) null else map[lan.lowercase()];
        }
    }
}
