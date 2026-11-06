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

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.Locale
import java.util.SplittableRandom
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Puts the first [count] numbers of this array in an order drawn by [below], which answers a number from nought up to
 * the one it is given, every order being as likely as every other: Fisher and Yates' shuffle, from the end.
 *
 * Written once for the trainer's blocks and the shuffle's files, which draw from different generators. Inline, so that
 * [below] is the generator called in place rather than an object made for it, and the generator is asked the same
 * numbers in the same order as by the loops this took the place of, which leaves every shuffle as it was.
 */
internal inline fun IntArray.shuffleFirst(count: Int, below: (Int) -> Int) {
    for (i in count - 1 downTo 1) {
        val j = below(i + 1)
        val kept = this[i]

        this[i] = this[j]
        this[j] = kept
    }
}

/**
 * Writes the positions of a [TrainingSet] to a file of records in an order that is a shuffle of all of them, except
 * for the last few, which are left where they are.
 *
 * The pile lies in the order it was played: a generation after a generation, a game after a game. Cut into blocks, as
 * [Trainer.shuffleSliding] does, a block is then a slice of one generation and a few thousand games, and a batch drawn
 * from a few dozen of them is not a sample of the pile however they are mixed: teaching from them left the error over
 * the positions held back 0.0007 above what a shuffle of the whole pile left. A shuffle of the whole pile is a random
 * read of every position, which a pile larger than memory cannot give. So the pile is shuffled once, on the disk, and
 * the teaching reads the result a block at a time, each block being a sample of all of it.
 *
 * It is done in two passes, neither of which reads at random. The first goes through the positions in order and
 * appends each to one of a few dozen files chosen by chance, so that each position has the same chance of being in any
 * of them. The second shuffles every file in memory and writes it to its place in the output, one after another. Every
 * order of the positions is as likely as every other.
 *
 * [shuffle] leaves the last positions where they are. The trainer holds the last fiftieth of the positions back to
 * measure with, and if the same are held back from the shuffled pile, a network taught from it can be read against one
 * taught from the pile as it lay.
 */
object Shuffle {
    /** About how many bytes of records go into a file of the first pass, which the second reads into memory. */
    const val BUCKET_BYTES = 256L shl 20

    /**
     * How many bytes are read or written at a time out of an array. A channel given a bigger array than this copies it
     * through a buffer of the same size, and Windows refuses one of a few hundred megabytes with "not enough system
     * resources", which stopped the second pass on the first pile it was given.
     */
    private const val IO = 1 shl 22

    /** The bytes of one record, as an Int, which is how arrays are counted. */
    private const val RECORD = TrainingSet.RECORD.toInt()

    /** How many records are collected for a file before they are written to it: as many as fill 64 KiB. */
    private const val CHUNK = (1 shl 16) / RECORD

    /** Progress is told every 2 to the 26th position, some sixty seven million, as the first pass scatters them. */
    private const val REPORT_MASK = (1 shl 26) - 1

    /**
     * The seed a bucket of [seed]'s shuffle draws its order from: one of its own, so that how a file comes out does
     * not depend on which thread comes to it first, and none of them the seed itself.
     */
    private fun bucketSeed(seed: Long, bucket: Int): Long = seed * 31 + bucket + 1

    /**
     * Shuffles all but the last [keep] positions of [set] into [output], a file named with the [TrainingSet.SUFFIX]
     * that the trainer takes as records already, using [threads] threads for the second pass and drawing everything
     * from [seed], so that the same pile and seed give the same file. The pieces of the first pass are kept in a
     * folder beside the output and removed again. [said] is told how far it has got.
     */
    fun shuffle(
        set: TrainingSet,
        output: File,
        keep: Int,
        seed: Long,
        threads: Int = 4,
        bucketBytes: Long = BUCKET_BYTES,
        said: (String) -> Unit = {},
    ) {
        require(output.name.endsWith(TrainingSet.SUFFIX)) { "the output is to be named ...${TrainingSet.SUFFIX}" }
        require(keep in 0..set.size) { "cannot keep $keep of ${set.size} positions" }

        val folder = File(output.path + ".buckets")

        folder.mkdirs()

        Shuffling(set, set.size - keep, folder, bucketBytes, seed, threads, said).writeTo(output)

        folder.delete()
    }

    /**
     * One shuffle, of the first [shuffled] positions of [set], through files of about [bucketBytes] each in [folder],
     * everything drawn from [seed] and the second pass run on [threads] threads, with [said] told how far it has got.
     *
     * What the two passes share is held here rather than handed from one to the other: the files, how many records
     * each of them got, and where each begins in the output.
     */
    private class Shuffling(
        private val set: TrainingSet,
        private val shuffled: Int,
        folder: File,
        bucketBytes: Long,
        private val seed: Long,
        private val threads: Int,
        private val said: (String) -> Unit,
    ) {
        private val buckets = maxOf(1L, (shuffled.toLong() * RECORD + bucketBytes - 1) / bucketBytes).toInt()
        private val files = Array(buckets) { File(folder, "bucket-$it") }

        /** How many records each file got, counted by the first pass. */
        private val counts = IntArray(buckets)

        /**
         * Where each bucket begins in the output, in records: where the ones before it end. Known after the first
         * pass.
         */
        private val starts = LongArray(buckets + 1)

        /** The two passes, then the positions kept as they were, then the header. */
        fun writeTo(output: File) {
            scatter()

            said("%,d positions scattered over %d files".format(Locale.ROOT, shuffled, buckets))

            for (bucket in 0 ..< buckets) starts[bucket + 1] = starts[bucket] + counts[bucket]

            RandomAccessFile(output, "rw").use { file ->
                val channel = file.channel

                file.setLength(TrainingSet.HEADER + set.size.toLong() * RECORD)

                shuffleBuckets(channel)

                said("%d files shuffled and written".format(Locale.ROOT, buckets))

                copyTail(channel)

                // The header last, as for the records written from text: a file without one is not
                // read.
                RecordFile.writeHeader(channel, set.size.toLong(), 0)
            }
        }

        /**
         * The first pass: every one of the first [shuffled] positions of [set] to one of [files] by chance, drawn from
         * [seed], counting how many each of them gets.
         */
        private fun scatter() {
            val random = SplittableRandom(seed)
            val pending = Array(buckets) { ByteArray(CHUNK * RECORD) }
            val filled = IntArray(buckets)
            val channels = Array(buckets) { FileChannel.open(files[it].toPath(), *WRITING) }

            fun flush(bucket: Int) {
                val chunk = ByteBuffer.wrap(pending[bucket], 0, filled[bucket] * RECORD)

                while (chunk.hasRemaining()) channels[bucket].write(chunk)

                filled[bucket] = 0
            }

            for (position in 0 ..< shuffled) {
                val bucket = random.nextInt(buckets)

                set.copy(position, pending[bucket], filled[bucket] * RECORD)
                counts[bucket]++

                if (++filled[bucket] == CHUNK) flush(bucket)

                if ((position and REPORT_MASK) == REPORT_MASK)
                    said("%,d positions scattered".format(Locale.ROOT, position + 1))
            }

            for (bucket in 0 ..< buckets) {
                flush(bucket)
                channels[bucket].close()
            }
        }

        /** The second pass: every bucket shuffled, on [threads] threads, and written to its place in [channel]. */
        private fun shuffleBuckets(channel: FileChannel) {
            val pool = Executors.newFixedThreadPool(threads)

            try {
                pool
                    .invokeAll(
                        files.indices.map { bucket ->
                            Callable {
                                val position = TrainingSet.HEADER + starts[bucket] * TrainingSet.RECORD
                                val records = readAll(files[bucket], counts[bucket])

                                // Each bucket draws from its own stream, so that the file does not
                                // depend on which thread comes to it first.
                                writeAt(
                                    channel,
                                    position,
                                    permuted(records, counts[bucket], SplittableRandom(bucketSeed(seed, bucket))),
                                )

                                files[bucket].delete()
                            }
                        }
                    )
                    .forEach { it.get() }
            } finally {
                pool.shutdown()
            }
        }

        /** The positions kept where they were: the ones of [set] after the first [shuffled], copied to [channel]. */
        private fun copyTail(channel: FileChannel) {
            val tail = ByteArray(CHUNK * RECORD)
            var at = TrainingSet.HEADER + shuffled.toLong() * RECORD
            var position = shuffled

            while (position < set.size) {
                val here = minOf(CHUNK, set.size - position)

                for (i in 0 ..< here) set.copy(position + i, tail, i * RECORD)

                val whole = ByteBuffer.wrap(tail, 0, here * RECORD)

                while (whole.hasRemaining()) at += channel.write(whole, at)

                position += here
            }
        }
    }

    /** The [count] records that [file] holds, read whole. */
    private fun readAll(file: File, count: Int): ByteArray {
        val records = ByteArray(count * RECORD)

        FileChannel.open(file.toPath(), StandardOpenOption.READ).use { input ->
            var from = 0

            while (from < records.size) {
                val got = input.read(ByteBuffer.wrap(records, from, minOf(IO, records.size - from)))

                check(got >= 0) { "${file.name} is shorter than its count" }
                from += got
            }
        }

        return records
    }

    /** The [count] [records] in the order [chance] draws, every order being as likely as every other. */
    private fun permuted(records: ByteArray, count: Int, chance: SplittableRandom): ByteArray {
        val order = IntArray(count) { it }

        order.shuffleFirst(count) { chance.nextInt(it) }

        val shuffled = ByteArray(count * RECORD)

        for (i in 0 ..< count) System.arraycopy(records, order[i] * RECORD, shuffled, i * RECORD, RECORD)

        return shuffled
    }

    /** Writes [bytes] to [channel] from [position] on, a few megabytes at a time. See [IO]. */
    private fun writeAt(channel: FileChannel, position: Long, bytes: ByteArray) {
        var from = 0
        var at = position

        while (from < bytes.size) {
            val put = channel.write(ByteBuffer.wrap(bytes, from, minOf(IO, bytes.size - from)), at)

            from += put
            at += put
        }
    }

    private val WRITING =
        arrayOf(StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)
}

/**
 * Shuffles a pile once, on the disk: `RunShuffle <positions> <output> [seed] [keep=N]`, where the positions may be
 * several files with commas between them, as for `RunTrainer`, and the output is named `<name>.records`, which
 * `RunTrainer` takes in place of positions. The last `keep` positions, by default the last fiftieth, which the trainer
 * holds back, stay where they are; see [Shuffle].
 */
fun runShuffle(args: Array<String>) {
    val line = CommandLine(args, prefixes = listOf(KEEP))

    if (line.tooFew(2, USAGE)) return

    val keep = line.int(KEEP)
    val plain = line.positional
    val started = System.nanoTime()
    val set = TrainingSet.read(plain[0].split(',').map { File(it) }) { println(it) }
    val kept = keep ?: (set.size / HELD_BACK)
    val seed = line.long(2, "seed", 1L)

    println(
        "%,d positions read in %.0f s, the last %,d kept as they are"
            .format(Locale.ROOT, set.size, seconds(started), kept)
    )

    Shuffle.shuffle(set, File(plain[1]), kept, seed) {
        println("%s, %.0f s".format(Locale.ROOT, it, seconds(started)))
    }

    set.close()
    println("shuffled in %.0f s".format(Locale.ROOT, seconds(started)))
}

private const val KEEP = "keep="

private const val USAGE = "RunShuffle <positions> <output.records> [seed] [keep=N]"
