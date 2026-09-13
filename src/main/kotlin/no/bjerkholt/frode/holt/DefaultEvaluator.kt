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
    weights: Weights = Weights(),
    /** Turning a term off leaves the tables to speak for themselves, which is how each was measured. */
    private val mobility: Boolean = true,
    private val kingSafety: Boolean = true,
    private val kingActivity: Boolean = true,
) : StaticEvaluator {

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

    override fun evaluate(position: Position): Int {
        var middlegame = 0
        var endgame = 0
        var phase = 0

        position.occupied.forEachSquare { square ->
            val offset = (position.getPiece(square).index shl 6) or square.index

            middlegame += PestoEvaluator.MIDDLEGAME[offset]
            endgame += PestoEvaluator.ENDGAME[offset]
            phase += PestoEvaluator.PHASE_WEIGHTS[offset ushr 6]
        }

        if (mobility) {
            val whitePawnAttacks = pawnAttacks(position.whitePawns, Color.WHITE)
            val blackPawnAttacks = pawnAttacks(position.blackPawns, Color.BLACK)

            val white = mobility(position, position.white, blackPawnAttacks)
            val black = mobility(position, position.black, whitePawnAttacks)

            middlegame += white.middlegame - black.middlegame
            endgame += white.endgame - black.endgame
        }

        if (kingSafety) {
            middlegame -= kingDanger(position, position.whiteKingSquare, position.whitePawns, position.black, true)
            middlegame += kingDanger(position, position.blackKingSquare, position.blackPawns, position.white, false)
        }

        if (kingActivity) {
            val pawns = position.pawns
            val whitePawnAttacks = pawnAttacks(position.whitePawns, Color.WHITE)
            val blackPawnAttacks = pawnAttacks(position.blackPawns, Color.BLACK)

            val white = kingActivity(position, position.whiteKingSquare, position.white, blackPawnAttacks, pawns)
            val black = kingActivity(position, position.blackKingSquare, position.black, whitePawnAttacks, pawns)

            middlegame += white.middlegame - black.middlegame
            endgame += white.endgame - black.endgame
        }

        // Promotions can put more material on the board than the opening had, so the blend has to
        // be clamped.
        val opening = phase.coerceAtMost(PestoEvaluator.TOTAL_PHASE)
        val score =
            (middlegame * opening + endgame * (PestoEvaluator.TOTAL_PHASE - opening)) / PestoEvaluator.TOTAL_PHASE

        return if (position.isWhiteToMove()) score else -score
    }

    /** Every square this side's pawns cover, which is where the other side's pieces cannot safely stand. */
    private fun pawnAttacks(pawns: Bitboard, color: Color): Bitboard {
        var attacked = Bitboard()

        if (color == Color.WHITE) {
            pawns.forEachSquare { attacked = attacked or it.whitePawnAttacks() }
        } else {
            pawns.forEachSquare { attacked = attacked or it.blackPawnAttacks() }
        }

        return attacked
    }

    /**
     * What this side's pieces can do, counted against what each usually can.
     *
     * Squares held by its own pieces are not moves, and squares an enemy pawn covers are not moves worth having, so
     * neither is counted. Sliders are looked at through the whole board, which means a rook behind its own rook is
     * paid for what it can reach today rather than for what it would reach if the one in front moved.
     */
    private fun mobility(board: Board, own: Bitboard, enemyPawnAttacks: Bitboard): Phased {
        val area = (own or enemyPawnAttacks).inv()
        val occupied = board.occupied

        var middlegame = 0
        var endgame = 0

        (board.knights and own).forEachSquare { square ->
            val moves = (square.knightMoves() and area).countOneBits() - knightMoves

            middlegame += moves * knightMiddlegame
            endgame += moves * knightEndgame
        }

        (board.bishops and own).forEachSquare { square ->
            val moves = (square.bishopAttacks(occupied) and area).countOneBits() - bishopMoves

            middlegame += moves * bishopMiddlegame
            endgame += moves * bishopEndgame
        }

        (board.rooks and own).forEachSquare { square ->
            val moves = (square.rookAttacks(occupied) and area).countOneBits() - rookMoves

            middlegame += moves * rookMiddlegame
            endgame += moves * rookEndgame
        }

        (board.queens and own).forEachSquare { square ->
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
    private fun kingActivity(
        board: Board,
        king: Square,
        own: Bitboard,
        enemyPawnAttacks: Bitboard,
        pawns: Bitboard,
    ): Phased {
        val free = (king.kingMoves() and (own or enemyPawnAttacks).inv()).countOneBits() - kingMoves

        var near = 0
        pawns.forEachSquare { near += FURTHEST - king.distanceTo(it) }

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
    private fun kingDanger(board: Board, king: Square, ownPawns: Bitboard, enemy: Bitboard, white: Boolean): Int {
        val beside = king.kingMoves() or king.toBitboard()

        // The rank in front of the king counts too. An attack arrives there first, and a king
        // whose next rank is covered is in trouble before anything reaches the squares it stands
        // among.
        val zone = if (white) beside or beside.up() else beside or beside.down()
        val occupied = board.occupied

        var attackers = 0
        var weight = 0

        (board.knights and enemy).forEachSquare { square ->
            val reach = (square.knightMoves() and zone).countOneBits()

            if (reach > 0) {
                attackers++
                weight += knightAttack * reach
            }
        }

        (board.bishops and enemy).forEachSquare { square ->
            val reach = (square.bishopAttacks(occupied) and zone).countOneBits()

            if (reach > 0) {
                attackers++
                weight += bishopAttack * reach
            }
        }

        (board.rooks and enemy).forEachSquare { square ->
            val reach = (square.rookAttacks(occupied) and zone).countOneBits()

            if (reach > 0) {
                attackers++
                weight += rookAttack * reach
            }
        }

        (board.queens and enemy).forEachSquare { square ->
            val reach = (square.queenAttacks(occupied) and zone).countOneBits()

            if (reach > 0) {
                attackers++
                weight += queenAttack * reach
            }
        }

        val exposed = (shelterPawns - (ownPawns and beside).countOneBits()).coerceAtLeast(0) * shelterPenalty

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
