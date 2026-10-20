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
package no.bjerkholt.frode.holt.syzygy

import java.lang.foreign.MemorySegment
import kotlin.math.sign
import no.bjerkholt.frode.holt.core.Chess
import no.bjerkholt.frode.holt.core.GameResult
import no.bjerkholt.frode.holt.core.Move
import no.bjerkholt.frode.holt.core.MoveList
import no.bjerkholt.frode.holt.core.MoveType
import no.bjerkholt.frode.holt.core.Piece
import no.bjerkholt.frode.holt.core.PieceType
import no.bjerkholt.frode.holt.core.Square

/**
 * Looks positions up in a set of [Tablebases], on behalf of one search and its board.
 *
 * One of these a search thread, because it keeps scratch arrays for building an index and a note of how the last probe
 * went, and neither can be shared. The tables themselves are shared by every probe of every thread.
 *
 * A probe plays captures on [position] and takes them back, so it must be asked between moves and never during one.
 */
class SyzygyProbe(private val tablebases: Tablebases, private val position: Chess) {

    /** How the last probe went. See [ProbeOutcome] and [succeeded]. */
    private var outcome = ProbeOutcome.OK

    val succeeded: Boolean
        get() = outcome != ProbeOutcome.FAILED

    private val squares = IntArray(SyzygyIndex.PIECES)
    private val pieces = IntArray(SyzygyIndex.PIECES)

    /**
     * Win, draw or loss for the side to move, as [LOSS], [BLESSED_LOSS], [DRAW], [CURSED_WIN] or [WIN].
     *
     * A cursed win is a win that the fifty move rule turns into a draw, and a blessed loss is the same from the other
     * side. The answer assumes the move clock is at nought, so it is only exact straight after a capture or a pawn
     * move. Check [succeeded] before believing it: a position the tables do not cover answers a draw and fails.
     */
    fun probeWdl(): Int {
        outcome = ProbeOutcome.OK
        return searchCaptures()
    }

    /**
     * Distance to zeroing: how many plies until the next capture or pawn move on the way to the result, signed as the
     * result is.
     *
     * Nought is a draw, one is a win whose next move zeroes or mates, minus one is a side already mated, and anything
     * beyond a hundred either way is a win or loss the fifty move rule takes away. It can read one ply short of the
     * truth, which is how the tables were compressed, and a move chosen by it has to allow for that. See
     * [rankRootMoves].
     */
    fun probeDtz(): Int {
        outcome = ProbeOutcome.OK
        val wdl = searchCaptures(pawnMoves = true)

        if (outcome == ProbeOutcome.FAILED || wdl == DRAW) return 0

        // A table stores nothing useful where the best move is itself a capture or pawn move that
        // wins, so the distance is simply the one of the move about to be made.
        if (outcome == ProbeOutcome.ZEROING_BEST_MOVE) return beforeZeroing(wdl)

        val stored = probeTable(dtz = true, wdl = wdl)
        if (outcome == ProbeOutcome.FAILED) return 0

        if (outcome != ProbeOutcome.CHANGE_SIDE) {
            return (stored + (if (wdl == BLESSED_LOSS || wdl == CURSED_WIN) 100 else 0)) * wdl.sign
        }

        // The file only holds the other side to move, so every move is looked at one ply down and
        // the one that keeps the result soonest is taken.
        var best = 0xFFFF
        val moves = position.legalMoves

        for (i in moves.indices) {
            val move = moves[i]
            val zeroing = isCapture(move) || position.getPiece(move.from).type == PieceType.PAWN

            position.make(move)

            var distance = if (zeroing) -beforeZeroing(searchCaptures()) else -probeDtz()

            if (distance == 1 && position.checkers.isNotEmpty() && position.legalMoves.isEmpty()) best = 1
            if (!zeroing) distance += distance.sign
            if (distance < best && distance.sign == wdl.sign) best = distance

            position.unmake()

            if (outcome == ProbeOutcome.FAILED) return 0
        }

        return if (best == 0xFFFF) -1 else best
    }

    /**
     * Ranks each of the [count] root [moves] by what the tables say it leads to, into [ranks], higher being better.
     *
     * By distance to zeroing where the DTZ files are there, and by win, draw or loss where they are not. Every win
     * that is sure to beat the fifty move rule gets the same top rank, so a search choosing among them is free to play
     * the one it likes rather than the one the tables happen to count shortest; a win the rule is about to take away
     * ranks lower the nearer it is to being taken. Losses are ranked the other way round.
     *
     * @return [TableRanking.BY_DTZ], [TableRanking.BY_WDL], or [TableRanking.NONE] when the position is not in the
     *   tables.
     */
    fun rankRootMoves(moves: MoveList, count: Int, ranks: IntArray): TableRanking {
        if (rankByDtz(moves, count, ranks)) return TableRanking.BY_DTZ
        if (rankByWdl(moves, count, ranks)) return TableRanking.BY_WDL

        return TableRanking.NONE
    }

    private fun rankByDtz(moves: MoveList, count: Int, ranks: IntArray): Boolean {
        val clock = position.halfMoveClock

        for (i in 0 ..< count) {
            position.make(moves[i])

            outcome = ProbeOutcome.OK
            var distance: Int

            if (position.halfMoveClock == 0) {
                distance = beforeZeroing(-probeWdl())
            } else {
                val state = position.gameState

                if (state.finished && state.result == GameResult.DRAW) {
                    distance = 0
                } else {
                    distance = -probeDtz()
                    distance = if (distance > 0) distance + 1 else if (distance < 0) distance - 1 else 0
                }
            }

            if (position.checkers.isNotEmpty() && distance == 2 && position.legalMoves.isEmpty()) distance = 1

            position.unmake()

            if (outcome == ProbeOutcome.FAILED) return false

            ranks[i] =
                when {
                    distance > 0 -> if (distance + clock <= 99) MAX_DTZ else MAX_DTZ - (distance + clock)
                    distance < 0 -> if (-distance * 2 + clock < 100) -MAX_DTZ else -MAX_DTZ + (-distance + clock)
                    else -> 0
                }
        }

        return true
    }

    private fun rankByWdl(moves: MoveList, count: Int, ranks: IntArray): Boolean {
        for (i in 0 ..< count) {
            position.make(moves[i])
            val wdl = -probeWdl()
            position.unmake()

            if (outcome == ProbeOutcome.FAILED) return false

            ranks[i] = WDL_RANKS[wdl + 2]
        }

        return true
    }

    /**
     * The result, taking captures into account.
     *
     * The tables leave positions where the side to move has a capture that decides things as "don't care": the file
     * holds whatever compressed best there, and only the captures say what is really true. So every capture is played
     * and probed first, and the file is only believed where no capture does as well as it claims.
     *
     * A DTZ file goes further and stores nothing useful where the best move is a pawn move that wins, so a probe for a
     * distance asks for [pawnMoves] as well, at the top only. Below that the question is only ever what a capture
     * leads to.
     */
    private fun searchCaptures(pawnMoves: Boolean = false): Int {
        var best = LOSS
        val moves = position.legalMoves
        val total = moves.size
        var zeroing = 0

        for (i in 0 ..< total) {
            val move = moves[i]
            if (!isCapture(move) && !(pawnMoves && position.getPiece(move.from).type == PieceType.PAWN)) continue

            zeroing++

            position.make(move)
            val value = -searchCaptures()
            position.unmake()

            if (outcome == ProbeOutcome.FAILED) return DRAW

            if (value > best) {
                best = value

                if (value >= WIN) {
                    outcome = ProbeOutcome.ZEROING_BEST_MOVE
                    return value
                }
            }
        }

        // Where every move has been tried there is nothing left to ask the file, which could not
        // have told the truth about a position with an en passant capture in it anyway.
        val everyMoveTried = zeroing > 0 && zeroing == total

        val value =
            if (everyMoveTried) best
            else {
                val stored = probeTable(dtz = false, wdl = DRAW)
                if (outcome == ProbeOutcome.FAILED) return DRAW
                stored
            }

        if (best >= value) {
            outcome = if (best > DRAW || everyMoveTried) ProbeOutcome.ZEROING_BEST_MOVE else ProbeOutcome.OK
            return best
        }

        outcome = ProbeOutcome.OK
        return value
    }

    private fun isCapture(move: Move): Boolean =
        move.type == MoveType.EN_PASSANT ||
            (move.type != MoveType.CASTLING && position.getPiece(move.to) != Piece.NONE)

    private fun probeTable(dtz: Boolean, wdl: Int): Int {
        if (position.occupied.countOneBits() == 2) return DRAW

        val key = Tablebases.materialKey(position)
        val file = (if (dtz) tablebases.dtz(key) else tablebases.wdl(key))
        if (file == null) {
            outcome = ProbeOutcome.FAILED
            return 0
        }

        val segment = tablebases.segment(file)
        if (segment == null) {
            outcome = ProbeOutcome.FAILED
            return 0
        }

        return read(file, segment, key, wdl)
    }

    /**
     * Builds the position's index into [file] and reads what is stored there.
     *
     * The tables are written with the stronger side as white and, where both sides have the same pieces, for white to
     * move only, so the position is first turned round when it needs to be. Then the squares are mirrored until the
     * lead piece is in the part of the board the index covers, and each group of pieces is numbered as a combination
     * of the squares still free.
     */
    private fun read(file: TablebaseFile, segment: MemorySegment, key: MaterialKey, wdl: Int): Int {
        val blackToMove = position.isBlackToMove()
        val flipped = (file.key == file.key2 && blackToMove) || key != file.key
        val flipColor = if (flipped) 8 else 0
        val flipSquares = if (flipped) 56 else 0
        val stm = (if (flipped) 1 else 0) xor (if (blackToMove) 1 else 0)

        val leadPawns = if (file.hasPawns) leadPawnsOf(file, flipColor) else 0L
        val leadPawnCount = if (file.hasPawns) placeLeadPawns(leadPawns, flipSquares) else 0
        val leadFile = if (file.hasPawns) leadFileOnBoard(squares[0]) else 0

        if (file.dtz && !storesSide(file, stm, leadFile)) {
            outcome = ProbeOutcome.CHANGE_SIDE
            return 0
        }

        val size = placeOtherPieces(leadPawns, leadPawnCount, flipColor, flipSquares)
        val d = file.get(stm, leadFile)

        arrangeAsStored(d, leadPawnCount, size)

        if (SyzygyIndex.file(squares[0]) > 3) for (i in 0 ..< size) squares[i] = squares[i] xor 7

        val lead = if (file.hasPawns) pawnIndex(leadPawnCount) else pieceIndex(file, d, size)
        val index = lead * d.groupIndex[0] + groupsIndex(file, d)

        val value = decompress(segment, d, index)

        return if (file.dtz) distance(file, segment, leadFile, value, wdl) else value - 2
    }

    /**
     * The pawns the file leads with, as a bitboard.
     *
     * Pawns come first in every one of the file's tables, and their colour is the one the file leads with.
     */
    private fun leadPawnsOf(file: TablebaseFile, flipColor: Int): Long {
        val pawn = file.get(0, 0).pieces[0] xor flipColor

        return if ((pawn and 8) == 0) position.whitePawns.toLong() else position.blackPawns.toLong()
    }

    /**
     * Puts the squares of [pawns] first in [squares], the one the index is led by at the front, and answers how many
     * there are. The lead is the pawn the pawn map numbers highest.
     */
    private fun placeLeadPawns(pawns: Long, flipSquares: Int): Int {
        var left = pawns
        var count = 0

        while (left != 0L) {
            squares[count++] = left.countTrailingZeroBits() xor flipSquares
            left = left and (left - 1)
        }

        var lead = 0
        for (i in 1 ..< count) if (SyzygyIndex.MAP_PAWNS[squares[i]] > SyzygyIndex.MAP_PAWNS[squares[lead]]) lead = i
        swap(squares, 0, lead)

        return count
    }

    /**
     * The file of the lead pawn that the tables are kept by: the board is mirrored so that it is one of the first
     * four.
     */
    private fun leadFileOnBoard(leadSquare: Int): Int {
        val onBoard = SyzygyIndex.file(leadSquare)

        return if (onBoard > 3) 7 - onBoard else onBoard
    }

    /**
     * Whether [file] holds the side to move for this position's lead pawn file, or does not need to: a table of the
     * distance to zeroing holds one side only, and for the other every move has to be looked at one ply down instead.
     */
    private fun storesSide(file: TablebaseFile, stm: Int, leadFile: Int): Boolean {
        val stored = (file.get(stm, leadFile).flags and TablebaseFile.STM) == stm

        return stored || (file.key == file.key2 && !file.hasPawns)
    }

    /**
     * Puts the squares and the pieces of everything but the lead pawns after them in [squares] and [pieces], and
     * answers how many places that makes in all.
     */
    private fun placeOtherPieces(leadPawns: Long, leadPawnCount: Int, flipColor: Int, flipSquares: Int): Int {
        var size = leadPawnCount
        var rest = position.occupied.toLong() xor leadPawns

        while (rest != 0L) {
            val square = rest.countTrailingZeroBits()
            val piece = position.getPiece(Square[square])

            squares[size] = square xor flipSquares
            pieces[size] = ((piece.index shr 1) + 1) or (if ((piece.index and 1) == 0) 8 else 0) xor flipColor
            size++

            rest = rest and (rest - 1)
        }

        return size
    }

    /**
     * Puts the pieces, and the squares with them, in the order the file stores them in, which is the one that
     * compressed best.
     */
    private fun arrangeAsStored(d: PairsData, leadPawnCount: Int, size: Int) {
        for (i in leadPawnCount ..< size - 1) {
            for (j in i + 1 ..< size) {
                if (d.pieces[i] == pieces[j]) {
                    swap(pieces, i, j)
                    swap(squares, i, j)
                    break
                }
            }
        }
    }

    /** The index of the lead pawns: where the lead stands, and then the combination the rest of them make. */
    private fun pawnIndex(leadPawnCount: Int): Long {
        var index = SyzygyIndex.LEAD_PAWN_INDEX[leadPawnCount][squares[0]]

        sortByPawnMap(1, leadPawnCount)
        for (i in 1 ..< leadPawnCount) index += SyzygyIndex.BINOMIAL[i][SyzygyIndex.MAP_PAWNS[squares[i]]]

        return index
    }

    /**
     * The index of the lead group of a file without pawns, after the squares are mirrored again, in rank and across
     * the diagonal, until the lead piece stands in the part of the board the index covers.
     */
    private fun pieceIndex(file: TablebaseFile, d: PairsData, size: Int): Long {
        if (SyzygyIndex.rank(squares[0]) > 3) for (i in 0 ..< size) squares[i] = squares[i] xor 56

        for (i in 0 ..< d.groupLength[0]) {
            val off = SyzygyIndex.offA1H8(squares[i])
            if (off == 0) continue

            if (off > 0) {
                for (j in i ..< size) squares[j] = ((squares[j] ushr 3) or (squares[j] shl 3)) and 63
            }
            break
        }

        return if (file.hasUniquePieces) uniqueLeadIndex()
        else SyzygyIndex.MAP_KK[SyzygyIndex.MAP_A1D1D4[squares[0]]][squares[1]].toLong()
    }

    /**
     * What the groups after the lead one add to the index: each group's squares as a combination of those still free.
     */
    private fun groupsIndex(file: TablebaseFile, d: PairsData): Long {
        var index = 0L
        var group = d.groupLength[0]
        var remainingPawns = file.hasPawns && file.pawnCount[1] != 0
        var next = 1

        while (d.groupLength[next] != 0) {
            val length = d.groupLength[next]
            java.util.Arrays.sort(squares, group, group + length)

            var combination = 0L
            for (i in 0 ..< length) {
                val square = squares[group + i]

                var adjust = 0
                for (j in 0 ..< group) if (square > squares[j]) adjust++

                combination += SyzygyIndex.BINOMIAL[i + 1][square - adjust - (if (remainingPawns) 8 else 0)]
            }

            remainingPawns = false
            index += combination * d.groupIndex[next]
            group += length
            next++
        }

        return index
    }

    /**
     * The index of a lead group of three unique pieces, the first of them already mirrored into the a1-d1-d4 triangle.
     */
    private fun uniqueLeadIndex(): Long {
        val first = squares[0]
        val second = squares[1]
        val third = squares[2]

        val adjust1 = if (second > first) 1 else 0
        val adjust2 = (if (third > first) 1 else 0) + (if (third > second) 1 else 0)

        return when {
            SyzygyIndex.offA1H8(first) != 0 ->
                (SyzygyIndex.MAP_A1D1D4[first] * 63L + (second - adjust1)) * 62 + third - adjust2
            SyzygyIndex.offA1H8(second) != 0 ->
                (6L * 63 + SyzygyIndex.rank(first) * 28 + SyzygyIndex.MAP_B1H1H7[second]) * 62 + third - adjust2
            SyzygyIndex.offA1H8(third) != 0 ->
                6L * 63 * 62 +
                    4 * 28 * 62 +
                    SyzygyIndex.rank(first) * 7 * 28 +
                    (SyzygyIndex.rank(second) - adjust1) * 28 +
                    SyzygyIndex.MAP_B1H1H7[third]
            else ->
                6L * 63 * 62 +
                    4 * 28 * 62 +
                    4 * 7 * 28 +
                    SyzygyIndex.rank(first) * 7 * 6 +
                    (SyzygyIndex.rank(second) - adjust1) * 6 +
                    (SyzygyIndex.rank(third) - adjust2)
        }
    }

    /** Stable, by pawn map, and small enough that an insertion sort is the right one. */
    private fun sortByPawnMap(from: Int, until: Int) {
        for (i in from + 1 ..< until) {
            val square = squares[i]
            var j = i - 1

            while (j >= from && SyzygyIndex.MAP_PAWNS[squares[j]] > SyzygyIndex.MAP_PAWNS[square]) {
                squares[j + 1] = squares[j]
                j--
            }

            squares[j + 1] = square
        }
    }

    /**
     * The value stored at [index] in the table.
     *
     * The values are in blocks of Huffman coded symbols, each symbol standing for one or more values. A sparse index
     * says roughly which block holds a given index, a walk along the block lengths finds the right one, and the
     * symbols in it are read until the one covering the index is found and taken apart into the single value wanted.
     */
    private fun decompress(file: MemorySegment, d: PairsData, index: Long): Int {
        if ((d.flags and TablebaseFile.SINGLE_VALUE) != 0) return d.minSymbolLength

        val k = index / d.span
        var block = file.u32(d.sparseIndex + 6 * k)
        var offset = file.u16(d.sparseIndex + 6 * k + 4) + (index % d.span - d.span / 2).toInt()

        while (offset < 0) offset += file.u16(d.blockLength + 2 * --block) + 1
        while (offset > file.u16(d.blockLength + 2 * block)) offset -= file.u16(d.blockLength + 2 * block++) + 1

        var at = d.data + block * d.blockSize
        var buffer = file.u64Big(at)
        at += 8
        var buffered = 64
        var symbol: Int

        while (true) {
            var length = 0
            while (buffer.toULong() < d.base[length].toULong()) length++

            symbol = ((buffer - d.base[length]) ushr (64 - length - d.minSymbolLength)).toInt()
            symbol = (symbol + file.u16(d.lowestSymbol + 2L * length)) and 0xFFFF

            if (offset < d.symbolLength[symbol] + 1) break

            offset -= d.symbolLength[symbol] + 1
            length += d.minSymbolLength
            buffer = buffer shl length
            buffered -= length

            if (buffered <= 32) {
                buffered += 32
                buffer = buffer or (file.u32Big(at) shl (64 - buffered))
                at += 4
            }
        }

        while (d.symbolLength[symbol] != 0) {
            val left = TablebaseFile.left(file, d, symbol)

            if (offset < d.symbolLength[left] + 1) {
                symbol = left
            } else {
                offset -= d.symbolLength[left] + 1
                symbol = TablebaseFile.right(file, d, symbol)
            }
        }

        return TablebaseFile.left(file, d, symbol)
    }

    /**
     * Turns a value read from a DTZ file back into plies.
     *
     * The values are stored sorted by how often they occur, each outcome with its own map back to the real distance,
     * and some tables count in moves rather than plies to save a bit.
     */
    private fun distance(file: TablebaseFile, segment: MemorySegment, leadFile: Int, stored: Int, wdl: Int): Int {
        val d = file.get(0, leadFile)
        var value = stored

        if ((d.flags and TablebaseFile.MAPPED) != 0) {
            val start = d.mapIndex[OUTCOME_MAP[wdl + 2]] + value
            value =
                if ((d.flags and TablebaseFile.WIDE) != 0) segment.u16(file.map + 2L * start)
                else segment.u8(file.map + start)
        }

        if (
            (wdl == WIN && (d.flags and TablebaseFile.WIN_PLIES) == 0) ||
                (wdl == LOSS && (d.flags and TablebaseFile.LOSS_PLIES) == 0) ||
                wdl == CURSED_WIN ||
                wdl == BLESSED_LOSS
        ) {
            value *= 2
        }

        return value + 1
    }

    companion object {
        const val LOSS = -2
        const val BLESSED_LOSS = -1
        const val DRAW = 0
        const val CURSED_WIN = 1
        const val WIN = 2

        /** The rank of a win sure to beat the fifty move rule. See [rankRootMoves]. */
        const val MAX_DTZ = 1000

        private val WDL_RANKS = intArrayOf(-MAX_DTZ, -899, 0, 899, MAX_DTZ)

        private val OUTCOME_MAP = intArrayOf(1, 3, 0, 2, 0)

        private fun beforeZeroing(wdl: Int): Int =
            when (wdl) {
                WIN -> 1
                CURSED_WIN -> 101
                BLESSED_LOSS -> -101
                LOSS -> -1
                else -> 0
            }

        private fun swap(array: IntArray, i: Int, j: Int) {
            val kept = array[i]
            array[i] = array[j]
            array[j] = kept
        }
    }
}

/**
 * How the last probe of a [SyzygyProbe] went: [OK], or [FAILED] where the position is not in the tables, or one of the
 * two things a probe has to know on its way to an answer.
 *
 * Held beside the answer rather than in it, as the tables' own probing code holds it, since a failed probe still has
 * to answer something and a draw is what it answers.
 */
@JvmInline
private value class ProbeOutcome(val id: Int) {
    companion object {
        /** The position is not in the tables, or its file could not be read. */
        val FAILED = ProbeOutcome(0)

        val OK = ProbeOutcome(1)

        /** The DTZ file holds the other side to move. Only ever seen inside a probe. */
        val CHANGE_SIDE = ProbeOutcome(-1)

        /** The best move is a capture or pawn move, so the distance is that move's rather than the file's. */
        val ZEROING_BEST_MOVE = ProbeOutcome(2)
    }
}

/** What [SyzygyProbe.rankRootMoves] ranked the root moves by, if anything. */
@JvmInline
value class TableRanking(val id: Int) {
    companion object {
        /** The position is not in the tables, and the moves are not ranked. */
        val NONE = TableRanking(0)

        /** By distance to zeroing, which tells a win that beats the fifty move rule from one that does not. */
        val BY_DTZ = TableRanking(1)

        /** By win, draw or loss alone, where the DTZ files are not there. */
        val BY_WDL = TableRanking(2)
    }
}
