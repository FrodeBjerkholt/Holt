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
package no.bjerkholt.frode.holt

class Scanner(data: String) : Iterator<String> {
    private val tokens = data.split("\\s+".toRegex())
    private var index = 0

    fun nextInt(): Int = next().toInt()

    fun nextDouble(): Double = next().toDouble()

    fun hasNextInt() = tokens.getOrNull(index)?.toIntOrNull() != null

    override fun next(): String {
        return tokens[index++]
    }

    override fun hasNext(): Boolean {
        return index < tokens.size
    }
}
