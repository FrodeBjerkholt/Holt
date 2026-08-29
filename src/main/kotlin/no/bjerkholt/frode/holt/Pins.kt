package no.bjerkholt.frode.holt

import no.bjerkholt.frode.holt.piece.*

interface Pins {

    val straight: Bitboard
    val diagonal: Bitboard
}

interface IncrementalPins : Pins {
    fun placePiece(piece: Piece, square: Square)

    fun removePiece(piece: Piece, square: Square)
}

class DefaultIncrementalPins(
    private val board: Board,
    private val ownSide: Side,
    private val enemySide: Side
) : IncrementalPins {
    private var _straight = Bitboard()
    private var _diagonal = Bitboard()
    private var recalculateStraight = true
    private var recalculateDiagonal = true

    override fun placePiece(piece: Piece, square: Square) {
        recalculateStraight = true
        recalculateDiagonal = true
    }

    override fun removePiece(piece: Piece, square: Square) {
        recalculateStraight = true
        recalculateDiagonal = true
    }

    override val straight: Bitboard
        get() {
            if (recalculateStraight) {
                _straight = calculateStraight()
                recalculateStraight = false
            }
            return _straight
        }
    override val diagonal: Bitboard
        get() {
            if (recalculateDiagonal) {
                _diagonal = calculateDiagonal()
                recalculateDiagonal = false
            }
            return _diagonal
        }

    private fun calculateDiagonal(): Bitboard {
        val sliders = enemySide.bishops or enemySide.queens
        val ownKingSquare = ownSide.kingSquare

        return if ((ownKingSquare.bishopMoves() and sliders).isNotEmpty()) {
            calculatePinned(
                ownKingSquare.bishopXRay(board.occupied) and sliders,
                ownSide.pieces or ownSide.enPassantTargetBit
            )
        } else Bitboard()
    }

    private fun calculateStraight(): Bitboard {
        val sliders = enemySide.rooks or enemySide.queens
        val ownKingSquare = ownSide.kingSquare

        return if ((ownKingSquare.rookMoves() and sliders).isNotEmpty()) {
            calculatePinned(ownKingSquare.rookXRay(board.occupied) and sliders, ownSide.pieces)
        } else Bitboard()
    }

    private inline fun calculatePinned(bitboard: Bitboard, ownPieces: Bitboard): Bitboard {
        return bitboard.merge {
            val pin = ownSide.kingSquare.pinBetween(it)
            if ((pin and ownPieces).isNotEmpty()) pin else Bitboard()
        }
    }
}

