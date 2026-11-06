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
package no.bjerkholt.frode.holt.tools

import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * Whether this file of positions is compressed, which its name says: [DataGen] writes one so when asked for a name
 * ending in `.gz`, and the records are read from one so when they find it.
 */
internal val File.isCompressed: Boolean
    get() = name.endsWith(".gz")

/**
 * The file of records that sits beside a file of positions, and how it is kept up to date with it. See [TrainingSet]
 * for what a record holds and [PositionLine] for how a line of positions becomes one.
 */
internal object RecordFile {

    /**
     * How far a file of records has got: how many records it holds, and how many bytes of the positions they came
     * from. And, for what one reading added, how many lines it passed over for not being lines of positions, which no
     * header keeps.
     */
    private class Progress(val positions: Long, val through: Long, val skipped: Long = 0)

    /** Records that are not there yet: none, and none of the positions read. */
    private val NOTHING = Progress(0, 0)

    /** How many records are gathered before they are written out, which is near a megabyte of them. */
    private const val OUTPUT_RECORDS = 32_768

    /** How many bytes of positions are read ahead at a time. */
    private const val INPUT_BUFFER = 1 shl 20

    /** How many bytes the unpacking of compressed positions reads at a time. */
    private const val GZIP_BUFFER = 1 shl 16

    /** A buffer of [bytes] that writes its numbers the way a record has them, low byte first. */
    fun buffer(bytes: Int): ByteBuffer = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN)

    /**
     * Brings the records of [file] up to date and returns how many there are.
     *
     * Only whole lines are turned into records, and the header says how far into the positions the last of them
     * reached, so that a file caught while it is being written to is gone on with from there the next time. The header
     * is written last: records a run was stopped in the middle of are past what it counts, and are written over.
     * Compressed positions cannot be gone on with, and are read again from the start when they have changed.
     */
    fun upToDate(file: File, said: (String) -> Unit): Long {
        val records = TrainingSet.recordsOf(file)

        if (records == file) return holds(file)

        val length = file.length()
        val compressed = file.isCompressed

        val before = progressOf(records, length, compressed)

        if (before.through == length && records.length() >= TrainingSet.HEADER) return before.positions

        val now = append(file, records, before, length, compressed)

        said(
            "%s: %,d positions, %,d of them new to %s"
                .format(Locale.ROOT, file.name, now.positions, now.positions - before.positions, records.name) +
                if (now.skipped > 0) ", %,d lines passed over as not positions".format(Locale.ROOT, now.skipped)
                else ""
        )

        return now.positions
    }

    /**
     * What [records] holds of its positions, as its header says, or [NOTHING] where there is no header to believe:
     * none, one of another kind, or one whose records are not all there. Positions that are compressed are believed
     * only if they have not changed, since there is no going on from the middle of them.
     */
    private fun progressOf(records: File, length: Long, compressed: Boolean): Progress {
        val held = counted(records) ?: return NOTHING

        val usable =
            records.length() >= TrainingSet.HEADER + held.positions * TrainingSet.RECORD &&
                (held.through == length || (!compressed && held.through < length))

        return if (usable) held else NOTHING
    }

    /** What the header of [file] says it holds, or null where the file has no header of ours. */
    private fun counted(file: File): Progress? {
        if (file.length() < TrainingSet.HEADER) return null

        val header = buffer(TrainingSet.HEADER.toInt())

        FileChannel.open(file.toPath(), StandardOpenOption.READ).use { channel ->
            while (header.hasRemaining()) if (channel.read(header) < 0) break
        }

        header.flip()

        val known =
            header.remaining() == TrainingSet.HEADER.toInt() &&
                header.getLong() == TrainingSet.MAGIC &&
                header.getLong() == TrainingSet.RECORD

        return if (known) Progress(header.getLong(), header.getLong()) else null
    }

    /** The positions in [file], which is itself a file of records, as [Shuffle] writes one, and so has none to add. */
    private fun holds(file: File): Long {
        val held = requireNotNull(counted(file)) { "${file.name} is not a file of records" }

        require(file.length() >= TrainingSet.HEADER + held.positions * TrainingSet.RECORD) {
            "${file.name} holds fewer records than it says"
        }

        return held.positions
    }

    /** The start of a file of records that hold [positions], made from [through] bytes of positions. */
    fun header(positions: Long, through: Long): ByteBuffer =
        buffer(TrainingSet.HEADER.toInt())
            .putLong(TrainingSet.MAGIC)
            .putLong(TrainingSet.RECORD)
            .putLong(positions)
            .putLong(through)
            .flip()

    /**
     * Turns the lines of [file] that [before] has not reached into records, after the ones it has, and writes the
     * header last. Returns how far the records have got.
     */
    private fun append(file: File, records: File, before: Progress, length: Long, compressed: Boolean): Progress {
        var positions = before.positions
        var skipped = 0L

        RandomAccessFile(records, "rw").use { output ->
            val channel = output.channel
            val out = buffer(TrainingSet.RECORD.toInt() * OUTPUT_RECORDS)

            output.setLength(TrainingSet.HEADER + positions * TrainingSet.RECORD)
            channel.position(TrainingSet.HEADER + positions * TrainingSet.RECORD)

            val read =
                openFrom(file, if (compressed) 0L else before.through, length, compressed).use {
                    scan(it) { line, size, ended ->
                        val kept = ended || PositionLine.isWhole(line, size)

                        if (kept) {
                            if (!out.hasRemaining()) flush(out, channel)

                            // A line that is not one of positions is passed over and counted, with
                            // whatever of a record it got as far as taken back, rather than ending
                            // the reading of the billions around it.
                            val at = out.position()

                            try {
                                PositionLine.parse(line, out)
                                positions++
                            } catch (notPositions: IllegalArgumentException) {
                                out.position(at)
                                skipped++
                            } catch (unended: IndexOutOfBoundsException) {
                                // A bar or a space looked for and not there; see
                                // PositionLine.indexOf.
                                out.position(at)
                                skipped++
                            }
                        }

                        kept
                    }
                }

            flush(out, channel)

            val through = if (compressed) length else before.through + read

            writeHeader(channel, positions, through)

            return Progress(positions, through, skipped)
        }
    }

    /**
     * [file] read from [start] up to [length], unpacked where it is [compressed]. No further than the file reached
     * when it was looked at, so that what is written to it meanwhile is left for the next time whole.
     */
    private fun openFrom(file: File, start: Long, length: Long, compressed: Boolean): BufferedInputStream {
        val input = file.inputStream()
        input.channel.position(start)

        val bounded = Bounded(input, length - start)

        return if (compressed) BufferedInputStream(GZIPInputStream(bounded, GZIP_BUFFER), INPUT_BUFFER)
        else BufferedInputStream(bounded, INPUT_BUFFER)
    }

    /** Writes what [out] holds to [channel] and empties it. */
    private fun flush(out: ByteBuffer, channel: FileChannel) {
        out.flip()
        while (out.hasRemaining()) channel.write(out)
        out.clear()
    }

    /**
     * Writes the header that says [positions] records came from the first [through] bytes of their positions at the
     * start of [channel], and makes sure it is on the disk. Written last, by this file's reading and by the shuffle
     * alike, since a file without one is not read.
     */
    fun writeHeader(channel: FileChannel, positions: Long, through: Long) {
        val header = header(positions, through)

        channel.position(0)
        while (header.hasRemaining()) channel.write(header)
        channel.force(true)
    }

    /** A stream that ends after [left] bytes of [stream], whatever more there is. */
    private class Bounded(private val stream: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int {
            if (left <= 0) return -1

            return stream.read().also { if (it >= 0) left-- }
        }

        override fun read(bytes: ByteArray, from: Int, count: Int): Int {
            if (left <= 0) return -1

            return stream.read(bytes, from, minOf(count.toLong(), left).toInt()).also { if (it > 0) left -= it }
        }

        override fun close() = stream.close()
    }

    /**
     * Hands [each] every line of [stream] that has anything on it, with its length and whether it ended in a new line,
     * which the last may not, and returns how many bytes of the stream the lines it kept came to: everything up to the
     * last new line, and the rest as well where [each] kept a last line that had none. The array is reused, and is
     * nought from the end of the line on, whatever a longer line before it left there, so that reading a line cannot
     * run on into another.
     */
    private inline fun scan(stream: InputStream, each: (ByteArray, Int, Boolean) -> Boolean): Long {
        val line = ByteArray(PositionLine.MAX_LINE)
        var length = 0
        var previous = 0
        var read = 0L
        var through = 0L

        while (true) {
            val byte = stream.read()

            if (byte < 0) {
                line.fill(0, length, maxOf(previous, length) + 1)
                if (length > 0 && each(line, length, false)) through = read

                return through
            }

            read++

            if (byte == '\n'.code) {
                line.fill(0, length, maxOf(previous, length) + 1)
                if (length > 0) each(line, length, true)

                through = read
                previous = length
                length = 0
            } else if (byte != '\r'.code && length < PositionLine.MAX_LINE - 1) {
                line[length++] = byte.toByte()
            }
        }
    }
}
