/*
                                * This file is part of Holt, an UCI chess engine written in Kotlin.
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
                                * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
                                * GNU General Public License for more details.
                                *
                                * You should have received a copy of the GNU General Public License
                                * along with this program.  If not, see <https://www.gnu.org/licenses/>.
                                */
package no.bjerkholt.frode.holt.domain

enum class Color(val fen: Char) {
    BLACK('b'),
    WHITE('w');

    companion object {
        fun fromFen(fen: String): Color {
            require(fen.length == 1) { "Invalid fen" }
            return fromFen(fen[0])
        }

        fun fromFen(fen: Char): Color {
            return entries.find { it.fen == fen } ?: throw IllegalArgumentException("Unknown fen: $fen")
        }
    }
}
