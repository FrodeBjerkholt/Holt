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
package no.bjerkholt.frode.holt.core

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual

/** A position prints as a link to the lichess board editor, which is how one is looked at from a log. */
internal class LichessTest :
    FunSpec({
        test("a FEN prints as a link to the board editor with its blanks made underscores") {
            FEN.STARTING_POSITION.toString() shouldEqual
                "https://lichess.org/editor/rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR_w_KQkq_-_0_1"
            Lichess.editorURI(FEN("8/8/8/8/8/8/8/K6k w - -")) shouldEqual
                "https://lichess.org/editor/8/8/8/8/8/8/8/K6k_w_-_-"
        }

        test("a position prints as the link to the position it holds") {
            val position = DefaultPosition()
            position.load(FEN("4k3/8/8/8/8/8/8/4K2R w K - 5 40"))

            position.toString() shouldEqual "https://lichess.org/editor/4k3/8/8/8/8/8/8/4K2R_w_K_-_5_40"
        }
    })
