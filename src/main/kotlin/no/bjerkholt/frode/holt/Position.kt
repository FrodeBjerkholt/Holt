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

interface Position : Board, MutableState {

    val ownSide: Side
    val enemySide: Side

    val history: History

    val whiteCheckers: Bitboard
    val blackCheckers: Bitboard

    val whiteCheckMask: Bitboard
    val blackCheckMask: Bitboard

    val whiteStraightPins: Bitboard
    val blackStraightPins: Bitboard

    val whiteDiagonalPins: Bitboard
    val blackDiagonalPins: Bitboard

    val whiteKingBanned: Bitboard
    val blackKingBanned: Bitboard

    val whiteLegalMoves: LegalMoves
    val blackLegalMoves: LegalMoves

    fun make(move: Move)

    fun unmake()

    fun calculate()
}

open class DefaultPosition(
    private val state: DefaultState = DefaultState(),
    private val board: DefaultBoard = DefaultBoard(),
) : Board by board, MutableState by state, Position {

    val whiteSide: Side = WhiteSide(this)
    val blackSide: Side = BlackSide(this)

    final override var ownSide: Side = whiteSide
    final override var enemySide: Side = blackSide

    final override val history = History()

    override var whiteCheckers: Bitboard = Bitboard()
    override var blackCheckers: Bitboard = Bitboard()
    override var whiteCheckMask: Bitboard = Bitboard()
    override var blackCheckMask: Bitboard = Bitboard()

    private val whiteCheckCalculator = DefaultCheckCalculator(this, whiteSide, blackSide)
    private val blackCheckCalculator = DefaultCheckCalculator(this, blackSide, whiteSide)

    override var whiteStraightPins: Bitboard = Bitboard()
    override var blackStraightPins: Bitboard = Bitboard()
    override var whiteDiagonalPins: Bitboard = Bitboard()
    override var blackDiagonalPins: Bitboard = Bitboard()

    private val whitePinsCalculator = DefaultPinsCalculator(this, whiteSide, blackSide)
    private val blackPinsCalculator = DefaultPinsCalculator(this, blackSide, whiteSide)

    override var whiteKingBanned: Bitboard = Bitboard()
    override var blackKingBanned: Bitboard = Bitboard()

    private val whiteKingBannedCalculator = DefaultKingBannedCalculator(this, whiteSide, blackSide)
    private val blackKingBannedCalculator = DefaultKingBannedCalculator(this, blackSide, whiteSide)

    final override val whiteLegalMoves = DefaultLegalMoves(this, whiteSide, blackSide)
    final override val blackLegalMoves = DefaultLegalMoves(this, blackSide, whiteSide)

    override fun make(move: Move) {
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
        calculate()
    }

    override fun unmake() {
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

    final override fun calculate() {
        if (isWhiteToMove()) {
            whiteCheckers = whiteCheckCalculator.calculateCheckers()
            whiteCheckMask = whiteCheckCalculator.calculateCheckMask(whiteCheckers)
            whiteStraightPins = whitePinsCalculator.calculateStraight()
            whiteDiagonalPins = whitePinsCalculator.calculateDiagonal()
            whiteKingBanned = whiteKingBannedCalculator.calculate()
        } else {
            blackCheckers = blackCheckCalculator.calculateCheckers()
            blackCheckMask = blackCheckCalculator.calculateCheckMask(blackCheckers)
            blackStraightPins = blackPinsCalculator.calculateStraight()
            blackDiagonalPins = blackPinsCalculator.calculateDiagonal()
            blackKingBanned = blackKingBannedCalculator.calculate()
        }
    }

    override fun fromStateValue(value: StateValue) {
        state.fromStateValue(value)
        setSides(value.colorToMove)
    }

    override var colorToMove: Color
        get() = state.colorToMove
        set(value) {
            state.colorToMove = value
            setSides(value)
        }

    private fun setSides(value: Color) {
        if (value == Color.WHITE) {
            ownSide = whiteSide
            enemySide = blackSide
        } else {
            ownSide = blackSide
            enemySide = whiteSide
        }
    }

    override fun toggleColorToMove() {
        state.toggleColorToMove()
        switchSide()
    }

    private inline fun switchSide() {
        val tmp = ownSide
        ownSide = enemySide
        enemySide = tmp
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
