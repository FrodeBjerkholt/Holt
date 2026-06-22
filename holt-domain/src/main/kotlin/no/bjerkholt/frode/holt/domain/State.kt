package no.bjerkholt.frode.holt.domain

interface State {

    var colorToMove: Color
    var castlingAbilities: CastlingAbilities
    var enPassantSquare: Square?
    var halfMoveClock: Int
    var fullMoveCount: Int

    fun isWhiteToMove(): Boolean
    fun isBlackToMove(): Boolean
    fun toggleColorToMove()
}

open class DefaultState(
    var whiteToMove: Boolean = true,
    override var castlingAbilities: CastlingAbilities = CastlingAbilities.NONE,
    override var enPassantSquare: Square? = null,
    override var halfMoveClock: Int = 0,
    override var fullMoveCount: Int = 1,
) : State {
    override var colorToMove: Color
        get() = if (whiteToMove) Color.WHITE else Color.BLACK
        set(value) {
            whiteToMove = value == Color.WHITE
        }

    final override inline fun isWhiteToMove(): Boolean = whiteToMove
    final override inline fun isBlackToMove(): Boolean = !whiteToMove
    final override inline fun toggleColorToMove() {
        whiteToMove = !whiteToMove
    }
}


