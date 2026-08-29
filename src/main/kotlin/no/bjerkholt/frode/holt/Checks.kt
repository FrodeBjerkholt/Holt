package no.bjerkholt.frode.holt

import no.bjerkholt.frode.holt.Bitboard.Companion.notLeftFile
import no.bjerkholt.frode.holt.Bitboard.Companion.notRightFile
import no.bjerkholt.frode.holt.piece.bishopAttacks
import no.bjerkholt.frode.holt.piece.knightMoves
import no.bjerkholt.frode.holt.piece.pinBetween
import no.bjerkholt.frode.holt.piece.rookAttacks

interface Checks {

    val checkers: Bitboard
    val mask: Bitboard
}

class DefaultChecks(
    private val board: Board,
    private val ownSide: Side,
    private val enemySide: Side,
) : Checks {

    override var checkers: Bitboard = Bitboard()
    override var mask: Bitboard = Bitboard()

    fun calculate() {
        val ownKingSquare = ownSide.kingSquare

        checkers =
            (enemySide.pawns and (ownSide.pawnsCapturesLeft(ownSide.king and notLeftFile) or ownSide.pawnsCapturesRight(
                ownSide.king and notRightFile
            ))) or
                    (enemySide.knights and ownSide.kingSquare.knightMoves()) or
                    ((enemySide.bishops or enemySide.queens) and ownKingSquare.bishopAttacks(board.occupied)) or
                    ((enemySide.rooks or enemySide.queens) and ownKingSquare.rookAttacks(board.occupied))


        mask = if (checkers.isEmpty()) {
            Bitboard.full
        } else {
            val count = checkers.countOneBits()

            if (count >= 2) {
                Bitboard.empty
            } else {
                val sliderCheckers = (board.bishops or board.rooks or board.queens) and checkers
                if (sliderCheckers.isNotEmpty()) ownSide.kingSquare.pinBetween(sliderCheckers.first())
                else checkers
            }
        }
    }
}

