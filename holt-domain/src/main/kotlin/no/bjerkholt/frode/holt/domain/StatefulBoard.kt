package no.bjerkholt.frode.holt.domain

interface StatefulBoard : Board, State {

    val whiteSide: BoardSide
    val blackSide: BoardSide

    fun ownSide(): BoardSide = if (isWhiteToMove()) whiteSide else blackSide
    fun enemySide(): BoardSide = if (isWhiteToMove()) blackSide else whiteSide
}

open class DefaultStatefulBoard(private val state: DefaultState = DefaultState()) :
    DefaultBoard(), State by state, StatefulBoard {

    override val whiteSide = WhiteBoardSide(this)
    override val blackSide = BlackBoardSide(this)

    override var enPassantSquare: Square?
        get() = state.enPassantSquare
        set(value) {
            var new: Square? = null

            if (value != null) {
                if (value.rank == Rank.THREE) {
                    val to = value.up()
                    if (to != null && pawnCanEnPassantCapture(to, Piece.BLACK_PAWN)) {
                        new = value
                    }
                } else {
                    val to = value.down()
                    if (to != null && pawnCanEnPassantCapture(to, Piece.WHITE_PAWN)) {
                        new = value
                    }
                }
            }

            state.enPassantSquare = new
        }

    private fun pawnCanEnPassantCapture(square: Square, piece: Piece): Boolean {
        square.left()?.let {
            if (getPiece(it) == piece) {
                return true
            }
        }
        square.right()?.let {
            if (getPiece(it) == piece) {
                return true
            }
        }
        return false
    }

    override fun toString(): String {
        return Lichess.editorURI(FEN(this)).toString()
    }

}
