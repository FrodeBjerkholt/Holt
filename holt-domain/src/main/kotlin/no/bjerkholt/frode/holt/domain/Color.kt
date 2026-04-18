package no.bjerkholt.frode.holt.domain

enum class Color(val fen: Char) {
    WHITE('w'),
    BLACK('b');

    companion object {
        fun fromFen(fen: String): Color {
            require(fen.length == 1) { "Invalid fen" }
            return fromFen(fen[0])
        }

        fun fromFen(fen: Char): Color {
            return entries.find { it.fen == fen } ?: throw IllegalArgumentException("Unknown fen: $fen")
        }
    }
}