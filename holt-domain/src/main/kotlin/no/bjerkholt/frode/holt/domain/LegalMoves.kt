package no.bjerkholt.frode.holt.domain

import no.bjerkholt.frode.holt.domain.Bitboard.Companion.notLeftFile
import no.bjerkholt.frode.holt.domain.Bitboard.Companion.notRightFile
import no.bjerkholt.frode.holt.domain.piece.*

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
        return this.sorted().joinToString(separator = ", ", prefix = "[", postfix = "]") {
            it.toString()
        }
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

class IncrementalLegalMoves(
    board: StatefulBoard,
    val attackDefendMaps: AttackDefendMaps
) : AbstractLegalMoves(board) {

    override val count: Long
        get() {
            val moveCounter = MoveCounter(board)
            moveCounter.generate()
            return moveCounter.moveCount
        }

    override fun iterator(): Iterator<Move> {
        val moveGenerator = MoveGenerator(board)
        moveGenerator.generate()
        return moveGenerator.moves.build().iterator()
    }

    override val checks: Bitboard
        get() {
            val ownSide = board.ownSide()
            return attackDefendMaps.getAttacksTo(ownSide.kingSquare) and ownSide.occupied.inv()
        }

    var whiteKingBanned = Bitboard()
    var blackKingBanned = Bitboard()

    fun placePiece(
        piece: Piece,
        square: Square
    ) {
//        val data = data[square.ordinal]
//        val old = data.attacksFrom
//        val new = attackDefendMaps.getAttacksFrom(square) and board.own.inv()
//
//        if (old != new) {
//            data.attacksFrom = new
//            data.moves = new.map { Move(square, it.square) }
//        }

//        board.enemyKingSquare?.let { it.rookXRay(board.occupied) }
    }

    fun removePiece(
        piece: Piece,
        square: Square
    ) {
    }

    private abstract class AbstractMoveGenerator(board: StatefulBoard) {

        val own = if (board.isWhiteToMove()) board.whiteSide else board.blackSide
        val enemy = if (board.isWhiteToMove()) board.blackSide else board.whiteSide
        val occupied = board.occupied
        val ownPieces = own.occupied
        val enemyPieces = enemy.occupied
        val empty = occupied.inv()
        val pawnsPromotionRank = own.pawnsPromotionRank
        val pawnsPromotionRankBitboard = enemy.pawnsFirstRank.bitboard
        val ownKingSquare = own.kingSquare
        val enemyPawns = enemy.pawns
        val enemyRooksAndQueens = enemy.rooks or enemy.queens
        val enemyBishopsAndQueens = enemy.bishops or enemy.queens
        val enemyRooksAndQueensOnKingsPath = ownKingSquare.rookMoves() and enemyRooksAndQueens
        val enemyBishopsAndQueensOnKingsPath = ownKingSquare.bishopMoves() and enemyBishopsAndQueens
        val enemySlidersOnKingsPath = enemyRooksAndQueensOnKingsPath or enemyBishopsAndQueensOnKingsPath
        val enemySliderCaptures =
            ((ownKingSquare.rookAttacks(occupied) and enemyRooksAndQueens) or (ownKingSquare.bishopAttacks(occupied) and enemyBishopsAndQueens))
        val enPassantTarget = own.enPassantTarget
        val enPassantTargetBit = enPassantTarget?.bit ?: Bit()
        val checkMask = calculateChecks()
        var moveableSquares = Bitboard()
        var horizontalVerticalPin = Bitboard()
        var diagonalPin = Bitboard()
        var notPinned = Bitboard()

        open fun generate() {
            if (checkMask == DOUBLE_CHECK) {
                kingMoves()
            } else {
                moveableSquares = ownPieces.inv() and checkMask
                horizontalVerticalPin = calculateHorizontalVerticalPinnedPieces()
                diagonalPin = calculateDiagonallyPinnedPieces()
                notPinned = (horizontalVerticalPin or diagonalPin).inv()

                pawnMoves()
                normalMoves(own.knights and notPinned, moveableSquares) { it.knightMoves() }
                normalMoves(own.bishops and notPinned, moveableSquares) { it.bishopAttacks(occupied) }
                normalMoves(own.bishops and diagonalPin, moveableSquares and diagonalPin) {
                    it.bishopAttacks(
                        occupied
                    )
                }
                normalMoves(own.rooks and notPinned, moveableSquares) { it.rookAttacks(occupied) }
                normalMoves(own.rooks and horizontalVerticalPin, moveableSquares and horizontalVerticalPin) {
                    it.rookAttacks(occupied)
                }
                normalMoves(own.queens and notPinned, moveableSquares) { it.queenAttacks(occupied) }
                normalMoves(
                    own.queens and diagonalPin,
                    moveableSquares and diagonalPin
                ) { it.bishopAttacks(occupied) }
                normalMoves(own.queens and horizontalVerticalPin, moveableSquares and horizontalVerticalPin) {
                    it.rookAttacks(occupied)
                }
                kingMoves()
            }
        }

        private fun calculateChecks(): Bitboard {
            val knightCheck = ownKingSquare.knightMoves() and enemy.knights

            var checks = if (knightCheck.isNotEmpty()) {
                knightCheck
            } else {
                val kingBitboard = ownKingSquare.bitboard

                if ((enemy.pawnsCapturesLeft(enemyPawns and notLeftFile) and kingBitboard).isNotEmpty()) {
                    own.pawnsCapturesRight(kingBitboard)
                } else if ((enemy.pawnsCapturesRight(enemyPawns and notRightFile) and kingBitboard).isNotEmpty()) {
                    own.pawnsCapturesLeft(kingBitboard)
                } else {
                    NO_CHECK
                }
            }

            if (enemySlidersOnKingsPath.isNotEmpty()) {
                run {
                    enemySliderCaptures.forEach { bit ->
                        if (checks == NO_CHECK) {
                            checks = ownKingSquare.pinBetween(bit)
                        } else {
                            checks = DOUBLE_CHECK
                            return@run
                        }
                    }
                }
            }

            return checks
        }

        private fun calculateDiagonallyPinnedPieces(): Bitboard {
            if (enemyBishopsAndQueensOnKingsPath.isNotEmpty()) {
                return calculatePinned(
                    ownKingSquare.bishopXRay(occupied) and enemyBishopsAndQueens,
                    enPassantTarget?.let { ownPieces or it.bitboard } ?: ownPieces)
            }

            return Bitboard()
        }

        private fun calculateHorizontalVerticalPinnedPieces(): Bitboard {
            if (enemyRooksAndQueensOnKingsPath.isNotEmpty()) {
                return calculatePinned(
                    ownKingSquare.rookXRay(occupied) and enemyRooksAndQueens,
                    ownPieces
                )
            }

            return Bitboard()
        }

        private fun calculatePinned(bitboard: Bitboard, ownPieces: Bitboard): Bitboard {
            return bitboard
                .map { ownKingSquare.pinBetween(it) }
                .filter { (it and ownPieces).isNotEmpty() }
                .fold(Bitboard()) { result, pin -> result or pin }
        }

        private fun kingMoves() {
            val enemyKingMoves = enemy.kingSquare.kingMoves()
            val ownKingMoves = ownKingSquare.kingMoves() and
                    ownPieces.inv() and
                    enemyKingMoves.inv()
            val ownKingBanned = getOwnKingBanned(enemyKingMoves, ownKingMoves)
            normalMoves(ownKingSquare, ownKingMoves and ownKingBanned.inv())

            if (checkMask == NO_CHECK) {
                castling(ownKingBanned)
            }
        }

        private fun castling(ownKingBanned: Bitboard) {
            if (own.canCastleQueenSide()
                && (occupied and own.castleQueenSideOccupied).isEmpty()
                && (ownKingBanned and own.castleQueenSideAttacked).isEmpty()
            ) {
                castleQueenSide()
            }

            if (own.canCastleKingSide()
                && (occupied and own.castleKingSideOccupied).isEmpty()
                && (ownKingBanned and own.castleKingSideAttacked).isEmpty()
            ) {
                castleKingSide()
            }
        }

        private fun getOwnKingBanned(enemyKingMoves: Bitboard, ownKingMoves: Bitboard): Bitboard {
            var ownKingBanned = enemyKingMoves

            if (ownKingMoves.isNotEmpty()) {
                ownKingBanned = ownKingBanned or enemyKnightMoves() or
                        enemy.pawnsCapturesLeft(enemyPawns and notLeftFile) or
                        enemy.pawnsCapturesRight(enemyPawns and notRightFile) or
                        diagonalSliderCaptures() or
                        horizontalVerticalSliderCaptures()
            }

            if (enemySlidersOnKingsPath.isNotEmpty()) {
                ownKingBanned = ownKingBanned or enemySliderCaptures.fold(Bitboard()) { result, bit ->
                    result or ownKingSquare.checkBetween(bit.square)
                }
            }

            return ownKingBanned
        }

        private fun horizontalVerticalSliderCaptures(): Bitboard {
            return enemyRooksAndQueens.fold(Bitboard()) { result, bit -> result or bit.square.rookAttacks(occupied) }
        }

        private fun diagonalSliderCaptures(): Bitboard {
            return enemyBishopsAndQueens.fold(Bitboard()) { result, bit -> result or bit.square.bishopAttacks(occupied) }
        }

        private fun enemyKnightMoves(): Bitboard {
            return enemy.knights.fold(Bitboard()) { result, bit -> result or bit.square.knightMoves() }
        }

        protected fun pawnMoves() {
            val ownPawns = own.pawns
            val pawnsThatCanWalkForward = ownPawns and diagonalPin.inv()
            val pawnsThatCanMoveForward = pawnsThatCanWalkForward and enemy.pawnsForward(empty)
            pawnPushMoves(pawnsThatCanMoveForward and own.pawnsFirstRank.bitboard)
            pawnForwardMoves(pawnsThatCanMoveForward)
            val pawnsThatCanWalkDiagonally = ownPawns and horizontalVerticalPin.inv()
            enPassantCapture(pawnsThatCanWalkDiagonally)
            pawnsCapturesLeftMoves(pawnsThatCanWalkDiagonally)
            pawnsCapturesRightMoves(pawnsThatCanWalkDiagonally)
        }

        private fun pawnsCapturesRightMoves(pawnsThatCanWalkDiagonally: Bitboard) {
            val pawns = getPawnsThatCanCapturesRight(pawnsThatCanWalkDiagonally)
            pawnMoves(pawns) { own.pawnCapturesRight(it) }
        }

        private fun pawnsCapturesLeftMoves(pawnsThatCanWalkDiagonally: Bitboard) {
            val pawns = getPawnsThatCanCapturesLeft(pawnsThatCanWalkDiagonally)
            pawnMoves(pawns) { own.pawnCapturesLeft(it) }
        }

        private fun pawnForwardMoves(pawnsThatCanMoveForward: Bitboard) {
            var pawns = pawnsThatCanMoveForward and enemy.pawnsForward(checkMask)
            pawns = (pawns and enemy.pawnsForward(horizontalVerticalPin)) or (pawns and horizontalVerticalPin.inv())
            pawnMoves(pawns) { own.pawnForward(it) }
        }

        private fun pawnPushMoves(pawnsPushCandidates: Bitboard) {
            var pawns = pawnsPushCandidates and enemy.pawnsPush(empty and checkMask)
            pawns = (pawns and enemy.pawnsPush(horizontalVerticalPin)) or (pawns and horizontalVerticalPin.inv())
            pawnMoves(pawns) { own.pawnPush(it) }
        }

        private fun getPawnsThatCanCapturesLeft(pawnsThatCanWalkDiagonally: Bitboard): Bitboard {
            var pawns =
                pawnsThatCanWalkDiagonally and enemy.pawnsCapturesRight(enemyPieces and notRightFile and checkMask)
            pawns = (pawns and enemy.pawnsCapturesRight(diagonalPin)) or (pawns and diagonalPin.inv())
            return pawns
        }

        private fun getPawnsThatCanCapturesRight(pawnsThatCanWalkDiagonally: Bitboard): Bitboard {
            var pawns =
                pawnsThatCanWalkDiagonally and enemy.pawnsCapturesLeft(enemyPieces and notLeftFile and checkMask)
            pawns = (pawns and enemy.pawnsCapturesLeft(diagonalPin)) or (pawns and diagonalPin.inv())
            return pawns
        }

        private fun enPassantCapture(pawnsThatCanWalkDiagonally: Bitboard) {
            if (enPassantTarget != null && (enPassantTargetBit and notPinned).isNotEmpty() && isEnPassantCaptureAllowed()) {
                getPawnThatCanCaptureEnPassantRight(pawnsThatCanWalkDiagonally)?.let {
                    enPassantMove(it, own.pawnCapturesRight(it))
                }

                getPawnThatCanCaptureEnPassantLeft(pawnsThatCanWalkDiagonally)?.let {
                    enPassantMove(it, own.pawnCapturesLeft(it))
                }
            }
        }

        private fun getPawnThatCanCaptureEnPassantLeft(pawnsThatCanWalkDiagonally: Bitboard): Square? {
            var pawn = pawnsThatCanWalkDiagonally and notLeftFile and ((enPassantTargetBit and checkMask) shl 1)
            pawn = ((pawn and enemy.pawnsCapturesRight(diagonalPin)) or (pawn and diagonalPin.inv()))
            return if (pawn.isNotEmpty()) pawn.square else null
        }

        private fun getPawnThatCanCaptureEnPassantRight(pawnsThatCanWalkDiagonally: Bitboard): Square? {
            var pawn = pawnsThatCanWalkDiagonally and notRightFile and ((enPassantTargetBit and checkMask) shr 1)
            pawn = ((pawn and enemy.pawnsCapturesLeft(diagonalPin)) or (pawn and diagonalPin.inv()))
            return if (pawn.isNotEmpty()) pawn.square else null
        }

        private fun isEnPassantCaptureAllowed(): Boolean {
            if ((diagonalPin and enPassantTargetBit).isNotEmpty()) {
                return false
            }

            val enPassantRank = own.enPassantRank.bitboard
            val enemyRooksAndQueensOnEnPassantRank = enPassantRank and enemyRooksAndQueens
            val ownPawns = own.pawns

            if ((enPassantRank and ownKingSquare.bitboard).isNotEmpty()
                && enemyRooksAndQueensOnEnPassantRank.isNotEmpty() && (enPassantRank and ownPawns).isNotEmpty()
            ) {
                val enPassantLeftPawn = ownPawns and ((enPassantTargetBit and notRightFile) shr 1)

                if (enPassantLeftPawn.isNotEmpty() && (ownKingSquare.rookAttacks(
                        occupied and (enPassantTargetBit or enPassantLeftPawn).inv()
                    ) and enemyRooksAndQueensOnEnPassantRank).isNotEmpty()
                ) {
                    return false
                }

                val enPassantRightPawn = ownPawns and ((enPassantTargetBit and notLeftFile) shl 1)
                return enPassantRightPawn.isNotEmpty() || (ownKingSquare.rookAttacks(
                    occupied and (enPassantTargetBit or enPassantRightPawn).inv()
                ) and enemyRooksAndQueensOnEnPassantRank).isNotEmpty()
            }

            return true
        }

        private inline fun normalMoves(moves: Bitboard, filter: Bitboard, action: (Square) -> Bitboard) {
            moves.forEach {
                val square = it.square
                normalMoves(square, action.invoke(square) and filter)
            }
        }

        protected abstract fun normalMoves(from: Square, to: Bitboard)
        protected abstract fun enPassantMove(from: Square, to: Square)
        protected abstract fun pawnMoves(from: Bitboard, action: (Square) -> Square)
        protected abstract fun castleKingSide()
        protected abstract fun castleQueenSide()
    }

    private class MoveGenerator(board: StatefulBoard) :
        AbstractMoveGenerator(board) {
        val moves = MoveListBuilder()

        override inline fun normalMoves(from: Square, to: Bitboard) {
            to.forEach { moves.add(Move(from, it.square)) }
        }

        override inline fun enPassantMove(from: Square, to: Square) {
            moves.add(Move.enPassant(from, to))
        }

        override inline fun pawnMoves(from: Bitboard, action: (Square) -> Square) {
            from.forEach { bit ->
                val from = bit.square
                val to = action.invoke(from)

                if (to.rank == pawnsPromotionRank) {
                    moves.add(Move(from, to, PieceType.QUEEN))
                    moves.add(Move(from, to, PieceType.KNIGHT))
                    moves.add(Move(from, to, PieceType.ROOK))
                    moves.add(Move(from, to, PieceType.BISHOP))
                } else {
                    moves.add(Move(from, to))
                }
            }
        }

        override inline fun castleKingSide() {
            moves.add(Move.castling(own.kingSquare, own.castleKingSideDestination))
        }

        override inline fun castleQueenSide() {
            moves.add(Move.castling(own.kingSquare, own.castleQueenSideDestination))
        }
    }

    private class MoveCounter(board: StatefulBoard) : AbstractMoveGenerator(board) {
        var moveCount: Long = 0L

        override inline fun normalMoves(from: Square, to: Bitboard) {
            moveCount += to.countOneBits()
        }

        override inline fun enPassantMove(from: Square, to: Square) {
            moveCount++
        }

        override inline fun pawnMoves(from: Bitboard, action: (Square) -> Square) {
            moveCount += from.countOneBits()
            val promotions = from and pawnsPromotionRankBitboard
            if (promotions.isNotEmpty()) {
                moveCount += promotions.countOneBits() * 3
            }
        }

        override inline fun castleKingSide() {
            moveCount++
        }

        override inline fun castleQueenSide() {
            moveCount++
        }
    }
}




