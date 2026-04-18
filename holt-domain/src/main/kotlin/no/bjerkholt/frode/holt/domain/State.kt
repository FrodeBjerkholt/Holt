package no.bjerkholt.frode.holt.domain

interface State {

    val enPassantRank: Bitboard
    val enPassantTarget: Bitboard
    val castlingAbilities: Bitboard
}