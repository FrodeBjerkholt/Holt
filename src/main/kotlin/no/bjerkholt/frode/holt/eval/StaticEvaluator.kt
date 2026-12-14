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
package no.bjerkholt.frode.holt.eval

import no.bjerkholt.frode.holt.core.Position
import no.bjerkholt.frode.holt.core.Score

/**
 * Scores a position on what is on the board, without searching.
 *
 * An evaluator is built for one board and answers for whichever side is to move there, so that a negamax search can
 * take its answer as it is at every node and negate it as it alternates sides. [Evaluators] is how one is made.
 */
fun interface StaticEvaluator {

    /** The score in centipawns from the point of view of the side to move, positive when that side stands better. */
    fun evaluate(): Score
}

/**
 * Makes the evaluator of one board.
 *
 * Handed about rather than the evaluators themselves, since an evaluator is tied to the board it was built for and
 * every thread of a search has a board of its own.
 */
fun interface Evaluators {

    fun of(position: Position): StaticEvaluator

    companion object {
        /** The evaluation the engine plays with: the network carried in the jar, [Network.EMBEDDED]. */
        val DEFAULT = Evaluators { position -> of(Network.EMBEDDED).of(position) }
    }
}
