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
package no.bjerkholt.frode.holt.search

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.equals.shouldEqual

internal class NodeKindTest :
    FunSpec({
        test("a node's kind gives each of its five facts back as it was given, whatever the other four") {
            for (bits in 0 ..< 32) {
                val principal = bits and 1 != 0
                val inCheck = bits and 2 != 0
                val verifying = bits and 4 != 0
                val improving = bits and 8 != 0
                val cutNode = bits and 16 != 0
                val kind = NodeKind.of(principal, inCheck, verifying, improving, cutNode)

                kind.principal shouldEqual principal
                kind.inCheck shouldEqual inCheck
                kind.verifying shouldEqual verifying
                kind.improving shouldEqual improving
                kind.cutNode shouldEqual cutNode
            }
        }

        test("the kind of no node at all says so, and a kind names what it is") {
            NodeKind.NONE.toString() shouldEqual "none"
            NodeKind.NONE.principal shouldEqual false
            NodeKind.NONE.cutNode shouldEqual false
            NodeKind.of(principal = true, inCheck = false, verifying = false, improving = true, cutNode = false)
                .toString() shouldEqual "principal, improving"
        }
    })
