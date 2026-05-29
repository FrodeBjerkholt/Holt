package no.bjerkholt.frode.holt.domain

import no.bjerkholt.frode.holt.domain.DefaultMakeableBoard

interface StatefulBoard : Board, State {


}

data class DefaultStatefulBoard(private val board: DefaultBoard = DefaultBoard(), private val state: DefaultState = DefaultState()) :
    StatefulBoard,
    Board by board, State by state {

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
