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
import no.bjerkholt.frode.holt.core.Side

/**
 * Scores a position on what is on the board, without searching.
 *
 * An evaluator is built for one board and one colour and holds both, the way a move generator does, so that asking it
 * anything is a matter of reading the fields it was given rather than of working out whose turn it is and which half
 * of the board belongs to whom. A board therefore wants two of them, and [Evaluators] is how they are made.
 */
interface StaticEvaluator {

    /**
     * The score in centipawns from the point of view of the colour this evaluator was built for, positive when that
     * side stands better.
     *
     * Relative rather than absolute so that a negamax search can simply negate it as it alternates sides, which is
     * also why a search holds one of these a colour and asks whichever one matches the side to move.
     */
    fun evaluate(): Score
}

/**
 * Makes an evaluator for one colour of one board.
 *
 * Handed about rather than the evaluators themselves, since an evaluator is tied to the board it was built for and
 * every thread of a search has a board of its own. [ownSide] is the colour the evaluator will answer for.
 */
fun interface Evaluators {

    fun of(position: Position, ownSide: Side, enemySide: Side): StaticEvaluator

    companion object {
        /**
         * The evaluation the engine plays with: the network carried in the jar, [Network.EMBEDDED].
         *
         * It took this place on 2026-09-18 from an evaluation written down by hand, material, piece squares, pawn
         * structure, king safety and mobility tuned on quiet positions, having beaten it by 121 Elo over 221 games at
         * 8+0.08. The network has been trained again on every generation of games since, and the written evaluation
         * was taken out in October 2026, along with the material and piece squares it was measured against.
         */
        val DEFAULT = Evaluators { position, own, enemy -> of(Network.EMBEDDED).of(position, own, enemy) }
    }
}
