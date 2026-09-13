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
package no.bjerkholt.frode.holt

import no.bjerkholt.frode.holt.Bitboard.Companion.notLeftFile
import no.bjerkholt.frode.holt.Bitboard.Companion.notRightFile
import no.bjerkholt.frode.holt.piece.*

/**
 * A middlegame and an endgame score carried in one long, so that a term can hand both back without allocating.
 *
 * The two halves are never added while packed, since carrying out of the endgame half would land in the middlegame
 * one. A caller takes them apart and adds them separately.
 */
@JvmInline
private value class Phased(val data: Long) {

    inline val middlegame: Int
        inline get() = (data shr 32).toInt()

    inline val endgame: Int
        inline get() = data.toInt()

    companion object {
        fun of(middlegame: Int, endgame: Int): Phased =
            Phased((middlegame.toLong() shl 32) or (endgame.toLong() and 0xFFFFFFFFL))
    }
}

/**
 * The evaluation the engine plays with: where the pieces stand, and then what they can actually do.
 *
 * [PestoEvaluator] scores a position on material and piece squares alone, which says where a piece would like to be
 * but nothing about whether it is doing anything there. A knight on a fine square with every exit covered counts the
 * same as one with the board in front of it, and a king counts the same whether or not three pieces are looking at it.
 * This adds the terms that answer those, on top of the same tables:
 * - **Mobility**, the squares a piece can go to that are neither its own side's nor covered by an enemy pawn, since a
 *   piece that steps in front of a pawn is simply lost. Counted against what that piece usually has, so a piece with
 *   ordinary freedom scores nothing either way and only the trapped and the rampant are paid.
 * - **King safety**, how much is bearing on the squares around each king and the rank in front of it, and whether it
 *   has pawns left beside it. Two pieces is an attack where one is a coincidence, and what counts is not how many
 *   pieces but how many of those squares they cover between them, squared, since pieces attacking a king help each
 *   other far more than they help themselves. A middlegame term only: once the heavy pieces come off the king wants to
 *   walk out rather than hide, and the endgame tables already say so.
 * - **King activity**, what the king is doing rather than what is being done to it: how free it is to move and how
 *   near it stands to the pawns. See [kingActivity], and see [Weights.DEFAULT] for the fit's surprising answer about
 *   the first half of it.
 *
 * The numbers every term is built from are in [Weights], fitted to game results by [Tuner] rather than guessed, and
 * are deliberately modest: they break ties the tables cannot see rather than outvoting them. Mobility and king safety
 * earn their place against [PestoEvaluator] over Win At Chess, which an engine this strength solves enough of for a
 * few positions either way to mean something: at a fixed depth of eight the two together answer 253 of its 300 where
 * the tables alone answer 248, and measured one at a time they are worth about the same as each other.
 */
class DefaultEvaluator(
    private val position: Position,
    /** The colour this evaluator answers for. Every term is read off this side and taken away from [enemySide]'s. */
    private val ownSide: Side,
    private val enemySide: Side,
    weights: Weights = Weights(),
    /** Turning a term off leaves the tables to speak for themselves, which is how each was measured. */
    private val mobility: Boolean = true,
    private val kingSafety: Boolean = true,
    private val kingActivity: Boolean = true,
) : StaticEvaluator {

    /**
     * Which way round the piece square tables have to be turned to be this side's score.
     *
     * The tables are white's, so their sum is white's. Everything else here is already this side's, being a difference
     * between [ownSide] and [enemySide], so the tables are the only part needing turning and they are turned once
     * rather than at every term.
     */
    private val squares = if (ownSide.color == Color.WHITE) 1 else -1

    // Read out once rather than looked up per position: a tuner hands over a whole set and gets
    // back a new evaluator, so within one search none of these move.
    private val knightMoves = weights[Weights.KNIGHT_MOVES]
    private val bishopMoves = weights[Weights.BISHOP_MOVES]
    private val rookMoves = weights[Weights.ROOK_MOVES]
    private val queenMoves = weights[Weights.QUEEN_MOVES]

    private val knightMiddlegame = weights[Weights.KNIGHT_MIDDLEGAME]
    private val knightEndgame = weights[Weights.KNIGHT_ENDGAME]
    private val bishopMiddlegame = weights[Weights.BISHOP_MIDDLEGAME]
    private val bishopEndgame = weights[Weights.BISHOP_ENDGAME]
    private val rookMiddlegame = weights[Weights.ROOK_MIDDLEGAME]
    private val rookEndgame = weights[Weights.ROOK_ENDGAME]
    private val queenMiddlegame = weights[Weights.QUEEN_MIDDLEGAME]
    private val queenEndgame = weights[Weights.QUEEN_ENDGAME]

    private val knightAttack = weights[Weights.KNIGHT_ATTACK]
    private val bishopAttack = weights[Weights.BISHOP_ATTACK]
    private val rookAttack = weights[Weights.ROOK_ATTACK]
    private val queenAttack = weights[Weights.QUEEN_ATTACK]

    private val attackersNeeded = weights[Weights.ATTACKERS_NEEDED]
    private val dangerScale = weights[Weights.DANGER_SCALE]
    private val maxDanger = weights[Weights.MAX_DANGER]
    private val shelterPawns = weights[Weights.SHELTER_PAWNS]
    private val shelterPenalty = weights[Weights.SHELTER_PENALTY]

    private val kingMoves = weights[Weights.KING_MOVES]
    private val kingMiddlegame = weights[Weights.KING_MIDDLEGAME]
    private val kingEndgame = weights[Weights.KING_ENDGAME]
    private val kingTropismMiddlegame = weights[Weights.KING_TROPISM_MIDDLEGAME]
    private val kingTropismEndgame = weights[Weights.KING_TROPISM_ENDGAME]

    /**
     * Whether either half of [kingActivity] is worth anything, settled here rather than at every leaf.
     *
     * A weight of nothing is a term that is not being played, and working out a number that is about to be multiplied
     * by nought is the one kind of work with no argument for it at all. The fit currently leaves freedom at nothing in
     * both halves, so this is not a guard against a case that never happens: it is a guard against the case that is.
     */
    private val freedomPlayed = kingMiddlegame != 0 || kingEndgame != 0
    private val tropismPlayed = kingTropismMiddlegame != 0 || kingTropismEndgame != 0

    override fun evaluate(): Int {
        var tableMiddlegame = 0
        var tableEndgame = 0
        var phase = 0

        position.occupied.forEachSquare { square ->
            val offset = (position.getPiece(square).index shl 6) or square.index

            tableMiddlegame += PestoEvaluator.MIDDLEGAME[offset]
            tableEndgame += PestoEvaluator.ENDGAME[offset]
            phase += PestoEvaluator.PHASE_WEIGHTS[offset ushr 6]
        }

        var middlegame = squares * tableMiddlegame
        var endgame = squares * tableEndgame

        // Worked out once and lent to whichever terms want them. Two of the three do, and a pawn
        // attack map is a walk over the pawns rather than a field to read.
        val ownPawnAttacks =
            if (mobility || kingActivity)
                (ownSide.pawnsCapturesLeft(ownSide.pawns and notLeftFile) or
                    ownSide.pawnsCapturesRight(ownSide.pawns and notRightFile))
            else Bitboard()
        val enemyPawnAttacks =
            if (mobility || kingActivity)
                (enemySide.pawnsCapturesLeft(enemySide.pawns and notLeftFile) or
                    enemySide.pawnsCapturesRight(enemySide.pawns and notRightFile))
            else Bitboard()

        if (mobility) {
            val mine = mobility(ownSide, enemyPawnAttacks)
            val theirs = mobility(enemySide, ownPawnAttacks)

            middlegame += mine.middlegame - theirs.middlegame
            endgame += mine.endgame - theirs.endgame
        }

        if (kingSafety) {
            middlegame -= kingDanger(ownSide, enemySide)
            middlegame += kingDanger(enemySide, ownSide)
        }

        if (kingActivity) {
            val pawns = ownSide.pawns or enemySide.pawns

            val mine = kingActivity(ownSide, enemyPawnAttacks, pawns)
            val theirs = kingActivity(enemySide, ownPawnAttacks, pawns)

            middlegame += mine.middlegame - theirs.middlegame
            endgame += mine.endgame - theirs.endgame
        }

        // Promotions can put more material on the board than the opening had, so the blend has to
        // be clamped.
        val opening = phase.coerceAtMost(PestoEvaluator.TOTAL_PHASE)

        return (middlegame * opening + endgame * (PestoEvaluator.TOTAL_PHASE - opening)) / PestoEvaluator.TOTAL_PHASE
    }

    /**
     * What this side's pieces can do, counted against what each usually can.
     *
     * Squares held by its own pieces are not moves, and squares an enemy pawn covers are not moves worth having, so
     * neither is counted. Sliders are looked at through the whole board, which means a rook behind its own rook is
     * paid for what it can reach today rather than for what it would reach if the one in front moved.
     */
    private fun mobility(side: Side, enemyPawnAttacks: Bitboard): Phased {
        val area = (side.pieces or enemyPawnAttacks).inv()
        val occupied = position.occupied

        var middlegame = 0
        var endgame = 0

        side.knights.forEachSquare { square ->
            val moves = (square.knightMoves() and area).countOneBits() - knightMoves

            middlegame += moves * knightMiddlegame
            endgame += moves * knightEndgame
        }

        side.bishops.forEachSquare { square ->
            val moves = (square.bishopAttacks(occupied) and area).countOneBits() - bishopMoves

            middlegame += moves * bishopMiddlegame
            endgame += moves * bishopEndgame
        }

        side.rooks.forEachSquare { square ->
            val moves = (square.rookAttacks(occupied) and area).countOneBits() - rookMoves

            middlegame += moves * rookMiddlegame
            endgame += moves * rookEndgame
        }

        side.queens.forEachSquare { square ->
            val moves = (square.queenAttacks(occupied) and area).countOneBits() - queenMoves

            middlegame += moves * queenMiddlegame
            endgame += moves * queenEndgame
        }

        return Phased.of(middlegame, endgame)
    }

    /**
     * What the king on [king] is doing, rather than what is being done to it.
     *
     * [kingDanger] asks whether the king is safe, which is the only question worth asking while the heavy pieces are
     * on. It is not the only one afterwards. A king with nothing left to fear is a piece like any other, and a strong
     * one: it defends what it stands beside and attacks what it stands next to, and a game between equal material is
     * very often decided by whose king walked towards the pawns first.
     *
     * The piece square tables already say a king belongs in the middle of an endgame board. They say it about the
     * board and not about the position, so a king on a fine central square with the pawns all on the other wing scores
     * exactly as well as one standing among them. This adds the two things they cannot see:
     * - **Freedom**, the squares the king can actually step to, counted the same way and against the same kind of
     *   baseline as every other piece in [mobility]. The king was the one piece that term left out.
     * - **Nearness to the pawns**, summed over every pawn on the board, both sides'. Close to its own is defending
     *   them and close to the enemy's is attacking them, and in an endgame both are the same virtue: being where the
     *   game is. Summed rather than taken to the nearest, so that a king among four pawns beats one beside a single
     *   pawn on the edge.
     *
     * Both are carried as a middlegame and an endgame weight so that the fit can say what they are worth in each, and
     * both started at nothing. See [Weights.DEFAULT] for what it made of them.
     */
    private fun kingActivity(side: Side, enemyPawnAttacks: Bitboard, pawns: Bitboard): Phased {
        val king = side.kingSquare

        val free =
            if (!freedomPlayed) 0
            else (king.kingMoves() and (side.pieces or enemyPawnAttacks).inv()).countOneBits() - kingMoves

        var near = 0
        if (tropismPlayed) pawns.forEachSquare { near += FURTHEST - king.distanceTo(it) }

        return Phased.of(
            free * kingMiddlegame + near * kingTropismMiddlegame,
            free * kingEndgame + near * kingTropismEndgame,
        )
    }

    /**
     * How much trouble the king on [king] is in, as a penalty to take off its own side's score.
     *
     * Two things count. Pawns still standing beside the king are what keeps an attack out, so the ones missing are
     * paid for whether or not anything is aimed there yet. Then how much of the king's neighbourhood the enemy covers,
     * which only amounts to an attack once two pieces are in it, and which is squared because pieces attacking a king
     * help each other far more than they help themselves.
     *
     * Counting squares covered rather than pieces looking is what made the term worth having: weighed a piece at a
     * time it changed nothing at all over three hundred positions, and weighed by pressure it is worth as much as
     * mobility is.
     */
    private fun kingDanger(side: Side, enemy: Side): Int {
        val king = side.kingSquare
        val beside = king.kingMoves() or king.toBitboard()

        // The rank in front of the king counts too. An attack arrives there first, and a king
        // whose next rank is covered is in trouble before anything reaches the squares it stands
        // among. Which way is forward is the side's own business, so it is asked rather than told.
        val zone = beside or side.pawnsForward(beside)
        val occupied = position.occupied

        var attackers = 0
        var weight = 0

        enemy.knights.forEachSquare { square ->
            val reach = (square.knightMoves() and zone).countOneBits()

            if (reach > 0) {
                attackers++
                weight += knightAttack * reach
            }
        }

        enemy.bishops.forEachSquare { square ->
            val reach = (square.bishopAttacks(occupied) and zone).countOneBits()

            if (reach > 0) {
                attackers++
                weight += bishopAttack * reach
            }
        }

        enemy.rooks.forEachSquare { square ->
            val reach = (square.rookAttacks(occupied) and zone).countOneBits()

            if (reach > 0) {
                attackers++
                weight += rookAttack * reach
            }
        }

        enemy.queens.forEachSquare { square ->
            val reach = (square.queenAttacks(occupied) and zone).countOneBits()

            if (reach > 0) {
                attackers++
                weight += queenAttack * reach
            }
        }

        val exposed = (shelterPawns - (side.pawns and beside).countOneBits()).coerceAtLeast(0) * shelterPenalty

        if (attackers < attackersNeeded) return exposed

        return exposed + (weight * weight / dangerScale).coerceAtMost(maxDanger)
    }

    private companion object {
        /**
         * The most king moves there can be between any two squares, which nearness is counted down from.
         *
         * Subtracting from it rather than using the distance itself is what makes the term a bonus for being close
         * instead of a penalty for existing, so that a side with no pawns left scores nothing either way.
         */
        const val FURTHEST = 7
    }
}
