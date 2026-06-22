package no.bjerkholt.frode.holt.domain

import org.apache.commons.lang3.StringUtils
import com.github.bhlangonijr.chesslib.Board as ChesslibBoard

class Perft : DefaultMakeableBoard() {

    fun run(depth: Int): Long {
        if (depth == 1) {
            return legalMoves.count
        }

        var nodes = 0L

        legalMoves.forEach { move ->
            make(move)
            nodes += run(depth - 1)
            unmake()
        }

        return nodes
    }
}

class ChesslibPerft {

    private val board: ChesslibBoard = ChesslibBoard()

    fun load(fen: FEN) {
        board.loadFromFen(fen.string)
    }

    fun run(depth: Int): Long {
        if (depth == 1) {
            return board.legalMoves().count().toLong()
        }

        var nodes = 0L

        board.legalMoves().forEach { move ->
            board.doMove(move)
            nodes += run(depth - 1)
            board.undoMove()
        }

        return nodes
    }

}


class PerftWithChesslib : DefaultMakeableBoard() {

    private val chesslibBoard: ChesslibBoard = ChesslibBoard()

    fun run(depth: Int): Long {
        chesslibBoard.loadFromFen(toFEN().string)
        return internalRun(depth)
    }

    private fun internalRun(depth: Int): Long {
        if (depth == 1) {
            val chesslibCount = chesslibBoard.legalMoves().count()
            val count = legalMoves.count

            if (chesslibCount.toLong() != count) {
                val chesslibLegalMoves = chesslibBoard.legalMoves()
                chesslibLegalMoves.sortWith { a, b -> a.toString().lowercase().compareTo(b.toString().lowercase()) }

                val moves = legalMoves.sorted()
                println("Chesslib: $chesslibLegalMoves count = $chesslibCount")
                println("Holt    : $moves count = $count")
                println(
                    "Diff: " + StringUtils.difference(
                        chesslibLegalMoves.toString().lowercase(),
                        moves.toString().lowercase()
                    )
                )

                val fen = this.toFEN()
                if (chesslibBoard.fen != fen.string) {
                    println("Chesslib: ${chesslibBoard.fen}")
                    println("Holt:     ${fen.string}")
                }

                if (legalMoves.count != legalMoves.count().toLong()) {
                    println("count=${legalMoves.count} not equal to ${legalMoves.count()} ")
                }

                throw IllegalStateException("$chesslibLegalMoves should equal $moves!");
            }


            return count
        }

        var nodes = 0L

        val chesslibLegalMoves = chesslibBoard.legalMoves()
        chesslibLegalMoves.sortWith { a, b -> a.toString().compareTo(b.toString()) }

        val moves = legalMoves.sorted()

        if (chesslibLegalMoves.toString().lowercase() != moves.toString().lowercase()) {
            println("Chesslib: $chesslibLegalMoves")
            println("Holt    : $moves")
            println("Diff: " + StringUtils.difference(chesslibLegalMoves.toString().lowercase(), moves.toString().lowercase()))

            throw IllegalStateException("$chesslibLegalMoves should equal $moves!");
        }

        moves.forEachIndexed { index, move ->
            val before = toFEN()
//            println("make $move")
            make(move)
            chesslibBoard.doMove(chesslibLegalMoves[index])

            nodes += internalRun(depth - 1)
//            println("unmake $move")
            unmake()
            chesslibBoard.undoMove()

            val after = toFEN()
            if (before != after) {
//                println("move = $move")
//                println("before = $before")
//                println("after = $after")
                throw IllegalStateException("$before should equal $after after making $move!");
            }
        }

        return nodes
    }
}