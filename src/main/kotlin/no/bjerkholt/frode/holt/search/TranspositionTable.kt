/*
* This file is part of Holt, a UCI chess engine written in Kotlin.
*
* Copyright (c) 2026-2026. Frode Bjerkholt <frode.bjerkholt@gmail.com>.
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
* along with this program. If not, see <https://www.gnu.org/licenses/>.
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
        val NONE = Bound(0)

        /** The search failed low, so the true score is no higher than the stored one. */
        val UPPER = Bound(1)

        /** The search failed high, so the true score is no lower than the stored one. */
        val LOWER = Bound(2)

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

    /** This entry with [move] in place of its own, and everything else as it was. */
    inline fun withMove(move: Move): TranspositionEntry =
        TranspositionEntry((data and 0xFFFF.inv().toLong()) or move.data.toLong())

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
         * [EVAL_OFFSET] so that nought can mean none. The field holds [Score.MAX_EVAL] either way, which is what an
         * evaluator holds its score to, so it holds every evaluation there is.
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
 * The check keys of a cluster's three slots, sixteen bits each in one long, the slot's place in the cluster counting
 * up from the low bits, and the top sixteen bits spare.
 *
 * A check is the low sixteen bits of a position's key. The cluster was found by the high bits, so the check is what of
 * the key is left to tell apart the positions that share a cluster, and nothing the cluster already says.
 */
@JvmInline
private value class ClusterChecks(val data: Long) {

    /** The check held for [slot]. */
    inline fun at(slot: Int): Int = ((data ushr (slot * CHECK_BITS)) and CHECK_MASK).toInt()

    /** These checks with [slot]'s made [check], the other two left as they are. */
    inline fun with(slot: Int, check: Int): ClusterChecks {
        val shift = slot * CHECK_BITS
        return ClusterChecks((data and (CHECK_MASK shl shift).inv()) or (check.toLong() shl shift))
    }

    companion object {
        const val CHECK_BITS = 16
        const val CHECK_MASK = 0xFFFFL

        /** The check a position is held under: the bits of its key that do not choose its cluster. */
        inline fun of(key: Polyglot): Int = (key.key and CHECK_MASK).toInt()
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
 * A cluster is four longs, thirty two bytes: one holding the three slots' check keys, sixteen bits each, and then the
 * three packed entries. The cluster is chosen by the high bits of the key, scaled onto however many clusters there are
 * by the high half of a multiplication, so a table of any size is used whole and need not be a power of two; the check
 * is the low sixteen bits, which the choice of cluster leaves free. That is how Stockfish's table is laid out, three
 * entries of ten bytes, a sixteen bit check in each, to a cluster of thirty two. Holt kept the whole key beside each
 * entry before, sixteen bytes a slot and forty eight a cluster, and rounded the clusters down to a power of two so
 * that a key could be masked into one; the same memory now holds twice the entries at most sizes and half again as
 * many at worst. And thirty two bytes lie in one cache line far more often than forty eight did, where a probe is a
 * miss in every cache nearly every time on a table of any size and the lines it touches are most of what it costs.
 *
 * Sixteen bits tell apart the few positions that share a cluster, not every position there is, so now and then a probe
 * finds another position's entry under its own check and takes it for its own. A score from such an entry is a wrong
 * answer at one node, which the search shrugs off as Stockfish's does; a move from one may not even be legal on the
 * board, so nothing takes the table's move without asking the position first: the move picker has the position vouch
 * for it or finds it among the moves it generates, and the line and the ponder move read back out of the table are
 * checked against the legal moves.
 *
 * Nothing here is locked. A slot is written as its entry and then its check, two writes, and the check long is shared
 * by three slots, so storing into it means reading it, changing sixteen bits and writing it back. A reader that comes
 * between the two writes, or two threads storing into one cluster at once, one of whose checks the other writes back
 * over, can leave a check over an entry it was not written with. What that costs is a result lost or a position
 * answered with another's entry, the same as a check that matches by chance, and the same care covers it. A store that
 * gives an entry only its move reads the entry and writes it back changed, and another thread storing into the slot in
 * between loses its result or leaves the old entry under its check, at the same cost. What it never does is tear a
 * value: every read and write here is of a whole long, which the language leaves the virtual machine free to split in
 * two but which a 64-bit HotSpot always makes in one. [resize], [clear] and [newSearch] are for a table nobody is
 * searching against.
 *
 * Scores that mention mate are relative to the ply they were found at, so a search must shift them towards the root
 * before storing and back again after probing. This table stores whatever it is given.
 */
class TranspositionTable(megabytes: Int = DEFAULT_MEGABYTES) {

    private var table = LongArray(0)
    private var clusterCount = 0L

    private var generation = 0

    init {
        resize(megabytes)
    }

    /** Entries the table holds, [CLUSTER_SIZE] for every cluster. */
    val slots: Int
        get() = clusters * CLUSTER_SIZE

    /** Clusters the table holds, as many as fit in the size it was given. */
    val clusters: Int
        get() = clusterCount.toInt()

    /**
     * Throws away everything and sizes the table to [megabytes], or as near below it as a whole number of clusters
     * comes. A size there is no memory for throws [OutOfMemoryError] and leaves the table at its old size, empty, or
     * at one cluster should even that not be had again.
     */
    fun resize(megabytes: Int) {
        val clusters = clustersFor(megabytes)
        val previous = maxOf(this.clusters, 1)

        // The old array is let go before the new one is made, so that the heap needs room for one
        // table and not two, which a GUI setting a large Hash again for every game would need.
        // One cluster holds the place meanwhile, so that the table is never left without one.
        allocate(1)
        generation = 0

        try {
            allocate(clusters)
        } catch (e: OutOfMemoryError) {
            allocate(previous)
            throw e
        }
    }

    private fun allocate(clusters: Int) {
        table = LongArray(clusters * LONGS_PER_CLUSTER)
        clusterCount = clusters.toLong()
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

    /**
     * What is known about [key], or [TranspositionEntry.NONE] if the table holds nothing for it.
     *
     * Now and then what comes back belongs to another position whose key has the same check; see the class.
     */
    fun probe(key: Polyglot): TranspositionEntry {
        val start = clusterFor(key)
        val checks = ClusterChecks(table[start])
        val check = ClusterChecks.of(key)

        for (slot in 0 ..< CLUSTER_SIZE) {
            if (checks.at(slot) == check) {
                val entry = TranspositionEntry(table[start + 1 + slot])

                if (entry.present) return entry
            }
        }

        return TranspositionEntry.NONE
    }

    /**
     * Reads the long of [key]'s cluster that [probe] reads first, the checks, and answers it, for a search that will
     * probe the key a little later and wants the cache line on its way by then.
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
     * How full the table is, in thousandths: the share of the slots of the first [HASHFULL_CLUSTERS] clusters, or of
     * all of them in a table that has fewer, that hold an entry the search under way has written, as Stockfish counts
     * it for the `hashfull` of an info line.
     *
     * The clusters a key lands in are spread evenly over the table, so a thousand of them are as good a sample as all,
     * and reading three thousand longs costs a few microseconds, against the many milliseconds it would take to read a
     * large table through. An entry left by an earlier search is counted as free, since the next store that wants its
     * slot takes it before a current one. The search itself never asks; only a line being written does. The longs are
     * read while other threads may be storing, and a count that is a moment out of date is all it claims.
     */
    fun hashfull(): Int {
        val sampled = clusters.coerceAtMost(HASHFULL_CLUSTERS)
        if (sampled == 0) return 0

        var current = 0

        for (cluster in 0 ..< sampled) {
            for (slot in 0 ..< CLUSTER_SIZE) {
                val entry = TranspositionEntry(table[cluster * LONGS_PER_CLUSTER + 1 + slot])

                if (entry.present && entry.generation == generation) current++
            }
        }

        return current * PERMILLE / (sampled * CLUSTER_SIZE)
    }

    /**
     * Writes down what a search found out about [key].
     *
     * [principal] says the position stood on the principal variation, which buys it a slot in its cluster for the rest
     * of the search: the line is read back out of the table one position at a time, and a position that has been given
     * away ends the line there however much of it was actually searched.
     *
     * The entry is written before its check, and the checks are read again just before they are written back, so that
     * the window in which another thread's store into the same cluster can be lost is as short as it can be made; it
     * is not closed, and need not be. See the class.
     *
     * A store the entry already held is kept out by, being shallower and not exact, still gives it its move where
     * [freshMove] asks and the store is a cutoff: the entry was searched deeper and keeps its score, but a move that
     * has just refuted the position is the likelier to be its best now, and the next visit tries it first, as in
     * Stockfish. A store that failed low names whichever move came back highest, which says little, and leaves the
     * move alone, as does a store into an entry on the principal variation, whose move is part of the line reported
     * and pondered on.
     */
    fun store(
        key: Polyglot,
        move: Move,
        score: Score,
        depth: Depth,
        bound: Bound,
        principal: Boolean = false,
        staticEval: Score = TranspositionEntry.NO_EVAL,
        freshMove: Boolean = false,
    ) {
        val start = clusterFor(key)
        val check = ClusterChecks.of(key)

        var slot = slotHolding(start, check)
        val samePosition = slot >= 0

        if (!samePosition) slot = leastValuableIn(start)

        val stored = TranspositionEntry(table[start + 1 + slot])

        if (samePosition && !replaces(stored, depth, bound)) {
            if (freshMove && bound == Bound.LOWER && !stored.principal && move != Move.NONE && move != stored.move) {
                table[start + 1 + slot] = stored.withMove(move).data
            }
            return
        }

        // A new entry for the same position that has no move to offer should not throw away the one
        // already known.
        val best = if (move == Move.NONE && samePosition) stored.move else move

        // A position keeps its mark for as long as the search runs, so that reaching it again
        // down a line that is not the principal variation cannot leave it unprotected.
        val onPrincipal = principal || (samePosition && stored.principal && stored.generation == generation)

        // Nor should one that had no evaluation to offer throw away the one already known.
        val eval = if (staticEval == TranspositionEntry.NO_EVAL && samePosition) stored.staticEval else staticEval

        table[start + 1 + slot] = TranspositionEntry.of(best, score, depth, bound, generation, onPrincipal, eval).data
        if (!samePosition) table[start] = ClusterChecks(table[start]).with(slot, check).data
    }

    /** Which slot of the cluster starting at [start] already holds a position under [check], or -1 if none does. */
    private fun slotHolding(start: Int, check: Int): Int {
        val checks = ClusterChecks(table[start])

        for (slot in 0 ..< CLUSTER_SIZE) {
            if (checks.at(slot) == check && TranspositionEntry(table[start + 1 + slot]).present) return slot
        }

        return -1
    }

    /**
     * Which slot of the cluster starting at [start] a position new to it should take.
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
        var protectedVictim = 0
        var protectedWorst = Int.MAX_VALUE

        for (slot in 0 ..< CLUSTER_SIZE) {
            val entry = TranspositionEntry(table[start + 1 + slot])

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

    /**
     * Where in the array [key]'s cluster starts: the key read as a fraction of the whole range of keys, times the
     * clusters, which is the high half of the key multiplied by their count. It is decided by the key's high bits and
     * leaves the low ones, the check, to tell the positions in it apart.
     */
    private inline fun clusterFor(key: Polyglot): Int =
        Math.unsignedMultiplyHigh(key.key, clusterCount).toInt() * LONGS_PER_CLUSTER

    /** The cluster [key] lands in, for the tests to find keys that share one. */
    internal fun clusterOf(key: Polyglot): Int = clusterFor(key) / LONGS_PER_CLUSTER

    companion object {
        const val DEFAULT_MEGABYTES = 16

        /** Slots a key may be held in, any one of which a probe will look at. */
        const val CLUSTER_SIZE = 3

        /** A long for the three checks and a long for each entry. */
        private const val LONGS_PER_CLUSTER = 1 + CLUSTER_SIZE

        const val BYTES_PER_CLUSTER = 8 * LONGS_PER_CLUSTER

        /**
         * The most clusters a table holds: the table is one array of longs, which the virtual machine lets hold fewer
         * than two to the thirty first, a few fewer still on some, so this keeps to the length the class library
         * itself holds safe, eight short of it. Four longs a cluster make that three short of two to the twenty ninth
         * clusters, 96 bytes short of 16 GB of table, which is what asking for [MAX_MEGABYTES] gives.
         */
        const val MAX_CLUSTERS = (Int.MAX_VALUE - 8) / LONGS_PER_CLUSTER

        /** The largest size worth asking for, the least that reaches [MAX_CLUSTERS]: anything above gives the same. */
        const val MAX_MEGABYTES = 16384

        /** Clusters a table asked to be [megabytes] large holds: as many as fit, at least one megabyte's. */
        fun clustersFor(megabytes: Int): Int {
            val bytes = megabytes.coerceAtLeast(1).toLong() * 1024L * 1024L
            return (bytes / BYTES_PER_CLUSTER).coerceAtMost(MAX_CLUSTERS.toLong()).toInt()
        }

        /** Depth an entry is reckoned to lose for every search it has sat through unused. */
        private val AGE_PENALTY = Tuning.AGE_PENALTY

        /** How many clusters [hashfull] reads, Stockfish's thousand. */
        const val HASHFULL_CLUSTERS = 1000

        /** What [hashfull] counts in: thousandths, as the protocol has it. */
        private const val PERMILLE = 1000
    }
}
