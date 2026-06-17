package no.bjerkholt.frode.holt.domain

interface BoardSide {

    val kingSquare: Square

    val occupied: Bitboard
    val pawns: Bitboard
    val knights: Bitboard
    val bishops: Bitboard
    val rooks: Bitboard
    val queens: Bitboard
    val king: Bitboard

    val pawnsFirstRank: Rank
    val pawnsPushToRank: Rank
    val pawnsPromotionRank: Rank

    val enPassantRank: Rank
    val enPassantTarget: Square?

    val kingStartingSquare: Square
    val kingSideRookSquare: Square
    val queenSideRookSquare: Square

    val castleQueenSideOccupied: Bitboard
    val castleQueenSideAttacked: Bitboard
    val castleKingSideOccupied: Bitboard
    val castleKingSideAttacked: Bitboard

    val castleKingSideDestination: Square
    val castleQueenSideDestination: Square


    fun castleKingSide()
    fun castleQueenSide()

    fun reverseCastleKingSide()
    fun reverseCastleQueenSide()

    fun canCastleKingSide(): Boolean
    fun canCastleQueenSide(): Boolean

    fun removeCastlingRights()
    fun removeKingSideCastlingRights()
    fun removeQueenSideCastlingRights()

    fun pawnsCapturesLeft(pawns: Bitboard): Bitboard
    fun pawnsCapturesRight(pawns: Bitboard): Bitboard
    fun pawnsForward(pawns: Bitboard): Bitboard
    fun pawnsPush(pawns: Bitboard): Bitboard

    fun pawnForward(pawn: Square): Square
    fun pawnBackward(pawn: Square): Square
    fun pawnPush(pawn: Square): Square
    fun pawnCapturesLeft(pawn: Square): Square
    fun pawnCapturesRight(pawn: Square): Square
}

@JvmInline
value class WhiteBoardSide(val board: StatefulBoard) : BoardSide {
    override val kingSquare get() = board.whiteKingSquare
    override val occupied get() = board.white
    override val pawns get() = board.whitePawns
    override val knights get() = board.whiteKnights
    override val bishops get() = board.whiteBishops
    override val rooks get() = board.whiteRooks
    override val queens get() = board.whiteQueens
    override val king get() = board.whiteKing

    override val pawnsFirstRank: Rank get() = Rank.TWO
    override val pawnsPushToRank: Rank get() = Rank.FOUR
    override val pawnsPromotionRank: Rank get() = Rank.EIGHT

    override val enPassantRank: Rank get() = Rank.FIVE
    override val enPassantTarget: Square? get() = board.enPassantSquare?.blackPawnForward

    override val kingStartingSquare: Square get() = board.whiteKingStartingSquare
    override val kingSideRookSquare: Square get() = board.whiteKingSideRookSquare
    override val queenSideRookSquare: Square get() = board.whiteQueenSideRookSquare
    override val castleQueenSideOccupied: Bitboard get() = Square.B1.bitboard or Square.C1.bitboard or Square.D1.bitboard
    override val castleQueenSideAttacked: Bitboard get() = Square.C1.bitboard or Square.D1.bitboard or Square.E1.bitboard
    override val castleKingSideOccupied: Bitboard get() = Square.F1.bitboard or Square.G1.bitboard
    override val castleKingSideAttacked: Bitboard get() = Square.E1.bitboard or Square.F1.bitboard or Square.G1.bitboard

    override val castleKingSideDestination: Square get() = Square.G1
    override val castleQueenSideDestination: Square get() = Square.C1

    override fun castleKingSide() {
        board.removePiece(Piece.WHITE_KING, kingStartingSquare)
        board.placePiece(Piece.WHITE_KING, Square.G1)
        board.removePiece(Piece.WHITE_ROOK, kingSideRookSquare)
        board.placePiece(Piece.WHITE_ROOK, Square.F1)
    }

    override fun castleQueenSide() {
        board.removePiece(Piece.WHITE_KING, kingStartingSquare)
        board.placePiece(Piece.WHITE_KING, Square.C1)
        board.removePiece(Piece.WHITE_ROOK, queenSideRookSquare)
        board.placePiece(Piece.WHITE_ROOK, Square.D1)
    }

    override fun reverseCastleKingSide() {
        board.removePiece(Piece.WHITE_KING, Square.G1)
        board.placePiece(Piece.WHITE_KING, kingStartingSquare)
        board.removePiece(Piece.WHITE_ROOK, Square.D1)
        board.placePiece(Piece.WHITE_ROOK, kingSideRookSquare)
    }

    override fun reverseCastleQueenSide() {
        board.removePiece(Piece.WHITE_KING, Square.C1)
        board.placePiece(Piece.WHITE_KING, kingStartingSquare)
        board.removePiece(Piece.WHITE_ROOK, Square.D1)
        board.placePiece(Piece.WHITE_ROOK, queenSideRookSquare)
    }

    override fun canCastleKingSide(): Boolean = board.castlingAbilities.contains(CastlingAbility.WHITE_KING_SIDE)
    override fun canCastleQueenSide(): Boolean = board.castlingAbilities.contains(CastlingAbility.WHITE_QUEEN_SIDE)

    override fun removeCastlingRights() {
        board.castlingAbilities -= CastlingAbilities.WHITE
    }

    override fun removeKingSideCastlingRights() {
        board.castlingAbilities -= CastlingAbility.BLACK_KING_SIDE
    }

    override fun removeQueenSideCastlingRights() {
        board.castlingAbilities -= CastlingAbility.BLACK_QUEEN_SIDE
    }

    override fun pawnsCapturesLeft(pawns: Bitboard): Bitboard = pawns.leftUp()
    override fun pawnsCapturesRight(pawns: Bitboard): Bitboard = pawns.rightUp()
    override fun pawnsForward(pawns: Bitboard): Bitboard = pawns.up()
    override fun pawnsPush(pawns: Bitboard): Bitboard = pawns.pushUp()

    override fun pawnForward(pawn: Square): Square = pawn.whitePawnForward
    override fun pawnBackward(pawn: Square): Square = pawn.blackPawnForward
    override fun pawnPush(pawn: Square): Square = pawn.whitePawnPush
    override fun pawnCapturesLeft(pawn: Square): Square = pawn.whitePawnCapturesLeft
    override fun pawnCapturesRight(pawn: Square): Square = pawn.whitePawnCapturesRight
}

@JvmInline
value class BlackBoardSide(val board: StatefulBoard) : BoardSide {
    override val kingSquare get() = board.blackKingSquare
    override val occupied get() = board.black
    override val pawns get() = board.blackPawns
    override val knights get() = board.blackKnights
    override val bishops get() = board.blackBishops
    override val rooks get() = board.blackRooks
    override val queens get() = board.blackQueens
    override val king get() = board.blackKing

    override val pawnsFirstRank: Rank get() = Rank.SEVEN
    override val pawnsPushToRank: Rank get() = Rank.FIVE
    override val pawnsPromotionRank: Rank get() = Rank.ONE

    override val enPassantRank: Rank get() = Rank.FOUR
    override val enPassantTarget: Square? get() = board.enPassantSquare?.whitePawnForward

    override val kingStartingSquare: Square get() = board.blackKingStartingSquare
    override val kingSideRookSquare: Square get() = board.blackKingSideRookSquare
    override val queenSideRookSquare: Square get() = board.blackQueenSideRookSquare
    override val castleQueenSideOccupied: Bitboard get() = Square.B8.bitboard or Square.C8.bitboard or Square.D8.bitboard
    override val castleQueenSideAttacked: Bitboard get() = Square.C8.bitboard or Square.D8.bitboard or Square.E8.bitboard
    override val castleKingSideOccupied: Bitboard get() = Square.F8.bitboard or Square.G8.bitboard
    override val castleKingSideAttacked: Bitboard get() = Square.E8.bitboard or Square.F8.bitboard or Square.G8.bitboard

    override val castleKingSideDestination: Square get() = Square.G8
    override val castleQueenSideDestination: Square get() = Square.C8

    override fun castleKingSide() {
        board.removePiece(Piece.BLACK_KING, kingStartingSquare)
        board.placePiece(Piece.BLACK_KING, Square.G8)
        board.removePiece(Piece.BLACK_ROOK, kingSideRookSquare)
        board.placePiece(Piece.BLACK_ROOK, Square.F8)
    }

    override fun castleQueenSide() {
        board.removePiece(Piece.BLACK_KING, kingStartingSquare)
        board.placePiece(Piece.BLACK_KING, Square.C8)
        board.removePiece(Piece.BLACK_ROOK, queenSideRookSquare)
        board.placePiece(Piece.BLACK_ROOK, Square.D8)
    }

    override fun reverseCastleKingSide() {
        board.removePiece(Piece.BLACK_KING, Square.G8)
        board.placePiece(Piece.BLACK_KING, kingStartingSquare)
        board.removePiece(Piece.BLACK_ROOK, Square.D8)
        board.placePiece(Piece.BLACK_ROOK, kingSideRookSquare)
    }

    override fun reverseCastleQueenSide() {
        board.removePiece(Piece.BLACK_KING, Square.C8)
        board.placePiece(Piece.BLACK_KING, kingStartingSquare)
        board.removePiece(Piece.BLACK_ROOK, Square.D8)
        board.placePiece(Piece.BLACK_ROOK, queenSideRookSquare)
    }

    override fun canCastleKingSide(): Boolean = board.castlingAbilities.contains(CastlingAbility.BLACK_KING_SIDE)
    override fun canCastleQueenSide(): Boolean = board.castlingAbilities.contains(CastlingAbility.BLACK_QUEEN_SIDE)

    override fun removeCastlingRights() {
        board.castlingAbilities -= CastlingAbilities.BLACK
    }

    override fun removeKingSideCastlingRights() {
        board.castlingAbilities -= CastlingAbility.WHITE_KING_SIDE
    }

    override fun removeQueenSideCastlingRights() {
        board.castlingAbilities -= CastlingAbility.WHITE_QUEEN_SIDE
    }

    override fun pawnsCapturesLeft(pawns: Bitboard): Bitboard = pawns.leftDown()
    override fun pawnsCapturesRight(pawns: Bitboard): Bitboard = pawns.rightDown()
    override fun pawnsForward(pawns: Bitboard): Bitboard = pawns.down()
    override fun pawnsPush(pawns: Bitboard): Bitboard = pawns.pushDown()

    override fun pawnForward(pawn: Square): Square = pawn.blackPawnForward
    override fun pawnBackward(pawn: Square): Square = pawn.whitePawnForward
    override fun pawnPush(pawn: Square): Square = pawn.blackPawnPush
    override fun pawnCapturesLeft(pawn: Square): Square = pawn.blackPawnCapturesLeft
    override fun pawnCapturesRight(pawn: Square): Square = pawn.blackPawnCapturesRight
}