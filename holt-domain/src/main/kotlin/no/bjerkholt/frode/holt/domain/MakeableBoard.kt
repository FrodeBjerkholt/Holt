package no.bjerkholt.frode.holt.domain

interface MakeableBoard : StatefulBoard, Makeable {

    val legalMoves: LegalMoves

    fun make(move: SAN)
}

open class DefaultMakeableBoard : DefaultStatefulBoard(), MakeableBoard {

    private val maker = DefaultMakeable(this)
    private val attackDefendMaps: IncrementalAttackDefendMaps = DefaultIncrementalAttackDefendMaps(this)
    override val legalMoves: IncrementalLegalMoves = IncrementalLegalMoves(this, attackDefendMaps)

    override fun placePiece(
        piece: Piece,
        square: Square
    ) {
        super.placePiece(piece, square)
        legalMoves.placePiece(piece, square)
    }

    override fun removePiece(
        piece: Piece,
        square: Square
    ) {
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