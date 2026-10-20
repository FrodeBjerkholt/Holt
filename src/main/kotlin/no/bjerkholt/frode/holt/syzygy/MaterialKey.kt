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
package no.bjerkholt.frode.holt.syzygy

/**
 * The pieces each side has besides its king, which is what a Syzygy table is named for and what a position looks its
 * table up by: pawns, knights, bishops, rooks and queens, four bits a count, white's in the low twenty bits and
 * black's above them. See [Tablebases.materialKey].
 *
 * A table is written for one side as white, and filed under its material both as written and with the colours swapped,
 * so that a position with the colours the other way round finds it too. Nought, where neither side has a piece besides
 * its king, is never a table's, which is why the tables can use it for an empty slot.
 */
@JvmInline
internal value class MaterialKey(val packed: Long) {

    /** The key for [white]'s pieces and [black]'s, each packed as [Tablebases.pack] packs one side. */
    constructor(white: Long, black: Long) : this(white or (black shl 20))
}
