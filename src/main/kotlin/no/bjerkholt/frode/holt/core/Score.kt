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

/**
 * A score in centipawns, from the point of view of the side to move unless it is said otherwise.
 *
 * What a score may be done with is what a score means. It can be negated, since a negamax search turns one side's
 * score into the other's; it can be moved by a number of centipawns, which is a margin, a distance to mate or a
 * correction and is left an [Int]; and two of them taken apart give the centipawns between them. Two scores added to
 * each other mean nothing and cannot be, nor can a score be taken for a depth or a count of plies, which the search
 * passes beside it in the same signatures.
 *
 * Compared with the operators and never through [Comparable], and kept out of ranges, [coerceAtLeast] and [maxOf]: all
 * of those would make an object of it, and the search makes a score a few times a node.
 */
@JvmInline
value class Score(val cp: Int) : Comparable<Score> {

    inline operator fun unaryMinus(): Score = Score(-cp)

    inline operator fun plus(centipawns: Int): Score = Score(cp + centipawns)

    inline operator fun minus(centipawns: Int): Score = Score(cp - centipawns)

    /** The centipawns by which this score stands above [other], negative where it stands below. */
    inline operator fun minus(other: Score): Int = cp - other.cp

    inline operator fun plus(plies: Ply): Score = Score(cp + plies.index)

    inline operator fun minus(plies: Ply): Score = Score(cp - plies.index)

    override inline operator fun compareTo(other: Score): Int = cp.compareTo(other.cp)

    inline infix fun max(other: Score): Score = if (cp >= other.cp) this else other

    inline infix fun min(other: Score): Score = if (cp <= other.cp) this else other

    inline fun coerceAtLeast(floor: Score): Score = if (cp < floor.cp) floor else this

    inline fun coerceAtMost(ceiling: Score): Score = if (cp > ceiling.cp) ceiling else this

    /** The score halfway between this and [other], rounded towards zero as integer division does. */
    inline infix fun midway(other: Score): Score = Score((cp + other.cp) / 2)

    /** Whether this lies above [low] and below [high], neither of them included. */
    inline fun isBetween(low: Score, high: Score): Boolean = cp > low.cp && cp < high.cp

    /** Whether this is the score of a forced mate. */
    inline val isMate: Boolean
        get() = abs(cp) >= LONGEST_MATE.cp

    /** Whether this is a mate, or a win the tablebases proved. */
    inline val isDecisive: Boolean
        get() = abs(cp) >= LONGEST_TABLEBASE_WIN.cp

    /** Plies to mate, for a score that [isMate]. Positive when the side to move gives mate. */
    inline val matePlies: Int
        get() = if (cp > 0) MATE.cp - cp else -MATE.cp - cp

    /**
     * This score as the transposition table keeps it.
     *
     * A mate, and a tablebase win, counts plies from the position it was found in, but the table is shared by every
     * path that reaches that position, so it has to be stored as a distance from the position rather than from the
     * root, which is [ply] plies back.
     */
    inline fun toTable(ply: Ply): Score =
        when {
            cp >= LONGEST_TABLEBASE_WIN.cp -> Score(cp + ply.index)
            cp <= -LONGEST_TABLEBASE_WIN.cp -> Score(cp - ply.index)
            else -> this
        }

    /** This score, as [toTable] wrote it down, read back at [ply] plies from the root. */
    inline fun fromTable(ply: Ply): Score =
        when {
            cp >= LONGEST_TABLEBASE_WIN.cp -> Score(cp - ply.index)
            cp <= -LONGEST_TABLEBASE_WIN.cp -> Score(cp + ply.index)
            else -> this
        }

    override fun toString(): String = cp.toString()

    companion object {
        val DRAW = Score(0)

        /** A mate delivered at the root; one delivered [MAX_PLY] plies in is that many centipawns less. */
        val MATE = Score(32000)

        /** More than any score can be, for a window as wide as it goes. */
        val INFINITE = Score(32001)

        /** No score at all, which no search finds and so cannot be mistaken for one. */
        val NONE = Score(Int.MIN_VALUE)

        /** Any score this large can only have come from a forced mate. */
        val LONGEST_MATE = Score(MATE.cp - MAX_PLY)

        /**
         * The score of a win the tablebases proved, less the plies from the root it was found at: below every mate, so
         * that a mate the search finds is still preferred, and falling with distance like a mate does, so that the
         * nearer of two such wins is preferred too.
         */
        val TABLEBASE_WIN = Score(LONGEST_MATE.cp - 1)

        /** Any score this large is a mate, or a win the tablebases proved. */
        val LONGEST_TABLEBASE_WIN = Score(LONGEST_MATE.cp - MAX_PLY)

        /**
         * The most a static evaluation may say, either way: a hundred and sixty pawns, which no position is worth, and
         * far below [LONGEST_TABLEBASE_WIN], so that no evaluation reads as a mate or a win proved. An evaluator holds
         * its score to it, and it is what the transposition table's field for the evaluation holds, so a search that
         * reads the table's copy in place of asking again gets the same number either way.
         */
        val MAX_EVAL = Score(16383)
    }
}

/** A fixed number of [Score]s held as the [Int]s they are, so that none of them is ever made an object. */
@JvmInline
value class ScoreArray(val storage: IntArray) {

    constructor(size: Int) : this(IntArray(size))

    operator fun get(index: Int): Score = Score(storage[index])

    operator fun set(index: Int, value: Score) {
        storage[index] = value.cp
    }

    /** The score at [ply], for an array the search keeps a slot of for every ply of a line. */
    operator fun get(ply: Ply): Score = Score(storage[ply.index])

    operator fun set(ply: Ply, value: Score) {
        storage[ply.index] = value.cp
    }
}
