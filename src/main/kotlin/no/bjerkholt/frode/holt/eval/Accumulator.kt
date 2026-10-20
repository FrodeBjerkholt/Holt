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
 * A king that crosses into another bucket is the exception: its side's sum has to be built again for the new set of
 * switches, and again when the move is taken back. With [refreshCache] it is not built from nothing. Each point of
 * view keeps, for every set of switches it has used, the sum it last had there and the pieces it had it for, and a
 * rebuild starts from that and adds and takes away only the pieces that have come and gone since, a handful as a rule
 * where the board has thirty two. The sums come out the same to the last bit, since they are added up in whole numbers
 * that wrap the same way in any order. Stockfish keeps the same cache, which its authors call Finny tables.
 */
class Accumulator(val network: Network, val refreshCache: Boolean = true) {

    val white = ShortArray(network.hidden)
    val black = ShortArray(network.hidden)

    // The refresh cache: by point of view, white first, and by key (see Network.key), the sum last
    // built for that set of switches, and the pieces it was built for as a bitboard for each
    // piece. Null until a key is first used.
    private val keys = if (network.mirrors) network.kingBuckets * 2 else 1
    private val cachedSums = Array(2) { arrayOfNulls<ShortArray>(keys) }
    private val cachedPieces = Array(2) { arrayOfNulls<LongArray>(keys) }

    // What each point of view is using of the network, see Network.key, or ViewKey.STALE where
    // its king has moved somewhere that wants another set of switches and the sum is to be built
    // again.
    private var whiteKey = ViewKey.PLAIN
    private var blackKey = ViewKey.PLAIN

    /** Whether either point of view's sum is waiting to be built again. See [freshen]. */
    val stale: Boolean
        get() = whiteKey.isStale || blackKey.isStale

    fun add(piece: Piece, square: Square) = update(piece, square, adding = true)

    fun remove(piece: Piece, square: Square) = update(piece, square, adding = false)

    /**
     * Tells both points of view of a piece coming or going. A point of view whose own king has just been put down
     * somewhere that wants another set of switches, or the board in a mirror, is not told: its whole sum is marked to
     * be built again from the board when it is next wanted, which also means a move taken back costs nothing to undo.
     * The other point of view treats the king like any other piece.
     */
    private fun update(piece: Piece, square: Square, adding: Boolean) {
        val weights = network.featureWeights
        val hidden = network.hidden

        if (adding && piece.type == PieceType.KING && network.mirrors) {
            val key = Network.key(piece.isWhite, square, network.kingBuckets)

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

    private companion object {
        /**
         * How many of the rows' numbers one vector instruction handles, which is as many as the processor this is
         * running on will take: sixteen where vectors are 256 bits wide, so a 64-wide row is four instructions rather
         * than sixty four turns of a loop.
         */
        val LANES: VectorSpecies<Short> = ShortVector.SPECIES_PREFERRED

        /** Kinds of piece of both colours, as [Piece] numbers them. */
        const val PIECES = 12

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
    }

    /** Builds both sums again from [board], whatever they held. */
    fun refresh(board: Board) {
        whiteKey = ViewKey.STALE
        blackKey = ViewKey.STALE
        freshen(board)
    }

    /** Builds again from [board] whichever sums are marked stale, before they are read. See [update]. */
    fun freshen(board: Board) {
        if (whiteKey.isStale) rebuild(board, white = true)
        if (blackKey.isStale) rebuild(board, white = false)
    }

    private fun rebuild(board: Board, white: Boolean) {
        val sums = if (white) this.white else black
        val key = Network.key(white, if (white) board.whiteKingSquare else board.blackKingSquare, network.kingBuckets)

        if (refreshCache) refreshFromCache(board, white, key, sums) else buildFromNothing(board, white, key, sums)

        if (white) whiteKey = key else blackKey = key
    }

    /** Adds every piece on [board] to the biases, as the point of view [white] sees it through [key]. */
    private fun buildFromNothing(board: Board, white: Boolean, key: ViewKey, sums: ShortArray) {
        val weights = network.featureWeights
        val hidden = network.hidden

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
        val hidden = network.hidden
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
