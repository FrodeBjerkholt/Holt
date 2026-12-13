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

import kotlin.math.abs
import no.bjerkholt.frode.holt.core.Bitboard.Companion.notLeftFile
import no.bjerkholt.frode.holt.core.Bitboard.Companion.notRightFile
import no.bjerkholt.frode.holt.core.piece.bishopAttacks
import no.bjerkholt.frode.holt.core.piece.checkBetween
import no.bjerkholt.frode.holt.core.piece.kingMoves
import no.bjerkholt.frode.holt.core.piece.knightMoves
import no.bjerkholt.frode.holt.core.piece.queenAttacks
import no.bjerkholt.frode.holt.core.piece.rookAttacks

class LegalMoveGenerator(private val position: Position, private val ownSide: Side, private val enemySide: Side) {
    lateinit var moveList: MoveList

    fun generate() {
        val targetSquares = ownSide.pieces.inv()

        if (position.checkers.isMultipleOneBits()) {
            kingMoves(targetSquares, castling = false)
        } else {
            pawnMoves()
            pieceMoves(targetSquares and position.checkMask)
            kingMoves(targetSquares, castling = true)
        }
    }

    /**
     * The moves that change material alone, captures, captures en passant and promotions, in the order [generate]
     * lists them among the rest, so that this list and the full one with its quiet moves left out are the same list.
     * The quiescence search follows these and nothing else, and most of a search's nodes are its, so generating the
     * quiet moves there to throw them away was a good part of what the generator did.
     */
    fun generateTactical() {
        val targetSquares = enemySide.pieces

        if (position.checkers.isMultipleOneBits()) {
            kingMoves(targetSquares, castling = false)
        } else {
            tacticalPawnMoves()
            pieceMoves(targetSquares and position.checkMask)
            kingMoves(targetSquares, castling = false)
        }
    }

    /**
     * The moves that leave the material alone, [generate]'s list with [generateTactical]'s taken out of it and in the
     * order it lists them: what a search tries once the captures have not cut it off.
     */
    fun generateQuiet() {
        val targetSquares = position.empty

        if (position.checkers.isMultipleOneBits()) {
            kingMoves(targetSquares, castling = false)
        } else {
            quietPawnMoves()
            pieceMoves(targetSquares and position.checkMask)
            kingMoves(targetSquares, castling = true)
        }
    }

    /** The moves of the knights, bishops, rooks and queens to [moveableSquares], the pinned ones along their pins. */
    private fun pieceMoves(moveableSquares: Bitboard) {
        if (position.diagonalPins.isNotEmpty()) {
            normalMoves(ownSide.bishopsAndQueens and position.diagonalPins) {
                it.bishopAttacks(position.occupied) and moveableSquares and position.diagonalPins
            }
        }

        if (position.straightPins.isNotEmpty()) {
            normalMoves(ownSide.rooksAndQueens and position.straightPins) {
                it.rookAttacks(position.occupied) and moveableSquares and position.straightPins
            }
        }

        val notPinned = (position.straightPins or position.diagonalPins).inv()

        if (notPinned.isNotEmpty()) {
            normalMoves(ownSide.knights and notPinned) { it.knightMoves() and moveableSquares }
            normalMoves(ownSide.bishops and notPinned) { it.bishopAttacks(position.occupied) and moveableSquares }
            normalMoves(ownSide.rooks and notPinned) { it.rookAttacks(position.occupied) and moveableSquares }
            normalMoves(ownSide.queens and notPinned) { it.queenAttacks(position.occupied) and moveableSquares }
        }
    }

    /** The king's moves to [targetSquares], and [castling] where it is wanted and open. */
    private fun kingMoves(targetSquares: Bitboard, castling: Boolean) {
        val enemyKingMoves = enemySide.kingSquare.kingMoves()
        val ownKingMoves = ownSide.kingSquare.kingMoves() and targetSquares and enemyKingMoves.inv()

        // In Chess960 a king may have castling and nothing else, standing between its rook and its
        // pawns and changing places with the rook, so castling is not left to the king having
        // somewhere to step. Whether it is open at all is settled first, since what the king is
        // banned from costs something to work out.
        val castlingOpen =
            castling &&
                position.checkers.isEmpty() &&
                ((ownSide.canCastleKingSide() && (position.occupied and ownSide.castleKingSideOccupied).isEmpty()) ||
                    (ownSide.canCastleQueenSide() &&
                        (position.occupied and ownSide.castleQueenSideOccupied).isEmpty()))

        if (ownKingMoves.isEmpty() && !castlingOpen) return

        val ownKingBanned = kingBanned()

        if (ownKingMoves.isNotEmpty()) normalMoves(ownSide.kingSquare, ownKingMoves and ownKingBanned.inv())
        if (castlingOpen) castling(ownKingBanned)
    }

    /** Squares the king may not move to. Only computed when the king actually has somewhere to go. */
    private fun kingBanned(): Bitboard {
        val sliderCheckers = enemySide.sliders and position.checkers

        return enemySide.kingSquare.kingMoves() or
            enemySide.knights.merge { it.knightMoves() } or
            enemySide.pawnsCapturesLeft(enemySide.pawns and notLeftFile) or
            enemySide.pawnsCapturesRight(enemySide.pawns and notRightFile) or
            enemySide.bishopsAndQueens.merge { it.bishopAttacks(position.occupied) } or
            enemySide.rooksAndQueens.merge { it.rookAttacks(position.occupied) } or
            sliderCheckers.merge { ownSide.kingSquare.checkBetween(it) }
    }

    /**
     * The castlings that are open. The rook may not be pinned: [kingBanned] sees the board as it stands, with the rook
     * shutting the line from an enemy rook or queen on the back rank to where the king lands, and castling opens it.
     * Only Chess960 can pin a castling rook, as a queen on a1 pins a rook on b1 to a king on e1, which would castle
     * onto c1.
     */
    private fun castling(ownKingBanned: Bitboard) {
        if (
            ownSide.canCastleQueenSide() &&
                (position.occupied and ownSide.castleQueenSideOccupied).isEmpty() &&
                (ownKingBanned and ownSide.castleQueenSideAttacked).isEmpty() &&
                !(position.straightPins contains ownSide.queenSideRookSquare)
        ) {
            castleQueenSide()
        }

        if (
            ownSide.canCastleKingSide() &&
                (position.occupied and ownSide.castleKingSideOccupied).isEmpty() &&
                (ownKingBanned and ownSide.castleKingSideAttacked).isEmpty() &&
                !(position.straightPins contains ownSide.kingSideRookSquare)
        ) {
            castleKingSide()
        }
    }

    private fun pawnMoves() {
        val pawnsThatCanMoveForward =
            ownSide.pawns and position.diagonalPinsInv and enemySide.pawnsForward(position.empty)

        pawnMoves(
            getPawnPushes(pawnsThatCanMoveForward and ownSide.pawnsFirstRank.toBitboard()),
            ownSide.pawnPushDelta,
        )
        pawnMovesAndPromotions(getPawnForwardFromSquares(pawnsThatCanMoveForward), ownSide.pawnForwardDelta)

        pawnCaptures()
    }

    /** The pawn moves that leave the material alone, the pushes that do not promote, as [pawnMoves] lists them. */
    private fun quietPawnMoves() {
        val pawnsThatCanMoveForward =
            ownSide.pawns and position.diagonalPinsInv and enemySide.pawnsForward(position.empty)

        pawnMoves(
            getPawnPushes(pawnsThatCanMoveForward and ownSide.pawnsFirstRank.toBitboard()),
            ownSide.pawnPushDelta,
        )
        pawnMoves(
            getPawnForwardFromSquares(pawnsThatCanMoveForward) and ownSide.pawnsBeforePromotionRank.toBitboard().inv(),
            ownSide.pawnForwardDelta,
        )
    }

    /** The pawn moves that change material: the promotions by pushing, then the captures as [pawnMoves] lists them. */
    private fun tacticalPawnMoves() {
        val pawnsThatCanMoveForward =
            ownSide.pawns and position.diagonalPinsInv and enemySide.pawnsForward(position.empty)
        val promotions =
            getPawnForwardFromSquares(pawnsThatCanMoveForward) and ownSide.pawnsBeforePromotionRank.toBitboard()

        if (promotions.isNotEmpty()) pawnPromotions(promotions, ownSide.pawnForwardDelta)

        pawnCaptures()
    }

    private inline fun pawnCaptures() {
        val pawnsThatCanWalkDiagonally = ownSide.pawns and position.straightPinsInv

        if (position.enPassantSquare != Square.NONE) {
            enPassantCapture(pawnsThatCanWalkDiagonally)
        }
        pawnMovesAndPromotions(getPawnsThatCanCapturesLeft(pawnsThatCanWalkDiagonally), ownSide.pawnCapturesLeftDelta)
        pawnMovesAndPromotions(
            getPawnsThatCanCapturesRight(pawnsThatCanWalkDiagonally),
            ownSide.pawnCapturesRightDelta,
        )
    }

    private inline fun getPawnForwardFromSquares(pawnsThatCanMoveForward: Bitboard): Bitboard =
        pawnsThatCanMoveForward and
            enemySide.pawnsForward(position.checkMask) and
            (enemySide.pawnsForward(position.straightPins) or position.straightPinsInv)

    private inline fun getPawnPushes(pawnsPushCandidates: Bitboard): Bitboard =
        pawnsPushCandidates and
            enemySide.pawnsPush(position.empty and position.checkMask) and
            (enemySide.pawnsPush(position.straightPins) or position.straightPinsInv)

    private inline fun getPawnsThatCanCapturesLeft(pawnsThatCanWalkDiagonally: Bitboard): Bitboard =
        pawnsThatCanWalkDiagonally and
            enemySide.pawnsCapturesRight(enemySide.pieces and notRightFile and position.checkMask) and
            (enemySide.pawnsCapturesRight(position.diagonalPins) or position.diagonalPinsInv)

    private inline fun getPawnsThatCanCapturesRight(pawnsThatCanWalkDiagonally: Bitboard): Bitboard =
        pawnsThatCanWalkDiagonally and
            enemySide.pawnsCapturesLeft(enemySide.pieces and notLeftFile and position.checkMask) and
            (enemySide.pawnsCapturesLeft(position.diagonalPins) or position.diagonalPinsInv)

    /**
     * The en passant captures: by the pawn to the right of the target, which takes toward the a-file, and by the one
     * to its left. A target on an edge file steps off the board onto the next rank, which the file masks throw away.
     */
    private fun enPassantCapture(pawnsThatCanWalkDiagonally: Bitboard) {
        if (isEnPassantCaptureAllowed()) {
            enPassantCaptureLeft(pawnsThatCanWalkDiagonally)
            enPassantCaptureRight(pawnsThatCanWalkDiagonally)
        }
    }

    private fun enPassantCaptureLeft(pawnsThatCanWalkDiagonally: Bitboard) {
        val pawn =
            pawnsThatCanWalkDiagonally and
                notLeftFile and
                (ownSide.enPassantTargetBit and position.checkMask).right() and
                (enemySide.pawnsCapturesRight(position.diagonalPins) or position.diagonalPinsInv)

        if (pawn.isNotEmpty()) {
            val square = pawn.square
            enPassantMove(square, ownSide.pawnCapturesLeft(square))
        }
    }

    private fun enPassantCaptureRight(pawnsThatCanWalkDiagonally: Bitboard) {
        val pawn =
            pawnsThatCanWalkDiagonally and
                notRightFile and
                (ownSide.enPassantTargetBit and position.checkMask).left() and
                (enemySide.pawnsCapturesLeft(position.diagonalPins) or position.diagonalPinsInv)

        if (pawn.isNotEmpty()) {
            val square = pawn.square
            enPassantMove(square, ownSide.pawnCapturesRight(square))
        }
    }

    /**
     * Whether the en passant capture on offer may be played, as far as the pins cannot say.
     *
     * A capturer pinned along a line cannot take and one pinned along a diagonal can take only along it; the pin masks
     * settle both and the generator applies them. What they cannot see is a danger that lies in the pawn taken rather
     * than the taker. It may be the one piece between our king and a bishop or queen, which [Position.diagonalPins]
     * records as it would a pin, the pawn counted as ours for the purpose, and taking it bares the king, since the
     * capture lands beside that diagonal, never on it. A rook or queen on the file is no danger, since the capture
     * lands on the file. On the rank the two pawns stand on both leave at once, which no mask built around one blocker
     * can record, and a king on that rank is bared to a rook or queen beyond them, which is worked out by lifting the
     * two pawns off the rank and looking along it. Two capturers are never bared, since the other stays and blocks, so
     * one answer serves them both.
     */
    private fun isEnPassantCaptureAllowed(): Boolean {
        val target = ownSide.enPassantTargetBit

        if ((target and position.diagonalPins).isNotEmpty()) return false

        val rank = ownSide.enPassantRank.toBitboard()
        val enemyOnRank = rank and enemySide.rooksAndQueens

        if ((rank and ownSide.king).isEmpty() || enemyOnRank.isEmpty()) return true

        return !baresKingAlongRank(ownSide.pawns and (target and notLeftFile).left(), target, enemyOnRank) &&
            !baresKingAlongRank(ownSide.pawns and (target and notRightFile).right(), target, enemyOnRank)
    }

    /**
     * Whether taking [target] with [capturer], which lifts both off their rank, leaves the king open to one of
     * [enemyOnRank] along it. Never where there is no capturer.
     */
    private fun baresKingAlongRank(capturer: Bitboard, target: Bitboard, enemyOnRank: Bitboard): Boolean =
        capturer.isNotEmpty() &&
            (ownSide.kingSquare.rookAttacks(position.occupied and (target or capturer).inv()) and enemyOnRank)
                .isNotEmpty()

    private inline fun normalMoves(moves: Bitboard, action: (Square) -> Bitboard) {
        moves.forEachBit {
            val square = it.square
            normalMoves(square, action.invoke(square))
        }
    }

    private fun pawnMovesAndPromotions(from: Bitboard, delta: Int) {
        val rankBeforePromotionBitboard = ownSide.pawnsBeforePromotionRank.toBitboard()
        pawnMoves(from and rankBeforePromotionBitboard.inv(), delta)
        val promotions = from and rankBeforePromotionBitboard
        if (promotions.isNotEmpty()) pawnPromotions(promotions, delta)
    }

    private inline fun normalMoves(from: Square, to: Bitboard) {
        val template = Move.from(from)
        to.forEachBit { moveList.add(template.withTo(it.square)) }
    }

    private inline fun enPassantMove(from: Square, to: Square) {
        moveList.add(Move.enPassant(from, to))
    }

    private inline fun pawnMoves(from: Bitboard, delta: Int) {
        from.forEachSquare { from ->
            val to = from + delta
            moveList.add(Move(from, to))
        }
    }

    private inline fun pawnPromotions(from: Bitboard, delta: Int) {
        from.forEachSquare { from ->
            val to = from + delta
            val move = Move(from, to)
            moveList.add(move.promotingTo(PieceType.QUEEN))
            moveList.add(move.promotingTo(PieceType.KNIGHT))
            moveList.add(move.promotingTo(PieceType.ROOK))
            moveList.add(move.promotingTo(PieceType.BISHOP))
        }
    }

    private inline fun castleKingSide() {
        moveList.add(Move.castling(ownSide.kingStartingSquare, ownSide.kingSideRookSquare))
    }

    private inline fun castleQueenSide() {
        moveList.add(Move.castling(ownSide.kingStartingSquare, ownSide.queenSideRookSquare))
    }
}

/**
 * Whether the position can vouch for [move] from the piece on its square and the masks it keeps, without generating
 * its moves: false where it cannot tell, which is never a claim that the move is illegal.
 *
 * A search tries the transposition table's move first at every node, and most nodes that are cut off are cut off by
 * it; generating and scoring every move first, an exchange for every capture included, is work those nodes never use.
 * The table's move came from an earlier search of the same position, so it is nearly always legal, and the question is
 * only whether it can be trusted without the list. The rules are the generator's own, read for one move: the piece is
 * the side to move's and reaches the square through what stands in the way, a king goes nowhere an enemy piece attacks
 * once it has left its square, nothing but the king moves out of a double check, every other move lands in the check
 * mask, and a pinned piece stays on its pin. Castling and a capture en passant have rules of their own, and are left
 * to the generator.
 */
fun Position.vouchesFor(move: Move): Boolean {
    val type = move.type
    if (type == MoveType.CASTLING || type == MoveType.EN_PASSANT) return false

    val from = move.from
    val to = move.to
    val piece = getPiece(from)
    if (piece == Piece.NONE || piece.color != colorToMove) return false

    val target = getPiece(to)
    if (target != Piece.NONE && target.color == colorToMove) return false

    if (piece.type == PieceType.KING) {
        if (type != MoveType.NORMAL || !(from.kingMoves() contains to)) return false

        return (attackersTo(to, occupied xor from.toBitboard()) and enemySide.pieces).isEmpty()
    }

    if (checkers.isMultipleOneBits() || !(checkMask contains to)) return false

    // A pinned piece stays on its pin, the line from the king through it. The mask holds every
    // such line of its kind, so a square on another piece's pin is in it too, and a move that left
    // its own line for that one would pass by the mask alone: a queen pinned on a file moving
    // diagonally onto the rank an own knight is pinned along. The move is held to the step that
    // follows the pin as well: a rook's along a rank or file, a bishop's along a diagonal, a pawn's
    // push along a file and its capture along a diagonal, and no step at all for a knight.
    val straightPinned = straightPins contains from
    val diagonalPinned = diagonalPins contains from
    if (straightPinned && !(straightPins contains to)) return false
    if (diagonalPinned && !(diagonalPins contains to)) return false

    if (piece.type == PieceType.PAWN) {
        val promotes = to.rank == ownSide.pawnsPromotionRank
        if ((type == MoveType.PROMOTION) != promotes) return false

        val side = ownSide
        val delta = to.index - from.index

        return when (delta) {
            side.pawnForwardDelta -> !diagonalPinned && target == Piece.NONE
            side.pawnPushDelta ->
                !diagonalPinned &&
                    from.rank == side.pawnsFirstRank &&
                    target == Piece.NONE &&
                    getPiece(from + side.pawnForwardDelta) == Piece.NONE
            side.pawnCapturesLeftDelta,
            side.pawnCapturesRightDelta ->
                !straightPinned && target != Piece.NONE && abs(to.file.index - from.file.index) == 1
            else -> false
        }
    }

    if (type != MoveType.NORMAL) return false

    val reach =
        if (straightPinned) {
            if (piece.type != PieceType.ROOK && piece.type != PieceType.QUEEN) return false
            from.rookAttacks(occupied)
        } else if (diagonalPinned) {
            if (piece.type != PieceType.BISHOP && piece.type != PieceType.QUEEN) return false
            from.bishopAttacks(occupied)
        } else
            when (piece.type) {
                PieceType.KNIGHT -> from.knightMoves()
                PieceType.BISHOP -> from.bishopAttacks(occupied)
                PieceType.ROOK -> from.rookAttacks(occupied)
                else -> from.queenAttacks(occupied)
            }

    return reach contains to
}
