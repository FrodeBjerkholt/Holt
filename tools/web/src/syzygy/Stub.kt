/*
 * The tablebase package as the search sees it, with nothing behind it: a browser has no Syzygy files. Measurement
 * scaffolding, December 2026.
 */
package no.bjerkholt.frode.holt.syzygy

import no.bjerkholt.frode.holt.core.Chess
import no.bjerkholt.frode.holt.core.MoveList

class Tablebases private constructor() {
    val largest: Int = 0
    val count: Int = 0
}

class SyzygyProbe(tablebases: Tablebases, position: Chess) {
    val succeeded: Boolean
        get() = false

    fun probeWdl(): Wdl = Wdl.DRAW

    fun probeDtz(): Int = 0

    fun rankRootMoves(moves: MoveList, count: Int, ranks: IntArray): TableRanking = TableRanking.NONE

    companion object {
        const val LOSS = -2
        const val BLESSED_LOSS = -1
        const val DRAW = 0
        const val CURSED_WIN = 1
        const val WIN = 2
        const val MAX_DTZ = 1000
    }
}

value class TableRanking(val id: Int) {
    companion object {
        val NONE = TableRanking(0)
        val BY_DTZ = TableRanking(1)
        val BY_WDL = TableRanking(2)
    }
}
