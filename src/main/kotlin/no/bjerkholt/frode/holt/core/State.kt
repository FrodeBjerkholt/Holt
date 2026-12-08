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

package no.bjerkholt.frode.holt.core

interface State {

    val colorToMove: Color
    val castlingAbilities: CastlingAbilities
    val enPassantSquare: Square
    val halfMoveClock: Int
    val fullMoveCount: Int
    val plies: Int
        get() = fullMoveCount * 2 + if (isBlackToMove()) 1 else 0

    fun isWhiteToMove(): Boolean

    fun isBlackToMove(): Boolean

    fun toStateValue(): StateValue
}

interface MutableState : State {

    override var colorToMove: Color
    override var castlingAbilities: CastlingAbilities
    override var enPassantSquare: Square
    override var halfMoveClock: Int
    override var fullMoveCount: Int

    fun toggleColorToMove()

    fun resetHalfMoveClock()

    fun incrementHalfMoveClock()

    fun decrementFullMoveCount()

    fun incrementFullMoveCount()

    fun fromStateValue(value: StateValue)
}

class DefaultState(var stateValue: StateValue = StateValue()) : MutableState {

    override inline var colorToMove: Color
        inline get() = stateValue.colorToMove
        inline set(value) {
            stateValue = stateValue.withColorToMove(value)
        }

    override inline var castlingAbilities: CastlingAbilities
        inline get() = stateValue.castlingAbilities
        inline set(value) {
            stateValue = stateValue.withCastlingAbilities(value)
        }

    override inline var enPassantSquare: Square
        inline get() = stateValue.enPassantSquare
        inline set(value) {
            stateValue = stateValue.withEnPassantSquare(value)
        }

    override inline var halfMoveClock: Int
        inline get() = stateValue.halfMoveClock
        inline set(value) {
            stateValue = stateValue.withHalfMoveClock(value)
        }

    override inline var fullMoveCount: Int
        inline get() = stateValue.fullMoveCount
        inline set(value) {
            stateValue = stateValue.withFullMoveCount(value)
        }

    override inline fun toggleColorToMove() {
        stateValue = stateValue.toggleColorToMove()
    }

    override inline fun resetHalfMoveClock() {
        stateValue = stateValue.resetHalfMoveClock()
    }

    override inline fun incrementHalfMoveClock() {
        stateValue = stateValue.incrementHalfMoveClock()
    }

    override inline fun decrementFullMoveCount() {
        stateValue = stateValue.decrementFullMoveCount()
    }

    override inline fun incrementFullMoveCount() {
        stateValue = stateValue.incrementFullMoveCount()
    }

    override inline fun fromStateValue(value: StateValue) {
        stateValue = value
    }

    override inline fun isWhiteToMove(): Boolean {
        return stateValue.isWhiteToMove()
    }

    override inline fun isBlackToMove(): Boolean {
        return stateValue.isBlackToMove()
    }

    override inline fun toStateValue(): StateValue = stateValue
}

@JvmInline
value class StateValue(val data: Int = 0) : Comparable<StateValue>, State {

    constructor(
        state: State
    ) : this(
        (if (state.isWhiteToMove()) COLOR_TO_MOVE_BIT else 0) or
            state.castlingAbilities.data or
            ((state.enPassantSquare.index and 63) shl EN_PASSANT_SQUARE_SHIFT) or
            ((state.halfMoveClock shl HALF_MOVE_CLOCK_SHIFT) and HALF_MOVE_CLOCK_MASK) or
            (state.fullMoveCount shl FULL_MOVE_COUNT_SHIFT)
    )

    override inline fun compareTo(other: StateValue): Int = data.compareTo(other.data)

    override inline val colorToMove: Color
        inline get() = if ((data and COLOR_TO_MOVE_BIT) != 0) Color.WHITE else Color.BLACK

    override inline val castlingAbilities: CastlingAbilities
        inline get() = CastlingAbilities(data and CASTLING_ABILITIES_MASK)

    override inline val enPassantSquare: Square
        inline get() {
            val ordinal = (data and EN_PASSANT_SQUARE_MASK) ushr EN_PASSANT_SQUARE_SHIFT
            return if (ordinal != 0) Square[ordinal] else Square.NONE
        }

    override inline val halfMoveClock: Int
        inline get() = (data and HALF_MOVE_CLOCK_MASK) ushr HALF_MOVE_CLOCK_SHIFT

    override inline val fullMoveCount: Int
        inline get() = data ushr FULL_MOVE_COUNT_SHIFT

    override inline fun isWhiteToMove(): Boolean = (data and COLOR_TO_MOVE_BIT) != 0

    override inline fun isBlackToMove(): Boolean = (data and COLOR_TO_MOVE_BIT) == 0

    override inline fun toStateValue(): StateValue = this

    inline fun withColorToMove(color: Color): StateValue =
        if (color == Color.WHITE) StateValue(data or COLOR_TO_MOVE_BIT) else StateValue(data and COLOR_TO_MOVE_BIT_INV)

    inline fun withCastlingAbilities(castlingAbilities: CastlingAbilities): StateValue =
        StateValue((data and CASTLING_ABILITIES_MASK_INV) or castlingAbilities.data)

    inline fun withEnPassantSquare(enPassantSquare: Square): StateValue =
        StateValue(
            (data and EN_PASSANT_SQUARE_MASK_INV) or ((enPassantSquare.index and 63) shl EN_PASSANT_SQUARE_SHIFT)
        )

    inline fun withHalfMoveClock(halfMoveClock: Int): StateValue =
        StateValue(
            (data and HALF_MOVE_CLOCK_MASK_INV) or ((halfMoveClock shl HALF_MOVE_CLOCK_SHIFT) and HALF_MOVE_CLOCK_MASK)
        )

    inline fun withFullMoveCount(fullMoveCount: Int): StateValue =
        StateValue((data and FULL_MOVE_COUNT_MASK_INV) or (fullMoveCount shl FULL_MOVE_COUNT_SHIFT))

    inline fun toggleColorToMove(): StateValue = StateValue(data xor COLOR_TO_MOVE_BIT)

    inline fun resetHalfMoveClock(): StateValue = StateValue(data and HALF_MOVE_CLOCK_MASK_INV)

    /**
     * One more on the clock, or the clock as it is once it stands at the top of its field: a plain add would carry
     * into the move count there. A game is drawn at a hundred, so a clock held at 255 is read the same as one that ran
     * on: as a draw, and as reaching back further than any position kept.
     */
    inline fun incrementHalfMoveClock(): StateValue =
        if ((data and HALF_MOVE_CLOCK_MASK) == HALF_MOVE_CLOCK_MASK) this
        else StateValue(data + HALF_MOVE_CLOCK_INCREMENT)

    inline fun decrementFullMoveCount(): StateValue = StateValue(data - FULL_MOVE_COUNT_INCREMENT)

    inline fun incrementFullMoveCount(): StateValue = StateValue(data + FULL_MOVE_COUNT_INCREMENT)

    companion object {
        // Bits 0-3 castling, 4 colour, 5-10 en passant, 11-18 halfmove clock, 19-31 full move
        // count.
        const val CASTLING_ABILITIES_MASK = 0b1111
        const val CASTLING_ABILITIES_MASK_INV = CASTLING_ABILITIES_MASK.inv()
        const val COLOR_TO_MOVE_BIT = 0b10000
        const val COLOR_TO_MOVE_BIT_INV = COLOR_TO_MOVE_BIT.inv()
        const val EN_PASSANT_SQUARE_SHIFT = 5
        const val EN_PASSANT_SQUARE_MASK = 0b111111 shl EN_PASSANT_SQUARE_SHIFT
        const val EN_PASSANT_SQUARE_MASK_INV = EN_PASSANT_SQUARE_MASK.inv()

        /**
         * Eight bits, leaving room for the 150 plies of the 75 move rule. A FEN with a clock past them is refused, and
         * a clock that runs on in play stays at the top. See [incrementHalfMoveClock].
         */
        const val HALF_MOVE_CLOCK_SHIFT = 11
        const val HALF_MOVE_CLOCK_MAX = 0xFF
        const val HALF_MOVE_CLOCK_MASK = HALF_MOVE_CLOCK_MAX shl HALF_MOVE_CLOCK_SHIFT
        const val HALF_MOVE_CLOCK_MASK_INV = HALF_MOVE_CLOCK_MASK.inv()
        const val HALF_MOVE_CLOCK_INCREMENT = 1 shl HALF_MOVE_CLOCK_SHIFT

        /**
         * The remaining thirteen bits, so everything below the field is its inverse. They hold 8191 moves, more than
         * the longest game the fifty move rule allows, 5,899 moves; a FEN with a move number past them is refused.
         */
        const val FULL_MOVE_COUNT_SHIFT = 19
        const val FULL_MOVE_COUNT_MASK_INV = (1 shl FULL_MOVE_COUNT_SHIFT) - 1
        const val FULL_MOVE_COUNT_MAX = (1 shl (32 - FULL_MOVE_COUNT_SHIFT)) - 1
        const val FULL_MOVE_COUNT_INCREMENT = 1 shl FULL_MOVE_COUNT_SHIFT
    }
}
