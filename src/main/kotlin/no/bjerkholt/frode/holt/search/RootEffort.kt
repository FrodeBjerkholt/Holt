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
 * window failed, and the count starts over with every iteration.
 */
internal class RootEffort {
    private val searched = MoveArray(MoveList.MAX_MOVES)
    private val spent = LongArray(MoveList.MAX_MOVES)
    private var count = 0

    /** Where the search's node count stood when the iteration under way began. */
    private var iterationNodes = 0L

    /** Starts a new iteration, the search having visited [nodes] nodes so far. */
    fun begin(nodes: Long) {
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

    companion object {
        /** What a share of an iteration's nodes is counted in parts of. */
        const val EFFORT_SCALE = 1000

        /** The share of a move the iteration has no count for. */
        const val UNKNOWN_SHARE = -1
    }
}
