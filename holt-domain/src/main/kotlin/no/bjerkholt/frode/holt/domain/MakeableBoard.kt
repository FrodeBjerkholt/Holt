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

interface MakeableBoard : StatefulBoard, Makeable {

    val legalMoves: LegalMoves

    fun make(move: SAN)
}

open class DefaultMakeableBoard : DefaultStatefulBoard(), MakeableBoard {

    private val maker = DefaultMakeable(this)
    private val attackDefendMaps: IncrementalAttackDefendMaps = DefaultIncrementalAttackDefendMaps(this)
    override val legalMoves: IncrementalLegalMoves = IncrementalLegalMoves(this, attackDefendMaps)

    override fun placePiece(piece: Piece, square: Square) {
        super.placePiece(piece, square)
        legalMoves.placePiece(piece, square)
    }

    override fun removePiece(piece: Piece, square: Square) {
        super.removePiece(piece, square)
        legalMoves.removePiece(piece, square)
    }

    override fun make(move: SAN) {
        make(legalMoves.get(move))
        throw IllegalArgumentException("No legal move found for $move. Legal moves are $legalMoves")
    }

    override fun make(move: Move) {
        maker.make(move)
    }

    override fun unmake() {
        maker.unmake()
    }
}
