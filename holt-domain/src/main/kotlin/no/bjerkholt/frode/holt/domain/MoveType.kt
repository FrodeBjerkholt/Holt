package no.bjerkholt.frode.holt.domain

enum class MoveType {

    NORMAL,
    PROMOTION,
    EN_PASSANT,
    CASTLING;

    val mask: Int = ordinal shl 14

    companion object {
        val all = Square.entries.toTypedArray()
    }
}