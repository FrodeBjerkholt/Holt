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

import kotlin.math.abs
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.PawnKey
import no.bjerkholt.frode.holt.core.Piece

/**
 * Which of a [PawnHistory]'s buckets a pawn structure is filed under, worked out once a node rather than once a move.
 *
 * A type of its own rather than a number, so that it cannot be handed to the table where a piece or a square was
 * meant, nor a raw pawn key where the bucket was.
 */
@JvmInline value class PawnBucket(val index: Int)

/**
 * Remembers which quiet moves have been working in which pawn structures, so that a move that cut the search off
 * somewhere is tried early wherever the pawns stand as they stood there.
 *
 * [HistoryHeuristic] knows that a move has been good anywhere, and [ContinuationHistory] that it has been good after a
 * particular move. Neither knows the thing that decides most of what a quiet move is for: where the pawns are. A
 * knight going to d5 is a fine move with a hole on d5 and a poor one where a pawn can drive it off, and the pawns
 * hardly move, so the many positions a search passes through with one structure have a great deal to teach each other.
 * A move is known here by the piece that made it and the square it went to, filed under the structure's [PawnKey], cut
 * down to one of [BUCKETS]. Two structures may share a bucket, as two positions may share a slot of the transposition
 * table, and the table is the poorer for it but no worse than a table that does not ask.
 *
 * Stockfish keeps a quiet history of this shape, its pawn history, and reads it in move ordering and in the
 * reductions; Holt follows the technique without its code. The number of buckets is Holt's own, chosen to keep the
 * table small: three megabytes of shorts, under three times the continuation table's 1.2, and every search thread has
 * one of its own.
 *
 * Scores settle towards [MAX_SCORE] the way [HistoryHeuristic]'s do. A cutoff moves them by
 * [HistoryHeuristic.bonusFor] scaled by [BONUS_SCALE] out of [UNIT_WEIGHT], which started as far as the other tables
 * are moved and stayed within a point of it through the tuning run of November 2026 that set it.
 */
class PawnHistory(private val linear: Boolean = true) {

    private val entries = ShortArray(BUCKETS * MoveContext.COUNT)

    /**
     * How well [move], made by [piece], has done with the pawns as [bucket] has them. Nought where nothing is known.
     */
    fun score(bucket: PawnBucket, piece: Piece, move: Move): Int = entries[indexOf(bucket, piece, move)].toInt()

    /** Records that [move] caused a cutoff at [depth] with the pawns as [bucket] has them. */
    fun reward(bucket: PawnBucket, piece: Piece, move: Move, depth: Depth) =
        update(indexOf(bucket, piece, move), bonusFor(depth, linear))

    /** Records that [move] did well with the pawns as [bucket] has them on some lesser occasion, at [weight]. */
    fun reward(bucket: PawnBucket, piece: Piece, move: Move, depth: Depth, weight: HistoryWeight) =
        update(indexOf(bucket, piece, move), weight.of(bonusFor(depth, linear)))

    /** Records that [move] was searched at [depth] with the pawns as [bucket] has them without causing a cutoff. */
    fun penalize(bucket: PawnBucket, piece: Piece, move: Move, depth: Depth) =
        update(indexOf(bucket, piece, move), -bonusFor(depth, linear))

    /**
     * Moves the score of [move] with the pawns as [bucket] has them by [bonus], for an occasion whose bonus is not
     * worked out from a depth. Kept within [MAX_SCORE], which also keeps the score inside its [Short].
     */
    fun adjust(bucket: PawnBucket, piece: Piece, move: Move, bonus: Int) =
        update(indexOf(bucket, piece, move), bonus.coerceIn(-MAX_SCORE, MAX_SCORE))

    fun clear() = entries.fill(0)

    /** Whether nothing has been learnt since the table was made or cleared. */
    fun isEmpty(): Boolean = entries.all { it == 0.toShort() }

    private fun update(index: Int, bonus: Int) {
        val entry = entries[index].toInt()

        entries[index] = (entry + bonus - entry * abs(bonus) / MAX_SCORE).toShort()
    }

    private fun indexOf(bucket: PawnBucket, piece: Piece, move: Move): Int =
        bucket.index * MoveContext.COUNT + MoveContext.of(piece, move.landing).index

    companion object {
        /** The same limit as [HistoryHeuristic.MAX_SCORE], which also keeps every score inside a [Short]. */
        const val MAX_SCORE = HistoryHeuristic.MAX_SCORE

        /** How many pawn structures the table tells apart. A power of two, so that a bucket is the key's low bits. */
        const val BUCKETS = 2048

        /** What [BONUS_SCALE] and the weights this table is read at are out of. */
        const val UNIT_WEIGHT = 128

        /** How far a cutoff moves a score here, out of [UNIT_WEIGHT] of what it moves the other quiet tables. */
        val BONUS_SCALE = Tuning.PAWN_HISTORY_BONUS_SCALE

        /** The bucket the structure [pawnKey] stands for is filed under. */
        fun bucketOf(pawnKey: PawnKey): PawnBucket = PawnBucket(pawnKey.key.toInt() and (BUCKETS - 1))

        /**
         * How far a cutoff at [depth] moves a score: [HistoryHeuristic.bonusFor] scaled by [BONUS_SCALE], and never
         * past [MAX_SCORE], beyond which a single update could carry a score out of its [Short].
         */
        fun bonusFor(depth: Depth, linear: Boolean = true): Int =
            (HistoryHeuristic.bonusFor(depth, linear) * BONUS_SCALE / UNIT_WEIGHT).coerceAtMost(MAX_SCORE)
    }
}
