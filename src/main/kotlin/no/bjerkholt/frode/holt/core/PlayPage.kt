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

/**
 * A position is printed as a link to the play page of Holt's website, which takes a FEN in its query and sets the
 * board up from it, so that a position in a log or a test's report is looked at with a click. The blanks of the FEN
 * are written as plus signs, which the page reads back as blanks, and the slashes stay, so the link is readable as it
 * is.
 */
object PlayPage {
    const val URL = "https://frodebjerkholt.github.io/Holt/play.html"

    fun uri(fen: FEN) = "$URL?fen=${fen.string.replace(' ', '+')}"
}
