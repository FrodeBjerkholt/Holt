package no.bjerkholt.frode.holt.domain


interface Game {

    fun isFinished(): Boolean

    val result: GameResult?

    val endReason: GameEndReason?

    val zobristKey: Long
}

enum class GameResult {
    DRAW, WHITE_WON, BLACK_WON
}

enum class GameEndReason {
    CHECKMATE, RESIGNATION, TIMEOUT, STALEMATE, INSUFFICIENT_MATERIAL, MOVE_CLOCK_RULE, REPETITION, AGREEMENT
}

interface IncrementalLegalMovesSupplier {

    fun hasLegalMoves(): Boolean

    fun hasChecks(): Boolean
}

class DefaultIncrementalLegalMovesSupplier : IncrementalLegalMovesSupplier {
    override fun hasLegalMoves(): Boolean {
        return true
    }

    override fun hasChecks(): Boolean {
        return false
    }
}

class DefaultGame(private val board: MakeableBoard = DefaultMakeableBoard()) : Game, MakeableBoard by board,
    IncrementalLegalMovesSupplier by DefaultIncrementalLegalMovesSupplier() {

    private var finished = false
    private var polyglot = Polyglot().toggleColor()

    override var result: GameResult? = null
    override var endReason: GameEndReason? = null
    override val zobristKey: Long get() = polyglot.key

    init {
        checkGameResult()
    }

    override fun isFinished(): Boolean = finished

    private fun checkGameResult() {
        if (hasLegalMoves()) {
            if (halfMoveClock >= 100) {
                setGameEnded(GameResult.DRAW, GameEndReason.MOVE_CLOCK_RULE)
            } else if (isRepetition(3)) {
                setGameEnded(GameResult.DRAW, GameEndReason.REPETITION)
            } else if (isInsufficientMaterial()) {
                setGameEnded(GameResult.DRAW, GameEndReason.INSUFFICIENT_MATERIAL)
            }
        } else if (hasChecks()) {
            setGameEnded(
                if (colorToMove == Color.WHITE) GameResult.BLACK_WON else GameResult.WHITE_WON, GameEndReason.CHECKMATE
            )
        } else {
            setGameEnded(GameResult.DRAW, GameEndReason.STALEMATE)
        }
    }

    private fun isInsufficientMaterial(): Boolean {
        return false
    }

    private fun isRepetition(i: Int): Boolean {
        return false
    }

    private fun setGameEnded(result: GameResult, endReason: GameEndReason) {
        this.result = result
        this.endReason = endReason
        this.finished = true
    }

    override fun make(move: Move) {
        board.make(move)
        checkGameResult()
    }

    override fun placePiece(
        piece: Piece,
        square: Square
    ) {
        board.placePiece(piece, square)
        polyglot = polyglot.togglePiece(square, piece)
    }

    override fun removePiece(
        piece: Piece,
        square: Square
    ) {
        board.removePiece(piece, square)
        polyglot = polyglot.togglePiece(square, piece)
    }

    override fun clearSquare(square: Square) {
        board.getPiece(square)?.let { polyglot = polyglot.togglePiece(square, it) }
        board.clearSquare(square)
    }

    override var colorToMove: Color
        get() = board.colorToMove
        set(value) {
            if (value != board.colorToMove) polyglot = polyglot.toggleColor()
        }

    override var castlingAbilities: CastlingAbilities
        get() = board.castlingAbilities
        set(value) = CastlingAbilities(value.data xor board.castlingAbilities.data).forEach {
            polyglot = polyglot.toggleCastlingAbility(it)
        }

    override var enPassantSquare: Square?
        get() = board.enPassantSquare
        set(value) {
            board.enPassantSquare?.let { polyglot = polyglot.toggleEnPassant(it) }
            board.enPassantSquare = value
            board.enPassantSquare?.let { polyglot = polyglot.toggleEnPassant(it) }
        }
}