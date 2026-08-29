package no.bjerkholt.frode.holt

import no.bjerkholt.frode.holt.Bitboard.Companion.notLeftFile
import no.bjerkholt.frode.holt.Bitboard.Companion.notRightFile
import no.bjerkholt.frode.holt.piece.*

interface KingBanned {

    val bitboard: Bitboard
}

interface IncrementalKingBanned : KingBanned {

    fun placePiece(piece: Piece, square: Square)

    fun removePiece(piece: Piece, square: Square)
}

class DefaultIncrementalKingBanned(val board: Board, val ownSide: Side, val enemySide: Side) : IncrementalKingBanned  {

    private var _bitboard = Bitboard()

    private val operators: Array<(Bitboard) -> Bitboard> = arrayOf(
        {
            val pawns = enemySide.pawns
            enemySide.pawnsCapturesLeft(pawns and notLeftFile) or enemySide.pawnsCapturesRight(pawns and notRightFile)
        },
        { enemySide.knights.merge { it.knightMoves() } },
        { enemySide.bishops.merge { it.bishopAttacks(board.occupied) } },
        { enemySide.rooks.merge { it.rookAttacks(board.occupied) } },
        { enemySide.queens.merge { it.queenAttacks(board.occupied) } },
        { enemySide.kingSquare.kingMoves() },
    )
    private val banned: BitboardArray = BitboardArray(6)
    private var recalculate = true

    override fun placePiece(piece: Piece, square: Square) {
        recalculate = true
    }

    override fun removePiece(piece: Piece, square: Square) {
        recalculate = true
    }

    override val bitboard: Bitboard
        get() {
            if (recalculate) {
                _bitboard = calculateKingBanned()
                recalculate = false
            }
            return _bitboard
        }

    fun calculateKingBanned(): Bitboard {
        val occupied = board.occupied
        val pawns = enemySide.pawns
        val bishopAndQueens = enemySide.bishops or enemySide.queens
        val rooksAndQueens = enemySide.rooks or enemySide.queens

        val ownKingSquare = ownSide.kingSquare

        val sliderCheckers = (ownKingSquare.rookAttacks(occupied) and rooksAndQueens) or
                (ownKingSquare.bishopAttacks(occupied) and bishopAndQueens)

        return enemySide.kingSquare.kingMoves() or
                enemySide.knights.merge { it.knightMoves() } or
                enemySide.pawnsCapturesLeft(pawns and notLeftFile) or
                enemySide.pawnsCapturesRight(pawns and notRightFile) or
                bishopAndQueens.merge { it.bishopAttacks(occupied) } or
                rooksAndQueens.merge { it.rookAttacks(occupied) } or
                sliderCheckers.merge { ownKingSquare.checkBetween(it) }
    }
}