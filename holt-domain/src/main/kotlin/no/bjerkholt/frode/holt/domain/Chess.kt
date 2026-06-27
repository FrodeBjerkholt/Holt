/*
                                * This file is part of Holt, an UCI chess engine written in Kotlin.
                                *
                                * Copyright (c) 2026-2026. Frode Bjerkholt <frode.bjerkholt@gmail.com>.
                                *
                                * This program is free software: you can redistribute it and/or modify
                                * it under the terms of the GNU General Public License as published by
                                * the Free Software Foundation, either version 3 of the License, or
                                * (at your option) any later version.
                                *
                                * This program is distributed in the hope that it will be useful,
                                * but WITHOUT ANY WARRANTY; without even the implied warranty of
                                * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
                                * GNU General Public License for more details.
                                *
                                * You should have received a copy of the GNU General Public License
                                * along with this program.  If not, see <https://www.gnu.org/licenses/>.
                                */
package no.bjerkholt.frode.holt.domain

interface Game : Makeable, StatefulBoard {

    val legalMoves: LegalMoves

    fun isFinished(): Boolean

    val result: GameResult?

    val endReason: GameEndReason?

    val zobristKey: Long
}

enum class GameResult {
    DRAW,
    WHITE_WON,
    BLACK_WON
}

enum class GameEndReason {
    CHECKMATE,
    RESIGNATION,
    TIMEOUT,
    STALEMATE,
    INSUFFICIENT_MATERIAL,
    MOVE_CLOCK_RULE,
    REPETITION,
    AGREEMENT
}

class DefaultChess() : DefaultMakeableBoard(), Game {

    private var finished = false
    private var polyglot = Polyglot()

    override var result: GameResult? = null
    override var endReason: GameEndReason? = null
    override val zobristKey: Long
        get() = polyglot.key

    init {
        checkGameResult()
    }

    override fun isFinished(): Boolean = finished

    private fun checkGameResult() {
        if (legalMoves.isEmpty()) {
            if (legalMoves.checks.isEmpty()) {
                setGameEnded(GameResult.DRAW, GameEndReason.STALEMATE)
            } else {
                setGameEnded(
                    if (isWhiteToMove()) GameResult.BLACK_WON else GameResult.WHITE_WON,
                    GameEndReason.CHECKMATE,
                )
            }
        } else {
            if (halfMoveClock >= 100) {
                setGameEnded(GameResult.DRAW, GameEndReason.MOVE_CLOCK_RULE)
            } else if (isRepetition(3)) {
                setGameEnded(GameResult.DRAW, GameEndReason.REPETITION)
            } else if (isInsufficientMaterial()) {
                setGameEnded(GameResult.DRAW, GameEndReason.INSUFFICIENT_MATERIAL)
            }
        }
    }

    private fun isInsufficientMaterial(): Boolean {
        return false
    }

    private fun isRepetition(i: Int): Boolean {
        return false
    }

    private fun setGameEnded(result: GameResult, endReason: GameEndReason) {
        this.result = result
        this.endReason = endReason
        this.finished = true
    }

    override fun make(move: Move) {
        super.make(move)
        checkGameResult()
    }

    override fun unmake() {
        super.unmake()
        checkGameResult()
    }

    override fun placePiece(piece: Piece, square: Square) {
        super.placePiece(piece, square)
        polyglot = polyglot.togglePiece(square, piece)
    }

    override fun removePiece(piece: Piece, square: Square) {
        super.removePiece(piece, square)
        polyglot = polyglot.togglePiece(square, piece)
    }

    override var colorToMove: Color
        get() = super.colorToMove
        set(value) {
            if (value != super.colorToMove) polyglot = polyglot.toggleColor()
            super.colorToMove = value
        }

    override var castlingAbilities: CastlingAbilities
        get() = super.castlingAbilities
        set(value) {
            CastlingAbilities.difference(value, super.castlingAbilities).forEach {
                polyglot = polyglot.toggleCastlingAbility(it)
            }
            super.castlingAbilities = value
        }

    override var enPassantSquare: Square?
        get() = super.enPassantSquare
        set(value) {
            super.enPassantSquare?.let { polyglot = polyglot.toggleEnPassant(it) }
            super.enPassantSquare = value
            super.enPassantSquare?.let { polyglot = polyglot.toggleEnPassant(it) }
        }

    override fun fromStateValue(value: StateValue) {

        if (value.colorToMove != super.colorToMove) {
            polyglot = polyglot.toggleColor()
        }

        CastlingAbilities.difference(value.castlingAbilities, super.castlingAbilities).forEach {
            polyglot = polyglot.toggleCastlingAbility(it)
        }

        if (value.enPassantSquare != super.enPassantSquare) {
            value.enPassantSquare?.let { polyglot = polyglot.toggleEnPassant(it) }
            super.enPassantSquare?.let { polyglot = polyglot.toggleEnPassant(it) }
        }

        super.fromStateValue(value)
    }
}
