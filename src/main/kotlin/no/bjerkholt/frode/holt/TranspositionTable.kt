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
@file:Suppress("NOTHING_TO_INLINE")

package no.bjerkholt.frode.holt

/**
 * What a stored score says about the true score of a position.
 *
 * [UPPER] and [LOWER] together make [EXACT], which is what lets a search that failed both high and low be recognised
 * as having pinned the score down.
 */
@JvmInline
value class Bound(val id: Int) {

    companion object {
        /** No entry. */
        val NONE = Bound(0)

        /** The search failed low, so the true score is no higher than the stored one. */
        val UPPER = Bound(1)

        /** The search failed high, so the true score is no lower than the stored one. */
        val LOWER = Bound(2)

        /** The score is exact. */
        val EXACT = Bound(3)
    }
}

/**
 * One transposition table entry, packed into a long.
 *
 * An entry of zero reads back as [Bound.NONE] and [Move.NONE], so an untouched slot is naturally a miss.
 */
@JvmInline
value class TranspositionEntry(val data: Long) {

    inline val move: Move
        inline get() = Move((data and 0xFFFF).toUShort())

    inline val score: Int
        inline get() = ((data ushr SCORE_SHIFT).toInt() and 0xFFFF).toShort().toInt()

    inline val depth: Int
        inline get() = ((data ushr DEPTH_SHIFT) and 0xFF).toInt()

    inline val bound: Bound
        inline get() = Bound(((data ushr BOUND_SHIFT) and 0b11).toInt())

    inline val generation: Int
        inline get() = ((data ushr GENERATION_SHIFT) and GENERATION_MASK.toLong()).toInt()

    /** Whether anything was actually found. */
    inline val present: Boolean
        inline get() = bound != Bound.NONE

    companion object {
        val NONE = TranspositionEntry(0)

        const val SCORE_SHIFT = 16
        const val DEPTH_SHIFT = 32
        const val BOUND_SHIFT = 40
        const val GENERATION_SHIFT = 42
        const val GENERATION_MASK = 0b111111

        fun of(move: Move, score: Int, depth: Int, bound: Bound, generation: Int): TranspositionEntry =
            TranspositionEntry(
                move.data.toLong() or
                    ((score.toLong() and 0xFFFF) shl SCORE_SHIFT) or
                    ((depth.toLong() and 0xFF) shl DEPTH_SHIFT) or
                    (bound.id.toLong() shl BOUND_SHIFT) or
                    ((generation.toLong() and GENERATION_MASK.toLong()) shl GENERATION_SHIFT)
            )
    }
}

/**
 * Remembers what earlier searches found out about positions, so that reaching one again by a different move order
 * costs a lookup instead of another search.
 *
 * Keys are stored in full beside the packed entry and checked on the way out, so a slot holding a different position
 * is reported as a miss rather than as somebody else's score.
 *
 * Scores that mention mate are relative to the ply they were found at, so a search must shift them towards the root
 * before storing and back again after probing. This table stores whatever it is given.
 */
class TranspositionTable(megabytes: Int = DEFAULT_MEGABYTES) {

    private var keys = LongArray(0)
    private var entries = LongArray(0)
    private var mask = 0

    private var generation = 0

    init {
        resize(megabytes)
    }

    /** Slots available, always a power of two. */
    val slots: Int
        get() = mask + 1

    /** Throws away everything and sizes the table to roughly [megabytes], rounded down to a power of two slots. */
    fun resize(megabytes: Int) {
        val bytes = megabytes.coerceAtLeast(1).toLong() * 1024L * 1024L
        val wanted = (bytes / BYTES_PER_SLOT).coerceIn(1L, MAX_SLOTS.toLong()).toInt()
        val slots = wanted.takeHighestOneBit()

        keys = LongArray(slots)
        entries = LongArray(slots)
        mask = slots - 1
        generation = 0
    }

    fun clear() {
        keys.fill(0)
        entries.fill(0)
        generation = 0
    }

    /**
     * Marks the start of a new search, so that entries left over from the previous one give way to fresh results even
     * where they were searched deeper.
     */
    fun newSearch() {
        generation = (generation + 1) and TranspositionEntry.GENERATION_MASK
    }

    /** What is known about [key], or [TranspositionEntry.NONE] if the table holds nothing for it. */
    fun probe(key: Long): TranspositionEntry {
        val index = indexOf(key)

        return if (keys[index] == key) TranspositionEntry(entries[index]) else TranspositionEntry.NONE
    }

    fun store(key: Long, move: Move, score: Int, depth: Int, bound: Bound) {
        val index = indexOf(key)
        val stored = TranspositionEntry(entries[index])
        val samePosition = keys[index] == key

        if (!replaces(stored, samePosition, depth, bound)) return

        // A new entry for the same position that has no move to offer should not throw away the one
        // already known.
        val best = if (move == Move.NONE && samePosition) stored.move else move

        keys[index] = key
        entries[index] = TranspositionEntry.of(best, score, depth, bound, generation).data
    }

    private fun replaces(stored: TranspositionEntry, samePosition: Boolean, depth: Int, bound: Bound): Boolean {
        if (!stored.present) return true
        if (stored.generation != generation) return true
        if (samePosition) return depth >= stored.depth || bound == Bound.EXACT

        // A different position is holding the slot, so keep whichever result cost more to find.
        return depth >= stored.depth
    }

    private inline fun indexOf(key: Long): Int = (key and mask.toLong()).toInt()

    companion object {
        const val DEFAULT_MEGABYTES = 16

        /** A long for the key and a long for the entry. */
        const val BYTES_PER_SLOT = 16

        const val MAX_SLOTS = 1 shl 26
    }
}
