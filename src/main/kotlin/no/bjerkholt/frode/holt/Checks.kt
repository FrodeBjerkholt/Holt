package no.bjerkholt.frode.holt

import no.bjerkholt.frode.holt.Bitboard.Companion.notLeftFile
import no.bjerkholt.frode.holt.Bitboard.Companion.notRightFile
import no.bjerkholt.frode.holt.piece.bishopAttacks
import no.bjerkholt.frode.holt.piece.knightMoves
import no.bjerkholt.frode.holt.piece.pinBetween
import no.bjerkholt.frode.holt.piece.rookAttacks

interface CheckCalculator {

    fun calculateCheckers(): Bitboard
    fun calculateCheckMask(checkers: Bitboard): Bitboard
}

class DefaultCheckCalculator(
    private val board: Board,
    private val ownSide: Side,
    private val enemySide: Side,
) : CheckCalculator {

    override fun calculateCheckers(): Bitboard {
        val ownKingSquare = ownSide.kingSquare

        return (enemySide.pawns and (ownSide.pawnsCapturesLeft(ownSide.king and notLeftFile) or ownSide.pawnsCapturesRight(
            ownSide.king and notRightFile
        ))) or
                (enemySide.knights and ownSide.kingSquare.knightMoves()) or
                ((enemySide.bishops or enemySide.queens) and ownKingSquare.bishopAttacks(board.occupied)) or
                ((enemySide.rooks or enemySide.queens) and ownKingSquare.rookAttacks(board.occupied))
    }

    override fun calculateCheckMask(checkers: Bitboard): Bitboard {
        return if (checkers.isEmpty()) {
            Bitboard.full
        } else {
            val sliderCheckers = (board.bishops or board.rooks or board.queens) and checkers
            if (sliderCheckers.isNotEmpty()) ownSide.kingSquare.pinBetween(sliderCheckers.first())
            else checkers
        }
    }
}

