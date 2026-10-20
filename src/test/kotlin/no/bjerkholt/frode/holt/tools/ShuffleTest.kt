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

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.equals.shouldEqual
import io.kotest.matchers.equals.shouldNotEqual
import io.kotest.matchers.string.shouldContain
import java.io.File

internal class ShuffleTest :
    FunSpec({
        val record = TrainingSet.RECORD.toInt()

        /** The records of a set, each as the bytes it is kept in. */
        fun recordsOf(set: TrainingSet): List<List<Byte>> =
            List(set.size) { position -> ByteArray(record).also { set.copy(position, it, 0) }.toList() }

        /** The records of a file of them. */
        fun recordsIn(file: File): List<List<Byte>> {
            val bytes = file.readBytes()
            val from = TrainingSet.HEADER.toInt()

            return List((bytes.size - from) / record) { bytes.slice(from + it * record ..< from + (it + 1) * record) }
        }

        /** The set shuffled, about two hundred positions to a bucket, into a file that is cleared away after. */
        fun shuffled(set: TrainingSet, keep: Int, seed: Long, threads: Int = 3): File {
            val file = File.createTempFile("holt-shuffled", TrainingSet.SUFFIX).also { it.deleteOnExit() }

            Shuffle.shuffle(set, file, keep, seed, threads, bucketBytes = 200L * record)

            return file
        }

        test("a shuffled pile is every position once, in an order that is not the one it lay in") {
            val set = TrainingSet.of(materialLines(3000, seed = 21))
            val before = recordsOf(set)
            val after = recordsIn(shuffled(set, keep = 0, seed = 1))

            after.size shouldEqual 3000
            after.sortedBy { it.toString() } shouldEqual before.sortedBy { it.toString() }
            after shouldNotEqual before
        }

        test("every stretch of a shuffled pile is a sample of all of it, not a slice") {
            val set = TrainingSet.of(materialLines(3000, seed = 22))
            val before = recordsOf(set)
            val where = before.withIndex().associate { (at, bytes) -> bytes to at }
            val after = recordsIn(shuffled(set, keep = 0, seed = 2))

            // The first three hundred came from the whole of the file, in tenths of it.
            val tenths = after.take(300).map { where.getValue(it) / 300 }.toSet()

            tenths.size shouldBeGreaterThan 8
        }

        test("the positions that are kept stay where they were, at the end") {
            val set = TrainingSet.of(materialLines(1000, seed = 23))
            val before = recordsOf(set)
            val after = recordsIn(shuffled(set, keep = 150, seed = 3))

            after.takeLast(150) shouldEqual before.takeLast(150)
            after.take(850).sortedBy { it.toString() } shouldEqual before.take(850).sortedBy { it.toString() }
            after.take(850) shouldNotEqual before.take(850)
        }

        test("the same pile and seed give the same file, another seed another") {
            val set = TrainingSet.of(materialLines(1500, seed = 24))
            val first = shuffled(set, keep = 30, seed = 5, threads = 1)

            shuffled(set, keep = 30, seed = 5, threads = 4).readBytes().toList() shouldEqual first.readBytes().toList()
            shuffled(set, keep = 30, seed = 6).readBytes().toList() shouldNotEqual first.readBytes().toList()
        }

        test(
            "a pile that is all kept, one that is none, and one that fits a single bucket are written as they should be"
        ) {
            val set = TrainingSet.of(materialLines(120, seed = 25))
            val before = recordsOf(set)

            recordsIn(shuffled(set, keep = 120, seed = 1)) shouldEqual before
            recordsIn(shuffled(set, keep = 0, seed = 1)).sortedBy { it.toString() } shouldEqual
                before.sortedBy { it.toString() }

            TrainingSet.of(materialLines(1, seed = 26)).let { one ->
                recordsIn(shuffled(one, keep = 0, seed = 1)) shouldEqual recordsOf(one)
            }
        }

        test("the file is records the trainer reads as they are, and the pieces of the first pass are cleared away") {
            val lines = materialLines(800, seed = 27)
            val set = TrainingSet.of(lines)
            val file = shuffled(set, keep = 16, seed = 7)

            File(file.path + ".buckets").exists() shouldEqual false

            TrainingSet.read(file).use { read ->
                read.size shouldEqual 800
                (0 ..< 800).map { read.score(it) }.sorted() shouldEqual (0 ..< 800).map { set.score(it) }.sorted()
                (784 ..< 800).map { read.score(it) } shouldEqual (784 ..< 800).map { set.score(it) }
            }
        }

        test("a file that is not records is refused, and so is one that has lost some") {
            val set = TrainingSet.of(materialLines(300, seed = 28))
            val file = shuffled(set, keep = 0, seed = 1)
            val rubbish = File.createTempFile("holt-rubbish", TrainingSet.SUFFIX).also { it.deleteOnExit() }

            rubbish.writeText("this is not a file of records, whatever it is called, and it is longer than a header")
            shouldThrow<IllegalArgumentException> { TrainingSet.read(rubbish) }.message shouldContain
                "not a file of records"

            val cut = File.createTempFile("holt-cut", TrainingSet.SUFFIX).also { it.deleteOnExit() }
            cut.writeBytes(file.readBytes().copyOf(TrainingSet.HEADER.toInt() + 100 * record))
            shouldThrow<IllegalArgumentException> { TrainingSet.read(cut) }.message shouldContain "fewer records"

            shouldThrow<IllegalArgumentException> { Shuffle.shuffle(set, File("elsewhere.txt"), 0, 1) }
        }
    })
