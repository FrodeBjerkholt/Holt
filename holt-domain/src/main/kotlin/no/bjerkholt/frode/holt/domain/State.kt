package no.bjerkholt.frode.holt.domain

interface State {

    var colorToMove: Color
    var castlingAbilities: CastlingAbilities
    var enPassantSquare: Square?
    var halfMoveClock: Int
    var fullMoveCount: Int
    val enPassantTarget: Square? get() = if (colorToMove == Color.WHITE) enPassantSquare?.down() else enPassantSquare?.up()
}

data class DefaultState(
    override var colorToMove: Color = Color.WHITE,
    override var castlingAbilities: CastlingAbilities = CastlingAbilities.NONE,
    override var enPassantSquare: Square? = null,
    override var halfMoveClock: Int = 0,
    override var fullMoveCount: Int = 1,
) : State


