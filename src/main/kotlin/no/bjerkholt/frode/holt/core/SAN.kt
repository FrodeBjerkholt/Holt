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

        // A castle that gives check or mate carries the mark as any other move does, and the mark
        // says nothing of which castle it is.
        val mark = move.last().takeIf { it == '+' || it == '#' }
        val castle = if (mark == null) move else move.dropLast(1)

        if (castle == "O-O" || castle == "0-0") {
            return Info(san = this, castleKingSide = true, check = mark == '+', mate = mark == '#')
        }

        if (castle == "O-O-O" || castle == "0-0-0") {
            return Info(san = this, castleQueenSide = true, check = mark == '+', mate = mark == '#')
        }

        val result = regex.matchEntire(move) ?: throw IllegalArgumentException("Invalid SAN move: $move")

        return Info(
            san = this,
            pieceType = result.groups["piece"]?.let { PieceType.fromLetter(it.value.first()) } ?: PieceType.PAWN,
            fromFile = result.groups["fromFile"]?.let { File[it.value] } ?: File.NONE,
            fromRank = result.groups["fromRank"]?.let { Rank[it.value.first()] } ?: Rank.NONE,
            toFile = result.groups["toFile"]?.let { File[it.value] } ?: File.NONE,
            toRank = result.groups["toRank"]?.let { Rank[it.value.first()] } ?: Rank.NONE,
            capture = move.contains("x"),
            promotion = result.groups["promotion"]?.let { PieceType.fromLetter(it.value.first()) } ?: PieceType.NONE,
            check = "+" == result.groups["check"]?.value,
            mate = "#" == result.groups["check"]?.value,
        )
    }

    data class Info(
        val san: SAN,
        val castleQueenSide: Boolean = false,
        val castleKingSide: Boolean = false,
        val pieceType: PieceType = PieceType.NONE,
        val fromFile: File = File.NONE,
        val fromRank: Rank = Rank.NONE,
        val toFile: File = File.NONE,
        val toRank: Rank = Rank.NONE,
        val capture: Boolean = false,
        val promotion: PieceType = PieceType.NONE,
        val check: Boolean = false,
        val mate: Boolean = false,
    )
}

/**
 * This move written in standard algebraic notation, as the move it is in [position], the board it is played from.
 *
 * Castling is `O-O` or `O-O-O`, marked as below where it gives check or mate. Any other move is the piece's letter, a
 * pawn having none, then as much of the square left as tells the move from another piece of the kind that could go to
 * the same square: the file where that is enough, the rank where the file is not, both where neither is, and a pawn
 * that takes always gives its file. Then `x` where something is taken, en passant included, the square gone to, and
 * `=` with the piece a pawn becomes. `+` marks a check and `#` a mate, found by playing the move and taking it back.
 * [MoveList.get] reads what this writes.
 */
fun Move.toSAN(position: Position): SAN {
    if (type == MoveType.CASTLING) return SAN((if (castlesKingSide) "O-O" else "O-O-O") + markOf(position))

    val piece = position.getPiece(from)
    require(piece != Piece.NONE) { "No piece on $from to write $this from" }

    val text = StringBuilder()
    val takes = position.getPiece(to) != Piece.NONE || type == MoveType.EN_PASSANT

    if (piece.type == PieceType.PAWN) {
        if (takes) text.append(from.file)
    } else {
        text.append(piece.type)

        // Another piece of the kind that could go to the same square is told from this one by the
        // file, the rank, or both where it shares each with one of them.
        var another = false
        var sameFile = false
        var sameRank = false

        for (other in position.legalMoves) {
            if (other.to != to || other.from == from || position.getPiece(other.from) != piece) continue

            another = true
            if (other.from.file == from.file) sameFile = true
            if (other.from.rank == from.rank) sameRank = true
        }

        if (another) {
            when {
                !sameFile -> text.append(from.file)
                !sameRank -> text.append(from.rank)
                else -> text.append(from.file).append(from.rank)
            }
        }
    }

    if (takes) text.append('x')
    text.append(to)
    if (type == MoveType.PROMOTION) text.append('=').append(promoteTo)

    return SAN(text.append(markOf(position)).toString())
}

/** `+` where this move gives check in [position], `#` where it mates, and nothing otherwise, found by playing it. */
private fun Move.markOf(position: Position): String {
    position.make(this)
    val mark = if (position.checkers.isEmpty()) "" else if (position.legalMoves.isEmpty()) "#" else "+"
    position.unmake()

    return mark
}

fun Move.matches(info: SAN.Info, board: Board): Boolean {
    // Both conditions, not either. With an or, every castling move answered to both notations,
    // and so did any move landing on the file, which made 0-0 in a position with both rights a
    // coin toss. The king lands on g and on c, never on f.
    if (info.castleQueenSide) {
        return type == MoveType.CASTLING && !castlesKingSide
    }

    if (info.castleKingSide) {
        return type == MoveType.CASTLING && castlesKingSide
    }

    val movedPiece = board.getPiece(from)

    if (movedPiece.type != info.pieceType) {
        return false
    }

    if (info.toFile != File.NONE && info.toFile != to.file) {
        return false
    }

    if (info.toRank != Rank.NONE && info.toRank != to.rank) {
        return false
    }

    if (info.fromFile != File.NONE && info.fromFile != from.file) {
        return false
    }

    if (info.fromRank != Rank.NONE && info.fromRank != from.rank) {
        return false
    }

    val capturedPiece = if (type == MoveType.EN_PASSANT) PieceType.PAWN else board.getPiece(to).type

    if (info.capture && capturedPiece == PieceType.NONE) {
        return false
    }

    if (info.promotion != PieceType.NONE) {
        if (type != MoveType.PROMOTION) {
            return false
        }

        return info.promotion == promoteTo
    }

    return true
}
