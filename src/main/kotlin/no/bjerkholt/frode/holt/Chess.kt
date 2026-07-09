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

interface Game : Position {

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

class DefaultChess : DefaultPosition(), Game {

    private var finished = false
    var polyglot = Polyglot()

    override var result: GameResult? = null
    override var endReason: GameEndReason? = null
    override val zobristKey: Long
        inline get() = polyglot.key

    init {
        checkGameResult()
    }

    override fun isFinished(): Boolean = finished

    private fun checkGameResult() {
        if (legalMoves.isEmpty()) {
            val checks = if (isWhiteToMove()) whiteChecks else blackChecks
            if (checks.isEmpty()) {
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

    override var enPassantSquare: Square
        get() = super.enPassantSquare
        set(value) {
            val old = super.enPassantSquare

            if (value != old) {
                if (old != Square.NONE) {
                    polyglot = polyglot.toggleEnPassant(old)
                }
                super.enPassantSquare = value
                val new = super.enPassantSquare

                if (new != Square.NONE) {
                    polyglot = polyglot.toggleEnPassant(new)
                }
            }
        }

    override fun fromStateValue(value: StateValue) {

        if (value.colorToMove != super.colorToMove) {
            polyglot = polyglot.toggleColor()
        }

        CastlingAbilities.difference(value.castlingAbilities, super.castlingAbilities).forEach {
            polyglot = polyglot.toggleCastlingAbility(it)
        }

        val old = super.enPassantSquare
        val new = value.enPassantSquare

        if (new != old) {
            if (new != Square.NONE) {
                polyglot = polyglot.toggleEnPassant(new)
            }
            if (old != Square.NONE) {
                polyglot = polyglot.toggleEnPassant(old)
            }
        }

        super.fromStateValue(value)
    }
}
