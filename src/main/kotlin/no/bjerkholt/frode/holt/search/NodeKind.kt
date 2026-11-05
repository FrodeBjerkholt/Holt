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

/**
 * What kind of node a node is, in the five respects the pruning, the extensions and the reductions ask about: whether
 * it was given the full window and so lies on the principal variation, whether its side is in check, whether it is
 * asking if a move stands alone and is searched with that move taken away, whether its side is improving on its
 * previous move, and whether it is expected to be cut off.
 *
 * Five flags that went everywhere together: each shortcut took three or four of them beside its depth and its scores,
 * and the hand over from [Search.alphaBeta] to [Search.searchMoves] carried all five. They are five bits of one Int
 * here, packed once a node, so that a shortcut takes the node's kind and asks it what it wants to know. A bit is read
 * as a flag was, with a test, and the search visits the very same nodes. Plain accessors rather than inline ones, for
 * the reason [MoveContext.isNone] gives.
 */
@JvmInline
value class NodeKind(val bits: Int) {

    /** Whether the node was given the full window, which is to say it lies on the principal variation. */
    val principal: Boolean
        get() = (bits and PRINCIPAL) != 0

    /** Whether the side to move is in check, where the evaluation says little and every move answers the check. */
    val inCheck: Boolean
        get() = (bits and IN_CHECK) != 0

    /**
     * Whether the node is asking whether one of its moves stands alone, searched with that move taken away. See
     * [Search.extensionFor].
     */
    val verifying: Boolean
        get() = (bits and VERIFYING) != 0

    /** Whether the side to move is doing better than at its previous move. See [Search.isImproving]. */
    val improving: Boolean
        get() = (bits and IMPROVING) != 0

    /** Whether the node is expected to be cut off, so that one good move is all it needs. See [Search.searchChild]. */
    val cutNode: Boolean
        get() = (bits and CUT_NODE) != 0

    override fun toString(): String =
        listOf(
                "principal" to principal,
                "in check" to inCheck,
                "verifying" to verifying,
                "improving" to improving,
                "cut node" to cutNode,
            )
            .filter { it.second }
            .joinToString(", ") { it.first }
            .ifEmpty { "none" }

    companion object {
        private const val PRINCIPAL = 1
        private const val IN_CHECK = 2
        private const val VERIFYING = 4
        private const val IMPROVING = 8
        private const val CUT_NODE = 16

        /** None of the five, which is what the hand over holds before a node is written into it. */
        val NONE = NodeKind(0)

        fun of(
            principal: Boolean,
            inCheck: Boolean,
            verifying: Boolean,
            improving: Boolean,
            cutNode: Boolean,
        ): NodeKind =
            NodeKind(
                (if (principal) PRINCIPAL else 0) or
                    (if (inCheck) IN_CHECK else 0) or
                    (if (verifying) VERIFYING else 0) or
                    (if (improving) IMPROVING else 0) or
                    (if (cutNode) CUT_NODE else 0)
            )
    }
}
