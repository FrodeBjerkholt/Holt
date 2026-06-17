package no.bjerkholt.frode.holt.domain

interface Makeable {

    fun make(move: Move)

    fun unmake()
}

class DefaultMakeable(val board: StatefulBoard) : Makeable {
    private val history: MutableList<HistoryElement> = emptyList<HistoryElement>().toMutableList()
    private val whiteMaker = MoveMaker(board.whiteSide)
    private val blackMaker = MoveMaker(board.blackSide)

    override fun make(move: Move) {
        if (board.isWhiteToMove()) whiteMaker.make(move) else blackMaker.make(move)
    }

    override fun unmake() {
        if (board.isWhiteToMove()) blackMaker.unmake() else whiteMaker.unmake()
    }

    private inner class MoveMaker(val ownSide: BoardSide) {

        fun make(move: Move) {
            val historyElement = when (move.type) {
                MoveType.NORMAL -> makeNormal(move)
                MoveType.PROMOTION -> makePromotion(move)
                MoveType.EN_PASSANT -> makeEnPassant(move)
                MoveType.CASTLING -> makeCastling(move)
            }

            history.add(historyElement)

            if (historyElement.irreverible) {
                board.halfMoveClock = 0
            } else {
                board.halfMoveClock++
            }

            if (board.isBlackToMove()) {
                board.fullMoveCount++
            }

            board.toggleColorToMove()
        }

        fun unmake() {
            board.toggleColorToMove()

            if (board.isBlackToMove()) {
                board.fullMoveCount--
            }

            val historyElement = history.removeLast()
            val move = historyElement.move

            if (historyElement.irreverible) {
                when (move.type) {
                    MoveType.NORMAL -> unmakeNormal(move, historyElement.capturedPiece)
                    MoveType.PROMOTION -> unmakePromotion(move, historyElement.capturedPiece)
                    MoveType.EN_PASSANT -> unmakeEnPassant(move, historyElement)
                    MoveType.CASTLING -> unmakeCastling(move)
                }

                board.castlingAbilities = historyElement.castlingAbilities
                board.halfMoveClock = historyElement.halfMoveClock

            } else {
                board.halfMoveClock--
                unmakeNormal(move)
            }

            board.enPassantSquare = historyElement.enPassantSquare
        }

        private fun makeNormal(move: Move): HistoryElement {
            val from = move.from
            val to = move.to
            val movedPiece = board.getPiece(from) ?: throw IllegalArgumentException("No piece at from square!")
            val capturedPiece = board.getPiece(move.to)

            val historyElement = createIrreversibleHistoryElement(move, capturedPiece)

            board.enPassantSquare = null
            board.removePiece(movedPiece, from)

            when (movedPiece.type) {
                PieceType.PAWN -> setEnPassantSquareIfDoublePush(from, to)
                PieceType.ROOK -> removeCastlingAbilityIfRookIsAffected(from)
                PieceType.KING -> ownSide.removeCastlingRights()
                else -> {}
            }

            if (capturedPiece != null) {
                board.removePiece(capturedPiece, to)
                board.placePiece(movedPiece, to)
                if (capturedPiece.type == PieceType.ROOK) {
                    removeCastlingAbilityIfRookIsAffected(to)
                }
            } else {
                board.placePiece(movedPiece, to)
                when (movedPiece.type) {
                    PieceType.QUEEN, PieceType.KNIGHT -> historyElement.irreverible = false
                    PieceType.ROOK, PieceType.KING -> historyElement.irreverible =
                        board.castlingAbilities != historyElement.castlingAbilities

                    else -> {}
                }
            }

            return historyElement
        }

        private fun unmakeNormal(move: Move, capturedPiece: Piece?) {
            unmakeNormal(move)
            capturedPiece?.let { board.placePiece(it, move.to) }
        }

        private fun unmakeNormal(move: Move) {
            val from = move.from
            val to = move.to
            val movedPiece = board.getPiece(to) ?: throw IllegalArgumentException("No piece at $to!")
            board.removePiece(movedPiece, to)
            board.placePiece(movedPiece, from)
        }

        private fun setEnPassantSquareIfDoublePush(from: Square, to: Square) {
            val own = ownSide
            if (from.rank == own.pawnsFirstRank && to.rank == own.pawnsPushToRank) {
                board.enPassantSquare = own.pawnForward(from)
            }
        }

        private fun makePromotion(move: Move): HistoryElement {
            val to = move.to
            val from = move.from
            val movedPiece = board.getPiece(from) ?: throw IllegalArgumentException("No piece at $from!")
            val capturedPiece = board.getPiece(to)

            val historyElement = createIrreversibleHistoryElement(move, capturedPiece)

            if (capturedPiece != null) {
                board.removePiece(capturedPiece, to)

                if (capturedPiece.type == PieceType.ROOK) {
                    removeCastlingAbilityIfRookIsAffected(to)
                }
            }

            board.removePiece(movedPiece, from)
            board.placePiece(move.promoteTo color board.colorToMove, to)
            board.enPassantSquare = null
            return historyElement
        }

        private fun unmakePromotion(move: Move, capturedPiece: Piece?) {
            board.placePiece(if (board.isWhiteToMove()) Piece.WHITE_PAWN else Piece.BLACK_PAWN, move.from)
            capturedPiece?.let { board.placePiece(it, move.to) }
        }

        private fun makeEnPassant(move: Move): HistoryElement {
            board.movePiece(move.from, move.to)
            val pawn = if (board.isWhiteToMove()) Piece.BLACK_PAWN else Piece.WHITE_PAWN
            val historyElement = createIrreversibleHistoryElement(move, pawn)
            board.removePiece(pawn, ownSide.enPassantTarget ?: throw IllegalArgumentException("No en passant target!"))
            board.enPassantSquare = null
            return historyElement
        }

        private fun unmakeEnPassant(move: Move, historyElement: HistoryElement) {
            board.movePiece(move.to, move.from)
            board.placePiece(
                historyElement.capturedPiece ?: throw IllegalArgumentException("No en captured piece!"),
                ownSide.pawnBackward(
                    historyElement.enPassantSquare ?: throw IllegalArgumentException("No en passant target!")
                )
            )
        }

        private fun makeCastling(move: Move): HistoryElement {
            when (move.to.file) {
                File.G -> ownSide.castleKingSide()
                File.C -> ownSide.castleQueenSide()
                else -> throw IllegalArgumentException("Illegal castling square!")
            }

            val historyElement = createIrreversibleHistoryElement(move, null)
            board.enPassantSquare = null
            ownSide.removeCastlingRights()
            return historyElement
        }

        private fun unmakeCastling(move: Move) {
            when (move.to.file) {
                File.G -> ownSide.reverseCastleKingSide()
                File.C -> ownSide.reverseCastleQueenSide()
                else -> throw IllegalArgumentException("Illegal castling square!")
            }
        }

        private fun removeCastlingAbilityIfRookIsAffected(square: Square) {
            val own = ownSide

            when (square) {
                own.kingSideRookSquare -> own.removeKingSideCastlingRights()
                own.queenSideRookSquare -> own.removeQueenSideCastlingRights()
                else -> {}
            }
        }

        private fun createIrreversibleHistoryElement(move: Move, capturedPiece: Piece?): HistoryElement =
            HistoryElement(
                move,
                board.enPassantSquare,
                capturedPiece,
                board.castlingAbilities,
                board.halfMoveClock,
                true
            )
    }
}


private data class HistoryElement(
    val move: Move,
    val enPassantSquare: Square?,
    val capturedPiece: Piece?,
    val castlingAbilities: CastlingAbilities,
    val halfMoveClock: Int,
    var irreverible: Boolean
)
