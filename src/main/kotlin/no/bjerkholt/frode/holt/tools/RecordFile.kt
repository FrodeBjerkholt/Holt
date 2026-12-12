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
import java.util.zip.CRC32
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

    /** How many bytes of the positions, the last before where the records reached, their fingerprint is taken of. */
    private const val FINGERPRINT_BYTES = 4096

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
        // Asked before the records are touched: a name mistyped left a file of records with
        // nothing in it beside where the positions were meant to be.
        require(file.isFile) { "no file of positions at ${file.path}" }

        val records = TrainingSet.recordsOf(file)
        val length = file.length()
        val compressed = file.isCompressed

        val before = progressOf(file, records, length, compressed)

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
     * What [records] holds of [file], as its header says, or [NOTHING] where there is no header to believe: none, one
     * of another kind, one whose records are not all there, or one of other positions. Positions that are compressed
     * are believed only if they have not changed, since there is no going on from the middle of them.
     *
     * Other positions are told by the fingerprint of the last bytes the records were made from, which positions that
     * have only grown still have where they were. The length alone took positions written over with others as long for
     * the ones read, and had the tail of longer ones added to records of something else. Positions changed only before
     * those bytes, with them and the length left as they were, are not told; files of positions a generation writes do
     * not change so, and are only added to. A header with a count below nought is no header to believe.
     */
    private fun progressOf(file: File, records: File, length: Long, compressed: Boolean): Progress {
        val (held, fingerprint) = counted(records) ?: return NOTHING

        val usable =
            held.positions >= 0 &&
                held.through >= 0 &&
                records.length() >= TrainingSet.HEADER + held.positions * TrainingSet.RECORD &&
                (held.through == length || (!compressed && held.through < length)) &&
                fingerprint == fingerprintOf(file, held.through)

        return if (usable) held else NOTHING
    }

    /** The CRC of the last [FINGERPRINT_BYTES] of [file] before [through], or of all before it where it is fewer. */
    private fun fingerprintOf(file: File, through: Long): Long {
        val start = (through - FINGERPRINT_BYTES).coerceAtLeast(0)
        val bytes = ByteBuffer.allocate((through - start).toInt())

        FileChannel.open(file.toPath(), StandardOpenOption.READ).use { channel ->
            channel.position(start)
            while (bytes.hasRemaining()) if (channel.read(bytes) < 0) break
        }

        return CRC32().apply { update(bytes.flip()) }.value
    }

    /** What the header of [file] says it holds, and its fingerprint, or null where the file has no header of ours. */
    private fun counted(file: File): Pair<Progress, Long>? {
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

        return if (known) Progress(header.getLong(), header.getLong()) to header.getLong() else null
    }

    /**
     * The start of a file of records that hold [positions], made from [through] bytes of positions whose last bytes
     * have [fingerprint].
     */
    private fun header(positions: Long, through: Long, fingerprint: Long): ByteBuffer =
        buffer(TrainingSet.HEADER.toInt())
            .putLong(TrainingSet.MAGIC)
            .putLong(TrainingSet.RECORD)
            .putLong(positions)
            .putLong(through)
            .putLong(fingerprint)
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

            writeHeader(channel, positions, through, fingerprintOf(file, through))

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
     * Writes the header that says [positions] records came from the first [through] bytes of their positions, whose
     * last bytes have [fingerprint], at the start of [channel], and makes sure it is on the disk. Written last, since
     * a file without one is not read.
     */
    private fun writeHeader(channel: FileChannel, positions: Long, through: Long, fingerprint: Long) {
        val header = header(positions, through, fingerprint)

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
            val ended = byte == '\n'.code

            if (byte >= 0) read++

            if (ended || byte < 0) {
                line.fill(0, length, maxOf(previous, length) + 1)
                // A line that ended in a new line is passed whether or not it was kept, since
                // its bytes are read either way; a last line without one is passed only where
                // it was kept.
                val kept = length > 0 && each(line, length, ended)
                if (ended || kept) through = read
                if (byte < 0) return through

                previous = length
                length = 0
            } else if (byte != '\r'.code && length < PositionLine.MAX_LINE - 1) {
                line[length++] = byte.toByte()
            }
        }
    }
}
