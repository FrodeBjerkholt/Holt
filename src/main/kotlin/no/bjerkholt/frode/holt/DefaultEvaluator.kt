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
 * What one side's pawns came to, and which of them are passed.
 *
 * Kept and reused for the same reason as [Pressure]: an evaluator has one board and one thread, and a walk that
 * returns three things would otherwise have to make something to return them in. This one is filled rarely in any
 * case, since what it holds goes straight into the pawn table and is read back from there.
 */
private class Structure {

    var middlegame = 0
    var endgame = 0
    var passed = Bitboard()
    var files = 0

    fun clear() {
        middlegame = 0
        endgame = 0
        passed = Bitboard()
        files = 0
    }
}

/**
 * What one side's pieces are doing, gathered in a single walk of them.
 *
 * The two questions the pieces are asked have the same expensive half. How much room a piece has and how hard it bears
 * on the enemy king are both read off the squares that piece attacks, which for a slider means a magic lookup through
 * the whole board; only the mask laid over the answer differs. Asked one at a time, as they were, every piece on the
 * board had its attack squares worked out twice at every leaf.
 *
 * So they are asked together and the answers kept apart. [middlegame] and [endgame] are this side's mobility;
 * [attackers] and [weight] are what it is doing to the other side's king.
 *
 * Reused rather than made afresh: an evaluator belongs to one board and one search thread, so there is never a second
 * walk going on to confuse this one.
 */
private class Pressure {

    var middlegame = 0
    var endgame = 0
    var attackers = 0
    var weight = 0

    fun clear() {
        middlegame = 0
        endgame = 0
        attackers = 0
        weight = 0
    }
}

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
 * - **Pawn structure**, what the pawns are worth on their own account: passed, isolated, doubled, backward and
 *   connected. All of it depends on the pawns and nothing else, so it is worked out once a structure and kept in
 *   [PawnTable]. See [structure].
 * - **Rooks on open files**, since a rook does nothing until a file opens for it and the tables cannot know where the
 *   pawns are. Paid separately for a file with no pawn on it and one with only an enemy pawn. See [rookFiles].
 * - **The bishop pair**, one bishop on each colour of square, which no other two minor pieces are. See
 *   [hasBishopPair].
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

    private val passedMiddlegame = weights[Weights.PASSED_MIDDLEGAME]
    private val passedEndgame = weights[Weights.PASSED_ENDGAME]
    private val passedOwnKing = weights[Weights.PASSED_OWN_KING]
    private val passedEnemyKing = weights[Weights.PASSED_ENEMY_KING]

    private val isolatedMiddlegame = weights[Weights.ISOLATED_MIDDLEGAME]
    private val isolatedEndgame = weights[Weights.ISOLATED_ENDGAME]
    private val doubledMiddlegame = weights[Weights.DOUBLED_MIDDLEGAME]
    private val doubledEndgame = weights[Weights.DOUBLED_ENDGAME]
    private val backwardMiddlegame = weights[Weights.BACKWARD_MIDDLEGAME]
    private val backwardEndgame = weights[Weights.BACKWARD_ENDGAME]
    private val connectedMiddlegame = weights[Weights.CONNECTED_MIDDLEGAME]
    private val connectedEndgame = weights[Weights.CONNECTED_ENDGAME]

    private val rookOpenMiddlegame = weights[Weights.ROOK_OPEN_MIDDLEGAME]
    private val rookOpenEndgame = weights[Weights.ROOK_OPEN_ENDGAME]
    private val rookSemiOpenMiddlegame = weights[Weights.ROOK_SEMI_OPEN_MIDDLEGAME]
    private val rookSemiOpenEndgame = weights[Weights.ROOK_SEMI_OPEN_ENDGAME]

    private val bishopPairMiddlegame = weights[Weights.BISHOP_PAIR_MIDDLEGAME]
    private val bishopPairEndgame = weights[Weights.BISHOP_PAIR_ENDGAME]

    /** Whether anything the pawns have to say about themselves is worth anything. See [structure]. */
    private val passedPlayed =
        passedMiddlegame != 0 ||
            passedEndgame != 0 ||
            passedOwnKing != 0 ||
            passedEnemyKing != 0 ||
            isolatedMiddlegame != 0 ||
            isolatedEndgame != 0 ||
            doubledMiddlegame != 0 ||
            doubledEndgame != 0 ||
            backwardMiddlegame != 0 ||
            backwardEndgame != 0 ||
            connectedMiddlegame != 0 ||
            connectedEndgame != 0

    /** Whether the rooks care where the pawns are standing. See [rookFiles]. */
    private val rookFilesPlayed =
        rookOpenMiddlegame != 0 || rookOpenEndgame != 0 || rookSemiOpenMiddlegame != 0 || rookSemiOpenEndgame != 0

    /**
     * Whether the pawn table is worth filling at all.
     *
     * Two quite different terms read out of the same slot now, and either of them alone is reason enough to work it
     * out. What each does with what it finds is still asked separately, since a fit that silenced one of them should
     * not leave the other paying for it.
     */
    private val pawnsPlayed = passedPlayed || rookFilesPlayed

    private val bishopPairPlayed = bishopPairMiddlegame != 0 || bishopPairEndgame != 0

    private val whiteStructure = Structure()
    private val blackStructure = Structure()

    /** Where [walk] leaves what it found, one a side. See [Pressure] for why they are kept rather than returned. */
    private val ownPressure = Pressure()
    private val enemyPressure = Pressure()

    /**
     * What the pawns alone were last found to be worth, by pawn structure.
     *
     * One a colour of evaluator rather than one shared, which costs a little memory and saves having to think about
     * two threads writing a slot at once. See [PawnTable].
     */
    private val pawnTable = PawnTable()

    override fun evaluate(): Int {
        // Read rather than added up: the board carries the tables along as pieces move. See
        // [PieceSquares].
        val tables = position.pieceSquares

        var middlegame = squares * tables.middlegame
        var endgame = squares * tables.endgame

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

        // The squares each king stands among, wanted twice over: once as what the other side's
        // pieces are measured against, and once as where this side's own pawns ought still to be.
        val ownBeside = ownSide.kingSquare.let { it.kingMoves() or it.toBitboard() }
        val enemyBeside = enemySide.kingSquare.let { it.kingMoves() or it.toBitboard() }

        if (mobility || kingSafety) {
            // The rank in front of a king counts as its own. An attack arrives there first, and a
            // king whose next rank is covered is in trouble before anything reaches the squares it
            // stands among. Which way is forward is the side's own business, so it is asked.
            val ownZone = ownBeside or ownSide.pawnsForward(ownBeside)
            val enemyZone = enemyBeside or enemySide.pawnsForward(enemyBeside)

            // Each side walked once. What its pieces can reach answers both questions, so the
            // walk gathers this side's room to move and its pressure on the other side's king
            // together rather than working the same attack squares out twice.
            walk(ownSide, ownPressure, (ownSide.pieces or enemyPawnAttacks).inv(), enemyZone)
            walk(enemySide, enemyPressure, (enemySide.pieces or ownPawnAttacks).inv(), ownZone)
        }

        if (mobility) {
            middlegame += ownPressure.middlegame - enemyPressure.middlegame
            endgame += ownPressure.endgame - enemyPressure.endgame
        }

        if (kingSafety) {
            middlegame -= kingDanger(ownSide, ownBeside, enemyPressure)
            middlegame += kingDanger(enemySide, enemyBeside, ownPressure)
        }

        if (pawnsPlayed) {
            val slot = passed()

            if (passedPlayed) {
                // White's, like the tables, so it is turned the same way round.
                middlegame += squares * pawnTable.middlegameAt(slot)
                endgame += squares * pawnTable.endgameAt(slot)

                // And then the half that the pawns cannot answer on their own. Where the kings are
                // standing is no part of a pawn structure, so it is worked out here from the passed
                // pawns the structure gave back rather than remembered alongside them.
                endgame += squares * kingsAgainstPassed(pawnTable.whitePassedAt(slot), pawnTable.blackPassedAt(slot))
            }

            if (rookFilesPlayed) {
                // Already this side's, being a difference, so it is not turned like the tables are.
                val white = pawnTable.whiteFilesAt(slot)
                val black = pawnTable.blackFilesAt(slot)

                val mine = rookFiles(ownSide, white, black)
                val theirs = rookFiles(enemySide, white, black)

                middlegame += mine.middlegame - theirs.middlegame
                endgame += mine.endgame - theirs.endgame
            }
        }

        if (bishopPairPlayed) {
            val mine = if (hasBishopPair(ownSide)) 1 else 0
            val theirs = if (hasBishopPair(enemySide)) 1 else 0

            middlegame += (mine - theirs) * bishopPairMiddlegame
            endgame += (mine - theirs) * bishopPairEndgame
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
        val opening = tables.phase.coerceAtMost(PestoEvaluator.TOTAL_PHASE)

        return (middlegame * opening + endgame * (PestoEvaluator.TOTAL_PHASE - opening)) / PestoEvaluator.TOTAL_PHASE
    }

    /**
     * What this side's pieces can do, counted against what each usually can.
     *
     * Squares held by its own pieces are not moves, and squares an enemy pawn covers are not moves worth having, so
     * neither is counted. Sliders are looked at through the whole board, which means a rook behind its own rook is
     * paid for what it can reach today rather than for what it would reach if the one in front moved.
     */

    /**
     * The slot holding what this position's pawns are worth, worked out first if it is not there yet.
     *
     * A pawn is passed when no enemy pawn stands ahead of it on its own file or on either file beside it: nothing can
     * block it and nothing can step across to take it, so only a piece will stop it queening. What that is worth grows
     * as it advances, and grows faster once the endgame is reached and there is less about to do the stopping, which
     * is why it is carried as two weights rather than one.
     *
     * Everything worked out here is white's and depends on the pawns alone, which is what makes it worth remembering.
     */
    private fun passed(): Int {
        val key = position.pawnKey
        val slot = pawnTable.slotFor(key)

        if (pawnTable.holds(slot, key)) return slot

        val white = position.whiteSide.pawns
        val black = position.blackSide.pawns

        structure(whiteStructure, white = true, own = white, enemy = black)
        structure(blackStructure, white = false, own = black, enemy = white)

        pawnTable.store(
            slot,
            key,
            whiteStructure.middlegame - blackStructure.middlegame,
            whiteStructure.endgame - blackStructure.endgame,
            whiteStructure.passed,
            blackStructure.passed,
            whiteStructure.files,
            blackStructure.files,
        )

        return slot
    }

    /**
     * What one side's pawns are worth on their own account, and which of them are passed.
     *
     * Five things are asked of every pawn, and they are asked together because the answers share their reading of the
     * board and because all five are functions of the pawns and nothing else, which is what puts the lot of them
     * behind one lookup.
     * - **Passed**, with no enemy pawn ahead on its file or either file beside it. Nothing can block it and nothing
     *   can step across to take it, so only a piece will stop it queening.
     * - **Isolated**, with no pawn of its own on either neighbouring file. Nothing can ever defend it, so a piece
     *   must, and a piece tied to a pawn is a piece not doing anything else.
     * - **Doubled**, with another of its own ahead on the same file. Counted from the rear pawn only, so a pair is
     *   paid for once rather than twice. Two pawns on a file cover fewer squares between them than two on adjacent
     *   files, and neither can defend the other.
     * - **Backward**, unable to advance safely and with no pawn of its own able to come and help: the square in front
     *   is covered by an enemy pawn, and there is no friend beside it level with it or behind it. It is stuck on a
     *   square a piece can sit in front of for ever.
     * - **Connected**, defended by a pawn of its own or standing level with one. Two pawns abreast cover the squares
     *   ahead of each other, which is the whole of why a pawn chain is worth more than the pawns in it.
     */
    private fun structure(into: Structure, white: Boolean, own: Bitboard, enemy: Bitboard) {
        into.clear()

        into.files = PawnTable.filesOf(own)

        val ownAttacks = pawnAttacks(own, white)
        val enemyAttacks = pawnAttacks(enemy, !white)

        own.forEachSquare { square ->
            val advance = square.pawnAdvance(white)

            if ((enemy and square.passedMask(white)).isEmpty()) {
                into.passed = into.passed or square.toBitboard()
                into.middlegame += advance * passedMiddlegame
                into.endgame += advance * passedEndgame
            }

            val beside = own and square.adjacentFiles()

            if (beside.isEmpty()) {
                into.middlegame -= isolatedMiddlegame
                into.endgame -= isolatedEndgame
            }

            if ((own and square.aheadMask(white)).isNotEmpty()) {
                into.middlegame -= doubledMiddlegame
                into.endgame -= doubledEndgame
            }

            // Level with it counts as connected as much as defending it does: two abreast each
            // cover the square the other is walking towards.
            val abreast = beside and (square.toBitboard().left() or square.toBitboard().right())
            val connected = (ownAttacks contains square) || abreast.isNotEmpty()

            if (connected) {
                into.middlegame += advance * connectedMiddlegame
                into.endgame += advance * connectedEndgame
            } else if (
                (own and square.supportMask(white)).isEmpty() &&
                    (enemyAttacks and stopSquare(square, white)).isNotEmpty()
            ) {
                into.middlegame -= backwardMiddlegame
                into.endgame -= backwardEndgame
            }
        }
    }

    /**
     * What this side's rooks get for the files they stand on.
     *
     * A rook is a piece that does nothing until a file opens for it. Behind its own pawn it sees three squares and is
     * waiting; on a file with no pawn at all on it it sees the whole board and is the reason the position is winning.
     * The piece square tables cannot say this, because the square a rook wants depends entirely on where the pawns
     * are, and the pawns are not in the tables.
     *
     * Two cases, with weights of their own, because they are not the same thing:
     * - **Open**, with no pawn of either colour on the file. The rook bears on everything from where it stands, and a
     *   pair doubled on one is most of what an attack on a castled king is made of.
     * - **Semi-open**, with none of its own but one of the enemy's. Something still blocks it, but the pawn it is
     *   looking at cannot be defended by another pawn from in front and is a target worth aiming at.
     *
     * Which of the two is worth more is left to the fit, and it does not give the answer a textbook would in every
     * phase. See [Weights.DEFAULT].
     *
     * Counted a rook at a time rather than a file at a time, so that two rooks doubled on one file are paid twice. It
     * is worth more than one rook there, not the same.
     *
     * Which files hold pawns comes from the pawn table, since it is a fact about the pawns and nothing else. See
     * [PawnTable.filesOf].
     */
    private fun rookFiles(side: Side, whiteFiles: Int, blackFiles: Int): Phased {
        val own = if (side.color == Color.WHITE) whiteFiles else blackFiles
        val enemy = if (side.color == Color.WHITE) blackFiles else whiteFiles

        var open = 0
        var semiOpen = 0

        side.rooks.forEachSquare { square ->
            val file = 1 shl square.file.index

            if ((own and file) != 0) return@forEachSquare

            if ((enemy and file) == 0) open++ else semiOpen++
        }

        return Phased.of(
            open * rookOpenMiddlegame + semiOpen * rookSemiOpenMiddlegame,
            open * rookOpenEndgame + semiOpen * rookSemiOpenEndgame,
        )
    }

    /**
     * Whether this side has the two bishops, meaning one on each colour of square.
     *
     * Two bishops cover both colours between them, which no other pair of minor pieces does, and the advantage grows
     * as the board empties and there is less to block the diagonals. It is the oldest imbalance in the game and the
     * evaluation had nothing to say about it: three minor pieces score the same whichever three they are.
     *
     * Asked by colour of square rather than by counting to two, so that two bishops off the same promotion are not
     * mistaken for a pair. They cover one colour between them and are worth no more than one bishop and a spare.
     */
    private fun hasBishopPair(side: Side): Boolean {
        val bishops = side.bishops

        return (bishops and Bitboard.lightSquares).isNotEmpty() && (bishops and Bitboard.darkSquares).isNotEmpty()
    }
    /** The square this pawn would step to, as a board of one square, or an empty one from the last rank. */
    private fun stopSquare(square: Square, white: Boolean): Bitboard {
        val board = square.toBitboard()

        return if (white) board.up() else board.down()
    }

    /** Every square this side's pawns cover, by shifting them rather than by walking them one at a time. */
    private fun pawnAttacks(pawns: Bitboard, white: Boolean): Bitboard {
        val left = pawns and notLeftFile
        val right = pawns and notRightFile

        return if (white) left.leftUp() or right.rightUp() else left.leftDown() or right.rightDown()
    }

    /**
     * What the kings are worth against the passed pawns, from white's point of view.
     *
     * A passed pawn is a race and the kings are what decides it. Its own king beside it sees it home; the other king
     * in front of it stops it. Distance is measured to the pawn rather than to the square it is going to, which is the
     * same thing within a move and does not need a second table.
     *
     * An endgame term only. The kings are elsewhere while the pieces are on, and [kingDanger] has already said what
     * their whereabouts are worth then.
     */
    private fun kingsAgainstPassed(whitePassed: Bitboard, blackPassed: Bitboard): Int {
        if (whitePassed.isEmpty() && blackPassed.isEmpty()) return 0

        val whiteKing = position.whiteKingSquare
        val blackKing = position.blackKingSquare

        var score = 0

        whitePassed.forEachSquare { square ->
            score += blackKing.distanceTo(square) * passedEnemyKing - whiteKing.distanceTo(square) * passedOwnKing
        }

        blackPassed.forEachSquare { square ->
            score -= whiteKing.distanceTo(square) * passedEnemyKing - blackKing.distanceTo(square) * passedOwnKing
        }

        return score
    }

    private fun walk(side: Side, into: Pressure, area: Bitboard, zone: Bitboard) {
        val occupied = position.occupied

        into.clear()

        side.knights.forEachSquare { square ->
            into.count(square.knightMoves(), area, zone, knightMoves, knightMiddlegame, knightEndgame, knightAttack)
        }

        side.bishops.forEachSquare { square ->
            val attacks = square.bishopAttacks(occupied)

            into.count(attacks, area, zone, bishopMoves, bishopMiddlegame, bishopEndgame, bishopAttack)
        }

        side.rooks.forEachSquare { square ->
            val attacks = square.rookAttacks(occupied)

            into.count(attacks, area, zone, rookMoves, rookMiddlegame, rookEndgame, rookAttack)
        }

        side.queens.forEachSquare { square ->
            val attacks = square.queenAttacks(occupied)

            into.count(attacks, area, zone, queenMoves, queenMiddlegame, queenEndgame, queenAttack)
        }
    }

    /**
     * One piece's [attacks], counted towards both of the things a walk is gathering.
     *
     * The squares are worked out once by the caller and read twice here, which is the whole point of the arrangement:
     * how much room the piece has is what falls inside [area], and how hard it leans on the enemy king is what falls
     * inside [zone].
     */
    private fun Pressure.count(
        attacks: Bitboard,
        area: Bitboard,
        zone: Bitboard,
        usual: Int,
        middlegameWeight: Int,
        endgameWeight: Int,
        attackWeight: Int,
    ) {
        val moves = (attacks and area).countOneBits() - usual

        middlegame += moves * middlegameWeight
        endgame += moves * endgameWeight

        val reach = (attacks and zone).countOneBits()

        if (reach > 0) {
            attackers++
            weight += attackWeight * reach
        }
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
    private fun kingDanger(side: Side, beside: Bitboard, against: Pressure): Int {
        val attackers = against.attackers
        val weight = against.weight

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
