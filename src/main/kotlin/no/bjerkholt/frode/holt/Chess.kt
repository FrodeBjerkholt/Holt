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

interface GameState {

    val finished: Boolean

    val result: GameResult?

    val endReason: GameEndReason?
}

data class DefaultGameState(
    override val finished: Boolean = false,
    override val result: GameResult? = null,
    override val endReason: GameEndReason? = null
) : GameState {
    companion object {
        val ONGOING = DefaultGameState()
        val WHITE_WIN = DefaultGameState(
            true, GameResult.WHITE_WON, GameEndReason.CHECKMATE
        )
        val BLACK_WIN = DefaultGameState(
            true, GameResult.BLACK_WON, GameEndReason.CHECKMATE
        )
        val STALEMATE = DefaultGameState(
            true, GameResult.DRAW, GameEndReason.STALEMATE
        )
        val MOVE_CLOCK_RULE = DefaultGameState(
            true, GameResult.DRAW, GameEndReason.MOVE_CLOCK_RULE
        )
        val REPETITION = DefaultGameState(
            true, GameResult.DRAW, GameEndReason.REPETITION
        )
        val INSUFFICIENT_MATERIAL = DefaultGameState(
            true, GameResult.DRAW, GameEndReason.INSUFFICIENT_MATERIAL
        )
    }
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

interface Chess : Position {

    val gameState: GameState
}

open class DefaultChess : DefaultPosition(), Chess {

    private var _gameState: GameState? = null
    val attackDefendMaps: AttackDefendMaps = CachedAttackDefendMaps(this)

    var polyglot = Polyglot()

    val zobristKey: Long
        get() = polyglot.key

    private fun isInsufficientMaterial(): Boolean {
        return false
    }

    private fun isRepetition(i: Int): Boolean {
        return false
    }

    override fun make(move: Move) {
        super.make(move)
        this._gameState = null
    }

    override fun unmake() {
        super.unmake()
        this._gameState = null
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

    override val gameState: GameState
        get() {
            if (_gameState == null) {
                _gameState = checkGameState()
            }

            return _gameState!!
        }

    private fun checkGameState(): GameState {
        if (isStale()) {
            val checks = if (isWhiteToMove()) whiteChecks else blackChecks

            if (checks.checkers.isEmpty()) {
                return DefaultGameState.STALEMATE
            }

            return if (isWhiteToMove()) DefaultGameState.BLACK_WIN else DefaultGameState.WHITE_WIN
        }

        if (halfMoveClock >= 100) {
            return DefaultGameState.MOVE_CLOCK_RULE
        }

        if (isRepetition(3)) {
            return DefaultGameState.REPETITION
        }

        if (isInsufficientMaterial()) {
            return DefaultGameState.INSUFFICIENT_MATERIAL
        }

        return DefaultGameState.ONGOING
    }
}
