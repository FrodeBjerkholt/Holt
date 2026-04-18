package no.bjerkholt.frode.holt.movegenerator

import no.bjerkholt.frode.holt.domain.Bitboard
import no.bjerkholt.frode.holt.domain.BitboardArray
import no.bjerkholt.frode.holt.domain.Square
import java.util.*

object Magic {
    private val random = Random()

    fun createMagicLookup(square: Square, mask: Bitboard, valueFunction: ValueFunction): MagicLookup {
        return createMagicLookup(square, mask, findMagic(square, mask, valueFunction), valueFunction)
    }

    fun createMagicLookup(square: Square, mask: Bitboard, magic: Bitboard, valueFunction: ValueFunction): MagicLookup {
        val bitCountInIndex = mask.countOneBits()
        val shirt = 64 - bitCountInIndex
        val permutationCount = 1 shl bitCountInIndex
        val values = BitboardArray(permutationCount)

        for (i in 0..<permutationCount) {
            val blockers = blockersPermutation(i, mask)
            val key = indexOf(blockers, magic, shirt)
            values[key] = valueFunction(square, blockers)
        }

        return MagicLookup(mask, magic, shirt, values)
    }

    private fun findMagic(square: Square, mask: Bitboard, valueFunction: ValueFunction): Bitboard {
        val n = mask.countOneBits()
        val indexSize = 1 shl n
        val shift = 64 - n

        val attacks = BitboardArray(indexSize)
        val b = BitboardArray(indexSize)

        for (i in 0..<indexSize) {
            b[i] = blockersPermutation(i, mask)
            attacks[i] = valueFunction(square, b[i])
        }

        val used = BitboardArray(indexSize)

        for (k in 0..99999999) {
            val magic = randomLongFewBits()

            if (((mask * magic) and -0x100000000000000L).countOneBits() < 6) {
                continue
            }

            used.fill(0L)

            var failed = false
            for (i in 0..<indexSize) {
                val j = indexOf(b[i], magic, shift)
                if (used[j].isEmpty()) used[j] = attacks[i]
                else if (used[j] != attacks[i]) {
                    failed = true
                    break
                }
            }
            if (!failed) return magic
        }
        return Bitboard.empty
    }

    private fun randomLongFewBits(): Bitboard =
        Bitboard((random.nextLong() and random.nextLong() and random.nextLong()).toULong())

    private fun blockersPermutation(iteration: Int, mask: Bitboard): Bitboard {
        var iteration = iteration
        var mask = mask
        var blockers = Bitboard(0UL)

        while (iteration != 0) {
            if ((iteration and 1) != 0) {
                val shift = mask.countTrailingZeroBits()
                blockers = blockers or (1L shl shift)
            }

            iteration = iteration ushr 1
            mask = mask and mask - 1
        }

        return blockers
    }

    private fun indexOf(bitboard: Bitboard, magic: Bitboard, shift: Int): Int = ((bitboard * magic) shr shift).toInt()

    typealias ValueFunction = (Square, Bitboard) -> Bitboard
}

@JvmRecord
data class MagicLookup(val mask: Bitboard, val magic: Bitboard, val shift: Int, val values: BitboardArray) {
    fun lookup(blockers: Bitboard): Bitboard {
        val index = (((blockers and mask) * magic) shr shift).toInt()
        return values[index]
    }
}
