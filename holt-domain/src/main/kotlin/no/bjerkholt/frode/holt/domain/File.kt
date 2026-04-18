package no.bjerkholt.frode.holt.domain

import java.util.*

enum class File {
    A, B, C, D, E, F, G, H;

    val bitboard: Bitboard = Bitboard(72340172838076673UL shl ordinal)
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
