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

import no.bjerkholt.frode.holt.Bitboard.Companion.notLeftFile
import no.bjerkholt.frode.holt.Bitboard.Companion.notRightFile
import no.bjerkholt.frode.holt.piece.*

interface LegalMovesSupplier {

    fun getLegalMoves(): MoveList

    fun getLegalMovesCount(): Long

    fun isStale(): Boolean
}

class DefaultIncrementalLegalMovesSupplier(val position: Position, ownSide: Side, enemySide: Side) :
    LegalMovesSupplier {

    private val fillMoveListListener = FillMoveListListener(ownSide)
    private val legalMoveGenerator =
        MoveGenerator(
            position,
            ownSide,
            enemySide,
            fillMoveListListener
        )
    private val countMovesListener = CountMovesListener()
    private val legalMoveCounter = MoveGenerator(
        position,
        ownSide,
        enemySide,
        countMovesListener
    )

    override fun getLegalMoves(): MoveList {
        val moveList = getMoveList(position)
        legalMoveGenerator.generate(moveList)
        return moveList
    }

    override fun getLegalMovesCount(): Long {
        legalMoveCounter.generate(0L)
        return countMovesListener.moveCount
    }

    override fun isStale(): Boolean = getLegalMovesCount() == 0L

    companion object {
        private val moveLists: Array<MoveList?> = Array(1000) { null }

        @OptIn(ExperimentalUnsignedTypes::class)
        private fun getMoveList(position: Position): MoveList {
            val plies = position.plies
            var moveList = moveLists[plies]

            if (moveList == null) {
                moveList = MoveList()
                moveLists[plies] = moveList
            }

            return moveList
        }
    }

    interface MoveGeneratorListener<T> {

        fun init(initial: T)

        fun normalMoves(from: Square, to: Bitboard)

        fun enPassantMove(from: Square, to: Square)

        fun pawnMoves(from: Bitboard, delta: Int)

        fun pawnPromotions(from: Bitboard, delta: Int)

        fun castleKingSide()

        fun castleQueenSide()
    }

    private class MoveGenerator<T>(
        private val position: Position,
        private val own: Side,
        private val enemy: Side,
        listener: MoveGeneratorListener<T>
    ) :
        MoveGeneratorListener<T> by listener {

        fun generate(initial: T) {
            init(initial)

            val targetSquares = own.pieces.inv()

            if (own.checks.checkers.countOneBits() >= 2) {
                kingMoves(targetSquares)
            } else {
                pawnMoves()

                val moveableSquares = targetSquares and own.checks.mask
                val occupied = position.occupied

                val diagonalPin = own.pins.diagonal

                if (diagonalPin.isNotEmpty()) {
                    normalMoves((own.bishops or own.queens) and diagonalPin) {
                        it.bishopAttacks(occupied) and moveableSquares and diagonalPin
                    }
                }

                val straightPins = own.pins.straight

                if (straightPins.isNotEmpty()) {
                    normalMoves((own.rooks or own.queens) and straightPins) {
                        it.rookAttacks(occupied) and moveableSquares and straightPins
                    }
                }

                val notPinned = (straightPins or diagonalPin).inv()

                if (notPinned.isNotEmpty()) {
                    normalMoves(own.knights and notPinned) { it.knightMoves() and moveableSquares }
                    normalMoves(own.bishops and notPinned) { it.bishopAttacks(occupied) and moveableSquares }
                    normalMoves(own.rooks and notPinned) { it.rookAttacks(occupied) and moveableSquares }
                    normalMoves(own.queens and notPinned) { it.queenAttacks(occupied) and moveableSquares }
                }

                kingMoves(targetSquares)
            }
        }

        private fun kingMoves(targetSquares: Bitboard) {
            val enemyKingMoves = enemy.kingSquare.kingMoves()
            val ownKingMoves = own.kingSquare.kingMoves() and targetSquares and enemyKingMoves.inv()

            if (ownKingMoves.isNotEmpty()) {
                val ownKingBanned = own.kingBanned.bitboard
                normalMoves(own.kingSquare, ownKingMoves and ownKingBanned.inv())

                if (own.checks.checkers.isEmpty()) {
                    castling(ownKingBanned)
                }
            }
        }

        private fun castling(ownKingBanned: Bitboard) {
            if (
                own.canCastleQueenSide() &&
                (position.occupied and own.castleQueenSideOccupied).isEmpty() &&
                (ownKingBanned and own.castleQueenSideAttacked).isEmpty()
            ) {
                castleQueenSide()
            }

            if (
                own.canCastleKingSide() &&
                (position.occupied and own.castleKingSideOccupied).isEmpty() &&
                (ownKingBanned and own.castleKingSideAttacked).isEmpty()
            ) {
                castleKingSide()
            }
        }

        private fun pawnMoves() {
            val pawnsThatCanWalkForward = own.pawns and own.pins.diagonal.inv()
            val pawnsThatCanMoveForward = pawnsThatCanWalkForward and enemy.pawnsForward(position.empty)

            pawnMoves(getPawnPushes(pawnsThatCanMoveForward and own.pawnsFirstRank.toBitboard()), own.pawnPushDelta)
            pawnMovesAndPromotions(getPawnForwardFromSquares(pawnsThatCanMoveForward), own.pawnForwardDelta)

            val pawnsThatCanWalkDiagonally = own.pawns and own.pins.straight.inv()
            enPassantCapture(pawnsThatCanWalkDiagonally)
            pawnMovesAndPromotions(getPawnsThatCanCapturesLeft(pawnsThatCanWalkDiagonally), own.pawnCapturesLeftDelta)
            pawnMovesAndPromotions(
                getPawnsThatCanCapturesRight(pawnsThatCanWalkDiagonally),
                own.pawnCapturesRightDelta,
            )
        }

        private inline fun getPawnForwardFromSquares(pawnsThatCanMoveForward: Bitboard): Bitboard {
            val pawns = pawnsThatCanMoveForward and enemy.pawnsForward(own.checks.mask)
            return (pawns and enemy.pawnsForward(own.pins.straight)) or (pawns and own.pins.straight.inv())
        }

        private inline fun getPawnPushes(pawnsPushCandidates: Bitboard): Bitboard {
            val pawns = pawnsPushCandidates and enemy.pawnsPush(position.empty and own.checks.mask)
            return (pawns and enemy.pawnsPush(own.pins.straight)) or (pawns and own.pins.straight.inv())
        }

        private inline fun getPawnsThatCanCapturesLeft(pawnsThatCanWalkDiagonally: Bitboard): Bitboard {
            var pawns =
                pawnsThatCanWalkDiagonally and enemy.pawnsCapturesRight(enemy.pieces and notRightFile and own.checks.mask)
            pawns = (pawns and enemy.pawnsCapturesRight(own.pins.diagonal)) or (pawns and own.pins.diagonal.inv())
            return pawns
        }

        private inline fun getPawnsThatCanCapturesRight(pawnsThatCanWalkDiagonally: Bitboard): Bitboard {
            var pawns =
                pawnsThatCanWalkDiagonally and enemy.pawnsCapturesLeft(enemy.pieces and notLeftFile and own.checks.mask)
            pawns = (pawns and enemy.pawnsCapturesLeft(own.pins.diagonal)) or (pawns and own.pins.diagonal.inv())
            return pawns
        }

        private fun enPassantCapture(pawnsThatCanWalkDiagonally: Bitboard) {
            if (isEnPassantCaptureAllowed()) {
                enPassantCaptureLeft(pawnsThatCanWalkDiagonally)
                enPassantCaptureRight(pawnsThatCanWalkDiagonally)
            }
        }

        private fun enPassantCaptureLeft(pawnsThatCanWalkDiagonally: Bitboard) {
            var pawn =
                pawnsThatCanWalkDiagonally and notLeftFile and ((own.enPassantTargetBit and own.checks.mask) shl 1)
            pawn = ((pawn and enemy.pawnsCapturesRight(own.pins.diagonal)) or (pawn and own.pins.diagonal.inv()))
            if (pawn.isNotEmpty()) {
                val square = pawn.square
                enPassantMove(square, own.pawnCapturesLeft(square))
            }
        }

        private fun enPassantCaptureRight(pawnsThatCanWalkDiagonally: Bitboard) {
            var pawn =
                pawnsThatCanWalkDiagonally and notRightFile and ((own.enPassantTargetBit and own.checks.mask) shr 1)
            pawn = ((pawn and enemy.pawnsCapturesLeft(own.pins.diagonal)) or (pawn and own.pins.diagonal.inv()))
            if (pawn.isNotEmpty()) {
                val square = pawn.square
                enPassantMove(square, own.pawnCapturesRight(square))
            }
        }

        private fun isEnPassantCaptureAllowed(): Boolean {
            if (position.enPassantSquare == Square.NONE) {
                return false
            }

            val enPassantTargetBit = own.enPassantTargetBit

            if ((enPassantTargetBit and own.pins.diagonal).isNotEmpty()
                || (enPassantTargetBit and own.pins.straight).isNotEmpty()
            ) {
                return false
            }

            val enPassantRank = own.enPassantRank.toBitboard()
            val enemyRooksAndQueensOnEnPassantRank = enPassantRank and (enemy.rooks or enemy.queens)

            if (
                (enPassantRank and own.king).isNotEmpty() &&
                enemyRooksAndQueensOnEnPassantRank.isNotEmpty() &&
                (enPassantRank and own.pawns).isNotEmpty()
            ) {
                val enPassantLeftPawn = own.pawns and ((enPassantTargetBit and notRightFile) shr 1)

                if (
                    enPassantLeftPawn.isNotEmpty() &&
                    (own.kingSquare.rookAttacks(position.occupied and (enPassantTargetBit or enPassantLeftPawn).inv()) and
                            enemyRooksAndQueensOnEnPassantRank)
                        .isNotEmpty()
                ) {
                    return false
                }

                val enPassantRightPawn = own.pawns and ((enPassantTargetBit and notLeftFile) shl 1)
                return enPassantRightPawn.isEmpty() ||
                        (own.kingSquare.rookAttacks(position.occupied and (enPassantTargetBit or enPassantRightPawn).inv()) and
                                enemyRooksAndQueensOnEnPassantRank)
                            .isEmpty()
            }

            return true
        }

        private inline fun normalMoves(moves: Bitboard, action: (Square) -> Bitboard) {
            moves.forEachBit {
                val square = it.square
                normalMoves(square, action.invoke(square))
            }
        }

        private fun pawnMovesAndPromotions(from: Bitboard, delta: Int) {
            val rankBeforePromotionBitboard = own.pawnsBeforePromotionRank.toBitboard()
            pawnMoves(from and rankBeforePromotionBitboard.inv(), delta)
            val promotions = from and rankBeforePromotionBitboard
            if (promotions.isNotEmpty()) pawnPromotions(promotions, delta)
        }
    }

    private class FillMoveListListener(
        kingSquare: Square,
        castleKingSideDestination: Square,
        castleQueenSideDestination: Square,
    ) : MoveGeneratorListener<MoveList> {

        constructor(own: Side) : this(own.kingSquare, own.castleKingSideDestination, own.castleQueenSideDestination)

        private val kingSideCastleMove = Move.castling(kingSquare, castleKingSideDestination)
        private val queenSideCastleMove = Move.castling(kingSquare, castleQueenSideDestination)

        @OptIn(ExperimentalUnsignedTypes::class)
        var moveList = MoveList()

        override fun init(initial: MoveList) {
            this.moveList = initial
            moveList.clear()
        }

        override inline fun normalMoves(from: Square, to: Bitboard) {
            val template = Move.from(from)
            to.forEachBit { moveList.add(template.withTo(it.index)) }
        }

        override inline fun enPassantMove(from: Square, to: Square) {
            moveList.add(Move.enPassant(from, to))
        }

        override inline fun pawnMoves(from: Bitboard, delta: Int) {
            from.forEachSquare { from ->
                val to = from + delta
                moveList.add(Move(from, to))
            }
        }

        override inline fun pawnPromotions(from: Bitboard, delta: Int) {
            from.forEachSquare { from ->
                val to = from + delta
                val move = Move(from, to)
                moveList.add(move.withPromoteToQueen())
                moveList.add(move.withPromoteToKnight())
                moveList.add(move.withPromoteToRook())
                moveList.add(move.withPromoteToBishop())
            }
        }

        override inline fun castleKingSide() {
            moveList.add(kingSideCastleMove)
        }

        override inline fun castleQueenSide() {
            moveList.add(queenSideCastleMove)
        }
    }

    private class CountMovesListener : MoveGeneratorListener<Long> {

        var moveCount: Long = 0L

        override fun init(initial: Long) {
            moveCount = initial
        }

        override inline fun normalMoves(from: Square, to: Bitboard) {
            moveCount += to.countOneBits()
        }

        override inline fun enPassantMove(from: Square, to: Square) {
            moveCount++
        }

        override inline fun pawnMoves(from: Bitboard, delta: Int) {
            moveCount += from.countOneBits()
        }

        override inline fun pawnPromotions(from: Bitboard, delta: Int) {
            moveCount += from.countOneBits() * 4
        }

        override inline fun castleKingSide() {
            moveCount++
        }

        override inline fun castleQueenSide() {
            moveCount++
        }
    }
}

