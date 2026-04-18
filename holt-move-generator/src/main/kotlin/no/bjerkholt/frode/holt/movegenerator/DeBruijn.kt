package no.bjerkholt.frode.holt.movegenerator

import no.bjerkholt.frode.holt.domain.Bit
import no.bjerkholt.frode.holt.domain.Square

@Suppress("NOTHING_TO_INLINE")
object DeBruijn {

    val magics = intArrayOf(
        0, 1, 48, 2, 57, 49, 28, 3,
        61, 58, 50, 42, 38, 29, 17, 4,
        62, 55, 59, 36, 53, 51, 43, 22,
        45, 39, 33, 30, 24, 18, 12, 5,
        63, 47, 56, 27, 60, 41, 37, 16,
        54, 35, 52, 21, 44, 32, 23, 11,
        46, 26, 40, 15, 34, 20, 31, 10,
        25, 14, 19, 9, 13, 8, 7, 6
    )

    /**
     * @param bit a long to bitscan, should not be zero
     * @return index 0..63
     * @author Charles E. Leiserson
     * Harald Prokop
     * Keith H. Randall
     * "Using de Bruijn Sequences to Index a 1 in a Computer Word"
     */
    inline fun toIndex(bit: Bit): Int = magics[toMagicIndex(bit)]

    inline fun toMagicIndex(bit: Bit): Int = ((bit * 0x03f79d71b4cb0a89L) shr 58).toInt()
}

inline val Bit.index: Int get() = DeBruijn.toIndex(this)
inline val Bit.square: Square get() = Square.debruijn[DeBruijn.toMagicIndex(this)]