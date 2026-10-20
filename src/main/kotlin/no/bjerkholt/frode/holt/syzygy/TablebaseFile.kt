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

    /** The same material with the colours swapped. Equal to [key] when both sides have the same pieces. */
    val key2: MaterialKey

    val pieceCount: Int
    val hasPawns: Boolean
    val hasUniquePieces: Boolean

    /** Pawns of the side the table leads with, and of the other side. */
    val pawnCount = IntArray(2)

    /** Where a DTZ file keeps the tables that turn stored values back into distances. */
    var map = 0L

    private val items = Array(2) { Array(4) { PairsData() } }

    @Volatile private var segment: MemorySegment? = null

    @Volatile
    var failure: String? = null
        private set

    init {
        val (first, second) = name.split('v')
        val white = counts(first)
        val black = counts(second)

        key = MaterialKey(Tablebases.pack(white), Tablebases.pack(black))
        key2 = MaterialKey(Tablebases.pack(black), Tablebases.pack(white))
        pieceCount = first.length + second.length
        hasPawns = white[0] + black[0] > 0
        hasUniquePieces = (0..4).any { white[it] == 1 || black[it] == 1 }

        // The side with fewer pawns leads when both have them, because the file compresses better
        // that way round.
        val whiteLeads = black[0] == 0 || (white[0] > 0 && black[0] >= white[0])
        pawnCount[0] = if (whiteLeads) white[0] else black[0]
        pawnCount[1] = if (whiteLeads) black[0] else white[0]
    }

    /** The table for [stm] and for the lead pawn's [file]. A DTZ file holds one side only, and a pawnless one file. */
    fun get(stm: Int, file: Int): PairsData = items[if (dtz) 0 else stm][if (hasPawns) file else 0]

    /** The file in memory and ready to read, mapping it first if nobody has, or null if it cannot be. */
    fun segment(arena: Arena): MemorySegment? {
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
                failure = e.message ?: e.toString()
                return null
            }
        }
    }

    private fun setUp(file: MemorySegment) {
        val sides = if (!dtz && key != key2) 2 else 1
        val lastFile = if (hasPawns) 3 else 0

        // After the magic comes a byte of flags saying whether the table has pawns and whether it
        // is split by side to move, both of which the name has already said.
        var at = readPieces(file, 5L, sides, lastFile)

        at += at and 1

        forEachTable(sides, lastFile) { at = setSizes(file, it, at) }

        if (dtz) at = setMap(file, at, lastFile)

        // Then what each table reads its values from, one kind for all the tables before the next:
        // the sparse index, six bytes an entry, the block lengths, two bytes each, and the blocks
        // themselves, each table's starting on a boundary of 64 bytes.
        forEachTable(sides, lastFile) {
            it.sparseIndex = at
            at += it.sparseIndexSize * 6
        }

        forEachTable(sides, lastFile) {
            it.blockLength = at
            at += it.blockLengthSize * 2
        }

        forEachTable(sides, lastFile) {
            at = (at + 0x3F) and 0x3FL.inv()
            it.data = at
            at += it.blocks * it.blockSize
        }
    }

    /**
     * Reads from [start], for each file of the lead pawn, the order the groups of pieces are indexed in and which
     * pieces each table holds in which order, and answers where that ends.
     */
    private fun readPieces(file: MemorySegment, start: Long, sides: Int, lastFile: Int): Long {
        var at = start
        val bothHavePawns = hasPawns && pawnCount[1] != 0

        for (f in 0..lastFile) {
            val first = file.u8(at)
            val second = if (bothHavePawns) file.u8(at + 1) else 0
            val order =
                arrayOf(
                    intArrayOf(first and 0xF, if (bothHavePawns) second and 0xF else 0xF),
                    intArrayOf(first ushr 4, if (bothHavePawns) second ushr 4 else 0xF),
                )
            at += if (bothHavePawns) 2 else 1

            for (k in 0 ..< pieceCount) {
                val piece = file.u8(at++)
                for (side in 0 ..< sides) get(side, f).pieces[k] = if (side != 0) piece ushr 4 else piece and 0xF
            }

            for (side in 0 ..< sides) setGroups(get(side, f), order[side], f)
        }

        return at
    }

    /** Hands [action] every table in this file, by the lead pawn's file and within that by the side to move. */
    private inline fun forEachTable(sides: Int, lastFile: Int, action: (PairsData) -> Unit) {
        for (f in 0..lastFile) for (side in 0 ..< sides) action(get(side, f))
    }

    /**
     * Splits the pieces into the groups the index is built from, and works out where in the index each group starts.
     *
     * Pieces of one type and colour go together, since swapping two of them gives the same position. The first group
     * is special: the lead pawns when there are pawns, three unique pieces when there are, and otherwise the two
     * kings.
     */
    private fun setGroups(d: PairsData, order: IntArray, f: Int) {
        var n = 0
        var firstLength = if (hasPawns) 0 else if (hasUniquePieces) 3 else 2
        d.groupLength[n] = 1

        for (i in 1 ..< pieceCount) {
            if (--firstLength > 0 || d.pieces[i] == d.pieces[i - 1]) d.groupLength[n]++ else d.groupLength[++n] = 1
        }

        d.groupLength[++n] = 0

        val bothHavePawns = hasPawns && pawnCount[1] != 0
        var next = if (bothHavePawns) 2 else 1
        var freeSquares = 64 - d.groupLength[0] - (if (bothHavePawns) d.groupLength[1] else 0)
        var index = 1L
        var k = 0

        while (next < n || k == order[0] || k == order[1]) {
            when (k) {
                order[0] -> {
                    d.groupIndex[0] = index
                    index *=
                        if (hasPawns) SyzygyIndex.LEAD_PAWNS_SIZE[d.groupLength[0]][f]
                        else if (hasUniquePieces) 31332L else 462L
                }
                order[1] -> {
                    d.groupIndex[1] = index
                    index *= SyzygyIndex.BINOMIAL[d.groupLength[1]][48 - d.groupLength[0]]
                }
                else -> {
                    d.groupIndex[next] = index
                    index *= SyzygyIndex.BINOMIAL[d.groupLength[next]][freeSquares]
                    freeSquares -= d.groupLength[next++]
                }
            }

            k++
        }

        d.groupIndex[n] = index
    }

    /** Reads how the table's Huffman code and blocks are sized. Returns where the next table's sizes start. */
    private fun setSizes(file: MemorySegment, d: PairsData, start: Long): Long {
        var at = start

        d.flags = file.u8(at++)

        if ((d.flags and SINGLE_VALUE) != 0) {
            d.blocks = 0
            d.blockLengthSize = 0
            d.span = 0
            d.sparseIndexSize = 0

            // Every position in the table has the same value, and this is where it is kept.
            d.minSymbolLength = file.u8(at++)
            return at
        }

        val size = d.groupIndex[d.groupLength.indexOf(0)]

        d.blockSize = 1L shl file.u8(at++)
        d.span = 1L shl file.u8(at++)
        d.sparseIndexSize = (size + d.span - 1) / d.span
        val padding = file.u8(at++)
        d.blocks = file.u32(at)
        at += 4
        d.blockLengthSize = d.blocks + padding
        d.maxSymbolLength = file.u8(at++)
        d.minSymbolLength = file.u8(at++)
        d.lowestSymbol = at

        // The code is canonical, so all the symbols of one length are consecutive and a 64 bit
        // base for each length is enough to find a symbol's length from the bits in front of it.
        val lengths = d.maxSymbolLength - d.minSymbolLength + 1
        d.base = LongArray(lengths)
        for (i in lengths - 2 downTo 0) {
            d.base[i] =
                (d.base[i + 1] + file.u16(d.lowestSymbol + 2L * i) - file.u16(d.lowestSymbol + 2L * (i + 1))) / 2
        }
        for (i in 0 ..< lengths) d.base[i] = d.base[i] shl (64 - i - d.minSymbolLength)

        at += lengths * 2L

        val symbols = file.u16(at)
        at += 2
        d.symbolLength = IntArray(symbols)
        d.tree = at
        setSymbolLengths(file, d, symbols)

        return at + symbols * 3L + (symbols and 1)
    }

    /**
     * How many values each symbol stands for, less one.
     *
     * The data is compressed by recursive pairing: a symbol is either a value or a pair of other symbols, which may
     * themselves be pairs. A symbol's length is its two halves' lengths and one more. Walked with a stack rather than
     * by recursion, since a tree of thousands of symbols can run deeper than a thread's stack comfortably goes.
     */
    private fun setSymbolLengths(file: MemorySegment, d: PairsData, symbols: Int) {
        val visited = BooleanArray(symbols)
        val stack = IntArray(symbols * 2 + 1)

        for (root in 0 ..< symbols) {
            if (visited[root]) continue

            var top = 0
            stack[top++] = root

            while (top > 0) {
                val symbol = stack[top - 1]
                val right = right(file, d, symbol)

                if (!visited[symbol]) {
                    visited[symbol] = true

                    if (right == 0xFFF) {
                        d.symbolLength[symbol] = 0
                        top--
                        continue
                    }

                    val left = left(file, d, symbol)
                    if (!visited[right]) stack[top++] = right
                    if (!visited[left]) stack[top++] = left
                } else {
                    top--

                    if (right != 0xFFF) {
                        val left = left(file, d, symbol)
                        d.symbolLength[symbol] = (d.symbolLength[left] + d.symbolLength[right] + 1) and 0xFF
                    }
                }
            }
        }
    }

    /** Reads where each outcome's value map starts in a DTZ file. Returns where the sparse indices begin. */
    private fun setMap(file: MemorySegment, start: Long, lastFile: Int): Long {
        var at = start
        map = at

        for (f in 0..lastFile) {
            val d = get(0, f)
            if ((d.flags and MAPPED) == 0) continue

            if ((d.flags and WIDE) != 0) {
                at += at and 1

                for (i in 0..3) {
                    d.mapIndex[i] = ((at - map) / 2 + 1).toInt()
                    at += 2L * file.u16(at) + 2
                }
            } else {
                for (i in 0..3) {
                    d.mapIndex[i] = (at - map + 1).toInt()
                    at += file.u8(at) + 1L
                }
            }
        }

        return at + (at and 1)
    }

    companion object {
        const val STM = 1
        const val MAPPED = 2
        const val WIN_PLIES = 4
        const val LOSS_PLIES = 8
        const val WIDE = 16
        const val SINGLE_VALUE = 128

        private val WDL_MAGIC = intArrayOf(0x71, 0xE8, 0x23, 0x5D)
        private val DTZ_MAGIC = intArrayOf(0xD7, 0x66, 0x0C, 0xA5)

        fun left(file: MemorySegment, d: PairsData, symbol: Int): Int {
            val at = d.tree + 3L * symbol
            return ((file.u8(at + 1) and 0xF) shl 8) or file.u8(at)
        }

        fun right(file: MemorySegment, d: PairsData, symbol: Int): Int {
            val at = d.tree + 3L * symbol
            return (file.u8(at + 2) shl 4) or (file.u8(at + 1) ushr 4)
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
