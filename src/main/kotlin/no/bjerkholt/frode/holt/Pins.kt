@file:Suppress("NOTHING_TO_INLINE")

package no.bjerkholt.frode.holt

import no.bjerkholt.frode.holt.piece.*

interface PinsCalculator {
    fun calculateStraight(): Bitboard
    fun calculateDiagonal(): Bitboard
}

class DefaultPinsCalculator(
    private val board: Board,
    private val ownSide: Side,
    private val enemySide: Side
) : PinsCalculator {

    override fun calculateDiagonal(): Bitboard {
        val sliders = enemySide.bishops or enemySide.queens
        val ownKingSquare = ownSide.kingSquare

        return if ((ownKingSquare.bishopMoves() and sliders).isNotEmpty()) {
            calculatePinned(
                ownKingSquare.bishopXRay(board.occupied) and sliders,
                ownSide.pieces or ownSide.enPassantTargetBit
            )
        } else Bitboard()
    }

    override fun calculateStraight(): Bitboard {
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

