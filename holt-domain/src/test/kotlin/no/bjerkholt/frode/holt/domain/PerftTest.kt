package no.bjerkholt.frode.holt.domain

import io.kotest.core.spec.style.FunSpec
import io.kotest.datatest.withTests
import io.kotest.matchers.equals.shouldEqual


internal class PerftTest : FunSpec({
    withTests(
        nameFn = { "Perft of ${it.first} at depth ${it.second} should generate ${it.third} moves" },
        listOf(
            Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 1, 20L),
            Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 2, 400L),
            Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 3, 8902L),
            Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 4, 197281L),
            Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 5, 4865609L),
            Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 6, 119060324L),
            Triple(FEN("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -"), 7, 3195901860L)
        )
    )
    { (fen, depth, expectedNodes) ->
        val perft = PerftWithChesslib()
        perft.load(fen)
        perft.run(depth) shouldEqual expectedNodes
    }
})
