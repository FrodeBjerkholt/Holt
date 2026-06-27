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

interface Makeable {

    fun make(move: Move)

    fun unmake()
}

class DefaultMakeable(val board: StatefulBoard) : Makeable {
    val history = History()
    private val whiteMaker = MoveMaker(board.whiteSide, board.blackSide)
    private val blackMaker = MoveMaker(board.blackSide, board.whiteSide)

    override fun make(move: Move) {
        if (board.isWhiteToMove()) whiteMaker.make(move) else blackMaker.make(move)
    }

    override fun unmake() {
        if (board.isWhiteToMove()) blackMaker.unmake() else whiteMaker.unmake()
    }

    private inner class MoveMaker(val ownSide: BoardSide, val enemySide: BoardSide) {

        fun make(move: Move) {
            val historyElement =
                when (move.type) {
                    MoveType.NORMAL -> makeNormal(move)
                    MoveType.PROMOTION -> makePromotion(move)
                    MoveType.EN_PASSANT -> makeEnPassant(move)
                    MoveType.CASTLING -> makeCastling(move)
                }

            history.add(historyElement)

            if (historyElement.reversable) {
                board.incrementHalfMoveClock()
            } else {
                board.resetHalfMoveClock()
            }

            if (board.isBlackToMove()) {
                board.incrementFullMoveCount()
            }

            board.toggleColorToMove()
        }

        fun unmake() {
            val historyElement = history.removeLast()
            board.fromStateValue(historyElement.stateValue)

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
            val movedPiece = board.getPiece(from) ?: throw IllegalArgumentException("No piece at from square!")
            val capturedPiece = board.getPiece(move.to)

            val historyElement = createHistoryElement(move, capturedPiece)

            board.enPassantSquare = null
            board.removePiece(movedPiece, from)

            when (movedPiece.type) {
                PieceType.PAWN -> setEnPassantSquareIfDoublePush(from, to)
                PieceType.ROOK -> removeCastlingAbilityIfRookIsAffected(ownSide, from)
                PieceType.KING -> ownSide.removeCastlingRights()
                else -> {}
            }

            if (capturedPiece != null) {
                board.removePiece(capturedPiece, to)
                board.placePiece(movedPiece, to)
                if (capturedPiece.type == PieceType.ROOK) {
                    removeCastlingAbilityIfRookIsAffected(enemySide, to)
                }

                return historyElement
            }

            board.placePiece(movedPiece, to)

            when (movedPiece.type) {
                PieceType.QUEEN,
                PieceType.KNIGHT -> return historyElement.makeReverable()
                PieceType.ROOK,
                PieceType.KING ->
                    if (board.castlingAbilities != historyElement.stateValue.castlingAbilities) {
                        return historyElement.makeReverable()
                    }
                else -> {}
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
            if (from.rank == ownSide.pawnsFirstRank && to.rank == ownSide.pawnsPushToRank) {
                board.enPassantSquare = ownSide.pawnForward(from)
            }
        }

        private fun makePromotion(move: Move): HistoryElement {
            val to = move.to
            val from = move.from
            val movedPiece = board.getPiece(from) ?: throw IllegalArgumentException("No piece at $from!")
            val capturedPiece = board.getPiece(to)

            val historyElement = createHistoryElement(move, capturedPiece)

            if (capturedPiece != null) {
                board.removePiece(capturedPiece, to)

                if (capturedPiece.type == PieceType.ROOK) {
                    removeCastlingAbilityIfRookIsAffected(enemySide, to)
                }
            }

            board.removePiece(movedPiece, from)
            board.placePiece(move.promoteTo color board.colorToMove, to)
            board.enPassantSquare = null
            return historyElement
        }

        private fun unmakePromotion(move: Move, capturedPiece: Piece?) {
            board.placePiece(ownSide.pawnType, move.from)
            board.removePiece(move.promoteTo.color(board.colorToMove), move.to)
            capturedPiece?.let { board.placePiece(it, move.to) }
        }

        private fun makeEnPassant(move: Move): HistoryElement {
            board.movePiece(move.from, move.to)
            val pawn = enemySide.pawnType
            val historyElement = createHistoryElement(move, pawn)
            board.removePiece(pawn, ownSide.enPassantTarget ?: throw IllegalArgumentException("No en passant target!"))
            board.enPassantSquare = null
            return historyElement
        }

        private fun unmakeEnPassant(move: Move, capturedPiece: Piece?) {
            board.movePiece(move.to, move.from)
            board.placePiece(
                capturedPiece ?: throw IllegalArgumentException("No en captured piece!"),
                ownSide.pawnBackward(board.enPassantSquare ?: throw IllegalArgumentException("No en passant target!")),
            )
        }

        private fun makeCastling(move: Move): HistoryElement {
            when (move.to.file) {
                File.G -> ownSide.castleKingSide()
                File.C -> ownSide.castleQueenSide()
                else -> throw IllegalArgumentException("Illegal castling square!")
            }

            val historyElement = createHistoryElement(move, null)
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

        private fun removeCastlingAbilityIfRookIsAffected(side: BoardSide, square: Square) {
            when (square) {
                side.kingSideRookSquare -> side.removeKingSideCastlingRights()
                side.queenSideRookSquare -> side.removeQueenSideCastlingRights()
                else -> {}
            }
        }

        private inline fun createHistoryElement(move: Move, capturedPiece: Piece?): HistoryElement =
            HistoryElement(board.toStateValue(), move, capturedPiece)
    }
}

@JvmInline
value class HistoryElement(val data: Long) : Comparable<HistoryElement> {

    constructor(
        stateValue: StateValue,
        move: Move,
        capturedPiece: Piece?,
    ) : this(
        stateValue.data.toLong() or
            ((move.data.toULong() shl MOVE_SHIFT).toLong()) or
            ((capturedPiece?.ordinal ?: CAPTURED_PIECE_MASK).toLong() shl CAPTURED_PIECE_SHIFT)
    )

    override inline fun compareTo(other: HistoryElement): Int = data.compareTo(other.data)

    inline val stateValue: StateValue
        get() = StateValue(data.toInt())

    inline val move: Move
        get() = Move((data ushr MOVE_SHIFT).toUShort())

    inline val capturedPiece: Piece?
        get() {
            val ordinal = ((data ushr CAPTURED_PIECE_SHIFT) and CAPTURED_PIECE_MASK).toInt()
            return if (ordinal < CAPTURED_PIECE_MASK) Piece[ordinal] else null
        }

    inline val reversable: Boolean
        get() = (data and REVERSIBLE_BIT) != 0L

    inline fun makeReverable() = HistoryElement(data or REVERSIBLE_BIT)

    companion object {
        const val MOVE_SHIFT = 32
        const val CAPTURED_PIECE_SHIFT = 48
        const val CAPTURED_PIECE_MASK = 0b1111L
        const val REVERSIBLE_BIT = 1L shl 52
    }
}

class History(val initialCapacity: Int = 50) : Collection<HistoryElement>, RandomAccess {
    override var size = 0
    var storage: LongArray = LongArray(initialCapacity)

    operator fun get(index: Int): Bitboard = Bitboard(storage[index])

    operator fun set(index: Int, value: Bitboard) {
        storage[index] = value.toLong()
    }

    inline fun add(element: HistoryElement) {
        if (size == storage.size) {
            grow()
        }
        storage[size] = element.data
        ++size
    }

    fun grow() {
        val oldCapacity: Int = storage.size
        val newCapacity = oldCapacity + initialCapacity
        storage = storage.copyOf(newCapacity)
    }

    fun removeLast(): HistoryElement {
        return HistoryElement(storage[--size])
    }

    override inline operator fun iterator(): Iterator<HistoryElement> = Iter()

    inner class Iter : Iterator<HistoryElement> {
        private var index = 0

        override fun hasNext() = index < size

        override fun next() = HistoryElement(storage[index++])
    }

    override inline fun contains(element: HistoryElement): Boolean {
        return storage.contains(element.data)
    }

    override inline fun containsAll(elements: Collection<HistoryElement>): Boolean {
        return elements.all { storage.contains(it.data) }
    }

    override inline fun isEmpty(): Boolean = this.size == 0
}
