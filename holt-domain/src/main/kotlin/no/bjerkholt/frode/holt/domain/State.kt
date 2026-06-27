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

interface State {

    val colorToMove: Color
    val castlingAbilities: CastlingAbilities
    val enPassantSquare: Square?
    val halfMoveClock: Int
    val fullMoveCount: Int

    fun isWhiteToMove(): Boolean

    fun isBlackToMove(): Boolean

    fun toStateValue(): StateValue
}

interface MutableState : State {

    override var colorToMove: Color
    override var castlingAbilities: CastlingAbilities
    override var enPassantSquare: Square?
    override var halfMoveClock: Int
    override var fullMoveCount: Int

    fun toggleColorToMove()

    fun resetHalfMoveClock()

    fun incrementHalfMoveClock()

    fun decrementFullMoveCount()

    fun incrementFullMoveCount()

    fun fromStateValue(value: StateValue)
}

class DefaultStateOld(
    var whiteToMove: Boolean = true,
    override var castlingAbilities: CastlingAbilities = CastlingAbilities.NONE,
    override var enPassantSquare: Square? = null,
    override var halfMoveClock: Int = 0,
    override var fullMoveCount: Int = 1,
) : MutableState {
    override inline var colorToMove: Color
        get() = if (whiteToMove) Color.WHITE else Color.BLACK
        set(value) {
            whiteToMove = value == Color.WHITE
        }

    override inline fun isWhiteToMove(): Boolean = whiteToMove

    override inline fun isBlackToMove(): Boolean = !whiteToMove

    override inline fun toStateValue(): StateValue {
        return StateValue(this)
    }

    override inline fun toggleColorToMove() {
        whiteToMove = !whiteToMove
    }

    override inline fun resetHalfMoveClock() {
        halfMoveClock = 0
    }

    override inline fun incrementHalfMoveClock() {
        ++halfMoveClock
    }

    override inline fun decrementFullMoveCount() {
        --fullMoveCount
    }

    override inline fun incrementFullMoveCount() {
        ++fullMoveCount
    }

    override fun fromStateValue(value: StateValue) {
        whiteToMove = value.isWhiteToMove()
        castlingAbilities = value.castlingAbilities
        enPassantSquare = value.enPassantSquare
        halfMoveClock = value.halfMoveClock
        fullMoveCount = value.fullMoveCount
    }
}

class DefaultState(var stateValue: StateValue = StateValue()) : MutableState {

    override inline var colorToMove: Color
        get() = stateValue.colorToMove
        set(value) {
            stateValue = stateValue.withColorToMove(value)
        }

    override inline var castlingAbilities: CastlingAbilities
        get() = stateValue.castlingAbilities
        set(value) {
            stateValue = stateValue.withCastlingAbilities(value)
        }

    override inline var enPassantSquare: Square?
        get() = stateValue.enPassantSquare
        set(value) {
            stateValue = stateValue.withEnPassantSquare(value)
        }

    override inline var halfMoveClock: Int
        get() = stateValue.halfMoveClock
        set(value) {
            stateValue = stateValue.withHalfMoveClock(value)
        }

    override inline var fullMoveCount: Int
        get() = stateValue.fullMoveCount
        set(value) {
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

    override fun fromStateValue(value: StateValue) {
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
                ((state.enPassantSquare?.ordinal ?: 0) shl EN_PASSANT_SQUARE_SHIFT) or
                (state.halfMoveClock shl HALF_MOVE_CLOCK_SHIFT) or
                (state.fullMoveCount shl FULL_MOVE_COUNT_SHIFT)
    )

    override inline fun compareTo(other: StateValue): Int = data.compareTo(other.data)

    override inline val colorToMove: Color
        get() = if ((data and COLOR_TO_MOVE_BIT) != 0) Color.WHITE else Color.BLACK

    override inline val castlingAbilities: CastlingAbilities
        get() = CastlingAbilities(data and CASTLING_ABILITIES_MASK)

    override inline val enPassantSquare: Square?
        get() {
            val ordinal = (data and EN_PASSANT_SQUARE_MASK) ushr EN_PASSANT_SQUARE_SHIFT
            return if (ordinal != 0) Square[ordinal] else null
        }

    override inline val halfMoveClock: Int
        get() = (data and HALF_MOVE_CLOCK_MASK) ushr HALF_MOVE_CLOCK_SHIFT

    override inline val fullMoveCount: Int
        get() = data ushr FULL_MOVE_COUNT_SHIFT

    override inline fun isWhiteToMove(): Boolean = (data and COLOR_TO_MOVE_BIT) != 0

    override inline fun isBlackToMove(): Boolean = (data and COLOR_TO_MOVE_BIT) == 0

    override inline fun toStateValue(): StateValue = this

    inline fun withColorToMove(color: Color): StateValue =
        if (color == Color.WHITE) StateValue(data or COLOR_TO_MOVE_BIT) else StateValue(data and COLOR_TO_MOVE_BIT_INV)

    inline fun withCastlingAbilities(castlingAbilities: CastlingAbilities): StateValue =
        StateValue((data and CASTLING_ABILITIES_MASK_INV) or castlingAbilities.data)

    inline fun withEnPassantSquare(enPassantSquare: Square?): StateValue =
        StateValue(
            (data and EN_PASSANT_SQUARE_MASK_INV) or ((enPassantSquare?.ordinal ?: 0) shl EN_PASSANT_SQUARE_SHIFT)
        )

    inline fun withHalfMoveClock(halfMoveClock: Int): StateValue =
        StateValue((data and HALF_MOVE_CLOCK_MASK_INV) or (halfMoveClock shl HALF_MOVE_CLOCK_SHIFT))

    inline fun withFullMoveCount(fullMoveCount: Int): StateValue =
        StateValue((data and FULL_MOVE_COUNT_MASK_INV) or (fullMoveCount shl FULL_MOVE_COUNT_SHIFT))

    inline fun toggleColorToMove(): StateValue = StateValue(data xor COLOR_TO_MOVE_BIT)

    inline fun resetHalfMoveClock(): StateValue = StateValue(data and HALF_MOVE_CLOCK_MASK_INV)

    inline fun incrementHalfMoveClock(): StateValue = StateValue(data + HALF_MOVE_CLOCK_INCREMENT)

    inline fun decrementFullMoveCount(): StateValue = StateValue(data - FULL_MOVE_COUNT_INCREMENT)

    inline fun incrementFullMoveCount(): StateValue = StateValue(data + FULL_MOVE_COUNT_INCREMENT)

    companion object {
        const val COLOR_TO_MOVE_BIT = 0b10000
        const val COLOR_TO_MOVE_BIT_INV = COLOR_TO_MOVE_BIT.inv()
        const val CASTLING_ABILITIES_MASK = 0b1111
        const val CASTLING_ABILITIES_MASK_INV = 0b1111.inv()
        const val EN_PASSANT_SQUARE_MASK = 0b111_11100000
        const val EN_PASSANT_SQUARE_MASK_INV = 0b111_11100000.inv()
        const val EN_PASSANT_SQUARE_SHIFT = 5
        const val HALF_MOVE_CLOCK_MASK = 0b011_11111000_00000000
        const val HALF_MOVE_CLOCK_MASK_INV = 0b011_11111000_00000000.inv()
        const val HALF_MOVE_CLOCK_SHIFT = 11
        const val HALF_MOVE_CLOCK_INCREMENT = 1 shl HALF_MOVE_CLOCK_SHIFT
        const val FULL_MOVE_COUNT_SHIFT = 18
        const val FULL_MOVE_COUNT_INCREMENT = 1 shl FULL_MOVE_COUNT_SHIFT
        const val FULL_MOVE_COUNT_MASK_INV = 0b01111111_11111100_00000000_00000000.inv()
    }
}
