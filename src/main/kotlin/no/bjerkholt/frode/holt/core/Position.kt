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
@file:OptIn(ExperimentalUnsignedTypes::class)

package no.bjerkholt.frode.holt.core

import no.bjerkholt.frode.holt.core.Bitboard.Companion.notLeftFile
import no.bjerkholt.frode.holt.core.Bitboard.Companion.notRightFile
import no.bjerkholt.frode.holt.core.piece.bishopAttacks
import no.bjerkholt.frode.holt.core.piece.bishopMoves
import no.bjerkholt.frode.holt.core.piece.knightMoves
import no.bjerkholt.frode.holt.core.piece.pinBetween
import no.bjerkholt.frode.holt.core.piece.rookAttacks
import no.bjerkholt.frode.holt.core.piece.rookMoves
import no.bjerkholt.frode.holt.eval.Accumulator

/** For every square, the squares a bishop standing on it would reach across an empty board. See [givesCheck]. */
private val DIAGONALS_THROUGH = LongArray(64) { Square(it).bishopAttacks(Bitboard.empty).toLong() }

/** For every square, the squares a rook standing on it would reach across an empty board. */
private val LINES_THROUGH = LongArray(64) { Square(it).rookAttacks(Bitboard.empty).toLong() }

/** How many plies a board has room for when it is made, before it has to grow. See [DefaultPosition.history]. */
internal const val PLIES_HELD = 1000

/** The keys a board keeps besides the Zobrist key: the pawns', each colour's pieces' and the minor pieces'. */
private const val BOARD_KEYS = 4

interface Position : Board, MutableState {

    val ownSide: Side
    val enemySide: Side

    /**
     * The two sides by colour rather than by whose turn it is.
     *
     * [ownSide] and [enemySide] are what a move generator wants, since it is always generating for whoever is to move.
     * Anything that scores a position wants these instead: an evaluation is a difference between the colours and does
     * not change its mind about which way round it is halfway through.
     */
    val whiteSide: Side
    val blackSide: Side

    val history: History

    val checkers: Bitboard
    val checkMask: Bitboard

    val straightPins: Bitboard
    val straightPinsInv: Bitboard
    val diagonalPins: Bitboard
    val diagonalPinsInv: Bitboard

    val legalMoves: MoveList

    /**
     * The legal moves that change material, captures, captures en passant and promotions, as [legalMoves] lists them.
     */
    val tacticalMoves: MoveList

    /** The legal moves that leave the material as it is, the rest of [legalMoves], as it lists them. */
    val quietMoves: MoveList

    fun make(move: Move)

    fun unmake()

    /**
     * Passes the turn to the other side, which no chess rule allows but a search uses to ask what would happen if it
     * did nothing. Must be undone with [unmakeNull] rather than [unmake].
     */
    fun makeNull()

    fun unmakeNull()

    fun givesCheck(move: Move): Boolean
}

/**
 * The legal move from [from] to [to] in this position, promoting to [promoteTo] where that is a piece, or [Move.NONE]
 * where there is no such move.
 *
 * Castling answers to both of the squares its move can be named by, the king's own destination as in `e1g1` and its
 * rook's square as in `e1h1`, which is how Chess960 writes it. A plain move of the king is taken before either: in
 * Chess960 a king may have both a step to a square and a castling that lands there, which is the reason the rook's
 * square is the name used when Chess960 is being played. See `UciMove`.
 */
fun Position.moveFor(from: Square, to: Square, promoteTo: PieceType = PieceType.NONE): Move {
    var castling = Move.NONE

    for (move in legalMoves) {
        if (move.from != from) continue

        // A letter after the squares asks for a promotion, and names no other move: every other
        // move type leaves the bits of what it promotes to unset, and they read as a knight,
        // which took e2e4n for e2e4.
        if (promoteTo != PieceType.NONE && (move.type != MoveType.PROMOTION || move.promoteTo != promoteTo)) continue

        if (move.type == MoveType.CASTLING) {
            if (move.to == to || move.castlingKingDestination == to) castling = move
            continue
        }

        if (move.to != to) continue

        return move
    }

    return castling
}

class Calculated {
    var checkers: Bitboard = Bitboard()
    var checkMask: Bitboard = Bitboard()
    var straightPins: Bitboard = Bitboard()
    var straightPinsInv: Bitboard = Bitboard()
    var diagonalPins: Bitboard = Bitboard()
    var diagonalPinsInv: Bitboard = Bitboard()
    val legalMoves: MoveList = MoveList()
    val tacticalMoves: MoveList = MoveList()
    val quietMoves: MoveList = MoveList()

    /**
     * The squares each kind of piece of the side to move would give check from, the enemy king's lines as the board
     * stands, held by [PieceType.index] so that a move asks it with one read rather than a choice among the kinds: a
     * queen's are a bishop's and a rook's together, and a king's, and those of no piece, are none. Beside them, the
     * pieces of the side to move that stand alone between that king and a slider of theirs, which uncover a check by
     * moving off the line. Worked out on the first [DefaultPosition.givesCheck] asked of the position, once for all
     * its moves, rather than once for every move. See [checksKnown].
     */
    val directChecks: BitboardArray = BitboardArray(PieceType.NONE.index + 1)
    var discoverers: Bitboard = Bitboard()

    /**
     * Whether the squares to check from and the [discoverers] have been worked out for this position yet. A node cut
     * off before its first move, by the table, by reverse futility, by a null move or by standing pat, never asks.
     */
    var checksKnown: Boolean = false

    /**
     * Whether [legalMoves] has been filled in for this position yet.
     *
     * The moves are worked out when somebody asks for them rather than when the position arrives. Two thirds of the
     * positions a search makes are never asked: a node that stands pat in quiescence, or that is answered out of the
     * transposition table, reaches its score without looking at a single move.
     */
    var generated: Boolean = false

    /** Whether [tacticalMoves] has been filled in for this position yet, kept apart since it is a list of its own. */
    var tacticalGenerated: Boolean = false

    /** Whether [quietMoves] has been filled in for this position yet. */
    var quietGenerated: Boolean = false
}

class Calculator(private val position: Position, private val ownSide: Side, private val enemySide: Side) {
    private val legalMoveGenerator = LegalMoveGenerator(position, ownSide, enemySide)

    /**
     * Works out what is true of the position without working out the moves.
     *
     * Checkers and pins are wanted by nearly everything and cost little. The move list is wanted by rather less than
     * half of the positions a search makes, and costs a great deal, so it waits until [generate] is asked for, and the
     * squares its moves give check from wait for [findChecks].
     */
    fun calculate(calculated: Calculated) {
        calculated.checkers = calculateCheckers()
        calculated.checkMask = calculateCheckMask(calculated.checkers)
        calculated.straightPins = calculateStraightPins()
        calculated.straightPinsInv = calculated.straightPins.inv()
        calculated.diagonalPins = calculateDiagonalPins()
        calculated.diagonalPinsInv = calculated.diagonalPins.inv()
        calculated.generated = false
        calculated.tacticalGenerated = false
        calculated.quietGenerated = false
        calculated.checksKnown = false
    }

    /**
     * Works out where each kind of piece of the side to move would give check from, and which of its pieces would
     * uncover one by moving, for [DefaultPosition.givesCheck] to read for every move rather than look along the enemy
     * king's lines for each. The squares are the enemy king's own attacks as the board stands, before any move: a
     * piece arriving on one of them gives check whatever it left behind, since the square it left can lie between it
     * and the king only where it stood on the same line as the king with nothing between, which would have been a
     * check already, on the side that has the move.
     */
    fun findChecks(calculated: Calculated) {
        val king = enemySide.kingSquare
        val occupied = position.occupied

        val bishopChecks = king.bishopAttacks(occupied)
        val rookChecks = king.rookAttacks(occupied)
        val directChecks = calculated.directChecks

        // The king's entry and that of no piece stay empty from when the array was made.
        directChecks[PieceType.PAWN.index] = enemySide.pawnAttacks(king)
        directChecks[PieceType.KNIGHT.index] = king.knightMoves()
        directChecks[PieceType.BISHOP.index] = bishopChecks
        directChecks[PieceType.ROOK.index] = rookChecks
        directChecks[PieceType.QUEEN.index] = bishopChecks or rookChecks

        val snipers =
            (king.bishopMoves() and ownSide.bishopsAndQueens) or (king.rookMoves() and ownSide.rooksAndQueens)

        calculated.discoverers =
            if (snipers.isEmpty()) Bitboard()
            else
                snipers.merge { sniper ->
                    val between = (king.pinBetween(sniper) and occupied) xor sniper
                    if (!between.isMultipleOneBits()) between and ownSide.pieces else Bitboard()
                }

        calculated.checksKnown = true
    }

    /** Fills in the move list, which [calculate] deliberately left alone. */
    fun generate(calculated: Calculated) {
        calculated.legalMoves.clear()
        legalMoveGenerator.moveList = calculated.legalMoves
        legalMoveGenerator.generate()
        calculated.generated = true
    }

    /** Fills in the list of moves that change material, which the quiescence search asks for instead of the whole. */
    fun generateTactical(calculated: Calculated) {
        calculated.tacticalMoves.clear()
        legalMoveGenerator.moveList = calculated.tacticalMoves
        legalMoveGenerator.generateTactical()
        calculated.tacticalGenerated = true
    }

    /**
     * Fills in the list of the moves that leave the material alone, which a search wants once the captures are tried.
     */
    fun generateQuiet(calculated: Calculated) {
        calculated.quietMoves.clear()
        legalMoveGenerator.moveList = calculated.quietMoves
        legalMoveGenerator.generateQuiet()
        calculated.quietGenerated = true
    }

    /**
     * Whether the side to move has a move, answered without building the list wherever that can be done for certain.
     *
     * Only says yes when it is sure. A piece that is not pinned and whose side is not in check may go wherever it
     * attacks that its own men do not stand, and no further question arises; that covers nearly every position a game
     * passes through, and costs a handful of bitboard tests against a full generation. Anything it cannot settle that
     * way — a position in check, or one where no such move was found — falls through to generating the moves, those
     * that change material first and the rest only where there are none, which is the answer it would have given
     * anyway.
     *
     * The asymmetry is deliberate and is what makes this safe. Saying yes wrongly would turn a stalemate into a
     * position with moves in it; saying no wrongly only costs the generation that was about to happen.
     */
    fun hasLegalMove(calculated: Calculated): Boolean {
        if (calculated.generated) return calculated.legalMoves.isNotEmpty()

        if (calculated.checkers.isEmpty()) {
            val free = (calculated.straightPins or calculated.diagonalPins).inv()
            val targets = ownSide.pieces.inv()
            val occupied = position.occupied

            if ((ownSide.knights and free).any { (it.knightMoves() and targets).isNotEmpty() }) return true
            if ((ownSide.bishopsAndQueens and free).any { (it.bishopAttacks(occupied) and targets).isNotEmpty() }) {
                return true
            }
            if ((ownSide.rooksAndQueens and free).any { (it.rookAttacks(occupied) and targets).isNotEmpty() }) {
                return true
            }

            // A pawn that is pinned may still push along the pin, and one that is not may always
            // push into an empty square, so only the unpinned ones are counted here.
            if ((ownSide.pawnsForward(ownSide.pawns and free) and position.empty).isNotEmpty()) return true
        }

        // The lists a search goes on to ask for, the moves that change material and then the
        // rest, each a list of its own: built here, they are there when it asks, where the whole
        // list would be built for nobody. A position in check always comes this way.
        if (!calculated.tacticalGenerated) generateTactical(calculated)
        if (calculated.tacticalMoves.isNotEmpty()) return true
        if (!calculated.quietGenerated) generateQuiet(calculated)

        return calculated.quietMoves.isNotEmpty()
    }

    private inline fun calculateCheckers(): Bitboard =
        (enemySide.pawns and
            (ownSide.pawnsCapturesLeft(ownSide.king and notLeftFile) or
                ownSide.pawnsCapturesRight(ownSide.king and notRightFile))) or
            (enemySide.knights and ownSide.kingSquare.knightMoves()) or
            (enemySide.bishopsAndQueens and ownSide.kingSquare.bishopAttacks(position.occupied)) or
            (enemySide.rooksAndQueens and ownSide.kingSquare.rookAttacks(position.occupied))

    private inline fun calculateCheckMask(checkers: Bitboard): Bitboard =
        if (checkers.isEmpty()) {
            Bitboard.full
        } else {
            val sliderCheckers = enemySide.sliders and checkers
            if (sliderCheckers.isNotEmpty()) ownSide.kingSquare.pinBetween(sliderCheckers.first()) else checkers
        }

    private inline fun calculateDiagonalPins(): Bitboard {
        val snipers = ownSide.kingSquare.bishopMoves() and enemySide.bishopsAndQueens

        return if (snipers.isNotEmpty()) {
            calculatePinned(snipers, ownSide.pieces or ownSide.enPassantTargetBit)
        } else Bitboard()
    }

    private inline fun calculateStraightPins(): Bitboard {
        val snipers = ownSide.kingSquare.rookMoves() and enemySide.rooksAndQueens

        return if (snipers.isNotEmpty()) calculatePinned(snipers, ownSide.pieces) else Bitboard()
    }

    /**
     * A sniper is an enemy slider lined up with our king. It pins whatever stands between it and the king, as long as
     * that piece is the only one on the ray.
     */
    private inline fun calculatePinned(snipers: Bitboard, ownPieces: Bitboard): Bitboard =
        snipers.merge { sniper ->
            val ray = ownSide.kingSquare.pinBetween(sniper)
            val between = (ray and position.occupied) xor sniper
            if (!between.isMultipleOneBits() && (between and ownPieces).isNotEmpty()) ray else Bitboard()
        }
}

open class DefaultPosition(
    private val state: DefaultState = DefaultState(),
    private val board: DefaultBoard = DefaultBoard(),
) : Board by board, MutableState by state, Position {

    /**
     * How many plies have been played on this board since its position was set up, null moves among them: how far into
     * [history] the board has got. Not a [Depth], which counts the other way, down to where a search stops, nor the
     * game's move number, which counts the moves before the position was set up too.
     */
    var pliesPlayed: Int = 0
        private set

    /** The running sums of an evaluation network, which the board keeps where it has been given any. */
    var accumulator: Accumulator?
        get() = board.accumulator
        set(value) {
            board.accumulator = value
        }

    // Held as fields rather than made where they are wanted. Side is a value class over the
    // position, so it costs nothing as itself, but handing one to something that asked for the
    // interface boxes it. Boxed once here is boxed once ever.
    final override val whiteSide: Side = WhiteSide(this)
    final override val blackSide: Side = BlackSide(this)

    /** What has been worked out of the position on the board: its checkers, its pins, its moves once asked for. */
    var calculated: Calculated = Calculated()
        private set

    final override var ownSide: Side = whiteSide
    final override var enemySide: Side = blackSide

    /**
     * What each move played on this board took with it, by ply from the start of the game, and below them the
     * calculations of each position on the way.
     *
     * Room for [PLIES_HELD] plies to begin with, which a game and the search after it seldom need more of, and more
     * when one does: see [makeRoom].
     */
    final override var history: History = History(PLIES_HELD)
        private set

    private var calculations: Array<Calculated> = Array(PLIES_HELD) { Calculated() }

    // The board's four keys as they were before each move, which taking the move back puts back
    // rather than working out again piece by piece.
    private var boardKeys = LongArray(PLIES_HELD * BOARD_KEYS)

    final override inline val checkers: Bitboard
        inline get() = calculated.checkers

    final override inline val checkMask: Bitboard
        inline get() = calculated.checkMask

    final override inline val straightPins: Bitboard
        inline get() = calculated.straightPins

    final override inline val straightPinsInv: Bitboard
        inline get() = calculated.straightPinsInv

    final override inline val diagonalPins: Bitboard
        inline get() = calculated.diagonalPins

    final override inline val diagonalPinsInv: Bitboard
        inline get() = calculated.diagonalPinsInv

    /** What has been worked out of the position, the squares its moves give check from among it. */
    private inline fun checks(): Calculated {
        val calculated = calculated
        if (!calculated.checksKnown) calculator().findChecks(calculated)

        return calculated
    }

    /** The legal moves, worked out on the first ask rather than on arrival. See [Calculated.generated]. */
    final override val legalMoves: MoveList
        get() {
            if (!calculated.generated) calculator().generate(calculated)

            return calculated.legalMoves
        }

    /** The moves that change material, worked out on the first ask as [legalMoves] is, and apart from it. */
    final override val tacticalMoves: MoveList
        get() {
            if (!calculated.tacticalGenerated) calculator().generateTactical(calculated)

            return calculated.tacticalMoves
        }

    /** The moves that leave the material alone, worked out on the first ask as [tacticalMoves] is. */
    final override val quietMoves: MoveList
        get() {
            if (!calculated.quietGenerated) calculator().generateQuiet(calculated)

            return calculated.quietMoves
        }

    /** Whether the side to move has anywhere to go, which is the only thing a game state wants of the moves. */
    fun hasLegalMove(): Boolean = calculator().hasLegalMove(calculated)

    private fun calculator(): Calculator = if (isWhiteToMove()) whiteCalculator else blackCalculator

    private val whiteCalculator = Calculator(this, whiteSide, blackSide)
    private val blackCalculator = Calculator(this, blackSide, whiteSide)

    override fun make(move: Move) {
        val moveType = move.type

        board.accumulator?.push()

        val at = pliesPlayed * BOARD_KEYS
        boardKeys[at] = board.pawnKey.key
        boardKeys[at + 1] = board.whiteNonPawnKey.key
        boardKeys[at + 2] = board.blackNonPawnKey.key
        boardKeys[at + 3] = board.minorKey.key

        val historyElement =
            when (moveType) {
                MoveType.NORMAL -> makeNormal(move)
                MoveType.PROMOTION -> makePromotion(move)
                MoveType.EN_PASSANT -> makeEnPassant(move)
                else -> makeCastling(move)
            }

        if (historyElement.reversible) {
            incrementHalfMoveClock()
        } else {
            resetHalfMoveClock()
        }

        if (isBlackToMove()) {
            incrementFullMoveCount()
        }

        toggleColorToMove()

        makeRoom()
        history[pliesPlayed++] = historyElement
        calculate()
    }

    /**
     * Makes room for one more ply, where the arrays held by ply have none left.
     *
     * Asked at every move, so it is one comparison that is almost never true; the growing itself is kept out of line.
     * Twice the room each time, so that a game of any length costs a handful of copies in all.
     */
    private fun makeRoom() {
        if (pliesPlayed + 1 >= calculations.size) grow(calculations.size * 2)
    }

    /**
     * Gives every array held by ply room for [plies]. The calculations already made are kept, since [calculated] is
     * one of them, and a subclass that holds its own array by ply grows it here too.
     */
    protected open fun grow(plies: Int) {
        val kept = calculations

        history = History(history.storage.copyOf(plies))
        calculations = Array(plies) { if (it < kept.size) kept[it] else Calculated() }
        boardKeys = boardKeys.copyOf(plies * BOARD_KEYS)
    }

    override fun unmake() {
        val historyElement = history[--pliesPlayed]
        restoreState(historyElement.stateValue)

        val move = historyElement.move

        when (move.type) {
            MoveType.NORMAL -> unmakeNormal(move, historyElement.capturedPiece)
            MoveType.PROMOTION -> unmakePromotion(move, historyElement.capturedPiece)
            MoveType.EN_PASSANT -> unmakeEnPassant(move, historyElement.capturedPiece)
            MoveType.CASTLING -> unmakeCastling(move)
        }

        val at = pliesPlayed * BOARD_KEYS
        board.restoreKeys(boardKeys[at], boardKeys[at + 1], boardKeys[at + 2], boardKeys[at + 3])

        // Sums kept by ply still hold the ones from before the move, and are not told of the
        // pieces put back, only that the move is gone. See Accumulator.pop.
        val accumulator = board.accumulator
        if (accumulator != null && accumulator.stacked) accumulator.pop()

        calculated = calculations[pliesPlayed]
        board.calculate()
    }

    override fun makeNull() {
        // A pass forfeits any en passant right, and it can never capture, so the halfmove clock
        // keeps running.
        val historyElement = createHistoryElement(Move.NONE, Piece.NONE).makeReversible()

        enPassantSquare = Square.NONE
        incrementHalfMoveClock()

        if (isBlackToMove()) {
            incrementFullMoveCount()
        }

        toggleColorToMove()

        makeRoom()
        history[pliesPlayed++] = historyElement
        calculate()
    }

    override fun unmakeNull() {
        val historyElement = history[--pliesPlayed]
        restoreState(historyElement.stateValue)

        calculated = calculations[pliesPlayed]
        board.calculate()
    }

    /**
     * Whether [move] leaves the enemy king attacked, without playing it.
     *
     * Asked of every move the search plays, so an ordinary move is answered from what the position has worked out once
     * for all its moves: the squares each kind of piece gives check from and the pieces that uncover one, see
     * [Calculator.findChecks]. A piece that uncovers a check unless it stays on the line, and the moves that put a
     * piece on the board or move two, are rare, and are worked out from the move itself; see [givesCheckFromScratch].
     */
    override fun givesCheck(move: Move): Boolean {
        if (move.type != MoveType.NORMAL) return givesCheckFromScratch(move)

        val checks = checks()
        val from = move.from
        val to = move.to

        return checks.directChecks[getPiece(from).type.index] contains to ||
            (checks.discoverers contains from && givesCheckFromScratch(move))
    }

    /**
     * [givesCheck] worked out from the move alone, without what the position worked out for all its moves.
     *
     * It looks only where a check can come from: the square the piece arrives on, and the lines through the king that
     * the square it left was on, for a check it uncovers. En passant and castling move a second piece, and are worked
     * out in full; see [givesCheckInFull].
     */
    internal fun givesCheckFromScratch(move: Move): Boolean {
        val moveType = move.type

        // En passant and castling move a second piece, and are rare enough to be worked out in
        // full.
        if (moveType == MoveType.EN_PASSANT || moveType == MoveType.CASTLING) return givesCheckInFull(move)

        val from = move.from
        val to = move.to
        val fromBit = from.toBitboard()
        val toBit = to.toBitboard()
        val king = enemySide.kingSquare
        val diagonals = Bitboard(DIAGONALS_THROUGH[king.index])
        val lines = Bitboard(LINES_THROUGH[king.index])
        val occupiedAfter = (occupied xor fromBit) or toBit

        // The piece that arrives, which for a promotion is not the one that left. It gives check
        // itself only from a square that piece attacks the king from, and for a bishop, rook or
        // queen that means a square on a line through the king, which is asked first, since it is
        // cheap and the look along the line is not.
        val arriving = if (moveType == MoveType.PROMOTION) move.promoteTo else getPiece(from).type
        val onDiagonal = diagonals contains toBit
        val onLine = lines contains toBit

        val direct =
            when (arriving) {
                // A pawn of ours attacks the king exactly when it stands on a square an enemy pawn
                // there would attack.
                PieceType.PAWN -> enemySide.pawnAttacks(king) contains toBit
                PieceType.KNIGHT -> king.knightMoves() contains toBit
                PieceType.BISHOP -> onDiagonal && king.bishopAttacks(occupiedAfter) contains toBit
                PieceType.ROOK -> onLine && king.rookAttacks(occupiedAfter) contains toBit
                PieceType.QUEEN ->
                    (onDiagonal && king.bishopAttacks(occupiedAfter) contains toBit) ||
                        (onLine && king.rookAttacks(occupiedAfter) contains toBit)
                else -> false
            }

        if (direct) return true

        // What is left is a check the move uncovers, from a piece standing behind the square that
        // was left. Nothing was giving check before the move, since the side that would have been
        // giving it was not the side to move, so only a move off a line through the king can open
        // one. The piece that left is not the one giving it, wherever it came to rest.
        if (diagonals contains fromBit) {
            val behind = ownSide.bishopsAndQueens and fromBit.inv()

            if ((king.bishopAttacks(occupiedAfter) and behind).isNotEmpty()) return true
        }

        if (lines contains fromBit) {
            val behind = ownSide.rooksAndQueens and fromBit.inv()

            if ((king.rookAttacks(occupiedAfter) and behind).isNotEmpty()) return true
        }

        return false
    }

    /**
     * [givesCheck] for the two moves that move or take away a second piece. The check can come from the piece that
     * arrives, the pawn or the rook, or be uncovered through any square the move empties: the capturing pawn's own and
     * the one it takes the enemy pawn from, or the king's and the rook's. Nothing else of ours can be giving check,
     * since nothing was before the move, so the pieces are put where the move leaves them and the enemy king is looked
     * at along its lines, with the pawn that arrives asked directly.
     */
    private fun givesCheckInFull(move: Move): Boolean {
        val king = enemySide.kingSquare
        val fromBit = move.from.toBitboard()

        if (move.type == MoveType.EN_PASSANT) {
            val toBit = move.to.toBitboard()
            val occupiedAfter = ((occupied xor fromBit) or toBit) xor ownSide.enPassantTarget.toBitboard()

            // A pawn of ours attacks the king exactly when it stands on a square an enemy
            // pawn there would attack.
            return enemySide.pawnAttacks(king) contains toBit ||
                (king.bishopAttacks(occupiedAfter) and ownSide.bishopsAndQueens).isNotEmpty() ||
                (king.rookAttacks(occupiedAfter) and ownSide.rooksAndQueens).isNotEmpty()
        }

        // Castling. The king cannot give check and the rook may from where it lands. Both squares
        // left are cleared before both arrived at are filled, since in Chess960 the king may land
        // where the rook stood or the rook where the king did.
        val kingSide = move.castlesKingSide
        val rookFrom = if (kingSide) ownSide.kingSideRookSquare else ownSide.queenSideRookSquare
        val rookTo = if (kingSide) ownSide.castleKingSideRookDestination else ownSide.castleQueenSideRookDestination
        val occupiedAfter =
            (occupied and (fromBit or rookFrom.toBitboard()).inv()) or move.landing.toBitboard() or rookTo.toBitboard()
        val rooksAndQueens = (ownSide.rooksAndQueens xor rookFrom.toBitboard()) or rookTo.toBitboard()

        return (king.bishopAttacks(occupiedAfter) and ownSide.bishopsAndQueens).isNotEmpty() ||
            (king.rookAttacks(occupiedAfter) and rooksAndQueens).isNotEmpty()
    }

    override fun afterSetup() {
        // A position that has just been set up has no moves behind it, whatever the board was
        // holding before.
        pliesPlayed = 0

        board.afterSetup()
        calculate()
    }

    override fun calculate() {
        board.calculate()
        calculated = calculations[pliesPlayed]

        // The list is not cleared here. It is cleared by whoever fills it, so that a position
        // nobody asks the moves of costs nothing at all rather than costing an emptying.
        calculator().calculate(calculated)
    }

    /**
     * Called just before the side to move changes. Subclasses that need to observe state changes hook in here rather
     * than overriding the properties: overriding a property to intercept writes makes every *read* of it virtual too,
     * and these are read while generating moves.
     */
    protected open fun onColorToMoveChanged(old: Color, new: Color) {}

    /** Called just before the castling abilities change. See [onColorToMoveChanged]. */
    protected open fun onCastlingAbilitiesChanged(old: CastlingAbilities, new: CastlingAbilities) {}

    /** Called just before the en passant square changes, with the value as actually stored. */
    protected open fun onEnPassantSquareChanged(old: Square, new: Square) {}

    final override fun fromStateValue(value: StateValue) {
        val current = state.toStateValue()

        if (value.colorToMove != current.colorToMove) {
            onColorToMoveChanged(current.colorToMove, value.colorToMove)
        }

        if (value.castlingAbilities != current.castlingAbilities) {
            onCastlingAbilitiesChanged(current.castlingAbilities, value.castlingAbilities)
        }

        if (value.enPassantSquare != current.enPassantSquare) {
            onEnPassantSquareChanged(current.enPassantSquare, value.enPassantSquare)
        }

        state.fromStateValue(value)
        setSides(value.colorToMove)
    }

    /**
     * [fromStateValue] without the hooks: taking a move back puts back what hangs on the state, the Zobrist key in
     * [DefaultChess], whole.
     */
    private fun restoreState(value: StateValue) {
        state.fromStateValue(value)
        setSides(value.colorToMove)
    }

    final override var colorToMove: Color
        get() = state.colorToMove
        set(value) {
            val old = state.colorToMove
            if (value != old) onColorToMoveChanged(old, value)
            state.colorToMove = value
            setSides(value)
        }

    final override var castlingAbilities: CastlingAbilities
        get() = state.castlingAbilities
        set(value) {
            val old = state.castlingAbilities
            if (value != old) onCastlingAbilitiesChanged(old, value)
            state.castlingAbilities = value
        }

    private fun setSides(value: Color) {
        if (value == Color.WHITE) {
            ownSide = whiteSide
            enemySide = blackSide
        } else {
            ownSide = blackSide
            enemySide = whiteSide
        }
    }

    final override fun toggleColorToMove() {
        val old = state.colorToMove
        onColorToMoveChanged(old, if (old == Color.WHITE) Color.BLACK else Color.WHITE)
        state.toggleColorToMove()
        switchSide()
    }

    private inline fun switchSide() {
        val tmp = ownSide
        ownSide = enemySide
        enemySide = tmp
    }

    /**
     * The square a pawn that has just pushed two squares could be taken on, or [Square.NONE]. A square no pawn is
     * placed to take on is dropped on the way in, so that the position never holds one its key leaves out: the
     * Polyglot key hashes the en passant file only when the capture is possible, and the book, the transposition
     * table, the repetition test and the FEN written out all go by the square as it is held. Nearly every move sets
     * [Square.NONE], which is answered before anything on the board is looked at.
     */
    final override var enPassantSquare: Square
        get() = state.enPassantSquare
        set(value) {
            val new = if (value != Square.NONE && canBeTakenOn(value)) value else Square.NONE
            val old = state.enPassantSquare

            if (new != old) {
                onEnPassantSquareChanged(old, new)
                state.enPassantSquare = new
            }
        }

    /**
     * Whether a pawn stands beside the pawn that has just pushed past [square], ready to take it. A square on the
     * third rank is behind a white pawn, so it is a black pawn on the fourth rank that would take; any other is behind
     * a black pawn.
     */
    private inline fun canBeTakenOn(square: Square): Boolean =
        if (square.rank == Rank.THREE) pawnBeside(square.whitePawnForward, Piece.BLACK_PAWN)
        else pawnBeside(square.blackPawnForward, Piece.WHITE_PAWN)

    private inline fun pawnBeside(square: Square, piece: Piece): Boolean =
        (square.file != File.A && getPiece(square.left()) == piece) ||
            (square.file != File.H && getPiece(square.right()) == piece)

    override fun toString(): String {
        return PlayPage.uri(FEN(this))
    }

    private fun makeNormal(move: Move): HistoryElement {
        val from = move.from
        val to = move.to
        val movedPiece = getPiece(from)
        val capturedPiece = getPiece(move.to)

        val historyElement = createHistoryElement(move, capturedPiece)

        enPassantSquare = Square.NONE
        removePiece(movedPiece, from)

        when (movedPiece.type) {
            PieceType.PAWN -> setEnPassantSquareIfDoublePush(from, to)
            PieceType.ROOK -> removeCastlingAbilityIfRookIsAffected(ownSide, from)
            PieceType.KING -> ownSide.removeCastlingRights()
            else -> {}
        }

        if (capturedPiece != Piece.NONE) {
            removePiece(capturedPiece, to)
            placePiece(movedPiece, to)
            if (capturedPiece.type == PieceType.ROOK) {
                removeCastlingAbilityIfRookIsAffected(enemySide, to)
            }

            return historyElement
        }

        placePiece(movedPiece, to)

        // Only pawn moves and captures reset the halfmove clock, and captures have already returned
        // above. Losing castling rights does not reset it.
        return if (movedPiece.type == PieceType.PAWN) historyElement else historyElement.makeReversible()
    }

    private fun unmakeNormal(move: Move, capturedPiece: Piece) {
        val from = move.from
        val to = move.to
        val movedPiece = getPiece(to)
        board.liftPiece(movedPiece, to)
        board.putPiece(movedPiece, from)

        if (capturedPiece != Piece.NONE) board.putPiece(capturedPiece, to)
    }

    private fun setEnPassantSquareIfDoublePush(from: Square, to: Square) {
        if (from.rank == ownSide.pawnsFirstRank && to.rank == ownSide.pawnsPushToRank) {
            enPassantSquare = ownSide.pawnForward(from)
        }
    }

    private fun makePromotion(move: Move): HistoryElement {
        val to = move.to
        val from = move.from
        val movedPiece = getPiece(from)
        val capturedPiece = getPiece(to)

        val historyElement = createHistoryElement(move, capturedPiece)

        if (capturedPiece != Piece.NONE) {
            removePiece(capturedPiece, to)

            if (capturedPiece.type == PieceType.ROOK) {
                removeCastlingAbilityIfRookIsAffected(enemySide, to)
            }
        }

        removePiece(movedPiece, from)
        placePiece(move.promoteTo color colorToMove, to)
        enPassantSquare = Square.NONE
        return historyElement
    }

    private fun unmakePromotion(move: Move, capturedPiece: Piece) {
        board.putPiece(ownSide.pawnType, move.from)
        board.liftPiece(move.promoteTo.color(colorToMove), move.to)
        if (capturedPiece != Piece.NONE) board.putPiece(capturedPiece, move.to)
    }

    private fun makeEnPassant(move: Move): HistoryElement {
        movePiece(move.from, move.to)
        val pawn = enemySide.pawnType
        val historyElement = createHistoryElement(move, pawn)
        removePiece(pawn, ownSide.enPassantTarget)
        enPassantSquare = Square.NONE
        return historyElement
    }

    private fun unmakeEnPassant(move: Move, capturedPiece: Piece) {
        val pawn = ownSide.pawnType
        board.liftPiece(pawn, move.to)
        board.putPiece(pawn, move.from)
        board.putPiece(capturedPiece, ownSide.pawnBackward(enPassantSquare))
    }

    private fun makeCastling(move: Move): HistoryElement {
        if (move.castlesKingSide) ownSide.castleKingSide() else ownSide.castleQueenSide()

        val historyElement = createHistoryElement(move, Piece.NONE)
        enPassantSquare = Square.NONE
        ownSide.removeCastlingRights()
        // Castling moves no pawn and captures nothing, so the halfmove clock keeps running.
        return historyElement.makeReversible()
    }

    /**
     * Both pieces are lifted before either is put back, since in Chess960 the king may land where its rook stood, or
     * the rook where the king did.
     */
    private fun unmakeCastling(move: Move) {
        val side = ownSide
        val king = PieceType.KING color colorToMove
        val rook = PieceType.ROOK color colorToMove

        if (move.castlesKingSide) {
            board.liftPiece(king, side.castleKingSideDestination)
            board.liftPiece(rook, side.castleKingSideRookDestination)
            board.putPiece(king, side.kingStartingSquare)
            board.putPiece(rook, side.kingSideRookSquare)
        } else {
            board.liftPiece(king, side.castleQueenSideDestination)
            board.liftPiece(rook, side.castleQueenSideRookDestination)
            board.putPiece(king, side.kingStartingSquare)
            board.putPiece(rook, side.queenSideRookSquare)
        }
    }

    private fun removeCastlingAbilityIfRookIsAffected(side: Side, square: Square) {
        when (square) {
            side.kingSideRookSquare -> side.removeKingSideCastlingRights()
            side.queenSideRookSquare -> side.removeQueenSideCastlingRights()
            else -> {}
        }
    }

    private inline fun createHistoryElement(move: Move, capturedPiece: Piece): HistoryElement =
        HistoryElement(toStateValue(), move, capturedPiece)
}
