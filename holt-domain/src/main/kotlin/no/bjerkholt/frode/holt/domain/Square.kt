package no.bjerkholt.frode.holt.domain

import java.util.*

enum class Square {
    A1, B1, C1, D1, E1, F1, G1, H1,
    A2, B2, C2, D2, E2, F2, G2, H2,
    A3, B3, C3, D3, E3, F3, G3, H3,
    A4, B4, C4, D4, E4, F4, G4, H4,
    A5, B5, C5, D5, E5, F5, G5, H5,
    A6, B6, C6, D6, E6, F6, G6, H6,
    A7, B7, C7, D7, E7, F7, G7, H7,
    A8, B8, C8, D8, E8, F8, G8, H8;

    val bitboard = Bitboard(1UL shl ordinal)
    val file: File = File[ordinal % 8]
    val rank: Rank = Rank[ordinal / 8]
    val fen: String = name.lowercase(Locale.getDefault())

    fun isOccupied(bits: Bitboard): Boolean = (bitboard and bits).isNotEmpty()

    fun down(): Square? = if (rank === Rank.ONE) null else squares[ordinal - 8]
    fun up(): Square? = if (rank === Rank.EIGHT) null else squares[ordinal + 8]
    fun left(): Square? = if (file === File.A) null else squares[ordinal - 1]
    fun right(): Square? = if (file === File.H) null else squares[ordinal + 1]

    fun leftDown(): Square? =
        if (file === File.A || rank === Rank.ONE) null else squares[ordinal - 9]

    fun leftUp(): Square? =
        if (file === File.A || rank === Rank.EIGHT) null else squares[ordinal + 7]

    fun rightDown(): Square? =
        if (file === File.H || rank === Rank.ONE) null else squares[ordinal - 7]


    fun rightUp(): Square? =
        if (file === File.H || rank === Rank.EIGHT) null else squares[ordinal + 9]

    fun moveRight(deltaFile: Int): Square? {
        val f: Int = file.ordinal + deltaFile
        return if (f !in 0..7) null else squares[ordinal + deltaFile]
    }

    fun moveUp(deltaRank: Int): Square? {
        val r: Int = rank.ordinal + deltaRank
        return if (r !in 0..7) null else squares[ordinal + 8 * deltaRank]
    }

    fun moveDown(deltaRank: Int): Square? {
        val r: Int = rank.ordinal - deltaRank
        return if (r !in 0..7) null else squares[ordinal - 8 * deltaRank]
    }

    fun move(deltaFile: Int, deltaRank: Int): Square? {
        val f: Int = file.ordinal + deltaFile
        val r: Int = rank.ordinal + deltaRank
        return if (f !in 0..7 || r < 0 || r > 7) null else from(f, r)
    }

    fun trace(operator: (Square) -> Square?): Bitboard {
        var mask = Bitboard()
        var square: Square? = operator(this)
        while (square != null) {
            mask = mask or square.bitboard
            square = operator(square)
        }

        return mask
    }

    fun traceUntilBlockerInclusive(operator: (Square) -> Square?, blockers: Bitboard): Bitboard {
        var mask = Bitboard()
        var square: Square? = operator(this)

        while (square != null) {
            mask = mask or square.bitboard
            if ((square.bitboard and blockers).isNotEmpty()) {
                break
            }
            square = operator(square)
        }

        return mask
    }

    fun traceUntilSecondBlockerInclusive(operator: (Square) -> Square?, blockers: Bitboard): Bitboard {
        var mask = Bitboard()
        var firstBlockerEncountered = false
        var square: Square? = operator(this)

        while (square != null) {
            mask = mask or square.bitboard

            if ((square.bitboard and blockers).isNotEmpty()) {
                if (firstBlockerEncountered) {
                    break
                }
                firstBlockerEncountered = true
            }
            square = operator(square)
        }

        return mask
    }

    fun traceUntilBlockerExclusive(operator: (Square) -> Square?, blockers: Bitboard): Bitboard {
        var mask = Bitboard()
        var square: Square? = operator(this)
        while (square != null) {
            if ((square.bitboard and blockers).isNotEmpty()) {
                break
            }
            mask = mask or square.bitboard
            square = operator(square)
        }

        return mask
    }

    @SafeVarargs
    fun merge(vararg operators: (Square) -> Square?): Bitboard {
        var mask = Bitboard()

        for (operator in operators) {
            val after = operator(this)
            if (after != null) {
                mask = mask or after.bitboard
            }
        }

        return mask
    }

    fun getMoveDirection(other: Square): ((Square) -> Square?)? {
        val df: Int = other.file.ordinal - file.ordinal
        val dr: Int = other.rank.ordinal - rank.ordinal

        if (df == 0) {
            if (dr == 0) {
                return null
            }

            return if (dr > 0) Square::up else Square::down
        }

        if (dr == 0) {
            return if (df > 0) Square::right else Square::left
        }

        if (StrictMath.abs(dr) != StrictMath.abs(df)) {
            return null
        }

        if (df > 0) {
            return if (dr > 0) Square::rightUp else Square::rightDown
        }

        return if (dr > 0) Square::leftUp else Square::leftDown
    }

    companion object {
        val squares = entries.toTypedArray()
        val squaresFromTopLeft: Array<Square> =
            Array(squares.size) {
                val square = squares[it]; squares[(7 - square.rank.ordinal) * 8 + square.file.ordinal]
            };
        private val fenToSquare: Map<String, Square> = squares.associateBy { it.fen }
        val debruijn = arrayOf(
            squares[0], squares[1], squares[48], squares[2], squares[57], squares[49], squares[28], squares[3],
            squares[61], squares[58], squares[50], squares[42], squares[38], squares[29], squares[17], squares[4],
            squares[62], squares[55], squares[59], squares[36], squares[53], squares[51], squares[43], squares[22],
            squares[45], squares[39], squares[33], squares[30], squares[24], squares[18], squares[12], squares[5],
            squares[63], squares[47], squares[56], squares[27], squares[60], squares[41], squares[37], squares[16],
            squares[54], squares[35], squares[52], squares[21], squares[44], squares[32], squares[23], squares[11],
            squares[46], squares[26], squares[40], squares[15], squares[34], squares[20], squares[31], squares[10],
            squares[25], squares[14], squares[19], squares[9], squares[13], squares[8], squares[7], squares[6]
        )

        fun fromFen(fen: String): Square? {
            return fenToSquare[fen]
        }

        fun from(file: File, rank: Rank): Square {
            return squares[rank.ordinal * 8 + file.ordinal]
        }

        fun from(file: Int, rank: Int): Square {
            return squares[rank * 8 + file]
        }

        operator fun get(index: Int): Square = squares[index]

        fun bitboard(vararg squares: Square): Bitboard {
            var mask = Bitboard()
            for (square in squares) {
                mask = mask or square.bitboard
            }
            return mask
        }
    }
}

