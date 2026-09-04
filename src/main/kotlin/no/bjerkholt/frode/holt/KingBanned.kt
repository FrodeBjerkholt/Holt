package no.bjerkholt.frode.holt

import no.bjerkholt.frode.holt.Bitboard.Companion.notLeftFile
import no.bjerkholt.frode.holt.Bitboard.Companion.notRightFile
import no.bjerkholt.frode.holt.piece.*

interface KingBannedCalculator {

    fun calculate(): Bitboard
}

class DefaultKingBannedCalculator(val board: Board, val ownSide: Side, val enemySide: Side) : KingBannedCalculator {

    override fun calculate(): Bitboard {
        val occupied = board.occupied
        val pawns = enemySide.pawns
        val bishopAndQueens = enemySide.bishops or enemySide.queens
        val rooksAndQueens = enemySide.rooks or enemySide.queens

        val ownKingSquare = ownSide.kingSquare

//        val sliderCheckers = (ownKingSquare.rookAttacks(occupied) and rooksAndQueens) or
//                (ownKingSquare.bishopAttacks(occupied) and bishopAndQueens)

        val sliderCheckers = (rooksAndQueens or bishopAndQueens) and ownSide.checkers

        return enemySide.kingSquare.kingMoves() or
                enemySide.knights.merge { it.knightMoves() } or
                enemySide.pawnsCapturesLeft(pawns and notLeftFile) or
                enemySide.pawnsCapturesRight(pawns and notRightFile) or
                bishopAndQueens.merge { it.bishopAttacks(occupied) } or
                rooksAndQueens.merge { it.rookAttacks(occupied) } or
                sliderCheckers.merge { ownKingSquare.checkBetween(it) }
    }
}