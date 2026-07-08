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

private val NO_CHECK = Bitboard(0xFFFFFFFFFFFFFFFFUL.toLong())
private val DOUBLE_CHECK = Bitboard()

interface LegalMoves : Iterable<Move> {

    val count: Long

    fun isEmpty(): Boolean = count > 0

    val checks: Bitboard

    fun get(move: SAN): Move
}

abstract class AbstractLegalMoves(val board: StatefulBoard) : LegalMoves {

    override fun toString(): String {
        return this.sorted().joinToString(separator = ", ", prefix = "[", postfix = "]") { it.toString() }
    }

    override fun get(move: SAN): Move {
        val info = move.toInfo()

        for (legalMove in this) {
            if (legalMove.matches(info, board)) {
                return legalMove
            }
        }

        throw IllegalArgumentException("No legal move found for $move. Legal moves are $this")
    }
}

class IncrementalLegalMoves(board: StatefulBoard, val attackDefendMaps: AttackDefendMaps) : AbstractLegalMoves(board) {

    private val whiteFillMoveListListener = FillMoveListListener(board.whiteSide)
    private val blackFillMoveListListener = FillMoveListListener(board.blackSide)
    private val whiteLegalMoveGenerator = MoveGenerator(board.whiteSide, board.blackSide, whiteFillMoveListListener)
    private val blackLegalMoveGenerator = MoveGenerator(board.blackSide, board.whiteSide, blackFillMoveListListener)
    private val countMovesListener = CountMovesListener()
    private val whiteLegalMoveCounter = MoveGenerator(board.whiteSide, board.blackSide, countMovesListener)
    private val blackLegalMoveCounter = MoveGenerator(board.blackSide, board.whiteSide, countMovesListener)

    override val count: Long
        get() {
            val generator = if (board.isWhiteToMove()) whiteLegalMoveCounter else blackLegalMoveCounter
            generator.generate(0L)
            return countMovesListener.moveCount
        }

    override fun iterator(): Iterator<Move> {
        val moveList = getMoveList(board)
        val generator = if (board.isWhiteToMove()) whiteLegalMoveGenerator else blackLegalMoveGenerator
        generator.generate(moveList)
        return moveList.iterator()
    }

    override val checks: Bitboard
        get() {
            val ownSide = board.ownSide()
            return attackDefendMaps.getAttacksTo(ownSide.kingSquare) and ownSide.occupied.inv()
        }

    var whiteKingBanned = Bitboard()
    var blackKingBanned = Bitboard()

    fun placePiece(piece: Piece, square: Square) {}

    fun removePiece(piece: Piece, square: Square) {}

    companion object {
        private val moveLists: Array<MoveList?> = Array(1000) { null }

        @OptIn(ExperimentalUnsignedTypes::class)
        private fun getMoveList(board: StatefulBoard): MoveList {
            val plies = board.plies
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

    private class MoveGenerator<T>(var own: BoardSide, var enemy: BoardSide, listener: MoveGeneratorListener<T>) :
        MoveGeneratorListener<T> by listener {

        var occupied = Bitboard()
        var ownPieces = Bitboard()
        var enemyPieces = Bitboard()
        var empty = Bitboard()
        var ownKingSquare = Square.e1
        var ownPawns = Bitboard()
        var enemyPawns = Bitboard()
        var enemyRooksAndQueens = Bitboard()
        var enemyBishopsAndQueens = Bitboard()
        var enemyRooksAndQueensOnKingsPath = Bitboard()
        var enemyBishopsAndQueensOnKingsPath = Bitboard()
        var enemySlidersOnKingsPath = Bitboard()
        var enemySliderCaptures = Bitboard()
        var enPassantTarget = Square.NONE
        var enPassantTargetBit = Bitboard()
        var rankBeforePromotionBitboard = Bitboard()
        var checkMask = Bitboard()
        var moveableSquares = Bitboard()
        var horizontalVerticalPin = Bitboard()
        var horizontalVerticalPinInv = Bitboard()
        var diagonalPin = Bitboard()
        var diagonalPinInv = Bitboard()
        var notPinned = Bitboard()

        fun generate(initial: T) {
            init(initial)
            prepare()
            checkMask = calculateChecks()

            if (checkMask == DOUBLE_CHECK) {
                kingMoves()
            } else {
                moveableSquares = ownPieces.inv() and checkMask
                horizontalVerticalPin = calculateHorizontalVerticalPinnedPieces()
                horizontalVerticalPinInv = horizontalVerticalPin.inv()
                diagonalPin = calculateDiagonallyPinnedPieces()
                diagonalPinInv = diagonalPin.inv()
                notPinned = (horizontalVerticalPin or diagonalPin).inv()

                pawnMoves()

                if(notPinned.isNotEmpty()) {
                    normalMoves(own.knights and notPinned, moveableSquares) { it.knightMoves() }
                    normalMoves(own.bishops and notPinned, moveableSquares) { it.bishopAttacks(occupied) }
                    normalMoves(own.rooks and notPinned, moveableSquares) { it.rookAttacks(occupied) }
                    normalMoves(own.queens and notPinned, moveableSquares) { it.queenAttacks(occupied) }
                }

                if(diagonalPin.isNotEmpty()) {
                    normalMoves((own.bishops or own.queens) and diagonalPin, moveableSquares and diagonalPin) {
                        it.bishopAttacks(occupied)
                    }
                }

                if(horizontalVerticalPin.isNotEmpty()) {
                    normalMoves(
                        (own.rooks or own.queens) and horizontalVerticalPin,
                        moveableSquares and horizontalVerticalPin,
                    ) {
                        it.rookAttacks(occupied)
                    }
                }

                kingMoves()
            }
        }

        private fun prepare() {
            ownPieces = own.occupied
            enemyPieces = enemy.occupied
            occupied = ownPieces or enemyPieces
            empty = occupied.inv()
            ownKingSquare = own.kingSquare
            ownPawns = own.pawns
            enemyPawns = enemy.pawns
            enemyRooksAndQueens = enemy.rooks or enemy.queens
            enemyBishopsAndQueens = enemy.bishops or enemy.queens
            enemyRooksAndQueensOnKingsPath = ownKingSquare.rookMoves() and enemyRooksAndQueens
            enemyBishopsAndQueensOnKingsPath = ownKingSquare.bishopMoves() and enemyBishopsAndQueens
            enemySlidersOnKingsPath = enemyRooksAndQueensOnKingsPath or enemyBishopsAndQueensOnKingsPath
            enemySliderCaptures =
                ((ownKingSquare.rookAttacks(occupied) and enemyRooksAndQueens) or
                        (ownKingSquare.bishopAttacks(occupied) and enemyBishopsAndQueens))
            enPassantTarget = own.enPassantTarget
            enPassantTargetBit = if (enPassantTarget != Square.NONE) enPassantTarget.toBitboard() else Bitboard()
            rankBeforePromotionBitboard = own.pawnsBeforePromotionRank.toBitboard()
        }

        private fun calculateChecks(): Bitboard {
            val knightCheck = ownKingSquare.knightMoves() and enemy.knights

            val checks =
                if (knightCheck.isNotEmpty()) {
                    knightCheck
                } else {
                    val kingBitboard = ownKingSquare.toBitboard()

                    if ((enemy.pawnsCapturesLeft(enemyPawns and notLeftFile) and kingBitboard).isNotEmpty()) {
                        own.pawnsCapturesRight(kingBitboard)
                    } else if ((enemy.pawnsCapturesRight(enemyPawns and notRightFile) and kingBitboard).isNotEmpty()) {
                        own.pawnsCapturesLeft(kingBitboard)
                    } else {
                        NO_CHECK
                    }
                }

            if (enemySlidersOnKingsPath.isNotEmpty() && enemySliderCaptures.isNotEmpty()) {
                if (checks != NO_CHECK) return DOUBLE_CHECK
                val first = enemySliderCaptures.first()
                return if (first == enemySliderCaptures) ownKingSquare.pinBetween(first) else DOUBLE_CHECK
            }

            return checks
        }

        private fun calculateDiagonallyPinnedPieces(): Bitboard {
            if (enemyBishopsAndQueensOnKingsPath.isNotEmpty()) {
                return calculatePinned(
                    ownKingSquare.bishopXRay(occupied) and enemyBishopsAndQueens,
                    ownPieces or enPassantTargetBit
                )
            }

            return Bitboard()
        }

        private fun calculateHorizontalVerticalPinnedPieces(): Bitboard {
            if (enemyRooksAndQueensOnKingsPath.isNotEmpty()) {
                return calculatePinned(ownKingSquare.rookXRay(occupied) and enemyRooksAndQueens, ownPieces)
            }

            return Bitboard()
        }

        private fun calculatePinned(bitboard: Bitboard, ownPieces: Bitboard): Bitboard {
            return bitboard.merge {
                val pin = ownKingSquare.pinBetween(it)
                if ((pin and ownPieces).isNotEmpty()) pin else Bitboard()
            }
        }

        private fun kingMoves() {
            val enemyKingMoves = enemy.kingSquare.kingMoves()
            val ownKingMoves = ownKingSquare.kingMoves() and ownPieces.inv() and enemyKingMoves.inv()

            if (ownKingMoves.isNotEmpty()) {
                val ownKingBanned = getOwnKingBanned(enemyKingMoves, ownKingMoves)
                normalMoves(ownKingSquare, ownKingMoves and ownKingBanned.inv())

                if (checkMask == NO_CHECK) {
                    castling(ownKingBanned)
                }
            }
        }

        private fun castling(ownKingBanned: Bitboard) {
            if (
                own.canCastleQueenSide() &&
                (occupied and own.castleQueenSideOccupied).isEmpty() &&
                (ownKingBanned and own.castleQueenSideAttacked).isEmpty()
            ) {
                castleQueenSide()
            }

            if (
                own.canCastleKingSide() &&
                (occupied and own.castleKingSideOccupied).isEmpty() &&
                (ownKingBanned and own.castleKingSideAttacked).isEmpty()
            ) {
                castleKingSide()
            }
        }

        private fun getOwnKingBanned(enemyKingMoves: Bitboard, ownKingMoves: Bitboard): Bitboard {
            var ownKingBanned = enemyKingMoves

            if (ownKingMoves.isNotEmpty()) {
                ownKingBanned =
                    ownKingBanned or
                            enemyKnightMoves() or
                            enemy.pawnsCapturesLeft(enemyPawns and notLeftFile) or
                            enemy.pawnsCapturesRight(enemyPawns and notRightFile) or
                            diagonalSliderCaptures() or
                            horizontalVerticalSliderCaptures()
            }

            if (enemySlidersOnKingsPath.isNotEmpty()) {
                ownKingBanned = ownKingBanned or enemySliderCaptures.merge { ownKingSquare.checkBetween(it) }
            }

            return ownKingBanned
        }

        private inline fun horizontalVerticalSliderCaptures(): Bitboard {
            return enemyRooksAndQueens.merge { it.rookAttacks(occupied) }
        }

        private inline fun diagonalSliderCaptures(): Bitboard {
            return enemyBishopsAndQueens.merge { it.bishopAttacks(occupied) }
        }

        private inline fun enemyKnightMoves(): Bitboard {
            return enemy.knights.merge { it.knightMoves() }
        }

        private fun pawnMoves() {
            val pawnsThatCanWalkForward = ownPawns and diagonalPinInv
            val pawnsThatCanMoveForward = pawnsThatCanWalkForward and enemy.pawnsForward(empty)

            pawnMoves(getPawnPushes(pawnsThatCanMoveForward and own.pawnsFirstRank.toBitboard()), own.pawnPushDelta)
            pawnMovesAndPromotions(getPawnForwardFromSquares(pawnsThatCanMoveForward), own.pawnForwardDelta)

            val pawnsThatCanWalkDiagonally = ownPawns and horizontalVerticalPinInv
            enPassantCapture(pawnsThatCanWalkDiagonally)
            pawnMovesAndPromotions(getPawnsThatCanCapturesLeft(pawnsThatCanWalkDiagonally), own.pawnCapturesLeftDelta)
            pawnMovesAndPromotions(
                getPawnsThatCanCapturesRight(pawnsThatCanWalkDiagonally),
                own.pawnCapturesRightDelta,
            )
        }

        private inline fun getPawnForwardFromSquares(pawnsThatCanMoveForward: Bitboard): Bitboard {
            val pawns = pawnsThatCanMoveForward and enemy.pawnsForward(checkMask)
            return (pawns and enemy.pawnsForward(horizontalVerticalPin)) or (pawns and horizontalVerticalPinInv)
        }

        private inline fun getPawnPushes(pawnsPushCandidates: Bitboard): Bitboard {
            val pawns = pawnsPushCandidates and enemy.pawnsPush(empty and checkMask)
            return (pawns and enemy.pawnsPush(horizontalVerticalPin)) or (pawns and horizontalVerticalPinInv)
        }

        private inline fun getPawnsThatCanCapturesLeft(pawnsThatCanWalkDiagonally: Bitboard): Bitboard {
            var pawns =
                pawnsThatCanWalkDiagonally and enemy.pawnsCapturesRight(enemyPieces and notRightFile and checkMask)
            pawns = (pawns and enemy.pawnsCapturesRight(diagonalPin)) or (pawns and diagonalPinInv)
            return pawns
        }

        private inline fun getPawnsThatCanCapturesRight(pawnsThatCanWalkDiagonally: Bitboard): Bitboard {
            var pawns =
                pawnsThatCanWalkDiagonally and enemy.pawnsCapturesLeft(enemyPieces and notLeftFile and checkMask)
            pawns = (pawns and enemy.pawnsCapturesLeft(diagonalPin)) or (pawns and diagonalPinInv)
            return pawns
        }

        private fun enPassantCapture(pawnsThatCanWalkDiagonally: Bitboard) {
            if (
                enPassantTarget != Square.NONE &&
                (enPassantTargetBit and notPinned).isNotEmpty() &&
                isEnPassantCaptureAllowed()
            ) {
                enPassantCaptureLeft(pawnsThatCanWalkDiagonally)
                enPassantCaptureRight(pawnsThatCanWalkDiagonally)
            }
        }

        private fun enPassantCaptureLeft(pawnsThatCanWalkDiagonally: Bitboard) {
            var pawn = pawnsThatCanWalkDiagonally and notLeftFile and ((enPassantTargetBit and checkMask) shl 1)
            pawn = ((pawn and enemy.pawnsCapturesRight(diagonalPin)) or (pawn and diagonalPin.inv()))
            if (pawn.isNotEmpty()) {
                val square = pawn.square
                enPassantMove(square, own.pawnCapturesLeft(square))
            }
        }

        private fun enPassantCaptureRight(pawnsThatCanWalkDiagonally: Bitboard) {
            var pawn = pawnsThatCanWalkDiagonally and notRightFile and ((enPassantTargetBit and checkMask) shr 1)
            pawn = ((pawn and enemy.pawnsCapturesLeft(diagonalPin)) or (pawn and diagonalPin.inv()))
            if (pawn.isNotEmpty()) {
                val square = pawn.square
                enPassantMove(square, own.pawnCapturesRight(square))
            }
        }

        private fun isEnPassantCaptureAllowed(): Boolean {
            if ((diagonalPin and enPassantTargetBit).isNotEmpty()) {
                return false
            }

            val enPassantRank = own.enPassantRank.toBitboard()
            val enemyRooksAndQueensOnEnPassantRank = enPassantRank and enemyRooksAndQueens

            if (
                (enPassantRank and ownKingSquare.toBitboard()).isNotEmpty() &&
                enemyRooksAndQueensOnEnPassantRank.isNotEmpty() &&
                (enPassantRank and ownPawns).isNotEmpty()
            ) {
                val enPassantLeftPawn = ownPawns and ((enPassantTargetBit and notRightFile) shr 1)

                if (
                    enPassantLeftPawn.isNotEmpty() &&
                    (ownKingSquare.rookAttacks(occupied and (enPassantTargetBit or enPassantLeftPawn).inv()) and
                            enemyRooksAndQueensOnEnPassantRank)
                        .isNotEmpty()
                ) {
                    return false
                }

                val enPassantRightPawn = ownPawns and ((enPassantTargetBit and notLeftFile) shl 1)
                return enPassantRightPawn.isEmpty() ||
                        (ownKingSquare.rookAttacks(occupied and (enPassantTargetBit or enPassantRightPawn).inv()) and
                                enemyRooksAndQueensOnEnPassantRank)
                            .isEmpty()
            }

            return true
        }

        private inline fun normalMoves(moves: Bitboard, filter: Bitboard, action: (Square) -> Bitboard) {
            moves.forEachBit {
                val square = it.square
                normalMoves(square, action.invoke(square) and filter)
            }
        }

        private fun pawnMovesAndPromotions(from: Bitboard, delta: Int) {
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

        constructor(
            own: BoardSide
        ) : this(own.kingSquare, own.castleKingSideDestination, own.castleQueenSideDestination)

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
            from.forEachBit {
                val from = it.square
                val to = from + delta
                moveList.add(Move(from, to))
            }
        }

        override inline fun pawnPromotions(from: Bitboard, delta: Int) {
            from.forEachBit {
                val from = it.square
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
