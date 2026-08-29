/*
* This file is part of Holt, an UCI chess engine written in Kotlin.
*
* Copyright (c) 2026-2026. Frode Bjerkholt &lt;frode.bjerkholt@gmail.com&gt;.
*
* This program is free software: you can redistribute it and/or modify
* it under the terms of the GNU General Public License as published by
* the Free Software Foundation, either version 3 of the License, or
* (at your option) any later version.
*
* This program is distributed in the hope that it will be useful,
* but WITHOUT ANY WARRANTY; without even the implied warranty of
* MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
* GNU General Public License for more details.
*
* You should have received a copy of the GNU General Public License
* along with this program. If not, see &lt;https://www.gnu.org/licenses/&gt;.
*/
@file:Suppress("NOTHING_TO_INLINE", "OVERRIDE_BY_INLINE")

package no.bjerkholt.frode.holt

interface Position : Board, MutableState, LegalMovesSupplier {

    val history: History

    val whiteChecks: Checks
    val blackChecks: Checks

    val whitePins: Pins
    val blackPins: Pins

    val whiteKingBanned: KingBanned
    val blackKingBanned: KingBanned

    fun make(move: Move)

    fun unmake()
}

open class DefaultPosition(
    private val state: DefaultState = DefaultState(),
    private val board: DefaultBoard = DefaultBoard(),
) : Board by board, MutableState by state, Position {

    final override val history = History()
    private val whiteMaker = MoveMaker(WhiteSide(this), BlackSide(this))
    private val blackMaker = MoveMaker(BlackSide(this), WhiteSide(this))

    final override val whiteChecks = DefaultChecks(this, WhiteSide(this), BlackSide(this))
    final override val blackChecks = DefaultChecks(this, BlackSide(this), WhiteSide(this))

    final override val whitePins = DefaultIncrementalPins(this, WhiteSide(this), BlackSide(this))
    final override val blackPins = DefaultIncrementalPins(this, BlackSide(this), WhiteSide(this))
    final override val whiteKingBanned = DefaultIncrementalKingBanned(this, WhiteSide(this), BlackSide(this))
    final override val blackKingBanned = DefaultIncrementalKingBanned(this, BlackSide(this), WhiteSide(this))

    private val whiteLegalMovesSupplier = DefaultIncrementalLegalMovesSupplier(this, WhiteSide(this), BlackSide(this))
    private val blackLegalMovesSupplier = DefaultIncrementalLegalMovesSupplier(this, BlackSide(this), WhiteSide(this))

    override fun placePiece(piece: Piece, square: Square) {
        board.placePiece(piece, square)
        whitePins.placePiece(piece, square)
        blackPins.placePiece(piece, square)
        whiteKingBanned.placePiece(piece, square)
        blackKingBanned.placePiece(piece, square)
    }

    override fun removePiece(piece: Piece, square: Square) {
        board.removePiece(piece, square)
        whitePins.removePiece(piece, square)
        blackPins.removePiece(piece, square)
        whiteKingBanned.removePiece(piece, square)
        blackKingBanned.removePiece(piece, square)
    }

    override fun make(move: Move) {
        if (isWhiteToMove()) whiteMaker.make(move) else blackMaker.make(move)
    }

    override fun unmake() {
        if (isWhiteToMove()) blackMaker.unmake() else whiteMaker.unmake()
    }

    override var enPassantSquare: Square
        get() = state.enPassantSquare
        set(value) {
            var new = Square.NONE

            if (value != Square.NONE) {
                if (value.rank == Rank.THREE) {
                    if (pawnCanEnPassantCapture(value.whitePawnForward, Piece.BLACK_PAWN)) {
                        new = value
                    }
                } else {
                    if (pawnCanEnPassantCapture(value.blackPawnForward, Piece.WHITE_PAWN)) {
                        new = value
                    }
                }
            }

            state.enPassantSquare = new
        }

    private fun pawnCanEnPassantCapture(square: Square, piece: Piece): Boolean {
        return (square.file != File.A && getPiece(square.left()) == piece) ||
                (square.file != File.H && getPiece(square.right()) == piece)
    }

    override fun toString(): String {
        return Lichess.editorURI(FEN(this))
    }

    final override inline fun getLegalMoves(): MoveList {
        return getLegalMoveSupplier().getLegalMoves()
    }

    final override inline fun getLegalMovesCount(): Long {
        return getLegalMoveSupplier().getLegalMovesCount()
    }

    final override inline fun isStale(): Boolean {
        return getLegalMoveSupplier().isStale()
    }

    fun getLegalMoveSupplier(): LegalMovesSupplier {
        return if (isWhiteToMove()) {
            whiteChecks.calculate()
            whiteLegalMovesSupplier
        } else {
            blackChecks.calculate()
            blackLegalMovesSupplier
        }
    }

    private inner class MoveMaker(val ownSide: Side, val enemySide: Side) {

        fun make(move: Move) {
            val moveType = move.type

            val historyElement =
                when (moveType) {
                    MoveType.NORMAL -> makeNormal(move)
                    MoveType.PROMOTION -> makePromotion(move)
                    MoveType.EN_PASSANT -> makeEnPassant(move)
                    else -> makeCastling(move)
                }

            history.add(historyElement)

            if (historyElement.reversable) {
                incrementHalfMoveClock()
            } else {
                resetHalfMoveClock()
            }

            if (isBlackToMove()) {
                incrementFullMoveCount()
            }

            toggleColorToMove()
        }

        fun unmake() {
            val historyElement = history.removeLast()
            fromStateValue(historyElement.stateValue)

            val move = historyElement.move

            when (move.type) {
                MoveType.NORMAL -> unmakeNormal(move, historyElement.capturedPiece)
                MoveType.PROMOTION -> unmakePromotion(move, historyElement.capturedPiece)
                MoveType.EN_PASSANT -> unmakeEnPassant(move, historyElement.capturedPiece)
                MoveType.CASTLING -> unmakeCastling(move)
            }
        }

        private fun makeNormal(move: Move): HistoryElement {
            val from = move.from
            val to = move.to
            val movedPiece = getPiece(from)
            val capturedPiece = getPiece(move.to)

            val historyElement = createHistoryElement(move, capturedPiece)

            enPassantSquare = Square.NONE
            removePiece(movedPiece, from)

            when (movedPiece.type) {
                PieceType.PAWN -> setEnPassantSquareIfDoublePush(from, to)
                PieceType.ROOK -> removeCastlingAbilityIfRookIsAffected(ownSide, from)
                PieceType.KING -> ownSide.removeCastlingRights()
                else -> {}
            }

            if (capturedPiece != Piece.NONE) {
                removePiece(capturedPiece, to)
                placePiece(movedPiece, to)
                if (capturedPiece.type == PieceType.ROOK) {
                    removeCastlingAbilityIfRookIsAffected(enemySide, to)
                }

                return historyElement
            }

            placePiece(movedPiece, to)

            when (movedPiece.type) {
                PieceType.QUEEN,
                PieceType.KNIGHT -> return historyElement.makeReverable()

                PieceType.ROOK,
                PieceType.KING ->
                    if (castlingAbilities != historyElement.stateValue.castlingAbilities) {
                        return historyElement.makeReverable()
                    }

                else -> {}
            }

            return historyElement
        }

        private fun unmakeNormal(move: Move, capturedPiece: Piece) {
            unmakeNormal(move)

            if (capturedPiece != Piece.NONE) {
                placePiece(capturedPiece, move.to)
            }
        }

        private fun unmakeNormal(move: Move) {
            val from = move.from
            val to = move.to
            val movedPiece = getPiece(to)
            removePiece(movedPiece, to)
            placePiece(movedPiece, from)
        }

        private fun setEnPassantSquareIfDoublePush(from: Square, to: Square) {
            if (from.rank == ownSide.pawnsFirstRank && to.rank == ownSide.pawnsPushToRank) {
                enPassantSquare = ownSide.pawnForward(from)
            }
        }

        private fun makePromotion(move: Move): HistoryElement {
            val to = move.to
            val from = move.from
            val movedPiece = getPiece(from)
            val capturedPiece = getPiece(to)

            val historyElement = createHistoryElement(move, capturedPiece)

            if (capturedPiece != Piece.NONE) {
                removePiece(capturedPiece, to)

                if (capturedPiece.type == PieceType.ROOK) {
                    removeCastlingAbilityIfRookIsAffected(enemySide, to)
                }
            }

            removePiece(movedPiece, from)
            placePiece(move.promoteTo color colorToMove, to)
            enPassantSquare = Square.NONE
            return historyElement
        }

        private fun unmakePromotion(move: Move, capturedPiece: Piece) {
            placePiece(ownSide.pawnType, move.from)
            removePiece(move.promoteTo.color(colorToMove), move.to)
            if (capturedPiece != Piece.NONE) {
                placePiece(capturedPiece, move.to)
            }
        }

        private fun makeEnPassant(move: Move): HistoryElement {
            movePiece(move.from, move.to)
            val pawn = enemySide.pawnType
            val historyElement = createHistoryElement(move, pawn)
            removePiece(pawn, ownSide.enPassantTarget)
            enPassantSquare = Square.NONE
            return historyElement
        }

        private fun unmakeEnPassant(move: Move, capturedPiece: Piece) {
            movePiece(move.to, move.from)
            placePiece(capturedPiece, ownSide.pawnBackward(enPassantSquare))
        }

        private fun makeCastling(move: Move): HistoryElement {
            when (move.to.file) {
                File.G -> ownSide.castleKingSide()
                File.C -> ownSide.castleQueenSide()
                else -> throw IllegalArgumentException("Illegal castling square!")
            }

            val historyElement = createHistoryElement(move, Piece.NONE)
            enPassantSquare = Square.NONE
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

        private fun removeCastlingAbilityIfRookIsAffected(side: Side, square: Square) {
            when (square) {
                side.kingSideRookSquare -> side.removeKingSideCastlingRights()
                side.queenSideRookSquare -> side.removeQueenSideCastlingRights()
                else -> {}
            }
        }

        private inline fun createHistoryElement(move: Move, capturedPiece: Piece): HistoryElement =
            HistoryElement(toStateValue(), move, capturedPiece)
    }
}
