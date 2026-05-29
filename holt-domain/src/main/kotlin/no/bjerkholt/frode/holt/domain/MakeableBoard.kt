package no.bjerkholt.frode.holt.domain

import no.bjerkholt.frode.holt.domain.DefaultMakeableBoard

interface MakeableBoard : StatefulBoard {

    fun make(move: Move)

    fun unmake()
}

class DefaultMakeableBoard(
    val board: DefaultStatefulBoard = DefaultStatefulBoard(),
    val startingPosition: StartingPosition = StartingPosition()
) : MakeableBoard, StatefulBoard by board {

    private val history: MutableList<HistoryElement> = emptyList<HistoryElement>().toMutableList()

    override fun make(move: Move) {
        val historyElement = when (move.type) {
            MoveType.NORMAL -> makeNormal(move)
            MoveType.PROMOTION -> makePromotion(move)
            MoveType.EN_PASSANT -> makeEnPassant(move)
            MoveType.CASTLING -> makeCastling(move)
        }

        if (historyElement is IrreversibleHistoryElement) {
            halfMoveClock = 0
        } else {
            halfMoveClock++
        }

        history.add(historyElement)

        if (colorToMove == Color.WHITE) {
            colorToMove = Color.BLACK
        } else {
            colorToMove = Color.WHITE
            fullMoveCount++
        }
    }

    override fun unmake() {
        if (colorToMove == Color.WHITE) {
            fullMoveCount--
            colorToMove = Color.BLACK
        } else {
            colorToMove = Color.WHITE
        }

        val historyElement = history.removeLast()
        val move = historyElement.move
        enPassantSquare = historyElement.enPassantSquare

        if (historyElement is IrreversibleHistoryElement) {
            castlingAbilities = historyElement.castlingAbilities
            halfMoveClock = historyElement.halfMoveClock

            when (move.type) {
                MoveType.NORMAL -> unmakeNormal(move, historyElement.capturedPiece)
                MoveType.PROMOTION -> unmakePromotion(move, historyElement.capturedPiece)
                MoveType.EN_PASSANT -> unmakeEnPassant(move, historyElement.capturedPiece!!)
                MoveType.CASTLING -> unmakeCastling(move)
            }
        } else {
            halfMoveClock--
            unmakeNormal(move)
        }
    }

    private fun makeNormal(move: Move): HistoryElement {
        val from = move.from
        val to = move.to
        val movedPiece = getPiece(from) ?: throw IllegalArgumentException("No piece at from square!")
        val capturedPiece = getPiece(move.to)

        if (movedPiece.type == PieceType.PAWN) {
            setEnPassantSquareIfDoublePush(from, to)
            return createIrreversibleHistoryElement(move, capturedPiece)
        } else if (movedPiece.type == PieceType.ROOK) {
            removeCastlingAbilityIfRookIsAffected(from)
        }

        if (capturedPiece != null) {
            removePiece(capturedPiece, to);
            placePiece(movedPiece, to)
            if (capturedPiece.type == PieceType.ROOK) {
                removeCastlingAbilityIfRookIsAffected(to)
            }
            return createIrreversibleHistoryElement(move, capturedPiece)
        }

        placePiece(movedPiece, to)
        return ReversibleHistoryElement(move, enPassantSquare)
    }

    private inline fun unmakeNormal(move: Move, capturedPiece: Piece?) {
        unmakeNormal(move)
        capturedPiece?.let { placePiece(it, move.to) }
    }

    private inline fun unmakeNormal(move: Move) {
        val from = move.from
        val to = move.to
        val movedPiece = getPiece(to) ?: throw IllegalArgumentException("No piece at to square!")
        removePiece(movedPiece, to)
        placePiece(movedPiece, from)
    }

    private fun setEnPassantSquareIfDoublePush(from: Square, to: Square) {
        if (colorToMove == Color.WHITE) {
            if (from.rank == Rank.TWO && to.rank == Rank.FOUR) {
                enPassantSquare = from.up()
            }
        } else {
            if (from.rank == Rank.SEVEN && to.rank == Rank.FIVE) {
                enPassantSquare = from.down()
            }
        }
    }

    private fun makePromotion(move: Move): HistoryElement {
        val to = move.to
        val from = move.from
        val movedPiece = getPiece(from) ?: throw IllegalArgumentException("No piece at from square!")
        val capturedPiece = getPiece(to);

        if (capturedPiece != null) {
            removePiece(capturedPiece, to)

            if (capturedPiece.type == PieceType.ROOK) {
                removeCastlingAbilityIfRookIsAffected(to)
            }
        }

        removePiece(movedPiece, from)
        placePiece(move.promoteTo color colorToMove, to)
        return createIrreversibleHistoryElement(move, capturedPiece)
    }

    private fun unmakePromotion(move: Move, capturedPiece: Piece?) {
        placePiece(if (colorToMove == Color.WHITE) Piece.WHITE_PAWN else Piece.BLACK_PAWN, move.from)
        capturedPiece?.let { placePiece(it, move.to) }
    }

    private fun makeEnPassant(move: Move): HistoryElement {
        movePiece(move.from, move.to)
        val pawn = if (colorToMove == Color.WHITE) Piece.BLACK_PAWN else Piece.WHITE_PAWN
        removePiece(pawn, enPassantTarget ?: throw IllegalArgumentException("No en passant target!"))
        return createIrreversibleHistoryElement(move, pawn)
    }

    private fun unmakeEnPassant(move: Move, capturedPiece: Piece) {
        movePiece(move.to, move.from)
        placePiece(capturedPiece, enPassantTarget ?: throw IllegalArgumentException("No en passant target!"))
    }

    private fun makeCastling(move: Move): HistoryElement {
        val to = move.to
        if (colorToMove == Color.WHITE) {
            placePiece(Piece.WHITE_KING, to)
            when (to) {
                Square.G1 -> movePiece(startingPosition.whiteKingSideRookSquare, Square.F1)
                Square.C1 -> movePiece(startingPosition.whiteQueenSideRookSquare, Square.D1)
                else -> throw IllegalArgumentException("Illegal castling square!")
            }
            castlingAbilities -= CastlingAbilities.WHITE
        } else {
            placePiece(Piece.BLACK_KING, to)
            when (to) {
                Square.G8 -> movePiece(startingPosition.blackKingSideRookSquare, Square.F8)
                Square.C8 -> movePiece(startingPosition.blackQueenSideRookSquare, Square.D8)
                else -> throw IllegalArgumentException("Illegal castling square!")
            }
            castlingAbilities -= CastlingAbilities.BLACK
        }
        return createIrreversibleHistoryElement(move, null)
    }

    private fun unmakeCastling(move: Move) {
        val from = move.from
        val to = move.to
        if (colorToMove == Color.WHITE) {
            when (to) {
                Square.G1 -> movePiece(Square.F1, startingPosition.whiteKingSideRookSquare)
                Square.C1 -> movePiece(Square.D1, startingPosition.whiteQueenSideRookSquare)
                else -> throw IllegalArgumentException("Illegal castling square!")
            }
            placePiece(Piece.WHITE_KING, from)
        } else {
            when (to) {
                Square.G8 -> movePiece(Square.F8, startingPosition.blackKingSideRookSquare)
                Square.C8 -> movePiece(Square.D8, startingPosition.blackQueenSideRookSquare)
                else -> throw IllegalArgumentException("Illegal castling square!")
            }
            placePiece(Piece.BLACK_KING, from)
        }
    }

    private inline fun removeCastlingAbilityIfRookIsAffected(square: Square) {
        if (colorToMove == Color.WHITE) {
            if (square == startingPosition.whiteKingSideRookSquare) {
                castlingAbilities -= CastlingAbility.WHITE_KING_SIDE
            } else if (square == startingPosition.whiteQueenSideRookSquare) {
                castlingAbilities -= CastlingAbility.WHITE_QUEEN_SIDE
            }
        } else {
            if (square == startingPosition.blackKingSideRookSquare) {
                castlingAbilities -= CastlingAbility.BLACK_KING_SIDE
            } else if (square == startingPosition.blackQueenSideRookSquare) {
                castlingAbilities -= CastlingAbility.BLACK_QUEEN_SIDE
            }
        }
    }

    private inline fun createIrreversibleHistoryElement(move: Move, capturedPiece: Piece?): HistoryElement =
        IrreversibleHistoryElement(move, enPassantSquare, capturedPiece, castlingAbilities, halfMoveClock)
}

private interface HistoryElement {
    val move: Move
    val enPassantSquare: Square?
}

private data class ReversibleHistoryElement(
    override val move: Move,
    override val enPassantSquare: Square?,
) : HistoryElement

private data class IrreversibleHistoryElement(
    override val move: Move,
    override val enPassantSquare: Square?,
    val capturedPiece: Piece? = null,
    val castlingAbilities: CastlingAbilities,
    val halfMoveClock: Int
) : HistoryElement
