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
@file:OptIn(ExperimentalUnsignedTypes::class)

package no.bjerkholt.frode.holt

import no.bjerkholt.frode.holt.Bitboard.Companion.notLeftFile
import no.bjerkholt.frode.holt.Bitboard.Companion.notRightFile
import no.bjerkholt.frode.holt.piece.*

interface Position : Board, MutableState {

    val ownSide: Side
    val enemySide: Side

    val history: History

    val checkers: Bitboard
    val checkMask: Bitboard

    val straightPins: Bitboard
    val straightPinsInv: Bitboard
    val diagonalPins: Bitboard
    val diagonalPinsInv: Bitboard

    val kingBanned: Bitboard

    val legalMoves: MoveList

    fun make(move: Move)

    fun unmake()

    fun givesCheck(move: Move): Boolean
}

class Calculated {
    var checkers: Bitboard = Bitboard()
    var checkMask: Bitboard = Bitboard()
    var straightPins: Bitboard = Bitboard()
    var straightPinsInv: Bitboard = Bitboard()
    var diagonalPins: Bitboard = Bitboard()
    var diagonalPinsInv: Bitboard = Bitboard()
    var kingBanned: Bitboard = Bitboard()
    val legalMoves: MoveList = MoveList()
    val moveListAppender: (Move) -> Unit = legalMoves::add
}

class Calculator(
    private val position: Position,
    private val ownSide: Side,
    private val enemySide: Side
) {
    private val legalMoveGenerator = LegalMoveGenerator(position, ownSide, enemySide)

    fun calculate(calculated: Calculated) {
        calculated.checkers = calculateCheckers()
        calculated.checkMask = calculateCheckMask(calculated.checkers)
        calculated.straightPins = calculateStraightPins()
        calculated.straightPinsInv = calculated.straightPins.inv()
        calculated.diagonalPins = calculateDiagonalPins()
        calculated.diagonalPinsInv = calculated.diagonalPins.inv()
        calculated.kingBanned = calculateKingBanned()
        legalMoveGenerator.appender = calculated.moveListAppender
        legalMoveGenerator.generate()
    }

    private inline fun calculateCheckers(): Bitboard =
        (enemySide.pawns and (ownSide.pawnsCapturesLeft(ownSide.king and notLeftFile) or ownSide.pawnsCapturesRight(
            ownSide.king and notRightFile
        ))) or
                (enemySide.knights and ownSide.kingSquare.knightMoves()) or
                (enemySide.bishopsAndQueens and ownSide.kingSquare.bishopAttacks(position.occupied)) or
                (enemySide.rooksAndQueens and ownSide.kingSquare.rookAttacks(position.occupied))

    private inline fun calculateCheckMask(checkers: Bitboard): Bitboard = if (checkers.isEmpty()) {
        Bitboard.full
    } else {
        val sliderCheckers = enemySide.sliders and checkers
        if (sliderCheckers.isNotEmpty()) ownSide.kingSquare.pinBetween(sliderCheckers.first())
        else checkers
    }

    private inline fun calculateDiagonalPins(): Bitboard {
        val sliders = enemySide.bishopsAndQueens
        val ownKingSquare = ownSide.kingSquare

        return if ((ownKingSquare.bishopMoves() and sliders).isNotEmpty()) {
            calculatePinned(
                ownKingSquare.bishopXRay(position.occupied) and sliders,
                ownSide.pieces or ownSide.enPassantTargetBit
            )
        } else Bitboard()
    }

    private inline fun calculateStraightPins(): Bitboard {
        val sliders = enemySide.rooksAndQueens
        val ownKingSquare = ownSide.kingSquare

        return if ((ownKingSquare.rookMoves() and sliders).isNotEmpty()) {
            calculatePinned(ownKingSquare.rookXRay(position.occupied) and sliders, ownSide.pieces)
        } else Bitboard()
    }

    private inline fun calculatePinned(bitboard: Bitboard, ownPieces: Bitboard): Bitboard = bitboard.merge {
        val pin = ownSide.kingSquare.pinBetween(it)
        if ((pin and ownPieces).isNotEmpty()) pin else Bitboard()
    }

    private inline fun calculateKingBanned(): Bitboard {
        val sliderCheckers = enemySide.sliders and position.checkers

        return enemySide.kingSquare.kingMoves() or
                enemySide.knights.merge { it.knightMoves() } or
                enemySide.pawnsCapturesLeft(enemySide.pawns and notLeftFile) or
                enemySide.pawnsCapturesRight(enemySide.pawns and notRightFile) or
                enemySide.bishopsAndQueens.merge { it.bishopAttacks(position.occupied) } or
                enemySide.rooksAndQueens.merge { it.rookAttacks(position.occupied) } or
                sliderCheckers.merge { ownSide.kingSquare.checkBetween(it) }
    }
}

open class DefaultPosition(
    private val state: DefaultState = DefaultState(),
    private val board: DefaultBoard = DefaultBoard(),
) : Board by board, MutableState by state, Position {

    var depth: Int = 0

    val whiteSide: Side = WhiteSide(this)
    val blackSide: Side = BlackSide(this)

    var calculated: Calculated = Calculated()

    final override var ownSide: Side = whiteSide
    final override var enemySide: Side = blackSide

    final override val history: History = History(1000)
    private val calculations: Array<Calculated> = Array(1000) { Calculated() }

    final override inline val checkers: Bitboard inline get() = calculated.checkers
    final override inline val checkMask: Bitboard inline get() = calculated.checkMask
    final override inline val straightPins: Bitboard inline get() = calculated.straightPins
    final override inline val straightPinsInv: Bitboard inline get() = calculated.straightPinsInv
    final override inline val diagonalPins: Bitboard inline get() = calculated.diagonalPins
    final override inline val diagonalPinsInv: Bitboard inline get() = calculated.diagonalPinsInv
    final override inline val kingBanned: Bitboard inline get() = calculated.kingBanned
    final override inline val legalMoves: MoveList inline get() = calculated.legalMoves

    private val whiteCalculator = Calculator(this, whiteSide, blackSide)
    private val blackCalculator = Calculator(this, blackSide, whiteSide)

    override fun make(move: Move) {
        val moveType = move.type

        val historyElement =
            when (moveType) {
                MoveType.NORMAL -> makeNormal(move)
                MoveType.PROMOTION -> makePromotion(move)
                MoveType.EN_PASSANT -> makeEnPassant(move)
                else -> makeCastling(move)
            }

        if (historyElement.reversible) {
            incrementHalfMoveClock()
        } else {
            resetHalfMoveClock()
        }

        if (isBlackToMove()) {
            incrementFullMoveCount()
        }

        toggleColorToMove()

        history[depth++] = historyElement
        calculate()
    }

    override fun unmake() {
        val historyElement = history[--depth]
        fromStateValue(historyElement.stateValue)

        val move = historyElement.move

        when (move.type) {
            MoveType.NORMAL -> unmakeNormal(move, historyElement.capturedPiece)
            MoveType.PROMOTION -> unmakePromotion(move, historyElement.capturedPiece)
            MoveType.EN_PASSANT -> unmakeEnPassant(move, historyElement.capturedPiece)
            MoveType.CASTLING -> unmakeCastling(move)
        }

        calculated = calculations[depth]
        board.calculate()
    }

    override fun givesCheck(move: Move): Boolean {
        TODO("Not yet implemented")
    }

    override fun afterSetup() {
        board.afterSetup()
        calculate()
    }

    override fun calculate() {
        board.calculate()
        calculated = calculations[depth]
        calculated.legalMoves.clear()

        if (isWhiteToMove()) {
            whiteCalculator.calculate(calculated)
        } else {
            blackCalculator.calculate(calculated)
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
            PieceType.KNIGHT -> historyElement.makeReversible()

            PieceType.ROOK,
            PieceType.KING ->
                if (castlingAbilities != historyElement.stateValue.castlingAbilities) {
                    historyElement.makeReversible()
                }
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
