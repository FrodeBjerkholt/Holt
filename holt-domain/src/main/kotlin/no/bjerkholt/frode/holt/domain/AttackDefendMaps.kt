package no.bjerkholt.frode.holt.domain

import no.bjerkholt.frode.holt.domain.piece.*

interface AttackDefendMaps {

    fun getAttacksFrom(square: Square): Bitboard
    fun getAttacksTo(square: Square): Bitboard
}

interface IncrementalAttackDefendMaps : AttackDefendMaps {

    fun placePiece(
        piece: Piece,
        square: Square
    )

    fun removePiece(
        piece: Piece,
        square: Square
    )
}

class DefaultIncrementalAttackDefendMaps(val board: StatefulBoard) : IncrementalAttackDefendMaps {

    private val squareAttacks: Array<Attacks> = Array(64) { Attacks() }

    override fun placePiece(
        piece: Piece,
        square: Square
    ) {
        val attacks = squareAttacks[square.ordinal]
        attacks.piece = piece
        attacks.to = getAttacksTo(piece, square)
        updateAffected(attacks, square)
    }

    override fun removePiece(
        piece: Piece,
        square: Square
    ) {
        val attacks = squareAttacks[square.ordinal]
        attacks.piece = null
        updateAffected(attacks, square)
        attacks.to = Bitboard()
    }

    private fun updateAffected(
        attacks: Attacks,
        square: Square
    ) {
        ((attacks.from or attacks.to) and board.occupied)
            .forEach { bit ->
                val index = bit.index
                val attacks = squareAttacks[index]
                val sq = Square[index]
                val after = getAttacksTo(attacks.piece!!, sq)
                val diff = attacks.to xor after
                diff.forEach { toggleAttackFrom(it, sq) }
                attacks.to = after
            }

        attacks.to.forEach { toggleAttackFrom(it, square) }
    }

    private fun toggleAttackFrom(bit: Bit, from: Square) {
        val index = bit.index
        val attacks = squareAttacks[index]
        attacks.from = attacks.from xor from.bit
    }

    private fun getAttacksTo(
        piece: Piece,
        square: Square
    ): Bitboard {
        return when (piece.type) {
            PieceType.PAWN -> square.pawnAttacks(board.colorToMove)
            PieceType.KNIGHT -> square.knightMoves()
            PieceType.BISHOP -> square.bishopAttacks(board.occupied)
            PieceType.ROOK -> square.rookAttacks(board.occupied)
            PieceType.QUEEN -> square.queenAttacks(board.occupied)
            PieceType.KING -> square.kingMoves()
        }
    }

    override fun getAttacksFrom(square: Square): Bitboard {
        return squareAttacks[square.ordinal].from
    }

    override fun getAttacksTo(square: Square): Bitboard {
        return squareAttacks[square.ordinal].to
    }

    private class Attacks(
        var piece: Piece? = null,
        var to: Bitboard = Bitboard(),
        var from: Bitboard = Bitboard(),
    )
}