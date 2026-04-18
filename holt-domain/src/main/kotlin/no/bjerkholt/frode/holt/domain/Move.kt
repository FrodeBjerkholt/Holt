package no.bjerkholt.frode.holt.domain


/**
 * Based on [Stockfish's Move type](https://github.com/official-stockfish/Stockfish/blob/master/src/types.h)
 */
@JvmInline
value class Move internal constructor(val data: Short) {

    companion object {
        val NULL: Move = Move(65)
        val NONE: Move = Move(0)

        fun enPassant(from: Int, to: Int): Move = Move(((from shl 6) + to + MoveType.EN_PASSANT.mask).toShort())
        fun enPassant(from: Square, to: Square): Move = Move(from.ordinal, to.ordinal)
        fun castling(from: Int, to: Int): Move = Move(((from shl 6) + to + MoveType.CASTLING.mask).toShort())
        fun castling(from: Square, to: Square): Move  = Move(from.ordinal, to.ordinal)
    }

    constructor(from: Int, to: Int) : this(((from shl 6) + to).toShort())
    constructor(from: Square, to: Square) : this(((from.ordinal shl 6) + to.ordinal).toShort())
    constructor(
        from: Int,
        to: Int,
        promoteTo: PieceType
    ) : this(((from shl 6) + to + ((promoteTo.ordinal - PieceType.KNIGHT.ordinal) shl 12) + MoveType.PROMOTION.mask).toShort())

    constructor(
        from: Square,
        to: Square,
        promoteTo: PieceType
    ) : this(from.ordinal, to.ordinal, promoteTo)

    val from: Square get() = Square[(data.toInt() ushr 6) and 63]
    val to: Square get() = Square[data.toInt() and 63]

    val promoteTo: PieceType get() = PieceType.entries[(((data.toInt() ushr 12) and 3) + PieceType.KNIGHT.ordinal)]
    val type: MoveType get() = MoveType.entries[(data.toInt() ushr 14) and 3]

    fun isOk(): Boolean = this != NULL && this != NONE
}



