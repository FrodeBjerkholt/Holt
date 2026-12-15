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
@file:Suppress("NOTHING_TO_INLINE", "OVERRIDE_BY_INLINE")

package no.bjerkholt.frode.holt.core

interface GameState {

    val finished: Boolean

    val result: GameResult?

    val endReason: GameEndReason?
}

data class DefaultGameState(
    override val finished: Boolean = false,
    override val result: GameResult? = null,
    override val endReason: GameEndReason? = null,
) : GameState {
    /** This state as a search reads it: the side to move is the one a checkmate has beaten. */
    val ending: Ending =
        when {
            !finished -> Ending.ONGOING
            result == GameResult.DRAW -> Ending.DRAWN
            else -> Ending.MATED
        }

    companion object {
        val ONGOING = DefaultGameState()
        val WHITE_WIN = DefaultGameState(true, GameResult.WHITE_WON, GameEndReason.CHECKMATE)
        val BLACK_WIN = DefaultGameState(true, GameResult.BLACK_WON, GameEndReason.CHECKMATE)
        val STALEMATE = DefaultGameState(true, GameResult.DRAW, GameEndReason.STALEMATE)
        val MOVE_CLOCK_RULE = DefaultGameState(true, GameResult.DRAW, GameEndReason.MOVE_CLOCK_RULE)
        val REPETITION = DefaultGameState(true, GameResult.DRAW, GameEndReason.REPETITION)
        val INSUFFICIENT_MATERIAL = DefaultGameState(true, GameResult.DRAW, GameEndReason.INSUFFICIENT_MATERIAL)
    }
}

enum class GameResult {
    DRAW,
    WHITE_WON,
    BLACK_WON
}

enum class GameEndReason {
    CHECKMATE,
    RESIGNATION,
    TIMEOUT,
    STALEMATE,
    INSUFFICIENT_MATERIAL,
    MOVE_CLOCK_RULE,
    REPETITION,
    AGREEMENT
}

interface Chess : Position {

    val gameState: GameState

    val zobristKey: Polyglot

    /**
     * Whether a search that has come [ply] plies from its root may call this position a draw by repetition.
     *
     * The rules want a position three times, and [gameState] answers by the rules. A search need not wait that long. A
     * line that comes back to a position it has itself passed through has gained nothing by the detour, and a side
     * that could repeat once can repeat again, so one earlier occurrence below the root is enough. A position from the
     * game as it was played before the root, or the root itself, is another matter: the players went on from it once
     * already, and there it still takes two. Stockfish draws the line in the same place. Asked at [Ply.ROOT], then,
     * this is the rules' own threefold repetition.
     *
     * Nothing behind the last pass is looked at, unless [throughNull] says to. A pass is no move of chess, so a board
     * that comes back by way of one has not been repeated by any game: it is the null move search asking what would
     * happen if a side did nothing, and a draw found that way would answer it with a score that no line of play can
     * reach. Stockfish stops at the pass as well.
     */
    fun repeats(ply: Ply, throughNull: Boolean = false): Boolean

    /**
     * Whether the side to move has a move that brings back a position of the line, by the same measure [repeats] calls
     * a repetition from [ply]: one that came after the root once, one at the root or before it twice.
     *
     * The search can then count on a draw before it has looked at a move, or a side that is losing, with a draw in
     * reach, would be scored as losing until the move that repeats came up in its list. A move can be taken back only
     * where nothing has been taken and no pawn moved since, so only the positions since then are asked about, two
     * plies apart, as [repeats] asks; and of those only where every move the other side has made since cancels out,
     * which the keys tell without a board. What is left between the two keys is then one move of the side to move,
     * which a table of every move a piece can take back holds by its key, and it has to have its path clear. Marcel
     * van Kervinck's method, as Stockfish's `upcoming_repetition` has it. See [Cuckoo].
     */
    fun upcomingRepetition(ply: Ply, throughNull: Boolean = false): Boolean

    /**
     * What the game has come to at a node [ply] below the root, for a search that wants only to know whether to go on:
     * [Ending.ONGOING], [Ending.MATED] for the side to move, or [Ending.DRAWN] by stalemate, the fifty move rule,
     * repetition or bare kings.
     *
     * It is [gameState]'s question without the reason, which a search does not need. With [twofold] a repetition is
     * judged as [repeats] judges it from [ply], which already calls a line that comes back to a position below the
     * root a draw; a threefold repetition is a twofold one seen from further on. Without it the rules' own test is
     * made. Either looks no further back than the last pass unless [throughNull] says to, as [repeats] tells.
     */
    fun ending(ply: Ply, twofold: Boolean, throughNull: Boolean = false): Ending

    /**
     * Whether any position the game has been in since the last capture or pawn move has come up twice, the one on the
     * board or one behind it.
     *
     * A game that has gone round once can be taken round again, and the second time is the draw. What asks is the
     * choosing of a root move by the endgame tables: they know how far each move is from the next capture or pawn move
     * and nothing of what the game has been through, so a win they call sure is sure only while no position has been
     * met twice. See [no.bjerkholt.frode.holt.syzygy.SyzygyProbe.rankRootMoves]. Stockfish asks the same of its
     * position, as `has_repeated`.
     */
    fun hasRepeated(): Boolean
}

open class DefaultChess() : DefaultPosition(), Chess {

    /**
     * A game set up at [fen], as though [load] had been called on a new one, which is how nearly every test and tool
     * that wants a position begins.
     */
    constructor(fen: FEN) : this() {
        load(fen)
    }

    private var _gameState: GameState? = null

    private var polyglot = Polyglot()

    override val zobristKey: Polyglot
        get() = polyglot

    // The key of every position the game has been through, by ply, which is also what a move
    // taken back puts the key back from: a position changed by hand goes through afterSetup.
    private var keyHistory = LongArray(PLIES_HELD)

    /** The ply the last pass led to, or nought where the game holds none. See [repeats]. */
    private var lastNull = 0

    /** For each ply a pass led to, the ply the pass before it led to, which taking it back makes the last again. */
    private var nullsBefore = IntArray(PLIES_HELD)

    override fun grow(plies: Int) {
        super.grow(plies)
        keyHistory = keyHistory.copyOf(plies)
        nullsBefore = nullsBefore.copyOf(plies)
    }

    /**
     * Neither side has enough material to force mate.
     *
     * With no pawns, rooks or queens left that means a lone minor piece, or bishops that all stand on squares of one
     * colour and so can never cover the squares needed to mate.
     */
    private fun isInsufficientMaterial(): Boolean {
        if (pawns.isNotEmpty() || rooks.isNotEmpty() || queens.isNotEmpty()) {
            return false
        }

        val bishops = bishops

        if (knights.countOneBits() + bishops.countOneBits() <= 1) {
            return true
        }

        return knights.isEmpty() &&
            ((bishops and Bitboard.lightSquares).isEmpty() || (bishops and Bitboard.darkSquares).isEmpty())
    }

    override fun ending(ply: Ply, twofold: Boolean, throughNull: Boolean): Ending =
        state(if (twofold) ply else Ply.ROOT, throughNull).ending

    /**
     * What the game has come to, with a repetition judged as [repeats] judges it from [ply], which at [Ply.ROOT] is
     * the rules' own threefold one: the one list of the ways a game ends, for [gameState] and [ending] both.
     */
    private fun state(ply: Ply, throughNull: Boolean): DefaultGameState {
        // Asked rather than counted. Whether the game is over turns on there being no move at all,
        // which is a cheaper question than what the moves are. See DefaultPosition.hasLegalMove.
        if (!hasLegalMove()) {
            if (checkers.isEmpty()) return DefaultGameState.STALEMATE

            return if (isWhiteToMove()) DefaultGameState.BLACK_WIN else DefaultGameState.WHITE_WIN
        }
        if (halfMoveClock >= FIFTY_MOVE_PLIES) return DefaultGameState.MOVE_CLOCK_RULE
        if (repeats(ply, throughNull)) return DefaultGameState.REPETITION
        if (isInsufficientMaterial()) return DefaultGameState.INSUFFICIENT_MATERIAL

        return DefaultGameState.ONGOING
    }

    override fun repeats(ply: Ply, throughNull: Boolean): Boolean {
        val key = polyglot.key
        val root = pliesPlayed - ply.index
        val oldest = oldestRepeatable(throughNull)
        var seenBefore = 0
        var at = pliesPlayed - REPETITION_DISTANCE

        // Only every second ply, since a repetition needs the same side to move, and none before
        // the last capture or pawn move: a search asks this at every node, a hundred moves into a
        // game as well as ten.
        while (at >= oldest) {
            if (keyHistory[at] == key && (at > root || ++seenBefore >= 2)) return true

            at -= 2
        }

        return false
    }

    override fun upcomingRepetition(ply: Ply, throughNull: Boolean): Boolean {
        val oldest = oldestRepeatable(throughNull)
        val reach = pliesPlayed - oldest
        if (reach < 3) return false

        val key = polyglot.key

        // The other side's moves since each earlier position, as the keys of the boards before and
        // after each of them, the side to move left out. Nought where they have come to nothing.
        var theirs = key xor keyHistory[pliesPlayed - 1] xor Polyglot.RANDOM_WHITE_TO_MOVE
        var back = 3

        while (back <= reach) {
            theirs =
                theirs xor
                    keyHistory[pliesPlayed - back + 1] xor
                    keyHistory[pliesPlayed - back] xor
                    Polyglot.RANDOM_WHITE_TO_MOVE

            if (theirs == 0L) {
                val earlier = pliesPlayed - back
                val slot = Cuckoo.slotOf(key xor keyHistory[earlier])

                if (slot >= 0 && (Cuckoo.passed(slot) and occupied).isEmpty()) {
                    if (ply.index > back) return true

                    // At the root or before it the position has to have been there twice, and the
                    // move has to be the side to move's: the table holds a move and its way back as
                    // one, and either of the two squares may be the piece's.
                    if (ownPieceOn(Cuckoo.from(slot), Cuckoo.to(slot)) && occurredBefore(earlier, oldest)) return true
                }
            }

            back += 2
        }

        return false
    }

    private fun ownPieceOn(one: Square, other: Square): Boolean {
        val piece = getPiece(if (occupied contains one) one else other)

        return piece != Piece.NONE && piece.color == colorToMove
    }

    /** Whether the position the game stood in at [at] had come up before, no further back than [oldest]. */
    private fun occurredBefore(at: Int, oldest: Int): Boolean {
        val key = keyHistory[at]
        var earlier = at - REPETITION_DISTANCE

        while (earlier >= oldest) {
            if (keyHistory[earlier] == key) return true

            earlier -= 2
        }

        return false
    }

    override fun hasRepeated(): Boolean {
        val oldest = oldestRepeatable(throughNull = false)

        // Every position since the last capture or pawn move against those before it, two plies
        // apart: a hundred plies at the most, and asked once a search.
        for (later in pliesPlayed downTo oldest + REPETITION_DISTANCE) {
            val key = keyHistory[later]
            var earlier = later - REPETITION_DISTANCE

            while (earlier >= oldest) {
                if (keyHistory[earlier] == key) return true

                earlier -= 2
            }
        }

        return false
    }

    /**
     * The earliest ply whose position the current one could still be a repetition of: the one the last capture or pawn
     * move led to, or the first there is a record of where the game was taken up with its clock already running.
     */
    private fun oldestReversible(): Int = (pliesPlayed - halfMoveClock).coerceAtLeast(0)

    /** The same, and no further back than the last pass unless [throughNull] says to. See [repeats]. */
    private fun oldestRepeatable(throughNull: Boolean): Int =
        if (throughNull) oldestReversible() else maxOf(oldestReversible(), lastNull)

    override fun afterSetup() {
        super.afterSetup()
        keyHistory[pliesPlayed] = polyglot.key
        lastNull = 0

        // Whatever was worked out about the game the board held before says nothing about this one.
        this._gameState = null
    }

    override fun make(move: Move) {
        super.make(move)
        keyHistory[pliesPlayed] = polyglot.key
        this._gameState = null
    }

    override fun unmake() {
        super.unmake()
        polyglot = Polyglot(keyHistory[pliesPlayed])
        this._gameState = null
    }

    override fun makeNull() {
        super.makeNull()
        keyHistory[pliesPlayed] = polyglot.key
        nullsBefore[pliesPlayed] = lastNull
        lastNull = pliesPlayed
        this._gameState = null
    }

    override fun unmakeNull() {
        lastNull = nullsBefore[pliesPlayed]
        super.unmakeNull()
        polyglot = Polyglot(keyHistory[pliesPlayed])
        this._gameState = null
    }

    override fun placePiece(piece: Piece, square: Square) {
        super.placePiece(piece, square)
        polyglot = polyglot.togglePiece(square, piece)
    }

    override fun removePiece(piece: Piece, square: Square) {
        super.removePiece(piece, square)
        polyglot = polyglot.togglePiece(square, piece)
    }

    override fun onColorToMoveChanged(old: Color, new: Color) {
        polyglot = polyglot.toggleColor()
    }

    override fun onCastlingAbilitiesChanged(old: CastlingAbilities, new: CastlingAbilities) {
        polyglot = polyglot.toggleCastlingAbilities(CastlingAbilities.difference(new, old))
    }

    override fun onEnPassantSquareChanged(old: Square, new: Square) {
        if (old != Square.NONE) {
            polyglot = polyglot.toggleEnPassant(old)
        }
        if (new != Square.NONE) {
            polyglot = polyglot.toggleEnPassant(new)
        }
    }

    override val gameState: GameState
        get() = _gameState ?: state(Ply.ROOT, throughNull = false).also { _gameState = it }
}

/** The fewest plies a position can come back in: each side has to move a piece away and then back again. */
private const val REPETITION_DISTANCE = 4

/**
 * The plies of the fifty move rule: a game is drawn once this many have passed without a capture or a pawn move, and
 * the tablebases count the results the rule takes away past it.
 */
const val FIFTY_MOVE_PLIES = 100

/**
 * What [Chess.ending] answers: the game goes on, the side to move is mated, or the game is drawn.
 *
 * A type of its own rather than three numbers, so that it cannot be taken for a score, a count or a ply, and so that a
 * search asking whether to go on reads the answer by name. It is a number all the same once compiled.
 */
@JvmInline
value class Ending(val id: Int) {
    companion object {
        val ONGOING = Ending(0)

        val MATED = Ending(1)

        val DRAWN = Ending(2)
    }
}

/**
 * Another board holding the same game, for a thread of its own to search from.
 *
 * A board cannot simply be handed to a second thread, since searching one is a matter of playing moves on it and
 * taking them back again, and two threads doing that to the same board would be playing each other's moves. Nor is the
 * current position on its own enough: a game is its whole line of play, and a board given only the position it has
 * reached would not see a draw by repetition that the game it came from is already halfway into.
 *
 * So the game is written down and played again. The original is wound back to where it started, which is the only
 * point at which it can be written as a position, and then played forward to exactly where it was; it is left as it
 * was found, and nothing may be searching it while this runs.
 */
fun DefaultChess.replica(): DefaultChess = DefaultChess().also { it.follow(this) }

/**
 * Makes this board hold the game [other] holds, whatever it held before, the way [replica] makes a new board do: from
 * the position the game began at, move by move. [other] is left as it was found, and nothing may be searching either
 * board while this runs.
 */
fun DefaultChess.follow(other: DefaultChess) {
    val played = (0 ..< other.pliesPlayed).map { other.history[it].move }

    // A pass the game holds is written down as no move, and is taken back and made again as a
    // pass: as a move, no move reads as a1 to a1, and would move whatever stands there onto itself.
    played.asReversed().forEach { if (it == Move.NONE) other.unmakeNull() else other.unmake() }
    val opening = other.toFEN()
    played.forEach { if (it == Move.NONE) other.makeNull() else other.make(it) }

    load(opening)
    played.forEach { if (it == Move.NONE) makeNull() else make(it) }
}
