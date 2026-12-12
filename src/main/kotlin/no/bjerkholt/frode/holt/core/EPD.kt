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
 * An Extended Position Description: a position, and a list of things said about it.
 *
 * ```
 * 1k1r4/pp1b1R2/3q2pp/4p3/2B5/4Q3/PPP2B2/2K5 b - - bm Qd1+; id "BK.01";
 * ```
 *
 * The position is written as the first four fields of a [FEN] and no more, so the halfmove clock and the fullmove
 * number a FEN ends with are carried as the [HALF_MOVE_CLOCK] and [FULL_MOVE_NUMBER] operations instead, or left out
 * and taken to be nought and one. Setting a board up is left to [FEN] entirely: [fen] is the position with whatever
 * clocks the operations gave it, ready to be loaded.
 *
 * Everything after the position is an operation, and what an operation means is its reader's business. This one reads
 * them as text, since an engine looking for a best move and a suite runner looking for a name want different things
 * out of the same record.
 *
 * Like a [FEN], what is held is the record as written, and everything else is read out of it when asked for. Reading
 * is what rejects a record that is not one, so a malformed line is built without complaint and refused by [fen],
 * [operations] or anything reaching them. A caller wanting several things out of one record should keep what it reads
 * rather than ask again.
 */
@JvmInline
value class EPD(val string: String) : Comparable<EPD> {

    /** A record of the position as it stands. */
    constructor(position: Position) : this(recordOf(FEN(position)))

    /**
     * The position with the clocks its operations give it, which is a FEN and so is all a board needs.
     *
     * A clock the record leaves out, or writes as something that is not a number, is the one a game opens with.
     */
    val fen: FEN
        get() {
            val reader = Reader(string)
            val position = reader.position()
            val operations = reader.operations()

            return FEN("$position ${clock(operations, HALF_MOVE_CLOCK, 0)} ${clock(operations, FULL_MOVE_NUMBER, 1)}")
        }

    /** Everything said about the position, in the order the record says it. */
    val operations: List<Operation>
        get() {
            val reader = Reader(string)

            reader.position() // stepped over, since only what follows it is wanted here

            return reader.operations()
        }

    /** The operation [opcode] names, or null where the record has none. */
    fun operation(opcode: String): Operation? = operations.firstOrNull { it.opcode == opcode }

    /** What [opcode] was given, or nothing at all where the record does not mention it. */
    fun operands(opcode: String): List<String> = operation(opcode)?.operands?.map { it.text } ?: listOf()

    /** The first thing [opcode] was given, or null where the record does not mention it. */
    fun operand(opcode: String): String? = operation(opcode)?.operands?.firstOrNull()?.text

    operator fun contains(opcode: String): Boolean = operation(opcode) != null

    /** Sets [position] up as this record describes it. */
    fun fill(position: Position) = fen.fill(position)

    override fun compareTo(other: EPD): Int = string.compareTo(other.string)

    override fun toString(): String = string

    /**
     * One operand of an operation.
     *
     * Whether it was [quoted] is worth keeping rather than working out again on the way back: an `id` is a string even
     * when it holds no blanks, and written back out bare it would no longer be a record another reader accepts.
     */
    data class Operand(val text: String, val quoted: Boolean = false) {

        override fun toString(): String = if (quoted) "\"${escaped(text)}\"" else text
    }

    /** An opcode and the operands that follow it, as far as the semicolon ending them. */
    data class Operation(val opcode: String, val operands: List<Operand> = listOf()) {

        override fun toString(): String =
            if (operands.isEmpty()) "$opcode;" else "$opcode ${operands.joinToString(" ")};"
    }

    companion object {
        /** Fields of a FEN that a record begins with, which is all of them but the two clocks. */
        const val POSITION_FIELDS = 4

        /** The halfmove clock, which a record carries as an operation rather than as a field. */
        const val HALF_MOVE_CLOCK = "hmvc"

        /** The fullmove number, the other field a record carries as an operation. */
        const val FULL_MOVE_NUMBER = "fmvn"

        /** The move or moves the position calls for, written in standard algebraic notation. */
        const val BEST_MOVE = "bm"

        /** The move or moves the position must not be answered with. */
        const val AVOID_MOVE = "am"

        /** What the position is called, as a quoted string. */
        const val ID = "id"

        /**
         * What each move worth considering is worth, as a quoted string of `move=points` separated by commas.
         *
         * `c0` is the first of the format's general comment opcodes and means nothing in particular by itself. The
         * Strategic Test Suite puts this in it, and a suite written that way is not asking whether the engine found
         * the one move but how good a move it found, which is a different and more forgiving question. See `Suite`.
         */
        const val SCORED_MOVES = "c0"
    }
}

fun Position.load(epd: EPD) {
    epd.fill(this)
}

fun Position.toEPD(): EPD = EPD(this)

/**
 * A record of the position this FEN describes, carrying the clocks it ends with as operations.
 *
 * An extension rather than a constructor because a FEN is itself a string underneath, which leaves the two
 * constructors indistinguishable once the value classes are gone.
 */
fun FEN.toEPD(): EPD = EPD(recordOf(this))

/** Any run of spaces and tabs, which is what separates the fields of a FEN, an EPD record and a UCI command. */
internal val WHITESPACE = Regex("\\s+")

/** What some editors begin a UTF-8 file with, U+FEFF, which says nothing a record needs. See [recordLines]. */
private const val BYTE_ORDER_MARK = '\uFEFF'

/**
 * The records of a file of them, one to a line, as a suite and the tuner both read them.
 *
 * Blank lines are passed over, and so are lines commented out with a hash, which is not part of the format but is how
 * published files carry their headings. Published files carry the odd control character too, one in circulation ending
 * every line with a nul; none of them mean anything in a record, and a tab does, so they are taken out and the blanks
 * left where they are. So is the byte order mark some editors begin a UTF-8 file with, which would otherwise stand in
 * front of the first record's placement; it goes wherever it stands, as it does in files run together.
 */
internal fun recordLines(text: String): Sequence<String> =
    text
        .lineSequence()
        .map { line -> line.filterNot { (it.isISOControl() && !it.isWhitespace()) || it == BYTE_ORDER_MARK }.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }

/**
 * What a clock operation says, or [fallback] where the record leaves it out or writes something that is not a number.
 */
private fun clock(operations: List<EPD.Operation>, opcode: String, fallback: Int): Int =
    operations.firstOrNull { it.opcode == opcode }?.operands?.firstOrNull()?.text?.toIntOrNull() ?: fallback

/** A record of what a FEN describes: its first four fields, and then the clocks it ends with as operations. */
private fun recordOf(fen: FEN): String {
    val fields = fen.string.trim().split(WHITESPACE)

    require(fields.size >= EPD.POSITION_FIELDS) {
        "A FEN has at least ${EPD.POSITION_FIELDS} fields, and this one does not: ${fen.string}"
    }

    val clocks =
        listOfNotNull(
            fields.getOrNull(EPD.POSITION_FIELDS)?.let { operationOf(EPD.HALF_MOVE_CLOCK, it) },
            fields.getOrNull(EPD.POSITION_FIELDS + 1)?.let { operationOf(EPD.FULL_MOVE_NUMBER, it) },
        )

    return (fields.take(EPD.POSITION_FIELDS) + clocks).joinToString(" ")
}

private fun operationOf(opcode: String, operand: String): String =
    EPD.Operation(opcode, listOf(EPD.Operand(operand))).toString()

private fun escaped(text: String): String = text.replace("\\", "\\\\").replace("\"", "\\\"")

/**
 * Walks a record a piece at a time.
 *
 * A record does not come apart on blanks: a quoted operand may hold them, and the semicolon ending an operation is
 * usually written against the last operand rather than apart from it.
 */
private class Reader(private val record: String) {

    private var index = 0

    /** The four fields a record opens with, which are the four a FEN opens with too. */
    fun position(): String {
        val fields = List(EPD.POSITION_FIELDS) { token() }

        require(fields.none { it.isEmpty() }) {
            "An EPD record begins with ${EPD.POSITION_FIELDS} position fields, and this one does not: $record"
        }

        return fields.joinToString(" ")
    }

    /**
     * Everything left in the record.
     *
     * A missing semicolon at the very end is allowed, since the end of the record ends the operation anyway, and so is
     * a stray one, which leaves behind an operation with nothing in it and is passed over.
     */
    fun operations(): List<EPD.Operation> {
        val operations = mutableListOf<EPD.Operation>()

        while (true) {
            val operation = operation() ?: break

            operations.add(operation)
        }

        return operations
    }

    /** The next run of characters that is neither blank nor the semicolon that ends an operation. */
    private fun token(): String {
        skipBlanks()

        val start = index

        while (index < record.length && !record[index].isWhitespace() && record[index] != ';') {
            index++
        }

        return record.substring(start, index)
    }

    /** The next operation, or null once the record is used up. */
    private fun operation(): EPD.Operation? {
        // An opcode begins with a letter, so anything else standing where one belongs is passed
        // over: the semicolon an operation with nothing in it leaves behind, and the spare field
        // some published suites carry after the position.
        while (true) {
            skipBlanks()

            if (index >= record.length) return null
            if (record[index].isLetter()) break

            if (record[index] == ';') index++ else token()
        }

        val opcode = token()
        val operands = mutableListOf<EPD.Operand>()

        while (true) {
            val operand = operand() ?: break

            operands.add(operand)
        }

        return EPD.Operation(opcode, operands)
    }

    /** The next operand, or null at the semicolon ending the operation or at the end of the record. */
    private fun operand(): EPD.Operand? {
        skipBlanks()

        if (index >= record.length) return null

        if (record[index] == ';') {
            index++

            return null
        }

        return if (record[index] == '"') EPD.Operand(string(), quoted = true) else EPD.Operand(token())
    }

    /** The text of a quoted operand, with the escapes taken back out of it. */
    private fun string(): String {
        val text = StringBuilder()

        index++ // the opening quote

        while (index < record.length) {
            val character = record[index++]

            // A backslash leaves whatever follows it no meaning of its own, which is how a quote
            // or a backslash is written inside a string.
            if (character == '\\' && index < record.length) {
                text.append(record[index++])
                continue
            }

            if (character == '"') return text.toString()

            text.append(character)
        }

        throw IllegalArgumentException("A quoted operand in this record is never closed: $record")
    }

    private fun skipBlanks() {
        while (index < record.length && record[index].isWhitespace()) {
            index++
        }
    }
}
