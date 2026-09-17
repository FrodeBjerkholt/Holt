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
    override val endReason: GameEndReason? = null,
) : GameState {
    companion object {
        val ONGOING = DefaultGameState()
        val WHITE_WIN = DefaultGameState(true, GameResult.WHITE_WON, GameEndReason.CHECKMATE)
        val BLACK_WIN = DefaultGameState(true, GameResult.BLACK_WON, GameEndReason.CHECKMATE)
        val STALEMATE = DefaultGameState(true, GameResult.DRAW, GameEndReason.STALEMATE)
        val MOVE_CLOCK_RULE = DefaultGameState(true, GameResult.DRAW, GameEndReason.MOVE_CLOCK_RULE)
        val REPETITION = DefaultGameState(true, GameResult.DRAW, GameEndReason.REPETITION)
        val INSUFFICIENT_MATERIAL = DefaultGameState(true, GameResult.DRAW, GameEndReason.INSUFFICIENT_MATERIAL)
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

    /** Identifies the position, for a transposition table or for spotting a repetition. */
    val zobristKey: Long
}

open class DefaultChess : DefaultPosition(), Chess {

    private var _gameState: GameState? = null
    val attackDefendMaps: AttackDefendMaps = DefaultAttackDefendMaps(this)

    var polyglot = Polyglot()

    override val zobristKey: Long
        get() = polyglot.key

    /** Zobrist key of the position at each ply, so repetitions can be detected. */
    private val keyHistory = LongArray(1000)

    /**
     * Neither side has enough material to force mate.
     *
     * With no pawns, rooks or queens left that means a lone minor piece, or bishops that all stand on squares of one
     * colour and so can never cover the squares needed to mate.
     */
    private fun isInsufficientMaterial(): Boolean {
        if (pawns.isNotEmpty() || rooks.isNotEmpty() || queens.isNotEmpty()) {
            return false
        }

        val bishops = bishops

        if (knights.countOneBits() + bishops.countOneBits() <= 1) {
            return true
        }

        return knights.isEmpty() &&
            ((bishops and Bitboard.lightSquares).isEmpty() || (bishops and Bitboard.darkSquares).isEmpty())
    }

    /**
     * Whether the current position has occurred [times] times in the game so far.
     *
     * Only every second ply is examined, since a repetition needs the same side to move. There is no need to stop at
     * the last capture or pawn move: those change the position irreversibly, so no earlier key can match anyway.
     */
    private fun isRepetition(times: Int): Boolean {
        val key = polyglot.key
        var seen = 1
        var ply = depth - 2

        while (ply >= 0) {
            if (keyHistory[ply] == key && ++seen >= times) {
                return true
            }
            ply -= 2
        }

        return false
    }

    override fun afterSetup() {
        super.afterSetup()
        keyHistory[depth] = polyglot.key

        // Whatever was worked out about the game the board held before says nothing about this one.
        this._gameState = null
    }

    override fun make(move: Move) {
        super.make(move)
        keyHistory[depth] = polyglot.key
        this._gameState = null
    }

    override fun unmake() {
        super.unmake()
        this._gameState = null
    }

    override fun makeNull() {
        super.makeNull()
        keyHistory[depth] = polyglot.key
        this._gameState = null
    }

    override fun unmakeNull() {
        super.unmakeNull()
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

    override fun onColorToMoveChanged(old: Color, new: Color) {
        polyglot = polyglot.toggleColor()
    }

    override fun onCastlingAbilitiesChanged(old: CastlingAbilities, new: CastlingAbilities) {
        CastlingAbilities.difference(new, old).forEach { polyglot = polyglot.toggleCastlingAbility(it) }
    }

    override fun onEnPassantSquareChanged(old: Square, new: Square) {
        if (old != Square.NONE) {
            polyglot = polyglot.toggleEnPassant(old)
        }
        if (new != Square.NONE) {
            polyglot = polyglot.toggleEnPassant(new)
        }
    }

    override val gameState: GameState
        get() {
            if (_gameState == null) {
                _gameState = checkGameState()
            }

            return _gameState!!
        }

    private fun checkGameState(): GameState {
        // Asked rather than counted. Whether the game is over turns on there being no move at all,
        // which is a cheaper question than what the moves are. See DefaultPosition.hasLegalMove.
        if (!hasLegalMove()) {
            if (checkers.isEmpty()) {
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

/**
 * Another board holding the same game, for a thread of its own to search from.
 *
 * A board cannot simply be handed to a second thread, since searching one is a matter of playing moves on it and
 * taking them back again, and two threads doing that to the same board would be playing each other's moves. Nor is the
 * current position on its own enough: a game is its whole line of play, and a board given only the position it has
 * reached would not see a draw by repetition that the game it came from is already halfway into.
 *
 * So the game is written down and played again. The original is wound back to where it started, which is the only
 * point at which it can be written as a position, and then played forward to exactly where it was; it is left as it
 * was found, and nothing may be searching it while this runs.
 */
fun DefaultChess.replica(): DefaultChess = DefaultChess().also { it.follow(this) }

/**
 * Makes this board hold the game [other] holds, whatever it held before, the way [replica] makes a new board do: from
 * the position the game began at, move by move. [other] is left as it was found, and nothing may be searching either
 * board while this runs.
 */
fun DefaultChess.follow(other: DefaultChess) {
    val played = (0 ..< other.depth).map { other.history[it].move }

    repeat(played.size) { other.unmake() }
    val opening = other.toFEN()
    played.forEach { other.make(it) }

    load(opening)
    played.forEach { make(it) }
}
