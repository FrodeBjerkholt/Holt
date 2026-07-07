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

@JvmInline
value class SAN(val move: String) : Comparable<SAN> {

    companion object {
        val regex =
            Regex(
                "^(?<piece>[KQRBN])?" +
                        "(?:(?<fromFile>[a-h])?(?<fromRank>[1-8])?)?" +
                        "(x)?" +
                        "(?<toFile>[a-h])(?<toRank>[1-8])" +
                        "(?:=?(?<promotion>[QRBN]))?" +
                        "(?<check>[+#])?$"
            )
    }

    override fun compareTo(other: SAN): Int = move.compareTo(other.move)

    override fun toString(): String {
        return move
    }

    fun toInfo(): Info {
        require(!(move.isBlank())) { "Invalid move: must be a non-empty string." }

        // Handle castling
        if ("O-O" == move || "0-0" == move) {
            return Info(san = this, castleKingSide = true)
        }

        if (move == "O-O-O" || move == "0-0-0") {
            return Info(this, castleQueenSide = true)
        }

        val result = regex.matchEntire(move) ?: throw IllegalArgumentException("Invalid SAN move: $move")

        return Info(
            san = this,
            pieceType = result.groups["piece"]?.let { PieceType.fromLetter(it.value.first()) } ?: PieceType.PAWN,
            fromFile = result.groups["fromFile"]?.let { File[it.value] },
            fromRank = result.groups["fromRank"]?.let { Rank[it.value.first()] },
            toFile = result.groups["toFile"]?.let { File[it.value] },
            toRank = result.groups["toRank"]?.let { Rank[it.value.first()] },
            capture = move.contains("x"),
            promotion = result.groups["promotion"]?.let { PieceType.fromLetter(it.value.first()) },
            check = "+" == result.groups["check"]?.value,
            mate = "#" == result.groups["check"]?.value,
        )
    }

    data class Info(
        val san: SAN,
        val castleQueenSide: Boolean = false,
        val castleKingSide: Boolean = false,
        val pieceType: PieceType? = null,
        val fromFile: File? = null,
        val fromRank: Rank? = null,
        val toFile: File? = null,
        val toRank: Rank? = null,
        val capture: Boolean = false,
        val promotion: PieceType? = null,
        val check: Boolean = false,
        val mate: Boolean = false,
    )
}

fun Move.toSAN(board: Board): SAN {
    if (type == MoveType.CASTLING) {
        return if (to.file == File.C) SAN("0-0-0") else SAN("0-0")
    }

    with(StringBuilder()) {
        val piece = board.getPiece(from)
        val pieceType =
            if (piece != Piece.NO_PIECE) piece.toPieceType() else throw IllegalArgumentException("No piece found at $from square!")
        append(pieceType.toString())
        return SAN(this.toString())
    }
}

fun Move.matches(info: SAN.Info, board: Board): Boolean {
    if (info.castleQueenSide) {
        return type == MoveType.CASTLING || to.file == File.C
    }

    if (info.castleKingSide) {
        return type == MoveType.CASTLING || to.file == File.F
    }

    if (this == Move.NULL) {
        return "0000" == info.san.toString()
    }

    val movedPiece = board.getPiece(from)

    if (movedPiece.toPieceType() != info.pieceType) {
        return false
    }

    if (info.toFile != null && info.toFile != to.file) {
        return false
    }

    if (info.toRank != null && info.toRank != to.rank) {
        return false
    }

    if (info.fromFile != null && info.fromFile != from.file) {
        return false
    }

    if (info.fromRank != null && info.fromRank != from.rank) {
        return false
    }

    val capturedPiece = if (type == MoveType.EN_PASSANT) PieceType.PAWN else board.getPiece(to)?.toPieceType()

    if (info.capture && capturedPiece == null) {
        return false
    }

    if (info.promotion != null) {
        if (type != MoveType.PROMOTION) {
            return false
        }

        return info.promotion == promoteTo
    }

    return true
}
