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

import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveArray
import no.bjerkholt.frode.holt.core.MoveList

/**
 * What each root move has taken of an iteration's nodes, kept for the search's clock: a best move that took nearly all
 * of the work has nothing beside it to find, and the share it took says so. See [TimePolicy.allowance].
 *
 * Moves are put down as the root searches them, with the nodes each took including whatever was searched again after a
 * window failed, and the count starts over with every iteration. The count of the iteration before is kept beside it,
 * for the root to order its moves by. See [orderByLastIteration].
 */
internal class RootEffort {
    private var searched = MoveArray(MoveList.MAX_MOVES)
    private var spent = LongArray(MoveList.MAX_MOVES)
    private var count = 0

    // The same of the iteration before the one under way, and none in the first of a search.
    private var lastSearched = MoveArray(MoveList.MAX_MOVES)
    private var lastSpent = LongArray(MoveList.MAX_MOVES)
    private var lastCount = 0

    /** What each move being ordered took the iteration before. See [orderByLastIteration]. */
    private val keys = LongArray(MoveList.MAX_MOVES)

    /** Where the search's node count stood when the iteration under way began. */
    private var iterationNodes = 0L

    /** Whether there is an iteration before the one under way to order the root moves by. */
    val knowsLastIteration: Boolean
        get() = lastCount > 0

    /** Forgets every iteration, as a new search must: the moves of the last one were another position's. */
    fun reset() {
        count = 0
        lastCount = 0
    }

    /**
     * Starts a new iteration, the search having visited [nodes] nodes so far, and keeps the count of the one that has
     * ended as the iteration before.
     */
    fun begin(nodes: Long) {
        val moves = lastSearched
        val nodesSpent = lastSpent

        lastSearched = searched
        lastSpent = spent
        lastCount = count

        searched = moves
        spent = nodesSpent
        count = 0
        iterationNodes = nodes
    }

    /** Puts [nodes] nodes down to [move], one of the root's. */
    fun credit(move: Move, nodes: Long) {
        for (i in 0 ..< count) {
            if (searched[i] == move) {
                spent[i] += nodes

                return
            }
        }

        if (count == searched.size) return

        searched[count] = move
        spent[count] = nodes
        count++
    }

    /**
     * What [move] took of the nodes of the iteration last searched, which has brought the search to [nodes] nodes, in
     * parts of [EFFORT_SCALE], with whatever was searched again after a window failed counted in. [UNKNOWN_SHARE] for
     * a move that iteration never reached.
     */
    fun shareOf(move: Move, nodes: Long): Int {
        val total = nodes - iterationNodes
        if (total <= 0) return UNKNOWN_SHARE

        for (i in 0 ..< count) {
            if (searched[i] == move) return (spent[i] * EFFORT_SCALE / total).toInt()
        }

        return UNKNOWN_SHARE
    }

    /** The nodes [move] took in the iteration before the one under way, nought for a move it never reached. */
    fun lastNodesOf(move: Move): Long {
        for (i in 0 ..< lastCount) {
            if (lastSearched[i] == move) return lastSpent[i]
        }

        return 0
    }

    /**
     * Puts the first [count] of [moves] in the order of the nodes each took in the iteration before, the most first,
     * leaving moves that took the same, a move that iteration never reached among them, in the order they came.
     *
     * A move whose search took many nodes is one that was hard to dismiss: it scored near the best, or needed a deep
     * look to be refuted, and is the likeliest of the rest to beat the best at the next depth. Searched early, it
     * raises alpha sooner when it does, and every move after it is measured against the better mark. The order is kept
     * where the counts say nothing, so that a root with nothing to go on is searched exactly as it was. An insertion
     * sort, since a root has some forty moves and the sort runs once a pass: it is stable and boxes nothing.
     */
    fun orderByLastIteration(moves: MoveArray, count: Int) {
        for (i in 0 ..< count) keys[i] = lastNodesOf(moves[i])

        for (i in 1 ..< count) {
            val move = moves[i]
            val key = keys[i]
            var j = i - 1

            while (j >= 0 && keys[j] < key) {
                moves[j + 1] = moves[j]
                keys[j + 1] = keys[j]
                j--
            }

            moves[j + 1] = move
            keys[j + 1] = key
        }
    }

    companion object {
        /** What a share of an iteration's nodes is counted in parts of. */
        const val EFFORT_SCALE = 1000

        /** The share of a move the iteration has no count for. */
        const val UNKNOWN_SHARE = -1
    }
}
