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

import kotlin.concurrent.thread
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.Ply
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.core.follow
import no.bjerkholt.frode.holt.core.replica
import no.bjerkholt.frode.holt.eval.Evaluators
import no.bjerkholt.frode.holt.syzygy.Tablebases

/**
 * One position searched by several threads at once, which share a transposition table and nothing else.
 *
 * There is no work here to divide up. Each thread runs the whole search on a board of its own, and the only thing
 * passing between them is what they write into the table: a thread reaching a position another has already settled
 * finds the answer waiting and spends its time somewhere else instead. So the second thread is not half the work but a
 * second attempt at all of it, made faster by everything the first has already found out. That is the arrangement
 * known as lazy SMP, and it is lazy in the sense that nobody is organising it.
 *
 * What it buys is therefore not a share of the work but a deeper search in the same time, and how much deeper is a
 * question for measurement rather than for arithmetic. Two threads are not two searches' worth: they begin by
 * duplicating each other almost exactly, and only come apart as the table fills and the order they see moves in starts
 * to differ. [Search] helps them along by having the odd numbered ones begin a ply further in.
 *
 * Threads are made when a search starts and are gone when it ends, which costs a few microseconds against a search
 * measured in seconds. The [Search] objects outlive them, so that the killers and history each thread has built up are
 * still there for the next search on that thread.
 *
 * [evaluators] is how each thread makes the two evaluators its own board needs. Nothing is shared between threads by
 * it: an evaluator belongs to the board it was built for, and every thread here has a board of its own.
 */
class ParallelSearch(
    position: DefaultChess,
    evaluators: Evaluators = Evaluators.DEFAULT,
    /** The table the threads share, and the one this marks as having begun a new search. */
    private val table: TranspositionTable = TranspositionTable(),
    threads: Int = 1,
    /** Endgame tables every thread's search probes, or null for none. See [Search]. */
    tablebases: Tablebases? = null,
    /** The search techniques every thread's search runs with. See [SearchOptions]. */
    options: SearchOptions = SearchOptions(),
) {

    /**
     * The board each thread searches: the caller's own for the first of them, and a replica of it for every other.
     *
     * The first matters: it is the board the caller still holds, and giving it to the thread whose iterations are
     * reported is what lets the caller read a principal variation off it between them.
     */
    private val boards: List<DefaultChess> =
        (0 ..< threads.coerceIn(1, MAX_THREADS)).map { index -> if (index == 0) position else position.replica() }

    /**
     * One search a thread, each told which thread it is and how many there are: that is how a search knows to leave
     * the ageing of the table to this class, and how the group comes apart rather than deriving one iteration
     * together.
     */
    private val searches: List<Search> =
        boards.mapIndexed { index, board ->
            Search(board, evaluators, table, options, thread = index, threads = threads, tablebases = tablebases)
        }

    /**
     * Brings the other threads' boards to the game the first one now holds, for a caller that has moved its board on
     * and wants the same group to search again.
     *
     * Keeping a group from one move of a game to the next keeps everything its searches have learned that is still
     * true a move later: which quiet moves have been cutting off, after which moves, and what the pawn structures on
     * the board are worth. Nothing may be searching while this runs.
     */
    fun follow() {
        for (index in 1 ..< boards.size) boards[index].follow(boards[0])
    }

    /**
     * Tells every thread's search whether to find the root moves nearly as good as the best, between one search and
     * the next. See [Search.nearBest].
     */
    fun findNearBest(on: Boolean) {
        searches.forEach { it.nearBest = on }
    }

    /**
     * Tells every thread's search how many lines to look for, between one search and the next. See [Search.multiPv].
     */
    fun findLines(count: Int) {
        searches.forEach { it.multiPv = count }
    }

    /** How many threads a search will actually run on, the asked for count having been brought into range. */
    val threads: Int
        get() = searches.size

    /**
     * What went wrong during the last search on a thread the group answered without, if anything did: an exception, or
     * an error such as a stack overflow, which is as likely in a search and is caught the same.
     *
     * A helper falling over costs a thread's worth of work and not the answer, so the others carry on searching to
     * their own end. The first thread falling over costs the lines it was reporting, and the answer is the best a
     * helper came back with; only where no helper has one is what went wrong thrown to the caller. Where more than one
     * thread fell, this is the first thread's failure where a helper's move answered for it, and otherwise a helper's.
     * Either way the caller is left to decide whether anybody should be told.
     */
    @Volatile
    var failure: Throwable? = null
        private set

    /**
     * Whether a search has fallen over on any thread of this group, ever. Such a group is not to search again: a
     * thread that fell over left its board and its search wherever in the tree it was, a move set aside at some ply
     * for a singular search still set aside, and what was half done cannot be told from what was done. The caller
     * builds another.
     */
    @Volatile
    var broken = false
        private set

    /**
     * Asks every thread of a running search to give up. Takes effect at each thread's next check, as [Search.stop].
     */
    fun stop() {
        searches.forEach { it.stop() }
    }

    /**
     * Puts the clock on a group that has been searching without one. See [Search.ponderHit].
     *
     * The soft mark is the first thread's alone, as it is in [search]: the others have none, and stop when it does.
     */
    fun ponderHit(maxMillis: Long, softMillis: Long) {
        searches.forEachIndexed { index, search ->
            search.ponderHit(maxMillis = maxMillis, softMillis = if (index == 0) softMillis else Long.MAX_VALUE)
        }
    }

    /** Clears a previous [stop] on every thread. As [Search.clearStop], call it before the search is handed over. */
    fun clearStop() {
        searches.forEach {
            it.clearStop()
            it.clearPonderHit()
        }
    }

    /**
     * Searches on every thread and answers with the best of what they find.
     *
     * The [budget] is what each thread is given, not what they are to divide between them. A clock they naturally
     * share, since they run against it together; a node count they do not, so a group of four told to search ten
     * million nodes will visit forty million of them, four searches deep rather than one search long. That is the
     * comparison worth making, and reading it the other way would measure only how much of one search had been handed
     * to somebody else.
     *
     * The first thread to finish stops the rest, whether it finished because it ran out of depth, ran out of budget or
     * found a mate. They are all answering the same question under the same limits, so the others are within moments
     * of finishing anyway, and waiting for them would leave a caller that asked for a mate in three listening to three
     * threads prove it again. A thread that falls over has not finished, and leaves the others searching; see
     * [failure].
     *
     * [onIteration] is handed the iterations of the first thread alone, with the node count of the whole group and the
     * furthest any thread has reached, and is called from that thread with its board back at the root. [onBound] is
     * handed the first thread's failed aspiration passes the same way; see [Search.search]. A search is not
     * reproducible: the threads race for the table, so the same position searched twice under the same limits may
     * answer differently.
     *
     * The budget's soft limits, in time and in nodes, are the first thread's alone as well. It is the one whose answer
     * is reported, so it is the one to say when enough has been spent, and the others stop when it does. See
     * [Search.search].
     */
    fun search(
        budget: SearchBudget,
        onBound: (SearchResult) -> Unit = {},
        onIteration: (SearchResult) -> Unit = {},
    ): SearchResult {
        failure = null

        // On one thread there is no group to co-ordinate, and running it here rather than somewhere
        // else keeps a single threaded search exactly the search it was.
        if (searches.size == 1) {
            try {
                return searches[0].search(budget, onBound, onIteration)
            } catch (e: Throwable) {
                broken = true
                throw e
            }
        }

        // Before any of them start, since a thread that began writing while the table still
        // counted the last search as the current one would have its entries taken for stale.
        table.newSearch()

        // The only thing that ever stops a helper on its own is the group finishing, so a flag left
        // set by the last search is this class's to clear. The one at zero is left alone: a stop
        // meant for this search may have arrived between the caller clearing it and now.
        for (index in 1 ..< searches.size) searches[index].clearStop()

        val answers = arrayOfNulls<SearchResult>(searches.size)

        val helpers =
            (1 ..< searches.size).map { index ->
                thread(name = "$HELPER_NAME $index", isDaemon = true) {
                    try {
                        answers[index] = searches[index].search(budget.withoutSoftLimit())

                        // Only a helper that finished stops the rest. One that fell over has said
                        // nothing about the question, and the others are still answering it.
                        stop()
                    } catch (e: Throwable) {
                        broken = true
                        failure = e
                    }
                }
            }

        val fell =
            try {
                answers[0] = searches[0].search(budget, onBound = { onBound(group(it)) }) { onIteration(group(it)) }
                null
            } catch (e: Throwable) {
                e
            }

        // Whatever happened on this thread, the others are searching a question nobody is waiting
        // on the answer to any more.
        stop()
        helpers.forEach { it.join() }

        if (fell != null) return rescue(fell, answers)

        // Lines are the first thread's alone: another thread's answer is only the best of its own
        // lines, and swapping in its first would leave the others standing under a move they were
        // found without.
        val answer = if (searches[0].multiPv > 1) answers[0] ?: best(answers) else best(answers)

        return group(answer)
    }

    /**
     * The answer of a search whose first thread fell over with [fell]: the best of the helpers' [answers], with the
     * caller's board put back where the game stands, or [fell] thrown on where no helper has a move.
     *
     * The first thread's board is the caller's own, and it was left wherever in the tree the search fell. A helper
     * that came back with a move came back to the root of the same game, so its board is the one to copy from.
     */
    private fun rescue(fell: Throwable, answers: Array<SearchResult?>): SearchResult {
        broken = true

        val standing = (1 ..< answers.size).firstOrNull { (answers[it]?.bestMove ?: Move.NONE) != Move.NONE }
        if (standing == null) throw fell

        boards[0].follow(boards[standing])
        failure = fell

        return group(best(answers))
    }

    /** Searches to [depth] on every thread, however long it takes. See [search]. */
    fun search(depth: Depth, onIteration: (SearchResult) -> Unit = {}): SearchResult =
        search(SearchBudget(depth), onIteration = onIteration)

    /** [result] with what the whole group has counted: its nodes, its tablebase hits and the furthest it reached. */
    private fun group(result: SearchResult): SearchResult =
        result.copy(
            nodes = visited(),
            tablebaseHits = probed(),
            selectiveDepth = maxOf(result.selectiveDepth, reached()),
        )

    /**
     * Nodes the whole group has visited.
     *
     * Read across threads that are still counting, so it is a moment that has already passed rather than a total. It
     * is quoted and not acted on.
     */
    private fun visited(): Long = searches.sumOf { it.visited }

    /** Positions the whole group has looked up in the tablebases, read the same way as [visited]. */
    private fun probed(): Long = searches.sumOf { it.probed }

    /**
     * The furthest from the root any thread has reached in the iteration it is on, read the same way as [visited]. The
     * threads are on iterations of their own, a helper often a ply further on than the first thread, and what is told
     * is how far the group's search has gone.
     */
    private fun reached(): Ply = searches.maxOf { it.reached }

    /** The best of what the threads came back with, threads that came back with nothing passed over. */
    private fun best(answers: Array<SearchResult?>): SearchResult {
        var chosen = answers[0] ?: SearchResult(Move.NONE, Score.DRAW, Depth.ZERO, 0)

        for (index in 1 ..< answers.size) {
            val answer = answers[index] ?: continue

            if (better(answer, chosen)) chosen = answer
        }

        return chosen
    }

    /**
     * Whether one thread's answer is worth more than another's.
     *
     * A mate is taken however shallow the search that found it, since a proved mate is not a guess that a deeper
     * search could improve on, and the shorter of two is the one to play. Otherwise the deeper answer wins, because
     * scores from different depths are not really comparable and the deeper one has looked at more; only between
     * threads that reached the same depth does the score itself decide.
     */
    private fun better(candidate: SearchResult, incumbent: SearchResult): Boolean {
        if (candidate.bestMove == Move.NONE) return false
        if (incumbent.bestMove == Move.NONE) return true

        val mates = candidate.score.isMate && candidate.score > Score.DRAW
        val mated = incumbent.score.isMate && incumbent.score > Score.DRAW

        if (mates != mated) return mates
        if (mates) return candidate.score > incumbent.score

        if (candidate.depth != incumbent.depth) return candidate.depth > incumbent.depth

        return candidate.score > incumbent.score
    }

    companion object {
        /**
         * More threads than this is not a request worth honouring.
         *
         * Far above any machine this is likely to run on, since the point of the cap is to keep a mistyped option from
         * asking the operating system for thousands of threads rather than to guess at what the hardware has.
         */
        const val MAX_THREADS = 256

        private const val HELPER_NAME = "Holt search"
    }
}
