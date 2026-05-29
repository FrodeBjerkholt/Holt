package no.bjerkholt.frode.holt.domain

import java.net.URI


object Lichess {
    fun editorURI(fen: FEN): URI = URI.create("https://lichess.org/editor/${fen.string.replace(' ', '_')}")
}
