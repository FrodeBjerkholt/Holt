package no.bjerkholt.frode.holt.domain

import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withTests
import io.kotest.matchers.equals.shouldEqual


internal class IncrementalLegalMovesTest : FunSpec({
    withTests(
        nameFn = { "Check that correct moves are generated for fen=${it.first}" },
        listOf(
            Pair(FEN("rnbqkbr1/1ppppppp/B4n2/p7/8/4P3/PPPPNPPP/RNBQK2R w Qq - 0 4"), "[a2a3, a2a4, a6b5, a6b7, a6c4, a6d3, b1a3, b1c3, b2b3, b2b4, c2c3, c2c4, d2d3, d2d4, e1f1, e1g1, e2c3, e2d4, e2f4, e2g1, e2g3, e3e4, f2f3, f2f4, g2g3, g2g4, h1f1, h1g1, h2h3, h2h4]"),
        )
    )
    { (fen, legalMoves) ->
        val board = DefaultMakeableBoard()
        board.load(fen)
// e1g1 mangler
// FEN - skulle ha vært rnbqkbr1/1ppppppp/B4n2/p7/8/4P3/PPPPNPPP/RNBQK2R w KQq - 4 4!

        board.legalMoves.toString() shouldEqual legalMoves
    }
})
