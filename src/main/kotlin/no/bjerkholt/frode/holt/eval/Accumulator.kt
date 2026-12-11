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

import jdk.incubator.vector.ShortVector
import jdk.incubator.vector.VectorSpecies
import no.bjerkholt.frode.holt.core.Bitboard
import no.bjerkholt.frode.holt.core.Board
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.core.Square

/**
 * The running sums of a [Network] for one board, as each side sees it, kept up to date as pieces come and go.
 *
 * A board that has one tells it of every piece placed and removed, which is every move made and taken back, and of
 * every position set up. Taking a piece away is adding it exactly reversed, in whole numbers, so a move taken back
 * leaves the sums as they were and nothing has to be remembered from before it.
 *
 * With [stacked] the sums are kept once for every ply instead, and a move is not added in when it is made. The board
 * says when a move begins, [push], and the pieces it moves are written down beside a new ply; only when an evaluation
 * asks for the sums are they worked out, from the nearest ply below whose sums are known, each ply's from the one
 * before it in a single pass that reads the old sums and the rows that change and writes the new sums once. A move
 * taken back is then [pop], which costs nothing, and a move that is never evaluated below, as most moves a search
 * makes are not, costs no more than the writing down. Stockfish keeps its sums the same way; the nnue-pytorch
 * documentation of its network explains why. The sums come out the same to the last bit either way.
 *
 * A king that crosses into another bucket is the exception: its side's sum has to be built again for the new set of
 * switches. Without the stack it is built again when the move is taken back too; with it the ply below still holds the
 * sum it had, and taking the move back costs nothing. With [refreshCache] it is not built from nothing. Each point of
 * view keeps, for every set of switches it has used, the sum it last had there and the pieces it had it for, and a
 * rebuild starts from that and adds and takes away only the pieces that have come and gone since, a handful as a rule
 * where the board has thirty two. The sums come out the same to the last bit, since they are added up in whole numbers
 * that wrap the same way in any order. Stockfish keeps the same cache, which its authors call Finny tables.
 *
 * A network that keeps the stages of the game apart (see [Shape.phase]) has a third such case: a capture that takes
 * the board from one stage into the next has both sums built again, in the new stage's sets of switches, from the
 * cache, which keeps a sum for every stage as it does for every king bucket.
 */
class Accumulator(val network: Network, val refreshCache: Boolean = true, val stacked: Boolean = true) {

    // The sums by ply, white's and black's. Without the stack only the first is used.
    private var whites = Array(if (stacked) PLIES_HELD else 1) { ShortArray(network.shape.hidden) }
    private var blacks = Array(if (stacked) PLIES_HELD else 1) { ShortArray(network.shape.hidden) }

    // The ply the board is at, counted from the last position set up. Without the stack, always
    // the first.
    private var top = 0

    // For each ply and point of view, white first: what it is using of the network, as a packed
    // ViewKey, and whether its sum is known, waits on the moves written down, or is to be built
    // again from the board.
    private var keys = IntArray(if (stacked) PLIES_HELD * 2 else 0)
    private var states = ByteArray(if (stacked) PLIES_HELD * 2 else 0)

    // The pieces that came and went at each ply, packed by pack(), and how many.
    private var changes = IntArray(if (stacked) PLIES_HELD * MOST_CHANGES else 0)
    private var counts = IntArray(if (stacked) PLIES_HELD else 0)

    // Whether the network keeps the stages of the game apart, see Shape.phase, which is the only
    // time the pieces on the board have to be counted.
    private val phased = network.shape.phases > 1

    // How many pieces are on the board at each ply, kept only where the stages are kept apart. A
    // move's pieces come and go one at a time, so the count is only whole once the move is: a
    // ply's stage is settled when the next move begins and when its sums are asked for, see
    // settlePhase. Without the stack, the count as the board stands and the stage the sums are in.
    private var pieceCounts = IntArray(if (stacked && phased) PLIES_HELD else 0)
    private var pieceCount = 0
    private var phase = 0

    // Where the rows that a ply adds and takes away begin, gathered before they are summed.
    private val addedRows = IntArray(MOST_CHANGES)
    private val removedRows = IntArray(MOST_CHANGES)

    /** White's sums, as the board stands. Read after [freshen]. */
    val white: ShortArray
        get() = whites[top]

    /** Black's sums, as the board stands. Read after [freshen]. */
    val black: ShortArray
        get() = blacks[top]

    // The refresh cache: by point of view, white first, and by key (see Shape.key), the sum last
    // built for that set of switches, and the pieces it was built for as a bitboard for each
    // piece. Null until a key is first used.
    private val keyCount = network.shape.switchSets * 2
    private val cachedSums = Array(2) { arrayOfNulls<ShortArray>(keyCount) }
    private val cachedPieces = Array(2) { arrayOfNulls<LongArray>(keyCount) }

    // Without the stack: what each point of view is using of the network, see Shape.key, or
    // ViewKey.STALE where its king has moved somewhere that wants another set of switches and the
    // sum is to be built again.
    private var whiteKey = ViewKey.PLAIN
    private var blackKey = ViewKey.PLAIN

    /** Whether either point of view's sum is waiting to be worked out or built again. See [freshen]. */
    val stale: Boolean
        get() =
            if (stacked) states[top * 2] != KNOWN || states[top * 2 + 1] != KNOWN
            else whiteKey.isStale || blackKey.isStale || (phased && network.shape.phase(pieceCount) != phase)

    fun add(piece: Piece, square: Square) = update(piece, square, adding = true)

    fun remove(piece: Piece, square: Square) = update(piece, square, adding = false)

    /**
     * Says that a move is about to be made: the pieces it moves are written down for a new ply, whose sums are those
     * of the ply below with them added and taken away. Without the stack there is nothing to do.
     */
    fun push() {
        if (!stacked) return

        if (top + 1 == counts.size) grow(counts.size * 2)
        if (phased) settlePhase()

        val below = top * 2
        top++
        val here = top * 2

        keys[here] = keys[below]
        keys[here + 1] = keys[below + 1]
        states[here] = WAITING
        states[here + 1] = WAITING
        counts[top] = 0
        if (phased) pieceCounts[top] = pieceCounts[top - 1]
    }

    /**
     * Puts the ply the board is at into the stage of the game its count of pieces says, now that the move that made it
     * is whole: where the stage has changed, a capture having crossed from one into the next, both points of view take
     * that stage's sets of switches and their sums are to be built again. A count that is wrong, which a ply whose
     * sums were already to be built again may have, is put right from the board when they are, and every ply above it
     * is built from the board too until then.
     *
     * Not done as the pieces come and go, since a move takes its pieces up before it puts them down, and a count taken
     * between the two may be in another stage than the move ends in.
     */
    private fun settlePhase() {
        val here = top * 2
        val shape = network.shape
        val phase = shape.phase(pieceCounts[top])

        for (side in 0..1) {
            val key = ViewKey(keys[here + side])

            if (shape.phaseOf(key) != phase) {
                keys[here + side] = shape.inPhase(key, phase).packed
                states[here + side] = REBUILD
            }
        }
    }

    /**
     * Says that the move last made has been taken back, which with the stack is going back to the ply below, whose
     * sums are as they were. The board does not tell of the pieces it puts back. A move made before the sums were set
     * up has no ply below to go back to, so the sums are built again from the board when they are next wanted. Without
     * the stack there is nothing to do, as for [push]: the one ply there is holds no state to set.
     */
    fun pop() {
        if (!stacked) return

        if (top > 0) {
            top--
        } else {
            states[0] = REBUILD
            states[1] = REBUILD
        }
    }

    /** Gives every array held by ply room for [plies], keeping what they hold. */
    private fun grow(plies: Int) {
        val hidden = network.shape.hidden

        whites = Array(plies) { if (it < whites.size) whites[it] else ShortArray(hidden) }
        blacks = Array(plies) { if (it < blacks.size) blacks[it] else ShortArray(hidden) }
        keys = keys.copyOf(plies * 2)
        states = states.copyOf(plies * 2)
        changes = changes.copyOf(plies * MOST_CHANGES)
        counts = counts.copyOf(plies)
        if (phased) pieceCounts = pieceCounts.copyOf(plies)
    }

    /**
     * Tells both points of view of a piece coming or going. A point of view whose own king has just been put down
     * somewhere that wants another set of switches, or the board in a mirror, is not told: its whole sum is marked to
     * be built again from the board when it is next wanted, which also means a move taken back costs nothing to undo.
     * The other point of view treats the king like any other piece.
     */
    private fun update(piece: Piece, square: Square, adding: Boolean) {
        if (stacked) {
            writeDown(piece, square, adding)
            return
        }

        val weights = network.featureWeights
        val hidden = network.shape.hidden

        // The sums are kept in the stage they were built in until they are asked for; a stage
        // that has changed by then has both built again, see stale and freshen.
        if (phased) pieceCount += if (adding) 1 else -1

        if (adding && piece.type == PieceType.KING && network.shape.mirrors) {
            val key = network.shape.key(piece.isWhite, square, phase)

            if (piece.isWhite && key != whiteKey) whiteKey = ViewKey.STALE
            if (!piece.isWhite && key != blackKey) blackKey = ViewKey.STALE
        }

        if (!whiteKey.isStale) {
            val row = Network.feature(true, whiteKey, piece, square) * hidden
            if (adding) addRow(white, weights, row, hidden) else subtractRow(white, weights, row, hidden)
        }

        if (!blackKey.isStale) {
            val row = Network.feature(false, blackKey, piece, square) * hidden
            if (adding) addRow(black, weights, row, hidden) else subtractRow(black, weights, row, hidden)
        }
    }

    /**
     * Writes a piece coming or going down beside the ply the board is at, for [freshen] to sum. A king put down where
     * its side wants another set of switches marks that side to be built again, as [update] does without the stack.
     *
     * A move moves four pieces at most, castling, so more than that at one ply, or any piece at a ply whose sums are
     * already known, is a position being set up piece by piece, and its sums are built again from the board.
     */
    private fun writeDown(piece: Piece, square: Square, adding: Boolean) {
        val here = top * 2

        if (phased) pieceCounts[top] += if (adding) 1 else -1

        if (adding && piece.type == PieceType.KING && network.shape.mirrors) {
            val side = if (piece.isWhite) 0 else 1
            val key =
                network.shape.key(
                    piece.isWhite,
                    square,
                    if (phased) network.shape.phaseOf(ViewKey(keys[here + side])) else 0,
                )

            if (key.packed != keys[here + side]) {
                keys[here + side] = key.packed
                states[here + side] = REBUILD
            }
        }

        if (states[here] == KNOWN) states[here] = REBUILD
        if (states[here + 1] == KNOWN) states[here + 1] = REBUILD

        val count = counts[top]

        if (count == MOST_CHANGES) {
            states[here] = REBUILD
            states[here + 1] = REBUILD
        } else {
            changes[top * MOST_CHANGES + count] = pack(piece, square, adding)
            counts[top] = count + 1
        }
    }

    private companion object {
        /**
         * How many of the rows' numbers one vector instruction handles, which is as many as the processor this is
         * running on will take: sixteen where vectors are 256 bits wide, so a 64-wide row is four instructions rather
         * than sixty four turns of a loop.
         */
        val LANES: VectorSpecies<Short> = ShortVector.SPECIES_PREFERRED

        /** Kinds of piece of both colours, as [Piece] numbers them. */
        const val PIECES = 12

        /** Plies held on the stack to begin with; more are made when a game and its search go further. */
        const val PLIES_HELD = 128

        /** The most pieces one move moves: castling takes up a king and a rook and puts them down again. */
        const val MOST_CHANGES = 4

        /** A point of view's sum at a ply is known. */
        const val KNOWN: Byte = 0

        /** A point of view's sum at a ply is the sum at the ply below with the pieces written down there. */
        const val WAITING: Byte = 1

        /** A point of view's sum at a ply is to be built again from the board. */
        const val REBUILD: Byte = 2

        /** The bit of a packed change that says the piece came rather than went. */
        const val ADDING = 1 shl 10

        /** A piece, its square and whether it came or went, in one number: the piece, the square above it, the bit. */
        fun pack(piece: Piece, square: Square, adding: Boolean): Int =
            piece.index or (square.index shl 4) or (if (adding) ADDING else 0)

        /**
         * Adds the row beginning at [row] of [weights] into [sums], a vector at a time.
         *
         * A width that is not a whole number of vectors leaves a few at the end for the loop below, which is the same
         * arithmetic one at a time. Both wrap at sixteen bits the same way, so this answers exactly what the plain
         * loop answered and the search it feeds does not change.
         */
        fun addRow(sums: ShortArray, weights: ShortArray, row: Int, hidden: Int) {
            val bound = LANES.loopBound(hidden)
            var i = 0

            while (i < bound) {
                ShortVector.fromArray(LANES, sums, i)
                    .add(ShortVector.fromArray(LANES, weights, row + i))
                    .intoArray(sums, i)
                i += LANES.length()
            }

            while (i < hidden) {
                sums[i] = (sums[i] + weights[row + i]).toShort()
                i++
            }
        }

        /** Takes the row beginning at [row] of [weights] back out of [sums]. See [addRow]. */
        fun subtractRow(sums: ShortArray, weights: ShortArray, row: Int, hidden: Int) {
            val bound = LANES.loopBound(hidden)
            var i = 0

            while (i < bound) {
                ShortVector.fromArray(LANES, sums, i)
                    .sub(ShortVector.fromArray(LANES, weights, row + i))
                    .intoArray(sums, i)
                i += LANES.length()
            }

            while (i < hidden) {
                sums[i] = (sums[i] - weights[row + i]).toShort()
                i++
            }
        }

        /**
         * Writes into [sums] the sums [from] with the row at [added] added and the row at [removed] taken away, in one
         * pass: a quiet move. Each vector of sums is read once and written once, where adding and taking away row by
         * row reads and writes it once for each row. See [addRow].
         */
        fun addOneRemoveOne(
            sums: ShortArray,
            from: ShortArray,
            weights: ShortArray,
            added: Int,
            removed: Int,
            hidden: Int,
        ) {
            val bound = LANES.loopBound(hidden)
            var i = 0

            while (i < bound) {
                ShortVector.fromArray(LANES, from, i)
                    .add(ShortVector.fromArray(LANES, weights, added + i))
                    .sub(ShortVector.fromArray(LANES, weights, removed + i))
                    .intoArray(sums, i)
                i += LANES.length()
            }

            while (i < hidden) {
                sums[i] = (from[i] + weights[added + i] - weights[removed + i]).toShort()
                i++
            }
        }

        /** As [addOneRemoveOne], with a second row taken away: a capture, or a pawn taken en passant. */
        fun addOneRemoveTwo(
            sums: ShortArray,
            from: ShortArray,
            weights: ShortArray,
            added: Int,
            removed: Int,
            removedToo: Int,
            hidden: Int,
        ) {
            val bound = LANES.loopBound(hidden)
            var i = 0

            while (i < bound) {
                ShortVector.fromArray(LANES, from, i)
                    .add(ShortVector.fromArray(LANES, weights, added + i))
                    .sub(ShortVector.fromArray(LANES, weights, removed + i))
                    .sub(ShortVector.fromArray(LANES, weights, removedToo + i))
                    .intoArray(sums, i)
                i += LANES.length()
            }

            while (i < hidden) {
                sums[i] = (from[i] + weights[added + i] - weights[removed + i] - weights[removedToo + i]).toShort()
                i++
            }
        }

        /** As [addOneRemoveTwo], with a second row added: castling. */
        fun addTwoRemoveTwo(
            sums: ShortArray,
            from: ShortArray,
            weights: ShortArray,
            added: Int,
            addedToo: Int,
            removed: Int,
            removedToo: Int,
            hidden: Int,
        ) {
            val bound = LANES.loopBound(hidden)
            var i = 0

            while (i < bound) {
                ShortVector.fromArray(LANES, from, i)
                    .add(ShortVector.fromArray(LANES, weights, added + i))
                    .add(ShortVector.fromArray(LANES, weights, addedToo + i))
                    .sub(ShortVector.fromArray(LANES, weights, removed + i))
                    .sub(ShortVector.fromArray(LANES, weights, removedToo + i))
                    .intoArray(sums, i)
                i += LANES.length()
            }

            while (i < hidden) {
                sums[i] =
                    (from[i] + weights[added + i] + weights[addedToo + i] -
                            weights[removed + i] -
                            weights[removedToo + i])
                        .toShort()
                i++
            }
        }
    }

    /** Builds both sums again from [board], whatever they held. */
    fun refresh(board: Board) {
        if (stacked) {
            top = 0
            counts[0] = 0
            states[0] = REBUILD
            states[1] = REBUILD
        } else {
            whiteKey = ViewKey.STALE
            blackKey = ViewKey.STALE
        }

        freshen(board)
    }

    /**
     * Brings both sums up to the board, before they are read: builds again from [board] whichever are marked stale,
     * and with the stack works out the plies that wait on the moves written down. See [update] and [writeDown].
     */
    fun freshen(board: Board) {
        if (stacked) {
            if (phased) settlePhase()
            if (states[top * 2] != KNOWN) bringUp(board, side = 0)
            if (states[top * 2 + 1] != KNOWN) bringUp(board, side = 1)
            return
        }

        if (phased && network.shape.phase(pieceCount) != phase) {
            whiteKey = ViewKey.STALE
            blackKey = ViewKey.STALE
        }

        if (whiteKey.isStale) rebuild(board, white = true)
        if (blackKey.isStale) rebuild(board, white = false)
    }

    /**
     * Works out the sums of one point of view, [side] 0 for white, at the ply the board is at. It looks down the stack
     * for the nearest ply whose sums are known and sums each ply above it from the one below. Where it meets a ply to
     * be built again first, it builds the sums again for this ply alone, from the board and the cache, rather than for
     * that one and every ply between; the plies left between are worked out if the search comes back down to them.
     */
    private fun bringUp(board: Board, side: Int) {
        var known = top

        while (states[known * 2 + side] == WAITING) known--

        if (states[known * 2 + side] == REBUILD) {
            val sums = if (side == 0) whites[top] else blacks[top]
            keys[top * 2 + side] = rebuildInto(board, white = side == 0, sums).packed
            states[top * 2 + side] = KNOWN
            return
        }

        for (ply in known + 1..top) {
            sumPly(ply, side)
            states[ply * 2 + side] = KNOWN
        }
    }

    /** Writes the sums of [side] at [ply]: those at the ply below, with the pieces written down at [ply] added in. */
    private fun sumPly(ply: Int, side: Int) {
        val white = side == 0
        val key = ViewKey(keys[ply * 2 + side])
        val weights = network.featureWeights
        val hidden = network.shape.hidden
        var added = 0
        var removed = 0

        for (index in ply * MOST_CHANGES ..< ply * MOST_CHANGES + counts[ply]) {
            val change = changes[index]
            val row = Network.feature(white, key, Piece(change and 15), Square((change shr 4) and 63)) * hidden

            if (change and ADDING != 0) addedRows[added++] = row else removedRows[removed++] = row
        }

        val sums = if (white) whites[ply] else blacks[ply]
        val from = if (white) whites[ply - 1] else blacks[ply - 1]

        when {
            added == 1 && removed == 1 -> addOneRemoveOne(sums, from, weights, addedRows[0], removedRows[0], hidden)
            added == 1 && removed == 2 ->
                addOneRemoveTwo(sums, from, weights, addedRows[0], removedRows[0], removedRows[1], hidden)
            added == 2 && removed == 2 ->
                addTwoRemoveTwo(
                    sums,
                    from,
                    weights,
                    addedRows[0],
                    addedRows[1],
                    removedRows[0],
                    removedRows[1],
                    hidden,
                )
            else -> {
                from.copyInto(sums)
                for (k in 0 ..< added) addRow(sums, weights, addedRows[k], hidden)
                for (k in 0 ..< removed) subtractRow(sums, weights, removedRows[k], hidden)
            }
        }
    }

    private fun rebuild(board: Board, white: Boolean) {
        val key = rebuildInto(board, white, if (white) this.white else black)

        if (white) whiteKey = key else blackKey = key
    }

    /** Builds the sums of the point of view [white] again from [board] into [sums], and answers the key it used. */
    private fun rebuildInto(board: Board, white: Boolean, sums: ShortArray): ViewKey {
        val pieces = if (phased) board.occupied.countOneBits() else 0
        val phase = network.shape.phase(pieces)
        val key = network.shape.key(white, if (white) board.whiteKingSquare else board.blackKingSquare, phase)

        // The count as the board has it, which puts right one a ply was set up with or left
        // wrong, see settlePhase.
        if (phased) {
            if (stacked) pieceCounts[top] = pieces else pieceCount = pieces
            if (!stacked) this.phase = phase
        }

        if (refreshCache) refreshFromCache(board, white, key, sums) else buildFromNothing(board, white, key, sums)

        return key
    }

    /** Adds every piece on [board] to the biases, as the point of view [white] sees it through [key]. */
    private fun buildFromNothing(board: Board, white: Boolean, key: ViewKey, sums: ShortArray) {
        val weights = network.featureWeights
        val hidden = network.shape.hidden

        network.featureBiases.copyInto(sums)

        for (index in 0 ..< 64) {
            val square = Square(index)
            val piece = board.getPiece(square)

            if (piece != Piece.NONE) addRow(sums, weights, Network.feature(white, key, piece, square) * hidden, hidden)
        }
    }

    /**
     * Brings the cached sum for [key] from the pieces it was last built for to the pieces on [board], and copies it
     * into [sums]. A key used for the first time starts from the biases and an empty board, which is building from
     * nothing.
     */
    private fun refreshFromCache(board: Board, white: Boolean, key: ViewKey, sums: ShortArray) {
        val side = if (white) 0 else 1
        val weights = network.featureWeights
        val hidden = network.shape.hidden
        val cached =
            cachedSums[side][key.packed] ?: network.featureBiases.copyOf().also { cachedSums[side][key.packed] = it }
        val pieces = cachedPieces[side][key.packed] ?: LongArray(PIECES).also { cachedPieces[side][key.packed] = it }

        for (index in 0 ..< PIECES) {
            val now = pieceBoard(board, index).data
            val then = pieces[index]

            if (now == then) continue

            val piece = Piece(index)
            var added = now and then.inv()
            var removed = then and now.inv()

            while (added != 0L) {
                val square = Square(added.countTrailingZeroBits())
                addRow(cached, weights, Network.feature(white, key, piece, square) * hidden, hidden)
                added = added and (added - 1)
            }

            while (removed != 0L) {
                val square = Square(removed.countTrailingZeroBits())
                subtractRow(cached, weights, Network.feature(white, key, piece, square) * hidden, hidden)
                removed = removed and (removed - 1)
            }

            pieces[index] = now
        }

        cached.copyInto(sums)
    }

    /**
     * The squares of the piece whose index is [index], black's pawns first and white's king last, as [Piece] has it.
     */
    private fun pieceBoard(board: Board, index: Int): Bitboard =
        when (index) {
            0 -> board.blackPawns
            1 -> board.whitePawns
            2 -> board.blackKnights
            3 -> board.whiteKnights
            4 -> board.blackBishops
            5 -> board.whiteBishops
            6 -> board.blackRooks
            7 -> board.whiteRooks
            8 -> board.blackQueens
            9 -> board.whiteQueens
            10 -> board.blackKing
            else -> board.whiteKing
        }
}
