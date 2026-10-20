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

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import kotlin.math.abs
import kotlin.math.sign

// The layouts are held once, as constants, which is what lets the compiler see through a read from
// a mapped segment to a single load from memory.
private val BYTE: ValueLayout.OfByte = ValueLayout.JAVA_BYTE
private val SHORT_LITTLE: ValueLayout.OfShort = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN)
private val INT_LITTLE: ValueLayout.OfInt = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN)
private val INT_BIG: ValueLayout.OfInt = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN)
private val LONG_BIG: ValueLayout.OfLong = ValueLayout.JAVA_LONG_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN)

private fun MemorySegment.u8(at: Long): Int = get(BYTE, at).toInt() and 0xFF

private fun MemorySegment.u16(at: Long): Int = get(SHORT_LITTLE, at).toInt() and 0xFFFF

private fun MemorySegment.u32(at: Long): Long = get(INT_LITTLE, at).toLong() and 0xFFFFFFFFL

private fun MemorySegment.u32Big(at: Long): Long = get(INT_BIG, at).toLong() and 0xFFFFFFFFL

private fun MemorySegment.u64Big(at: Long): Long = get(LONG_BIG, at)

/**
 * The fixed tables every Syzygy index is built from.
 *
 * A table does not store positions by square: that would be 64 to the power of the number of pieces, nearly all of it
 * illegal or a mirror image of something else. It stores them by an index that folds the symmetries away first, and
 * these are the numbers that folding is made of. They are the same for every table and are worked out once.
 */
internal object SyzygyIndex {
    /** The most pieces a Syzygy table holds. */
    const val PIECES = 7

    /** A square below the a1-h8 diagonal, numbered 0 to 27. */
    val MAP_B1H1H7 = IntArray(64)

    /** A square in the a1-d1-d4 triangle, numbered 0 to 9 with the diagonal last. */
    val MAP_A1D1D4 = IntArray(64)

    /** The 462 legal placings of two kings with the first in the a1-d1-d4 triangle. */
    val MAP_KK = Array(10) { IntArray(64) }

    /** `BINOMIAL[k][n]`: the ways of choosing k things from n. */
    val BINOMIAL = Array(6) { LongArray(64) }

    /** A pawn square, a2 to h7, numbered so that the pawn with the highest number is the one the table leads with. */
    val MAP_PAWNS = IntArray(64)

    val LEAD_PAWN_INDEX = Array(6) { LongArray(64) }
    val LEAD_PAWNS_SIZE = Array(6) { LongArray(4) }

    fun rank(square: Int): Int = square ushr 3

    fun file(square: Int): Int = square and 7

    /** Above the a1-h8 diagonal when positive, below it when negative, on it when nought. */
    fun offA1H8(square: Int): Int = rank(square) - file(square)

    private fun touching(first: Int, second: Int): Boolean =
        abs(rank(first) - rank(second)) <= 1 && abs(file(first) - file(second)) <= 1

    init {
        var code = 0
        for (square in 0..63) if (offA1H8(square) < 0) MAP_B1H1H7[square] = code++

        code = 0
        val diagonal = mutableListOf<Int>()
        for (square in 0..27) {
            if (offA1H8(square) < 0 && file(square) <= 3) MAP_A1D1D4[square] = code++
            else if (offA1H8(square) == 0 && file(square) <= 3) diagonal.add(square)
        }
        for (square in diagonal) MAP_A1D1D4[square] = code++

        code = 0
        val bothOnDiagonal = mutableListOf<Pair<Int, Int>>()
        for (index in 0 ..< 10) {
            for (first in 0..27) {
                // Every square outside the triangle also reads as nought, so code nought is b1's.
                if (MAP_A1D1D4[first] != index || (index == 0 && first != 1)) continue

                for (second in 0..63) {
                    when {
                        touching(first, second) -> continue
                        offA1H8(first) == 0 && offA1H8(second) > 0 -> continue
                        offA1H8(first) == 0 && offA1H8(second) == 0 -> bothOnDiagonal.add(index to second)
                        else -> MAP_KK[index][second] = code++
                    }
                }
            }
        }
        for ((index, second) in bothOnDiagonal) MAP_KK[index][second] = code++

        BINOMIAL[0][0] = 1
        for (n in 1 ..< 64) {
            for (k in 0..minOf(5, n)) {
                BINOMIAL[k][n] = (if (k > 0) BINOMIAL[k - 1][n - 1] else 0) + (if (k < n) BINOMIAL[k][n - 1] else 0)
            }
        }

        var available = 47
        for (leadPawns in 1..5) {
            for (file in 0..3) {
                var index = 0L

                for (rank in 1..6) {
                    val square = rank * 8 + file

                    if (leadPawns == 1) {
                        MAP_PAWNS[square] = available--
                        MAP_PAWNS[square xor 7] = available--
                    }

                    LEAD_PAWN_INDEX[leadPawns][square] = index
                    index += BINOMIAL[leadPawns - 1][MAP_PAWNS[square]]
                }

                LEAD_PAWNS_SIZE[leadPawns][file] = index
            }
        }
    }
}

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
    val key: Long

    /** The same material with the colours swapped. Equal to [key] when both sides have the same pieces. */
    val key2: Long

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

        key = Tablebases.pack(white) or (Tablebases.pack(black) shl 20)
        key2 = Tablebases.pack(black) or (Tablebases.pack(white) shl 20)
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
        // After the magic comes a byte of flags saying whether the table has pawns and whether it
        // is split by side to move, both of which the name has already said.
        var at = 5L

        val sides = if (!dtz && key != key2) 2 else 1
        val lastFile = if (hasPawns) 3 else 0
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

        at += at and 1

        for (f in 0..lastFile) for (side in 0 ..< sides) at = setSizes(file, get(side, f), at)

        if (dtz) at = setMap(file, at, lastFile)

        for (f in 0..lastFile) {
            for (side in 0 ..< sides) {
                val d = get(side, f)
                d.sparseIndex = at
                at += d.sparseIndexSize * 6
            }
        }

        for (f in 0..lastFile) {
            for (side in 0 ..< sides) {
                val d = get(side, f)
                d.blockLength = at
                at += d.blockLengthSize * 2
            }
        }

        for (f in 0..lastFile) {
            for (side in 0 ..< sides) {
                at = (at + 0x3F) and 0x3FL.inv()
                val d = get(side, f)
                d.data = at
                at += d.blocks * d.blockSize
            }
        }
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

/**
 * The Syzygy tablebases found in one or more directories, ready to probe.
 *
 * Finding them only lists the directories. Each file is mapped into memory the first time a position needs it, and
 * every mapping belongs to one shared [Arena], so the whole set can be handed to any number of search threads and
 * released in one go by [close]. Nothing may be probed after that, so a caller replacing the set stops its searches
 * first.
 *
 * The file format and the probing follow Ronald de Man's Syzygy tables as Stockfish reads them, in `tbprobe.cpp`.
 */
class Tablebases private constructor(private val arena: Arena, files: List<Pair<TablebaseFile, TablebaseFile?>>) :
    AutoCloseable {

    /** How many material combinations were found, each counted once however many sides it covers. */
    val count: Int = files.size

    /** The most pieces, kings included, in any table found. Nought when there are none. */
    val largest: Int = files.maxOfOrNull { it.first.pieceCount } ?: 0

    private val keys = LongArray(SLOTS)
    private val wdl = arrayOfNulls<TablebaseFile>(SLOTS)
    private val dtz = arrayOfNulls<TablebaseFile>(SLOTS)

    init {
        for ((wdlFile, dtzFile) in files) {
            insert(wdlFile.key, wdlFile, dtzFile)
            if (wdlFile.key2 != wdlFile.key) insert(wdlFile.key2, wdlFile, dtzFile)
        }
    }

    // Open addressing over a plain array, since a probe looks a table up every time and a map
    // keyed on a boxed long would make garbage of every one.
    private fun slot(key: Long): Int = ((key * -0x61c8864680b583ebL) ushr (64 - SLOT_BITS)).toInt()

    private fun insert(key: Long, wdlFile: TablebaseFile, dtzFile: TablebaseFile?) {
        var slot = slot(key)
        while (keys[slot] != 0L && keys[slot] != key) slot = (slot + 1) and (SLOTS - 1)

        keys[slot] = key
        wdl[slot] = wdlFile
        dtz[slot] = dtzFile
    }

    private fun find(key: Long): Int {
        var slot = slot(key)
        while (keys[slot] != 0L) {
            if (keys[slot] == key) return slot
            slot = (slot + 1) and (SLOTS - 1)
        }
        return -1
    }

    internal fun wdl(key: Long): TablebaseFile? = find(key).let { if (it < 0) null else wdl[it] }

    internal fun dtz(key: Long): TablebaseFile? = find(key).let { if (it < 0) null else dtz[it] }

    internal fun segment(file: TablebaseFile): MemorySegment? = file.segment(arena)

    override fun close() = arena.close()

    override fun toString(): String = "$count tablebases of up to $largest pieces"

    companion object {
        private const val SLOT_BITS = 12
        private const val SLOTS = 1 shl SLOT_BITS

        private val NAME = Regex("(K[QRBNP]*vK[QRBNP]*)\\.(rtbw|rtbz)")

        /**
         * The tables in these directories, separated as the platform separates paths: by semicolons on Windows and
         * colons elsewhere. A leading `~` is the home directory. Directories that do not exist are passed over, so a
         * wrong path gives an empty set rather than an error.
         */
        fun open(paths: String): Tablebases {
            val wdlPaths = LinkedHashMap<String, Path>()
            val dtzPaths = HashMap<String, Path>()

            for (entry in paths.split(java.io.File.pathSeparator)) {
                val trimmed = entry.trim()
                if (trimmed.isEmpty()) continue

                val expanded =
                    if (trimmed == "~" || trimmed.startsWith("~/") || trimmed.startsWith("~\\"))
                        System.getProperty("user.home") + trimmed.substring(1)
                    else trimmed

                val directory = Path.of(expanded)
                if (!Files.isDirectory(directory)) continue

                Files.list(directory).use { listing ->
                    listing.forEach { path ->
                        val match = NAME.matchEntire(path.fileName.toString()) ?: return@forEach
                        val name = match.groupValues[1]
                        if (name.length - 1 > SyzygyIndex.PIECES) return@forEach

                        if (match.groupValues[2] == "rtbw") wdlPaths.putIfAbsent(name, path)
                        else dtzPaths.putIfAbsent(name, path)
                    }
                }
            }

            val files =
                wdlPaths.map { (name, path) ->
                    TablebaseFile(name, path, dtz = false) to
                        dtzPaths[name]?.let { TablebaseFile(name, it, dtz = true) }
                }

            return Tablebases(Arena.ofShared(), files)
        }

        /** Pawns, knights, bishops, rooks and queens of one side, four bits each, from a table's name. */
        internal fun pack(counts: IntArray): Long = pack(counts[0], counts[1], counts[2], counts[3], counts[4])

        /**
         * The same from the counts themselves, which is how a probe has them: written once for both, so that the key a
         * table is filed under and the key a position is looked up by cannot be packed two ways.
         */
        private fun pack(pawns: Int, knights: Int, bishops: Int, rooks: Int, queens: Int): Long =
            pawns.toLong() or
                (knights.toLong() shl 4) or
                (bishops.toLong() shl 8) or
                (rooks.toLong() shl 12) or
                (queens.toLong() shl 16)

        /** The material on [board], white's in the low twenty bits and black's above them. */
        internal fun materialKey(board: Board): Long {
            val white =
                pack(
                    board.whitePawns.countOneBits(),
                    board.whiteKnights.countOneBits(),
                    board.whiteBishops.countOneBits(),
                    board.whiteRooks.countOneBits(),
                    board.whiteQueens.countOneBits(),
                )
            val black =
                pack(
                    board.blackPawns.countOneBits(),
                    board.blackKnights.countOneBits(),
                    board.blackBishops.countOneBits(),
                    board.blackRooks.countOneBits(),
                    board.blackQueens.countOneBits(),
                )

            return white or (black shl 20)
        }
    }
}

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
    private fun read(file: TablebaseFile, segment: MemorySegment, key: Long, wdl: Int): Int {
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
