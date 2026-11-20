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

package no.bjerkholt.frode.holt.search

import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.Polyglot
import no.bjerkholt.frode.holt.core.Score

/**
 * What a stored score says about the true score of a position.
 *
 * [UPPER] and [LOWER] together make [EXACT], which is what lets a search that failed both high and low be recognised
 * as having pinned the score down.
 */
@JvmInline
value class Bound(val id: Int) {

    /**
     * Whether this bound says at least what [other] says.
     *
     * [EXACT] holds both of the others, which is what the ids being bits is for: a score known exactly is also a score
     * known to be no lower, and a search wanting a lower bound will take either.
     */
    inline infix fun holds(other: Bound): Boolean = (id and other.id) == other.id

    /**
     * Whether a score this bound describes settles the window from [alpha] to [beta]: an exact score always does, a
     * lower bound does at or above beta, and an upper bound does at or below alpha. What an entry has to say before a
     * node takes it as its answer, which the main search, the quiescence search and the tablebase probe all ask.
     */
    inline fun settles(score: Score, alpha: Score, beta: Score): Boolean =
        this == EXACT || (this == LOWER && score >= beta) || (this == UPPER && score <= alpha)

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

    inline val score: Score
        inline get() = Score(((data ushr SCORE_SHIFT).toInt() and 0xFFFF).toShort().toInt())

    inline val depth: Depth
        inline get() = Depth(((data ushr DEPTH_SHIFT) and 0xFF).toInt())

    inline val bound: Bound
        inline get() = Bound(((data ushr BOUND_SHIFT) and 0b11).toInt())

    /** The static evaluation stored with the entry, or [NO_EVAL] where the node that wrote it had none. */
    inline val staticEval: Score
        inline get() {
            val raw = ((data ushr EVAL_SHIFT) and EVAL_MASK).toInt()
            return if (raw == 0) NO_EVAL else Score(raw - EVAL_OFFSET)
        }

    inline val generation: Int
        inline get() = ((data ushr GENERATION_SHIFT) and GENERATION_MASK.toLong()).toInt()

    /**
     * Whether this position stood on the principal variation when it was stored.
     *
     * It is what the table protects: the reported line is read back out of the table one position at a time, so a
     * single one of them given away to another position cuts the line short there.
     */
    inline val principal: Boolean
        inline get() = (data and PRINCIPAL_BIT) != 0L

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
        const val PRINCIPAL_BIT = 1L shl 48

        /**
         * The static evaluation of the position, in the fifteen bits above the principal bit, kept as a count from
         * [EVAL_OFFSET] so that nought can mean none: an evaluation is a few pawns either way and never near the edge,
         * so the field holds every one the network gives.
         */
        const val EVAL_SHIFT = 49
        const val EVAL_OFFSET = 16384
        const val EVAL_MASK = 0x7FFFL

        /** What [staticEval] answers where none was stored. */
        val NO_EVAL = Score.NONE

        fun of(
            move: Move,
            score: Score,
            depth: Depth,
            bound: Bound,
            generation: Int,
            principal: Boolean = false,
            staticEval: Score = NO_EVAL,
        ): TranspositionEntry =
            TranspositionEntry(
                move.data.toLong() or
                    (if (staticEval == NO_EVAL) 0L
                    else
                        (staticEval.cp.coerceIn(1 - EVAL_OFFSET, EVAL_OFFSET - 1) + EVAL_OFFSET).toLong() shl
                            EVAL_SHIFT) or
                    ((score.cp.toLong() and 0xFFFF) shl SCORE_SHIFT) or
                    ((depth.plies.toLong() and 0xFF) shl DEPTH_SHIFT) or
                    (bound.id.toLong() shl BOUND_SHIFT) or
                    ((generation.toLong() and GENERATION_MASK.toLong()) shl GENERATION_SHIFT) or
                    (if (principal) PRINCIPAL_BIT else 0L)
            )
    }
}

/**
 * Remembers what earlier searches found out about positions, so that reaching one again by a different move order
 * costs a lookup instead of another search.
 *
 * A key does not name a slot but a cluster of [CLUSTER_SIZE] of them, any of which may hold it. A position that finds
 * its cluster full takes the slot of whichever neighbour is worth least rather than of whichever happened to hash
 * alongside it, which is what keeps a deep result from being thrown out by a shallow one that merely arrived later.
 *
 * Keys are stored beside the packed entry and checked on the way out, so a slot holding a different position is
 * reported as a miss rather than as somebody else's score. What is actually written into the key slot is the key with
 * the entry mixed into it, which is what makes the table safe to share between threads without locking any of it. A
 * slot takes two writes and a reader can arrive between them; a reader that does will find a key and an entry that
 * were not written together, and the two will not cancel back to the key it asked for. See [store].
 *
 * The key and the entry of a slot lie next to each other in one array, so that a cluster is one run of forty eight
 * bytes and a probe walks one or two cache lines rather than the three or four it walked while the keys and the
 * entries were two arrays apart; a probe is a cache miss nearly every time on a table of any size, and the lines it
 * touches are most of what it costs. A slot is two longs, the mixed key at an even index and the entry after it.
 *
 * Nothing else here is guarded. Two threads storing the same position can both decide to write, and the second one
 * wins; that is a result thrown away, not a result corrupted, and paying for a lock on every node to save it would
 * cost more than it is worth. [resize], [clear] and [newSearch] are for a table nobody is searching against.
 *
 * Scores that mention mate are relative to the ply they were found at, so a search must shift them towards the root
 * before storing and back again after probing. This table stores whatever it is given.
 */
class TranspositionTable(megabytes: Int = DEFAULT_MEGABYTES) {

    private var table = LongArray(0)
    private var clusterMask = 0

    private var generation = 0

    init {
        resize(megabytes)
    }

    /** Entries the table holds, [CLUSTER_SIZE] for every position it can index. */
    val slots: Int
        get() = table.size / LONGS_PER_SLOT

    /** Positions the table can index, always a power of two. */
    val clusters: Int
        get() = clusterMask + 1

    /**
     * Throws away everything and sizes the table to roughly [megabytes].
     *
     * The cluster count is rounded down to a power of two so that a key can be turned into one by masking, which
     * leaves a table of three slot clusters using three quarters of what was asked for at worst, and all of it
     * wherever the request is itself three times a power of two.
     */
    fun resize(megabytes: Int) {
        val clusters = clustersFor(megabytes)

        table = LongArray(clusters * LONGS_PER_CLUSTER)
        clusterMask = clusters - 1
        generation = 0
    }

    fun clear() {
        table.fill(0)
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
    fun probe(key: Polyglot): TranspositionEntry {
        val start = clusterFor(key)

        for (slot in start ..< start + LONGS_PER_CLUSTER step LONGS_PER_SLOT) {
            // Read once each. Reading a slot twice would let the two halves come from either side
            // of another thread's write, which is the very thing the check is here to catch.
            val stamp = table[slot]
            val data = table[slot + 1]

            if ((stamp xor data) == key.key) {
                val entry = TranspositionEntry(data)

                if (entry.present) return entry
            }
        }

        return TranspositionEntry.NONE
    }

    /**
     * Reads the first long of [key]'s cluster and answers it, for a search that will [probe] the key a little later
     * and wants the cache line on its way by then.
     *
     * A probe is a miss in every cache nearly every time on a table of any size, and the processor has to wait for it.
     * Between the move that makes a key and the probe of it, though, a node does a good deal that does not need the
     * table: it asks whether the side to move has a move at all, and whether the line repeats. Read here, as soon as
     * the key is known, the line comes from memory while that goes on, and the probe finds it in the nearest cache.
     * The virtual machine has no way to ask for a line without reading it, so this is an ordinary read, and the caller
     * has to keep what it answers somewhere the compiler cannot prove nobody looks, or the read is thrown away with
     * it.
     */
    fun touch(key: Polyglot): Long = table[clusterFor(key)]

    /**
     * Writes down what a search found out about [key].
     *
     * [principal] says the position stood on the principal variation, which buys it a slot in its cluster for the rest
     * of the search: the line is read back out of the table one position at a time, and a position that has been given
     * away ends the line there however much of it was actually searched.
     *
     * The key is written with the entry mixed into it rather than on its own. A probe asks whether the two cancel back
     * to the key it wants, so the pair has to have been written together to be believed, and a reader that catches a
     * slot halfway through this is told the position is not there. It is worth being exact about what that buys: not
     * that the table never loses a result to a race, but that it never hands one position another position's score.
     */
    fun store(
        key: Polyglot,
        move: Move,
        score: Score,
        depth: Depth,
        bound: Bound,
        principal: Boolean = false,
        staticEval: Score = TranspositionEntry.NO_EVAL,
    ) {
        var index = slotHolding(key)
        val samePosition = index >= 0

        if (!samePosition) index = leastValuableIn(clusterFor(key))

        val stored = TranspositionEntry(table[index + 1])

        if (samePosition && !replaces(stored, depth, bound)) return

        // A new entry for the same position that has no move to offer should not throw away the one
        // already known.
        val best = if (move == Move.NONE && samePosition) stored.move else move

        // A position keeps its mark for as long as the search runs, so that reaching it again
        // down a line that is not the principal variation cannot leave it unprotected.
        val onPrincipal = principal || (samePosition && stored.principal && stored.generation == generation)

        // Nor should one that had no evaluation to offer throw away the one already known.
        val eval = if (staticEval == TranspositionEntry.NO_EVAL && samePosition) stored.staticEval else staticEval

        val fresh = TranspositionEntry.of(best, score, depth, bound, generation, onPrincipal, eval).data

        table[index] = key.key xor fresh
        table[index + 1] = fresh
    }

    /** Where in the array the slot in [key]'s cluster already holding it starts, or -1 if none does. */
    private fun slotHolding(key: Polyglot): Int {
        val start = clusterFor(key)

        for (slot in start ..< start + LONGS_PER_CLUSTER step LONGS_PER_SLOT) {
            val data = table[slot + 1]

            if ((table[slot] xor data) == key.key && TranspositionEntry(data).present) return slot
        }

        return -1
    }

    /**
     * Where in the array the slot in the cluster starting at [start] that a position new to it should take starts.
     *
     * An empty slot goes first. Otherwise the entry worth least gives way, worth being what it would cost to find the
     * result again: depth, less what the entry has lost by sitting through searches since.
     *
     * An entry on this search's principal variation is passed over while anything else can be taken, since it is part
     * of the line being reported and the one the next iteration searches first. Only a cluster holding nothing but
     * those gives one of them up.
     */
    private fun leastValuableIn(start: Int): Int {
        var victim = -1
        var worst = Int.MAX_VALUE
        var protectedVictim = start
        var protectedWorst = Int.MAX_VALUE

        for (slot in start ..< start + LONGS_PER_CLUSTER step LONGS_PER_SLOT) {
            val entry = TranspositionEntry(table[slot + 1])

            if (!entry.present) return slot

            val value = entry.depth.plies - AGE_PENALTY * agedBy(entry.generation)

            if (entry.principal && entry.generation == generation) {
                if (value < protectedWorst) {
                    protectedWorst = value
                    protectedVictim = slot
                }
            } else if (value < worst) {
                worst = value
                victim = slot
            }
        }

        return if (victim >= 0) victim else protectedVictim
    }

    /** Whether a fresh result for a position the table already holds is worth more than the one it holds. */
    private fun replaces(stored: TranspositionEntry, depth: Depth, bound: Bound): Boolean {
        if (!stored.present) return true
        if (stored.generation != generation) return true

        return depth >= stored.depth || bound == Bound.EXACT
    }

    /** How many searches an entry of this generation has sat through, counted around the wrap. */
    private inline fun agedBy(entryGeneration: Int): Int =
        (generation - entryGeneration) and TranspositionEntry.GENERATION_MASK

    /** Where in the array [key]'s cluster starts. */
    private inline fun clusterFor(key: Polyglot): Int = (key.key and clusterMask.toLong()).toInt() * LONGS_PER_CLUSTER

    companion object {
        const val DEFAULT_MEGABYTES = 16

        /** Slots a key may be held in, any one of which a probe will look at. */
        const val CLUSTER_SIZE = 3

        /** A long for the key and a long for the entry. */
        const val LONGS_PER_SLOT = 2
        const val BYTES_PER_SLOT = 8 * LONGS_PER_SLOT

        private const val LONGS_PER_CLUSTER = LONGS_PER_SLOT * CLUSTER_SIZE

        const val BYTES_PER_CLUSTER = BYTES_PER_SLOT * CLUSTER_SIZE

        /**
         * The most clusters a table holds: the table is one array of longs, which the virtual machine lets hold fewer
         * than two to the thirty first, and six longs a cluster leave room for two to the twenty eighth, 12 GB of
         * table, which is what asking for [MAX_MEGABYTES] gives.
         */
        const val MAX_CLUSTERS = 1 shl 28

        /** The largest size worth asking for: anything above it gives the same [MAX_CLUSTERS]. */
        const val MAX_MEGABYTES = 16384

        /**
         * Clusters a table asked to be [megabytes] large holds: the largest power of two that fits, at least one
         * megabyte's.
         */
        fun clustersFor(megabytes: Int): Int {
            val bytes = megabytes.coerceAtLeast(1).toLong() * 1024L * 1024L
            val wanted = (bytes / BYTES_PER_CLUSTER).coerceIn(1L, MAX_CLUSTERS.toLong()).toInt()
            return wanted.takeHighestOneBit()
        }

        /** Depth an entry is reckoned to lose for every search it has sat through unused. */
        private const val AGE_PENALTY = 8
    }
}
