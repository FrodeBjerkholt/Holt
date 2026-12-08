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
import java.nio.file.Files
import java.nio.file.Path
import no.bjerkholt.frode.holt.core.Board
import no.bjerkholt.frode.holt.core.File

/**
 * The Syzygy tablebases found in one or more directories, ready to probe.
 *
 * Finding them only lists the directories. Each file is mapped into memory the first time a position needs it, and
 * every mapping belongs to one shared [Arena], so the whole set can be handed to any number of search threads and
 * released in one go by [close]. Nothing may be probed after that, so a caller replacing the set stops its searches
 * first.
 *
 * A file that turns out not to be a table, at its mapping or when a probe falls off it, is given up and the searches
 * go on without it, as if it had never been found; [report] is told the once, so that an engine can pass it on to
 * whoever put the file there. See [TablebaseFile.giveUp].
 *
 * The file format and the probing follow Ronald de Man's Syzygy tables as Stockfish reads them, in `tbprobe.cpp`.
 */
class Tablebases
private constructor(
    private val arena: Arena,
    files: List<Pair<TablebaseFile, TablebaseFile?>>,
    private val report: (String) -> Unit,
) : AutoCloseable {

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
            if (!wdlFile.symmetric) insert(wdlFile.swappedKey, wdlFile, dtzFile)
        }
    }

    // Open addressing over a plain array, since a probe looks a table up every time and a map
    // keyed on a boxed long would make garbage of every one.
    private fun slot(key: MaterialKey): Int = ((key.packed * -0x61c8864680b583ebL) ushr (64 - SLOT_BITS)).toInt()

    private fun insert(key: MaterialKey, wdlFile: TablebaseFile, dtzFile: TablebaseFile?) {
        var slot = slot(key)
        while (keys[slot] != 0L && keys[slot] != key.packed) slot = (slot + 1) and (SLOTS - 1)

        keys[slot] = key.packed
        wdl[slot] = wdlFile
        dtz[slot] = dtzFile
    }

    private fun find(key: MaterialKey): Int {
        var slot = slot(key)
        while (keys[slot] != 0L) {
            if (keys[slot] == key.packed) return slot
            slot = (slot + 1) and (SLOTS - 1)
        }
        return -1
    }

    internal fun wdl(key: MaterialKey): TablebaseFile? = find(key).let { if (it < 0) null else wdl[it] }

    internal fun dtz(key: MaterialKey): TablebaseFile? = find(key).let { if (it < 0) null else dtz[it] }

    internal fun segment(file: TablebaseFile): MemorySegment? = file.segment(arena, report)

    /** Gives [file] up after a probe fell off it, and tells [report]. See [TablebaseFile.giveUp]. */
    internal fun giveUp(file: TablebaseFile, cause: IndexOutOfBoundsException) = file.giveUp(cause, report)

    override fun close() = arena.close()

    override fun toString(): String = "$count tablebases of up to $largest pieces"

    companion object {
        private const val SLOT_BITS = 12
        private const val SLOTS = 1 shl SLOT_BITS

        private val NAME = Regex("(K[QRBNP]*vK[QRBNP]*)\\.(rtbw|rtbz)")

        /**
         * The tables in these directories, separated as the platform separates paths: by semicolons on Windows and
         * colons elsewhere. A leading `~` is the home directory. Directories that do not exist are passed over, so a
         * wrong path gives an empty set rather than an error. [report] is told of a file given up, with why, the first
         * time a search needs it; nothing hears of it unless given.
         */
        fun open(paths: String, report: (String) -> Unit = {}): Tablebases {
            val wdlPaths = LinkedHashMap<String, Path>()
            val dtzPaths = HashMap<String, Path>()

            for (directory in directoriesIn(paths)) {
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

            return Tablebases(Arena.ofShared(), files, report)
        }

        /**
         * The directories [paths] names, separated as the platform separates paths, a leading `~` being the home
         * directory, and those that do not exist left out.
         */
        private fun directoriesIn(paths: String): List<Path> =
            paths
                .split(java.io.File.pathSeparator)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { entry ->
                    if (entry == "~" || entry.startsWith("~/") || entry.startsWith("~\\"))
                        System.getProperty("user.home") + entry.substring(1)
                    else entry
                }
                .map { Path.of(it) }
                .filter { Files.isDirectory(it) }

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
        internal fun materialKey(board: Board): MaterialKey {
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

            return MaterialKey(white, black)
        }
    }
}
