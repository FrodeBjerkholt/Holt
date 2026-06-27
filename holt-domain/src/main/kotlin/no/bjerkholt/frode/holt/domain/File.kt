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

import java.util.*

enum class File {
    A,
    B,
    C,
    D,
    E,
    F,
    G,
    H;

    val bitboard: Bitboard = Bitboard(72340172838076673L shl ordinal)
    val letter: Char = name[0].lowercaseChar()

    fun right(delta: Int): File {
        return files[(ordinal + delta) % files.size]
    }

    fun right(): File {
        return files[(ordinal + 1) % files.size]
    }

    companion object {
        private val files: Array<File> = entries.toTypedArray()

        operator fun get(index: Int): File = files[index]

        operator fun get(letter: String?): File? {
            if (letter == null) {
                return null
            }

            return File.valueOf(letter.uppercase(Locale.getDefault()))
        }
    }
}
