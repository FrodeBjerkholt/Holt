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

import io.kotest.engine.stable.IsStableType
import java.util.regex.Matcher
import java.util.regex.Pattern

@JvmInline
@IsStableType
value class SAN(val move: String) : Comparable<SAN> {

    companion object {
        val pattern: Pattern =
            Pattern.compile(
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

        val matcher: Matcher = pattern.matcher(move)

        require(matcher.matches()) { "Invalid SAN move: $move" }

        return Info(
            san = this,
            pieceType = matcher.group("piece")?.let { PieceType.fromLetter(it.first()) } ?: PieceType.PAWN,
            fromFile = matcher.group("fromFile")?.let { File[it] },
            fromRank = matcher.group("fromRank")?.let { Rank[it.first()] },
            toFile = matcher.group("toFile")?.let { File[it] },
            toRank = matcher.group("toRank")?.let { Rank[it.first()] },
            capture = move.contains("x"),
            promotion = matcher.group("promotion")?.let { PieceType.fromLetter(it.first()) },
            check = "+" == matcher.group("check"),
            mate = "#" == matcher.group("check"),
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
        val pieceType = board.getPiece(from)?.type ?: throw IllegalArgumentException("No piece found at $from square!")

        if (pieceType != PieceType.PAWN) {
            append(pieceType.letter)
        }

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

    if (movedPiece?.type !== info.pieceType) {
        return false
    }

    if (info.toFile != null && info.toFile !== to.file) {
        return false
    }

    if (info.toRank != null && info.toRank !== to.rank) {
        return false
    }

    if (info.fromFile != null && info.fromFile !== from.file) {
        return false
    }

    if (info.fromRank != null && info.fromRank !== from.rank) {
        return false
    }

    val capturedPiece = if (type == MoveType.EN_PASSANT) PieceType.PAWN else board.getPiece(to)?.type

    if (info.capture && capturedPiece == null) {
        return false
    }

    if (info.promotion != null) {
        if (type != MoveType.PROMOTION) {
            return false
        }

        return info.promotion === promoteTo
    }

    return true
}
