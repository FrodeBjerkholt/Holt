/*
* This file is part of Holt, a UCI chess engine written in Kotlin.
*
* Copyright (c) 2026-2026. Frode Bjerkholt <frode.bjerkholt@gmail.com>.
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
* along with this program. If not, see <https://www.gnu.org/licenses/>.
*/
package no.bjerkholt.frode.holt.search

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.equals.shouldEqual
import no.bjerkholt.frode.holt.core.DefaultChess
import no.bjerkholt.frode.holt.core.Depth
import no.bjerkholt.frode.holt.core.Ending
import no.bjerkholt.frode.holt.core.MoveArray
import no.bjerkholt.frode.holt.core.NonPawnKey
import no.bjerkholt.frode.holt.core.PawnKey
import no.bjerkholt.frode.holt.core.Ply
import no.bjerkholt.frode.holt.core.Polyglot
import no.bjerkholt.frode.holt.core.Score
import no.bjerkholt.frode.holt.core.ScoreArray

/**
 * The search makes a score, a ply, a depth or a node's kind a few times a node, and each of them is an object the
 * moment it is passed through a signature that is not its own. A value class in the signature of a method shows in the
 * compiled method as the number it is, so a method that kept to the types has only numbers in its signature, and one
 * that boxed would have the class itself there.
 */
internal class ValueClassSignatureTest :
    FunSpec({
        val boxed =
            setOf(
                Score::class.java,
                Ply::class.java,
                Depth::class.java,
                ScoreArray::class.java,
                Polyglot::class.java,
                PawnKey::class.java,
                NonPawnKey::class.java,
                Extension::class.java,
                Ending::class.java,
                MoveContext::class.java,
                MoveContextArray::class.java,
                MoveArray::class.java,
                NodeKind::class.java,
                HistoryWeight::class.java,
                PawnBucket::class.java,
                CorrectionKey::class.java,
                RootWindow::class.java,
            )

        fun boxedIn(method: java.lang.reflect.Method): List<Class<*>> =
            (method.parameterTypes.toList() + method.returnType).filter { it in boxed }

        test("the search methods that pass scores, plies and depths take and give them as numbers") {
            listOf(
                    "alphaBeta",
                    "quiescence",
                    "searchChild",
                    "probCut",
                    "reducedFutilityFloor",
                    "reducedFutilityValue",
                    "captureFutilityValue",
                    "reverseFutilityCut",
                    "extensionFor",
                    "nullMoveCutoff",
                    "nullMoveAllowed",
                    "lateMoveLimit",
                    "seePruningAllowed",
                    "reductionFor",
                )
                .forEach { name ->
                    val methods = Search::class.java.declaredMethods.filter { it.name.startsWith(name) }

                    methods.shouldNotBeEmpty()
                    methods.forEach { boxedIn(it) shouldEqual emptyList() }
                }
        }

        test("so do the history tables' teaching, the corrections and the line the search is on") {
            listOf(
                    Histories::class.java to "rewardParentOfFailLow",
                    Histories::class.java to "learnFromTableCutoff",
                    Histories::class.java to "rewardQuietAt",
                    Histories::class.java to "quietHistory",
                    Corrections::class.java to "at",
                    Corrections::class.java to "learn",
                    Corrections::class.java to "latestMoveKey",
                    Corrections::class.java to "latestMovesKey",
                    Path::class.java to "notePlayed",
                    Path::class.java to "earlier",
                )
                .forEach { (owner, name) ->
                    val methods = owner.declaredMethods.filter { it.name.startsWith(name) }

                    methods.shouldNotBeEmpty()
                    methods.forEach { boxedIn(it) shouldEqual emptyList() }
                }
        }

        test("the root takes the window of a pass as the number it is") {
            RootSearch::class
                .java
                .declaredMethods
                .filter { it.name.startsWith("searchRoot") }
                .also { it.shouldNotBeEmpty() }
                .forEach { boxedIn(it) shouldEqual emptyList() }
        }

        test("the tables take depths, scores and keys as numbers too") {
            listOf(
                    TranspositionTable::class.java,
                    HistoryHeuristic::class.java,
                    ContinuationHistory::class.java,
                    PawnHistory::class.java,
                    CorrectionHistory::class.java,
                )
                .flatMap { it.declaredMethods.toList() }
                .filter { method ->
                    listOf("store", "update", "reward", "penalize", "score", "probe", "slotFor", "holds", "correction")
                        .any { method.name.startsWith(it) }
                }
                .also { it.shouldNotBeEmpty() }
                .forEach { boxedIn(it) shouldEqual emptyList() }
        }

        test("the board tells a search how the game has ended as a number") {
            DefaultChess::class
                .java
                .declaredMethods
                .filter { it.name.startsWith("ending") }
                .also { it.shouldNotBeEmpty() }
                .forEach { boxedIn(it) shouldEqual emptyList() }
        }
    })
