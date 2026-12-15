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
package no.bjerkholt.frode.holt.search

import no.bjerkholt.frode.holt.core.Color
import no.bjerkholt.frode.holt.core.Exchanges
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveArray
import no.bjerkholt.frode.holt.core.MoveList
import no.bjerkholt.frode.holt.core.MoveType
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.core.Position
import no.bjerkholt.frode.holt.core.vouchesFor

/**
 * Whether [move] changes the material on the board, which is what a quiescence search follows. Castling is held as the
 * king onto its own rook, which is no capture.
 */
fun Position.isTactical(move: Move): Boolean =
    move.type != MoveType.CASTLING &&
        (getPiece(move.to) != Piece.NONE || move.type == MoveType.EN_PASSANT || move.type == MoveType.PROMOTION)

/**
 * The kind of piece [move] takes: a pawn for a capture en passant, whose victim is not on the square moved to, and
 * [PieceType.NONE] for a promotion that takes nothing.
 */
fun Position.victimOf(move: Move): PieceType =
    if (move.type == MoveType.EN_PASSANT) PieceType.PAWN else getPiece(move.to).type

/**
 * The place of the highest score from [from] until [until], and of the first of them where several have it: the move
 * [MovePicker.next] hands out. The range must not be empty.
 *
 * Each score is put together with its place into one long, the score above and the place counted down from the top
 * below, so that the highest long is the highest score at its first place, and the scan is a running maximum of longs
 * with nothing to remember but the maximum. A scan that compared the scores and kept the place of the best read the
 * best score again on every step and took a sixteenth of the search's time; this one hands a whole list out in seven
 * tenths of that scan's time.
 */
internal fun IntArray.firstHighest(from: Int, until: Int): Int {
    var highest = Long.MIN_VALUE

    for (i in from ..< until) highest = maxOf(highest, (this[i].toLong() shl 32) or (PLACES - i))

    return (PLACES - (highest and PLACES)).toInt()
}

/** The low half of a long, which [firstHighest] counts the places down from. */
private const val PLACES = 0xFFFF_FFFFL

/**
 * Hands out the legal moves of a position in the order a search wants to try them: the transposition table's move,
 * then captures that win material, then the killers of this ply, then the remaining quiet moves ordered by how well
 * they have done elsewhere in the search, after the moves that led here and with the pawns as they stand, and last the
 * captures that lose material.
 *
 * With [slightPromotionsLast], a pawn promoting to a rook or a bishop goes with the captures that lose material,
 * whatever it takes, and the tactical list leaves it out. A queen does all a rook or a bishop would, and better; the
 * position where the lesser piece is the right one, a stalemate the queen would give, is rare enough to wait for the
 * end of the list, and a quiescence search that follows the exchanges has no use for it. The knight is kept with the
 * captures, since it moves as no queen does and gives the checks a queen cannot.
 *
 * Captures are ranked most valuable victim first and, among equal victims, least valuable attacker first, with how the
 * capture has done in the search so far added where there is a [CaptureHistory] to ask. Whether a capture counts as
 * winning is decided by [See] against a threshold, so a queen grab that loses the queen to a recapture is searched
 * after the quiet moves rather than before them. The tactical list of [resetTactical], which the quiescence search and
 * ProbCut draw on, ranks its captures by what they take and with what alone, without the capture history, which played
 * level there with the search without it.
 *
 * Moves are handed out by scanning for the best remaining score on each call rather than by sorting up front. A search
 * usually stops after the first few moves, and this way the rest is never ordered. The scan works over a plain
 * [IntArray] of scores, since sorting [Move] through a [Comparator] would box every value class it touches.
 *
 * With [staged], the transposition table's move is handed out before the list is so much as generated, where the
 * position can vouch for it on its own (see [Position.vouchesFor]): most nodes that are cut off are cut off by that
 * move, and generating and scoring every other move first, an exchange for every capture included, was work those
 * nodes never used. The list is generated the moment a second move is wanted, and the table's move is then put aside
 * in it exactly as handing it out of the list would have. The order is the one the picker always gave, with one
 * difference of substance: the quiet moves are scored by the history tables as they stand when the list is generated,
 * which is after the table's move has been searched, rather than as they stood before it. That is fresher news, and is
 * how engines that generate their quiet moves late have always ordered them, but it is a different search by a few
 * nodes in a hundred, and is measured as one.
 *
 * With [late] as well, nothing is generated before it is wanted. The captures come first, from the position's list of
 * them alone, and each is put to the exchange only as it comes up: one that loses by the threshold is put aside for
 * the end, or dropped from the tactical list. The killers come next, where the position vouches for them; the quiet
 * moves are generated and scored by the history only once the captures and killers have not cut the node off; and the
 * captures put aside come last, in the order they were put aside. The order is the one above but for moves that tie
 * and for a killer the position cannot vouch for, which comes behind the other, and the quiet moves are scored later
 * still, after the captures were searched.
 *
 * A single instance is meant to be reused across the nodes of one ply, via [reset].
 */
class MovePicker(
    private val position: Position,
    /** Share one instance across every ply: the point of the table is what it learns from the whole search. */
    private val history: HistoryHeuristic = HistoryHeuristic(),
    /** Shared the same way, or none at all to order the quiet moves by [history] alone. */
    private val continuation: ContinuationHistory? = null,
    /** Shared the same way, or none at all to order the captures by what they take alone. */
    private val captures: CaptureHistory? = null,
    /** Shared the same way, or none at all to order the quiet moves without asking where the pawns stand. */
    private val pawns: PawnHistory? = null,
    /** Whether the transposition table's move goes out before the list is generated. */
    private val staged: Boolean = true,
    /** Whether, after the table's move, each part of the list is generated and scored only when it is reached. */
    late: Boolean = true,
    /** The search's own, so that every picker of it weighs an exchange with the one pair. */
    private val exchanges: Exchanges = Exchanges(position, PIECE_VALUES),
    /** Whether a pawn promoting to a rook or a bishop goes with the losing captures, and out of the tactical list. */
    private val slightPromotionsLast: Boolean = true,
) {

    private val late = late && staged

    private val moves = MoveArray(MoveList.MAX_MOVES)
    private val scores = IntArray(MoveList.MAX_MOVES)

    private var count = 0
    private var index = 0

    private var firstKiller = Move.NONE
    private var secondKiller = Move.NONE

    // The moves played one and two plies before this position, as ContinuationHistory knows them.
    private var previous = MoveContext.NONE
    private var beforeThat = MoveContext.NONE

    // The bucket the pawn structure is filed under in PawnHistory, worked out once a list.
    private var pawnBucket = PawnBucket(0)

    // What the list is to be generated from, when it is: the table's move and the threshold the
    // captures are classified against, and whether only the tactical moves are wanted.
    private var transpositionMove = Move.NONE
    private var threshold = 0
    private var tactical = false

    // The table's move waiting to go out before the list exists, whether it has gone, and whether
    // the list has been generated and scored yet.
    private var pending = Move.NONE
    private var handed = false
    private var generated = true

    // Where the late picker has got to, and where the parts of the list lie: the captures put
    // aside at the front, below badCount, in the places of captures already handed out; the
    // captures still to come up to captureEnd; and the quiet moves after them. Beside them, the
    // killers handed out on their own, which the quiet moves are not to hand out again.
    private var stage = DONE
    private var captureEnd = 0
    private var badCount = 0
    private var badIndex = 0
    private var firstKillerOut = Move.NONE
    private var secondKillerOut = Move.NONE

    /**
     * Takes the legal moves of the current position and scores them, classifying captures against [threshold].
     *
     * [transpositionMove] is tried first whatever it is, since a move that was best in an earlier search of this
     * position is the likeliest to cut off again. A move that is not legal here, as happens when a transposition table
     * entry belongs to a different position, simply never matches and is ignored.
     *
     * Killers are deliberately left alone: they belong to the ply rather than to one node, and are what makes them
     * useful for the siblings searched after this one.
     *
     * [previous] and [beforeThat] are the moves played one and two plies before this position, as
     * [ContinuationHistory] knows them, and the quiet moves are scored by how well they have done after those as well
     * as anywhere.
     */
    fun reset(
        threshold: Int = 0,
        transpositionMove: Move = Move.NONE,
        previous: MoveContext = MoveContext.NONE,
        beforeThat: MoveContext = MoveContext.NONE,
    ) {
        this.previous = previous
        this.beforeThat = beforeThat

        begin(threshold, transpositionMove, tactical = false)
    }

    /**
     * Loads only the moves that change material and are not an outright loss by [threshold], which is what a
     * quiescence search wants: it follows the exchanges to a quiet position rather than searching everything.
     */
    fun resetTactical(threshold: Int = 0, transpositionMove: Move = Move.NONE) =
        begin(threshold, transpositionMove, tactical = true)

    private fun begin(threshold: Int, transpositionMove: Move, tactical: Boolean) {
        this.threshold = threshold
        this.transpositionMove = transpositionMove
        this.tactical = tactical

        count = 0
        index = 0
        handed = false

        if (late) {
            pending =
                if (transpositionMove != Move.NONE && playable(transpositionMove)) transpositionMove else Move.NONE
            firstKillerOut = Move.NONE
            secondKillerOut = Move.NONE
            stage = TABLE
            return
        }

        // The table's move goes out on its own where the position can vouch for it, on the same
        // terms the list would have admitted it: for the tactical list, that it changes material
        // and clears the threshold.
        pending =
            if (
                staged &&
                    transpositionMove != Move.NONE &&
                    (!tactical || (position.isTactical(transpositionMove) && see(transpositionMove, threshold))) &&
                    position.vouchesFor(transpositionMove)
            ) {
                transpositionMove
            } else {
                Move.NONE
            }

        generated = false
        if (pending == Move.NONE) generate()
    }

    /**
     * Generates the list and scores it; the table's move is in it like any other. The tactical list is drawn from the
     * position's own list of the moves that change material, generated without the quiet moves.
     */
    private fun generate() {
        val legalMoves = if (tactical) position.tacticalMoves else position.legalMoves
        val color = position.colorToMove

        if (pawns != null && !tactical) pawnBucket = PawnHistory.bucketOf(position.pawnKey)

        count = 0
        index = 0

        for (i in 0 ..< legalMoves.size) {
            val move = legalMoves[i]

            if (tactical) {
                if (isSlight(move) || !see(move, threshold)) continue

                moves[count] = move
                scores[count] = if (move == transpositionMove) TRANSPOSITION else materialSwing(move)
            } else {
                moves[count] = move
                scores[count] = score(move, threshold, transpositionMove, color)
            }

            count++
        }

        generated = true

        if (handed) putAsideTransposition()
    }

    /**
     * Does to the list what handing the table's move out of it would have done: brings it to the front and steps past
     * it. The swap is the one [next] makes, so that the moves behind it lie exactly as they would have lain.
     */
    private fun putAsideTransposition() {
        for (i in 0 ..< count) {
            if (moves[i] != transpositionMove) continue

            if (i != 0) swap(i, 0)

            index = 1
            return
        }
    }

    /**
     * Remembers a quiet move that caused a beta cutoff at this ply, so its siblings try it early.
     *
     * The two most recent are kept. A capture passed here would never match, since captures are ordered on the
     * material they win before killers are consulted.
     */
    fun addKiller(move: Move) {
        if (move == firstKiller) return

        secondKiller = firstKiller
        firstKiller = move
    }

    /** Whether [move] is one of the quiet moves that cut off a sibling at this ply. See [addKiller]. */
    fun isKiller(move: Move): Boolean = move == firstKiller || move == secondKiller

    /**
     * Whether the table's [move] is one this picker would hand out: legal, which the position vouches for on its own
     * nearly always and its list answers where it cannot, and for the tactical list a move that changes material and
     * clears the threshold.
     */
    private fun playable(move: Move): Boolean {
        if (tactical && (!position.isTactical(move) || isSlight(move) || !see(move, threshold))) return false

        return position.vouchesFor(move) ||
            (if (position.isTactical(move)) position.tacticalMoves else position.quietMoves).contains(move)
    }

    /** The next best move, or [Move.NONE] once every move has been handed out. */
    fun next(): Move {
        if (late) return nextLate()

        if (pending != Move.NONE) {
            val move = pending
            pending = Move.NONE
            handed = true

            if (generated) putAsideTransposition()

            return move
        }

        if (!generated) generate()

        if (index >= count) return Move.NONE

        val best = scores.firstHighest(index, count)

        if (best != index) swap(best, index)

        return moves[index++]
    }

    private fun nextLate(): Move {
        while (true) {
            when (stage) {
                TABLE -> {
                    stage = LOAD_CAPTURES
                    if (pending != Move.NONE) return pending
                }
                LOAD_CAPTURES -> {
                    loadCaptures()
                    stage = CAPTURES
                }
                CAPTURES -> {
                    val move = nextCapture()
                    if (move != Move.NONE) return move

                    stage = if (tactical) DONE else FIRST_KILLER
                }
                FIRST_KILLER -> {
                    stage = SECOND_KILLER
                    if (killerPlayable(firstKiller)) {
                        firstKillerOut = firstKiller
                        return firstKiller
                    }
                }
                SECOND_KILLER -> {
                    stage = LOAD_QUIETS
                    if (killerPlayable(secondKiller)) {
                        secondKillerOut = secondKiller
                        return secondKiller
                    }
                }
                LOAD_QUIETS -> {
                    loadQuiets()
                    stage = QUIETS
                }
                QUIETS -> {
                    if (index < count) {
                        val best = scores.firstHighest(index, count)
                        if (best != index) swap(best, index)

                        return moves[index++]
                    }

                    stage = BAD_CAPTURES
                }
                BAD_CAPTURES -> {
                    if (badIndex < badCount) return moves[badIndex++]

                    stage = DONE
                }
                else -> return Move.NONE
            }
        }
    }

    /**
     * Takes the position's captures, less the table's move, and scores them by what they take and with what: the
     * exchange is left until each comes up.
     */
    private fun loadCaptures() {
        val captureMoves = position.tacticalMoves

        count = 0
        for (i in 0 ..< captureMoves.size) {
            val move = captureMoves[i]
            if (move == transpositionMove) continue

            moves[count] = move
            scores[count] = if (tactical) materialSwing(move) else materialSwing(move) + captureScore(move)
            count++
        }

        captureEnd = count
        index = 0
        badCount = 0
        badIndex = 0
    }

    /**
     * The best capture left that clears the threshold, or [Move.NONE] once there is none. One that does not, or that
     * [promotes to a lesser piece][isSlight], is put aside in front of the captures still to come, in a place already
     * handed out, or dropped from the tactical list.
     */
    private fun nextCapture(): Move {
        while (index < captureEnd) {
            val best = scores.firstHighest(index, captureEnd)
            if (best != index) swap(best, index)

            val move = moves[index++]

            if (!isSlight(move) && see(move, threshold)) return move

            if (!tactical) moves[badCount++] = move
        }

        return Move.NONE
    }

    /** Whether a [killer] goes out on its own: a quiet move here, not the table's, that the position vouches for. */
    private fun killerPlayable(killer: Move): Boolean =
        killer != Move.NONE &&
            killer != transpositionMove &&
            !position.isTactical(killer) &&
            position.vouchesFor(killer)

    /**
     * Takes the position's quiet moves, less the table's and the killers handed out already, behind the captures, and
     * scores them by the history as it stands now. A killer the position could not vouch for keeps its place at the
     * head of them.
     */
    private fun loadQuiets() {
        val quietMoves = position.quietMoves
        val color = position.colorToMove

        if (pawns != null) pawnBucket = PawnHistory.bucketOf(position.pawnKey)

        count = captureEnd
        index = captureEnd

        for (i in 0 ..< quietMoves.size) {
            val move = quietMoves[i]
            if (move == transpositionMove || move == firstKillerOut || move == secondKillerOut) continue

            moves[count] = move
            scores[count] =
                when (move) {
                    firstKiller -> KILLER + 1
                    secondKiller -> KILLER
                    else -> history.score(color, move) + continuationScore(move) + pawnScore(move)
                }
            count++
        }
    }

    /**
     * Leaves out of the quiet moves still to come every one that is neither a killer nor a check: the moves the search
     * passes over once a node is past its late move limit, since every move of this stage is one it calls quiet. See
     * [Search.mayBePassedOver]. One pass here spares a scan of the quiet moves for each of them. The moves kept stay
     * in the order they lay in, which the scans hand out the same way except where two of them score alike; the
     * captures put aside are not touched. Nothing is done before the quiet moves are reached, or where the list is
     * generated at once.
     */
    fun dropLateQuiets() {
        if (!late || stage != QUIETS) return

        var kept = index
        for (i in index ..< count) {
            val move = moves[i]
            if (!isKiller(move) && !position.givesCheck(move)) continue

            moves[kept] = move
            scores[kept] = scores[i]
            kept++
        }

        count = kept
    }

    private fun swap(i: Int, j: Int) {
        moves.swap(i, j)

        val score = scores[i]
        scores[i] = scores[j]
        scores[j] = score
    }

    private fun score(move: Move, threshold: Int, transpositionMove: Move, color: Color): Int {
        if (move == transpositionMove) return TRANSPOSITION

        if (!position.isTactical(move)) {
            return when (move) {
                firstKiller -> KILLER + 1
                secondKiller -> KILLER
                else -> history.score(color, move) + continuationScore(move) + pawnScore(move)
            }
        }

        val value = materialSwing(move) + captureScore(move)

        return if (!isSlight(move) && see(move, threshold)) WINNING + value else LOSING + value
    }

    /** Whether [move] promotes to a rook or a bishop and so goes last, where [slightPromotionsLast] says. */
    private fun isSlight(move: Move): Boolean =
        slightPromotionsLast &&
            move.type == MoveType.PROMOTION &&
            (move.promoteTo == PieceType.ROOK || move.promoteTo == PieceType.BISHOP)

    /** How well a quiet [move] has done after the two moves before it, nought with no table to ask. */
    private fun continuationScore(move: Move): Int {
        val table = continuation ?: return 0
        val piece = position.getPiece(move.from)

        return table.score(previous, piece, move) + table.score(beforeThat, piece, move)
    }

    /**
     * How well a quiet [move] has done with the pawns standing as they stand, read at [PAWN_HISTORY_ORDER_WEIGHT]:
     * nought with no table to ask.
     */
    private fun pawnScore(move: Move): Int {
        val table = pawns ?: return 0

        return table.score(pawnBucket, position.getPiece(move.from), move) * PAWN_HISTORY_ORDER_WEIGHT /
            PawnHistory.UNIT_WEIGHT
    }

    /**
     * How well a capture has done in the search so far, scaled down to sit between what it takes and what takes it:
     * nought with no table to ask.
     */
    private fun captureScore(move: Move): Int {
        val table = captures ?: return 0

        return table.score(position.getPiece(move.from), move.to, position.victimOf(move)) / CAPTURE_HISTORY_DIVISOR
    }

    /** Whether the exchange on this move clears [threshold], asked of whichever side is to move. */
    private fun see(move: Move, threshold: Int): Boolean = exchanges.greaterOrEqual(move, threshold)

    /** Most valuable victim first, and among equal victims the least valuable attacker. */
    private fun materialSwing(move: Move): Int {
        val victim = PIECE_VALUES[position.victimOf(move)]
        val attacker = PIECE_VALUES[position.getPiece(move.from).type]

        var value = victim * VICTIM_WEIGHT - attacker
        if (move.type == MoveType.PROMOTION) value += PIECE_VALUES[move.promoteTo] - PIECE_VALUES.pawn

        return value
    }

    private companion object {
        /**
         * Weighted so the victim decides the order and the attacker only breaks ties, the one exception being the two
         * minor pieces, which are near enough in value for a capture's history to put a bishop before a knight.
         */
        const val VICTIM_WEIGHT = 16

        /**
         * What a capture's history is divided by before it is added to its material: at most a thousand or so either
         * way, which is more than the attacker's value and so decides among captures of one kind of piece, and less
         * than the sixteen hundred that part a pawn from the next piece up.
         */
        val CAPTURE_HISTORY_DIVISOR = Tuning.CAPTURE_HISTORY_DIVISOR
        val PIECE_VALUES = Tuning.PIECE_VALUES

        /** What [PawnHistory] is read at among the quiet moves' scores, out of [PawnHistory.UNIT_WEIGHT]. */
        val PAWN_HISTORY_ORDER_WEIGHT = Tuning.PAWN_HISTORY_ORDER_WEIGHT

        // Far enough apart that neither a victim and attacker combination nor the history scores
        // added together can carry a move out of the band it belongs to. Four quiet tables, the
        // pawns' read at up to twice the unit, can add up to more than 1 shl 16, so the killers sit
        // at 1 shl 17.
        const val TRANSPOSITION = 1 shl 24
        const val WINNING = 1 shl 20
        const val KILLER = 1 shl 17
        const val LOSING = -(1 shl 20)

        // The stages of the late picker, in the order it goes through them.
        const val TABLE = 0
        const val LOAD_CAPTURES = 1
        const val CAPTURES = 2
        const val FIRST_KILLER = 3
        const val SECOND_KILLER = 4
        const val LOAD_QUIETS = 5
        const val QUIETS = 6
        const val BAD_CAPTURES = 7
        const val DONE = 8
    }
}
