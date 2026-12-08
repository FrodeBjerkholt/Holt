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

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Path
import java.nio.file.StandardOpenOption

// The layouts are held once, as constants, which is what lets the compiler see through a read from
// a mapped segment to a single load from memory.
private val BYTE: ValueLayout.OfByte = ValueLayout.JAVA_BYTE
private val SHORT_LITTLE: ValueLayout.OfShort = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN)
private val INT_LITTLE: ValueLayout.OfInt = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN)
private val INT_BIG: ValueLayout.OfInt = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN)
private val LONG_BIG: ValueLayout.OfLong = ValueLayout.JAVA_LONG_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN)

internal fun MemorySegment.u8(at: Long): Int = get(BYTE, at).toInt() and 0xFF

internal fun MemorySegment.u16(at: Long): Int = get(SHORT_LITTLE, at).toInt() and 0xFFFF

internal fun MemorySegment.u32(at: Long): Long = get(INT_LITTLE, at).toLong() and 0xFFFFFFFFL

internal fun MemorySegment.u32Big(at: Long): Long = get(INT_BIG, at).toLong() and 0xFFFFFFFFL

internal fun MemorySegment.u64Big(at: Long): Long = get(LONG_BIG, at)

/**
 * How one table in a file is laid out: which pieces it holds in which order, how its index is grouped, and where its
 * compressed data and the indices into that data begin. Offsets are into the file's mapped segment.
 */
internal class PairsData {
    /** The table's flags byte, read through the properties below. The bits are named on [TablebaseFile]. */
    var flags = 0
    var maxSymbolLength = 0
    var minSymbolLength = 0
    var blocks = 0L
    var blockSize = 0L
    var span = 0L
    var lowestSymbol = 0L
    var tree = 0L
    var blockLength = 0L
    var blockLengthSize = 0L
    var sparseIndex = 0L
    var sparseIndexSize = 0L
    var data = 0L
    var base = LongArray(0)
    var symbolLength = IntArray(0)
    val pieces = IntArray(SyzygyIndex.PIECES)
    val groupIndex = LongArray(SyzygyIndex.PIECES + 1)
    val groupLength = IntArray(SyzygyIndex.PIECES + 1)
    val mapIndex = IntArray(4)

    /** Whether every position in the table has the one value, which is then kept in [minSymbolLength]. */
    val singleValue: Boolean
        get() = (flags and TablebaseFile.SINGLE_VALUE) != 0

    /** The side to move a DTZ table holds: nought for white as the table is written, one for black. */
    val sideToMove: Int
        get() = flags and TablebaseFile.STM

    /** Whether a DTZ table's values go through a map before they are distances. See [TablebaseFile.map]. */
    val mapped: Boolean
        get() = (flags and TablebaseFile.MAPPED) != 0

    /** Whether that map's entries are two bytes wide rather than one. */
    val wide: Boolean
        get() = (flags and TablebaseFile.WIDE) != 0

    /** Whether a DTZ table counts a win in plies; otherwise in moves, which is half as many. */
    val winsInPlies: Boolean
        get() = (flags and TablebaseFile.WIN_PLIES) != 0

    /** Whether a DTZ table counts a loss in plies; otherwise in moves. */
    val lossesInPlies: Boolean
        get() = (flags and TablebaseFile.LOSS_PLIES) != 0
}

/**
 * One `.rtbw` or `.rtbz` file, known by name from the start and mapped into memory the first time it is probed.
 *
 * Mapped rather than read: the operating system pages in the parts a search touches and nothing else, several engine
 * processes share one copy, and a probe is a handful of loads from memory with no copy made. The segment belongs to
 * the [Arena] of the [Tablebases] that found the file, and goes when that is closed.
 */
internal class TablebaseFile(val name: String, private val path: Path, val dtz: Boolean) {

    /** The material of the table as written, its first side as white. See [Tablebases.materialKey]. */
    val key: MaterialKey

    /**
     * The same material with the colours swapped, which a position with its colours the other way finds the file by.
     */
    val swappedKey: MaterialKey

    /**
     * Whether both sides have the same pieces, so that the two keys are one. A WDL file is then written for white to
     * move only, and a probe with black to move turns the position round first. See [SyzygyProbe].
     */
    val symmetric: Boolean
        get() = key == swappedKey

    val pieceCount: Int
    val hasPawns: Boolean
    val hasUniquePieces: Boolean

    /** Pawns of the side the table leads with, and of the other side. */
    val pawnCount = IntArray(2)

    /** Where a DTZ file keeps the tables that turn stored values back into distances. */
    var map = 0L

    /** The tables, by the side to move and then by the lead pawn's file. See [tableFor]. */
    private val tables = Array(2) { Array(4) { PairsData() } }

    @Volatile private var segment: MemorySegment? = null

    /** Why the file is not read, once it is not: it was not a table, or a probe fell off it. See [giveUp]. */
    @Volatile
    var failure: String? = null
        private set

    init {
        val (first, second) = name.split('v')
        val white = counts(first)
        val black = counts(second)

        key = MaterialKey(Tablebases.pack(white), Tablebases.pack(black))
        swappedKey = MaterialKey(Tablebases.pack(black), Tablebases.pack(white))
        pieceCount = first.length + second.length
        hasPawns = white[0] + black[0] > 0
        hasUniquePieces = (0..4).any { white[it] == 1 || black[it] == 1 }

        // The side with fewer pawns leads when both have them, because the file compresses better
        // that way round.
        val whiteLeads = black[0] == 0 || (white[0] > 0 && black[0] >= white[0])
        pawnCount[0] = if (whiteLeads) white[0] else black[0]
        pawnCount[1] = if (whiteLeads) black[0] else white[0]
    }

    /**
     * The table for [sideToMove], nought for white as the table is written, and for the lead pawn's [leadFile]. A DTZ
     * file holds one side only, and a pawnless file one table whatever the file.
     */
    fun tableFor(sideToMove: Int, leadFile: Int): PairsData =
        tables[if (dtz) 0 else sideToMove][if (hasPawns) leadFile else 0]

    /**
     * The file in memory and ready to read, mapping it first if nobody has, or null if it cannot be: [failure] then
     * says why, and [report] was told the once, when the mapping failed.
     */
    fun segment(arena: Arena, report: (String) -> Unit): MemorySegment? {
        segment?.let {
            return it
        }
        if (failure != null) return null

        synchronized(this) {
            segment?.let {
                return it
            }
            if (failure != null) return null

            try {
                val mapped =
                    FileChannel.open(path, StandardOpenOption.READ).use { channel ->
                        val size = channel.size()
                        check(size % 64 == 16L) { "$path is $size bytes, which no Syzygy file is" }

                        channel.map(FileChannel.MapMode.READ_ONLY, 0, size, arena)
                    }

                val magic = if (dtz) DTZ_MAGIC else WDL_MAGIC
                check((0..3).all { mapped.u8(it.toLong()) == magic[it] }) { "$path is not a Syzygy file" }

                setUp(mapped)
                segment = mapped
                return mapped
            } catch (e: Exception) {
                giveUp(e.message ?: e.toString(), report)
                return null
            }
        }
    }

    /**
     * Gives the file up after a probe fell off it: the header read well, but the body is not all there or not what the
     * header says, as a download that stopped short or a disk that wrote over it leaves a file. Every probe after this
     * finds no segment and goes on as if the table were not there, and [report] is told, once. The mapping itself
     * stays with the arena, since another thread may be reading it still.
     */
    fun giveUp(cause: IndexOutOfBoundsException, report: (String) -> Unit) =
        giveUp("$path is cut short or written over past its header: ${cause.message ?: cause}", report)

    private fun giveUp(reason: String, report: (String) -> Unit) {
        synchronized(this) {
            if (failure != null) return
            failure = reason
            segment = null
        }

        report(reason)
    }

    private fun setUp(segment: MemorySegment) {
        val sides = if (!dtz && !symmetric) 2 else 1
        val lastFile = if (hasPawns) 3 else 0

        // After the magic comes a byte of flags saying whether the table has pawns and whether it
        // is split by side to move, both of which the name has already said.
        var at = readPieces(segment, HEADER_BYTES, sides, lastFile)

        at += at and 1

        forEachTable(sides, lastFile) { at = setSizes(segment, it, at) }

        if (dtz) at = setMap(segment, at, lastFile)

        // Then what each table reads its values from, one kind for all the tables before the next:
        // the sparse index, the block lengths, and the blocks themselves, each table's starting on
        // a boundary.
        forEachTable(sides, lastFile) {
            it.sparseIndex = at
            at += it.sparseIndexSize * SPARSE_INDEX_ENTRY_BYTES
        }

        forEachTable(sides, lastFile) {
            it.blockLength = at
            at += it.blockLengthSize * BLOCK_LENGTH_BYTES
        }

        forEachTable(sides, lastFile) {
            at = (at + BLOCK_ALIGNMENT - 1) and (BLOCK_ALIGNMENT - 1).inv()
            it.data = at
            at += it.blocks * it.blockSize
        }
    }

    /**
     * Reads from [start], for each file of the lead pawn, the order the groups of pieces are indexed in and which
     * pieces each table holds in which order, and answers where that ends.
     */
    private fun readPieces(segment: MemorySegment, start: Long, sides: Int, lastFile: Int): Long {
        var at = start
        val bothHavePawns = hasPawns && pawnCount[1] != 0

        for (leadFile in 0..lastFile) {
            // Where in the index the lead group goes and, where both sides have pawns, where the
            // other side's go, a nibble for each side to move: the low one for white as written.
            val first = segment.u8(at)
            val second = if (bothHavePawns) segment.u8(at + 1) else 0
            val order =
                arrayOf(
                    intArrayOf(first and 0xF, if (bothHavePawns) second and 0xF else 0xF),
                    intArrayOf(first ushr 4, if (bothHavePawns) second ushr 4 else 0xF),
                )
            at += if (bothHavePawns) 2 else 1

            // Then a byte a piece, the two sides' tables sharing it the same way.
            for (i in 0 ..< pieceCount) {
                val piece = segment.u8(at++)
                for (side in 0 ..< sides) {
                    tableFor(side, leadFile).pieces[i] = if (side != 0) piece ushr 4 else piece and 0xF
                }
            }

            for (side in 0 ..< sides) setGroups(tableFor(side, leadFile), order[side], leadFile)
        }

        return at
    }

    /** Hands [action] every table in this file, by the lead pawn's file and within that by the side to move. */
    private inline fun forEachTable(sides: Int, lastFile: Int, action: (PairsData) -> Unit) {
        for (leadFile in 0..lastFile) for (side in 0 ..< sides) action(tableFor(side, leadFile))
    }

    /**
     * Splits the pieces into the groups the index is built from, and works out where in the index each group starts.
     *
     * Pieces of one type and colour go together, since swapping two of them gives the same position. The first group
     * is special: the lead pawns when there are pawns, three unique pieces when there are, and otherwise the two
     * kings.
     */
    private fun setGroups(table: PairsData, order: IntArray, leadFile: Int) {
        var groups = 0
        var firstLength = if (hasPawns) 0 else if (hasUniquePieces) 3 else 2
        table.groupLength[groups] = 1

        for (i in 1 ..< pieceCount) {
            if (--firstLength > 0 || table.pieces[i] == table.pieces[i - 1]) table.groupLength[groups]++
            else table.groupLength[++groups] = 1
        }

        table.groupLength[++groups] = 0

        // The groups are laid into the index in the order the file says: the lead group and the
        // other side's pawns at the places order gives them, the rest in turn, each multiplying the
        // index by the ways its squares can be chosen from those the groups before it left free.
        val bothHavePawns = hasPawns && pawnCount[1] != 0
        var next = if (bothHavePawns) 2 else 1
        var freeSquares = 64 - table.groupLength[0] - (if (bothHavePawns) table.groupLength[1] else 0)
        var index = 1L
        var place = 0

        while (next < groups || place == order[0] || place == order[1]) {
            when (place) {
                order[0] -> {
                    table.groupIndex[0] = index
                    index *=
                        if (hasPawns) SyzygyIndex.LEAD_PAWNS_SIZE[table.groupLength[0]][leadFile]
                        else if (hasUniquePieces) SyzygyIndex.UNIQUE_TRIPLE_PLACINGS
                        else SyzygyIndex.KING_PAIR_PLACINGS
                }
                order[1] -> {
                    table.groupIndex[1] = index
                    index *=
                        SyzygyIndex.BINOMIAL[table.groupLength[1]][SyzygyIndex.PAWN_SQUARES - table.groupLength[0]]
                }
                else -> {
                    table.groupIndex[next] = index
                    index *= SyzygyIndex.BINOMIAL[table.groupLength[next]][freeSquares]
                    freeSquares -= table.groupLength[next++]
                }
            }

            place++
        }

        table.groupIndex[groups] = index
    }

    /** Reads how the table's Huffman code and blocks are sized. Returns where the next table's sizes start. */
    private fun setSizes(segment: MemorySegment, table: PairsData, start: Long): Long {
        var at = start

        table.flags = segment.u8(at++)

        if (table.singleValue) {
            table.blocks = 0
            table.blockLengthSize = 0
            table.span = 0
            table.sparseIndexSize = 0

            // Every position in the table has the same value, and this is where it is kept.
            table.minSymbolLength = segment.u8(at++)
            return at
        }

        val positions = table.groupIndex[table.groupLength.indexOf(0)]

        table.blockSize = 1L shl segment.u8(at++)
        table.span = 1L shl segment.u8(at++)
        table.sparseIndexSize = (positions + table.span - 1) / table.span
        val padding = segment.u8(at++)
        table.blocks = segment.u32(at)
        at += 4
        table.blockLengthSize = table.blocks + padding
        table.maxSymbolLength = segment.u8(at++)
        table.minSymbolLength = segment.u8(at++)
        table.lowestSymbol = at

        // The code is canonical, so all the symbols of one length are consecutive and a 64 bit
        // base for each length is enough to find a symbol's length from the bits in front of it.
        val lengths = table.maxSymbolLength - table.minSymbolLength + 1
        table.base = LongArray(lengths)
        for (i in lengths - 2 downTo 0) {
            table.base[i] =
                (table.base[i + 1] + segment.u16(table.lowestSymbol + 2L * i) -
                    segment.u16(table.lowestSymbol + 2L * (i + 1))) / 2
        }
        for (i in 0 ..< lengths) table.base[i] = table.base[i] shl (64 - i - table.minSymbolLength)

        at += lengths * 2L

        val symbols = segment.u16(at)
        at += 2
        table.symbolLength = IntArray(symbols)
        table.tree = at
        setSymbolLengths(segment, table, symbols)

        return at + symbols * PAIR_BYTES + (symbols and 1)
    }

    /**
     * How many values each symbol stands for, less one.
     *
     * The data is compressed by recursive pairing: a symbol is either a value or a pair of other symbols, which may
     * themselves be pairs. A symbol's length is its two halves' lengths and one more. Walked with a stack rather than
     * by recursion, since a tree of thousands of symbols can run deeper than a thread's stack comfortably goes.
     *
     * The walk also makes sure the pairs lead down to values: a half past the end of the table, or one that leads back
     * to the symbol it is a half of, is a file written over, and is refused here, where the file is being mapped,
     * since a probe taking such a symbol apart would never come to an end. A half is on its way down while it has been
     * reached and not yet finished with, so one met again in that state closes a ring.
     */
    private fun setSymbolLengths(segment: MemorySegment, table: PairsData, symbols: Int) {
        val visited = BooleanArray(symbols)
        val finished = BooleanArray(symbols)
        val stack = IntArray(symbols * 2 + 1)

        fun half(symbol: Int, half: Int) {
            check(half in 0 ..< symbols) {
                "$path is written over: symbol $symbol of a pair table has a half past its end"
            }
            check(!visited[half] || finished[half]) {
                "$path is written over: symbol $symbol of a pair table leads back to itself"
            }
        }

        for (root in 0 ..< symbols) {
            if (visited[root]) continue

            var top = 0
            stack[top++] = root

            while (top > 0) {
                val symbol = stack[top - 1]
                val right = right(segment, table, symbol)

                if (!visited[symbol]) {
                    visited[symbol] = true

                    if (right == NO_SYMBOL) {
                        table.symbolLength[symbol] = 0
                        finished[symbol] = true
                        top--
                        continue
                    }

                    val left = left(segment, table, symbol)
                    half(symbol, right)
                    half(symbol, left)
                    if (!visited[right]) stack[top++] = right
                    if (!visited[left]) stack[top++] = left
                } else {
                    top--
                    finished[symbol] = true

                    if (right != NO_SYMBOL) {
                        val left = left(segment, table, symbol)
                        table.symbolLength[symbol] =
                            (table.symbolLength[left] + table.symbolLength[right] + 1) and 0xFF
                    }
                }
            }
        }
    }

    /** Reads where each outcome's value map starts in a DTZ file. Returns where the sparse indices begin. */
    private fun setMap(segment: MemorySegment, start: Long, lastFile: Int): Long {
        var at = start
        map = at

        for (leadFile in 0..lastFile) {
            val table = tableFor(0, leadFile)
            if (!table.mapped) continue

            if (table.wide) {
                at += at and 1

                for (i in 0..3) {
                    table.mapIndex[i] = ((at - map) / 2 + 1).toInt()
                    at += 2L * segment.u16(at) + 2
                }
            } else {
                for (i in 0..3) {
                    table.mapIndex[i] = (at - map + 1).toInt()
                    at += segment.u8(at) + 1L
                }
            }
        }

        return at + (at and 1)
    }

    companion object {
        // The bits of a table's flags byte, read through the properties of PairsData.
        const val STM = 1
        const val MAPPED = 2
        const val WIN_PLIES = 4
        const val LOSS_PLIES = 8
        const val WIDE = 16
        const val SINGLE_VALUE = 128

        /** The four bytes of magic and the byte of flags a file begins with. */
        const val HEADER_BYTES = 5L

        /** An entry of the sparse index: four bytes of block number and two of offset into the block. */
        const val SPARSE_INDEX_ENTRY_BYTES = 6L

        /** A block's length, less one, as two bytes. */
        const val BLOCK_LENGTH_BYTES = 2L

        /** Each table's blocks begin on a boundary of this many bytes. */
        const val BLOCK_ALIGNMENT = 64L

        /** A symbol's pair takes three bytes, twelve bits a half. See [left] and [right]. */
        const val PAIR_BYTES = 3L

        /** On the right of a symbol that stands for one value rather than a pair; its left is then the value. */
        const val NO_SYMBOL = 0xFFF

        private val WDL_MAGIC = intArrayOf(0x71, 0xE8, 0x23, 0x5D)
        private val DTZ_MAGIC = intArrayOf(0xD7, 0x66, 0x0C, 0xA5)

        /** The left half of the pair [symbol] stands for, or its value where [right] is [NO_SYMBOL]. */
        fun left(segment: MemorySegment, table: PairsData, symbol: Int): Int {
            val at = table.tree + PAIR_BYTES * symbol
            return ((segment.u8(at + 1) and 0xF) shl 8) or segment.u8(at)
        }

        /** The right half of the pair [symbol] stands for, or [NO_SYMBOL] where it stands for one value. */
        fun right(segment: MemorySegment, table: PairsData, symbol: Int): Int {
            val at = table.tree + PAIR_BYTES * symbol
            return (segment.u8(at + 2) shl 4) or (segment.u8(at + 1) ushr 4)
        }

        private fun counts(side: String): IntArray {
            val counts = IntArray(5)
            for (letter in side) {
                val index = "PNBRQ".indexOf(letter)
                if (index >= 0) counts[index]++
            }
            return counts
        }
    }
}
