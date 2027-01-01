<p><a href="../README.md">Holt</a> · <a href="building.md">Build and run</a> · <a href="features.md">Features</a> · <a href="uci.md">UCI</a> · <a href="tools.md">Tools</a> · <a href="development.md">Development</a> · <a href="credits.md">Credits</a></p>

# Features

## Search

- Negamax alpha-beta with [principal variation search](https://www.chessprogramming.org/Principal_Variation_Search),
  iterative deepening and [aspiration windows](https://www.chessprogramming.org/Aspiration_Windows), the re-search
  after each fail high of the window a ply shallower
- [Quiescence search](https://www.chessprogramming.org/Quiescence_Search) that reads and writes the transposition
  table as the main search does
- A shared, lockless [transposition table](https://www.chessprogramming.org/Transposition_Table) of 32-byte clusters,
  three entries of eight bytes and a long holding a 16-bit check key for each, found by multiplying the key's high
  bits onto any number of clusters, with depth/age replacement that protects principal-variation entries; entries
  also keep the static evaluation, and the stored score stands in for it where the bound allows, in the quiescence
  search as well; from a halfmove clock of ninety the table hands no node its score outright, the clock being no part
  of the key (`nottclock` takes it however near the fifty move rule); a cutoff the replacement keeps out still writes
  its move over the one the entry holds, off the principal variation (`nottmove` leaves the old move)
- [Lazy SMP](https://www.chessprogramming.org/Lazy_SMP) on any number of threads sharing one table
- Pruning: [null move](https://www.chessprogramming.org/Null_Move_Pruning),
  [reverse futility](https://www.chessprogramming.org/Reverse_Futility_Pruning),
  [futility](https://www.chessprogramming.org/Futility_Pruning) of quiet moves and of captures,
  [late move pruning](https://www.chessprogramming.org/Futility_Pruning#MoveCountBasedPruning), which drops the
  quiet moves left from the list in one pass once a node reaches its limit, and
  [SEE](https://www.chessprogramming.org/Static_Exchange_Evaluation) pruning of losing captures and quiet moves, all
  aware of whether the side to move is "improving", a quiet move's futility and exchange judged by the depth it is
  searched to once reduced, and futility pruning of the captures in the quiescence search; the four prune on the
  principal variation below the root as well (`nopvprune` keeps them off it)
- [ProbCut](https://www.chessprogramming.org/ProbCut), off the principal variation from a depth of five: a capture
  whose exchange can bridge the gap, tried with the table's move first, that clears beta by a margin (less for an
  improving side) in the quiescence search and then three plies shallower (five for an improving side) ends the node,
  and the lower bound it found goes into the transposition table a ply deeper than it was searched
- [Late move reductions](https://www.chessprogramming.org/Late_Move_Reductions) in fractions of a ply, adjusted by
  history, improving, node type, captures and killers, with a deeper re-search for a reduced move that beats alpha
  clearly
- [Internal iterative reductions](https://www.chessprogramming.org/Internal_Iterative_Reductions) where the table has
  no move
- Singular extensions with double extensions, negative extensions and multi-cut, none asked once a line has gone
  twice the iteration's depth
- [Correction history](https://www.chessprogramming.org/Static_Evaluation_Correction_History) by pawn structure, by
  the minor pieces and kings, by each side's other pieces, by the move just played, and by that move together with
  the one before it, each table read at a weight of its own; the root's evaluation is corrected as every node's is,
  so that "improving" compares like with like (`norootcorr` leaves it as the network gives it)
- A repetition inside the search tree counts as a draw at once; one reaching back into the game still has to occur
  twice. None is looked for behind a null move, since a board that comes back only by way of a pass has been
  repeated by no game (`nonullwall` looks behind it as well). A node below a draw whose side to move can bring back
  a position of the line in one move is raised to a draw before it searches, the move found by its key in a cuckoo
  table of every move that can be taken back (`nocycle` waits for the move to come up)
- [Syzygy](https://www.chessprogramming.org/Syzygy_Bases) tablebase probing in the search and at the root, where
  the search chooses among the moves that keep a sure win until a position has come up twice, and from then on plays
  the one nearest to a capture or pawn move, so that a won ending is not drawn by repetition
- [Time management](https://www.chessprogramming.org/Time_Management) with a soft and a hard limit, the soft one
  scaled by how stable the best move and score are and by the share of the work spent on the best move; an
  interrupted iteration is kept when its best move overtook the old one with a score of its own, or broke the window
  high before its re-search was cut short, and a single legal move is played at once. A mate the side to move gives
  ends the iterations; one against it is searched on, since a deeper search may find the way out (`nomatedon` ends
  them on either)
- Twenty four search constants tuned together by [SPSA](https://www.chessprogramming.org/SPSA), fishtest style:
  +35.5 ± 20 Elo over 491 games against the hand-set values; twenty one of them, with the margins added since,
  tuned again over 20,000 game pairs: +8.0 ± 6.0 Elo over 4,006 games against the values before; thirty nine, the
  newer history and correction weights among them, tuned over 20,000 pairs more: +7.9 ± 5.9 Elo over 3,846 games;
  forty seven, the exchange's piece values and the aspiration window's ceiling among them, tuned over 20,000 pairs
  more together with the clock's numbers, whose tuned values were not taken: +1.4 ± 4.6 Elo over 11,254 games, no
  gain shown

## Move ordering

- The transposition table move first, tried before any other moves are generated
- After it, each part of the list generated only when it is reached: the captures alone, each put to the exchange only
  as it comes up; the killers where the position vouches for them; the quiet moves only once those have not cut the
  node off, scored by the history as it stands then; and last the captures that lose material
- At the root, the moves after the best in the order of the nodes their searches took in the iteration before
- Captures by victim and attacker, with a capture history, and SEE to send the losing ones last
- Promotions to a rook or a bishop sent last with the losing captures, and left out of the quiescence search out of
  check (`noqsunder` orders and searches them as captures)
- Two killer moves per ply
- [History](https://www.chessprogramming.org/History_Heuristic), continuation history and a pawn history (by pawn
  structure, piece and square) for the quiet moves, all three read in the order and in the reductions
- The quiet tables are taught at every cutoff, and on two lesser occasions besides: the quiet move that led to a node
  that failed low is credited for the side that played it, and where the transposition table cuts a node off, its
  quiet move is credited and the quiet move before it held against where it came among the first few searched
- The quiet move that led to a node is also taught by how the static evaluation moved across it, once at every node:
  credited where it left the opponent worse off than its player stood, and held against where it did not
- History tables and killers are kept between the moves of a game, and cleared by `ucinewgame`

## Evaluation

- A `(768x4x4p -> 1024)x2 -> 1x8` [NNUE](https://www.chessprogramming.org/NNUE) network in integer arithmetic: four
  king buckets with horizontal mirroring, each with its first layer kept apart by four stages of the game, and eight
  output buckets chosen by the number of pieces left. It is embedded in the jar; the `EvalFile` option loads another
- The accumulators are kept by ply and updated lazily: a move only notes the pieces it moved, and when an evaluation
  is asked for, each ply still waiting is summed from the one below in a single pass, so taking a move back costs
  nothing. A king moving to another bucket is refreshed from a cache of the last sums for that bucket ("Finny tables"),
  at the ply where it moved, so that every position searched after the move goes on from the same sums. The pieces that
  have come and gone since the cached sums were built are added and taken away two of each in a pass
- Each thread keeps the last evaluations of the network in a table of 65,536, half a megabyte, by the position's key,
  and asks it before the network: some positions come back soon, by another order of the same moves or an iteration
  later, and the transposition table may have let them go (`noevalcache` asks the network every time)
- The stages of the game (`768x4x4p`): four sets of switches for every king bucket, told by the number of pieces on
  the board (up to nine, ten to fifteen, sixteen to twenty three, more), as Triumviratus 8.0 does. A capture that
  crosses into another stage has both accumulators refreshed from the cache. Taught from the same positions in the
  same way, the network with stages beat the one without by 16.3 +/- 12.1 Elo over 1,702 games (December 2026). The
  file says its stages in its header; a network without them is read and written byte for byte as before
- The plain `(768 -> n)x2 -> 1` shape in bullet's layout is still read
- The network was trained on 12,380.9 million positions from fifty three generations of self-play, each generation
  played by the network trained on everything before it. The networks through the fifteenth generation were
  trained by Holt's own trainer, all after them by [bullet](https://github.com/jw1912/bullet) on the GPU, set up as
  Holt's own trainer teaches the same shape; a network trained both ways from the same pile played level. Doubling the
  pile from seventeen generations to thirty two was worth 24 Elo at 512 wide, and 1024 wide on it 17 more. The
  hand-written evaluation it replaced (PeSTO tables with Texel-tuned terms) was removed in October 2026.
  From the thirty third generation on, a network taught from the whole pile has taken the jar's place for
  every billion positions added, without a match; this is the one taught from the first fifty three generations.
  From the forty eighth generation on, a generation is a billion positions, fifty runs of twenty million played on this
  machine and on a MacBook Pro M5 Max beside it, and a network is taught for each. The fiftieth generation, the last
  whose games were searched to a hard count of 2,000 nodes a move, took every run so played and came to more than a
  billion; from the fifty first on the games are searched to a soft mark of nodes, past which no further iteration is
  begun: 10,000 for the fifty first generation's first three runs, 5,000 since. Through the fifty first a game began
  with eight or nine random moves from the starting position; from the fifty second each begins from an opening book,
  one the owner chooses for each generation, and then none to two random moves. The fifty second generation came to
  1,019.0 million positions in 93 runs, 10 from this machine and 83 from the Mac, closed on 22 December 2026, which
  brought the pile to 11,375.6 million, 6,027.8 million of them played on the Mac. Its first 20 runs began from
  `8moves_v3.pgn` and the other 73 from the openings of CCRL 40/15 games, which the fifty third began from too. The
  fifty third came to 1,005.3 million positions in 54 runs, 11 from this machine and 43 from the Mac, which brings the
  pile to 12,380.9 million, 6,813.0 million of them played on the Mac. Its network, of the same shape, was taught from
  the whole pile with the newest runs held back, and has been in the jar since 28 December 2026.

## Variants

- Chess960: castling is held as the king's square and the rook's, and FENs are read in X-FEN and Shredder-FEN and
  written back as `KQkq` where the king stands on e and the rooks in their corners. With `UCI_Chess960` on, castling is
  written as the king taking its own rook; with it off, as the king's two squares, unless the king moves one square or
  none, which only a Chess960 position set up without the option has, and then as the king taking its rook too, since
  `g1g1` names no move and `f1g1` the king's step
- Chess324, Larry Kaufman's variant: kings, rooks and pawns stand as in chess, while each side's queen, bishops and
  knights are shuffled independently, giving 324 starting positions
- `position chess960 N` and `position chess324 N` set up numbered starting positions (Holt's own extension of the
  protocol). Chess960 uses Scharnagl's numbering, 518 being the ordinary game; Chess324 has no published numbering,
  so Holt numbers it as white's back rank times eighteen plus black's, 247 being the ordinary game (see
  [`FEN.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/core/FEN.kt))

## Board representation

- [Bitboards](https://www.chessprogramming.org/Bitboards) with
  [magic bitboards](https://www.chessprogramming.org/Magic_Bitboards) for sliding pieces; the magics are a table in
  the code, found once by a search the tests run again from the same seed, so nothing is searched for at start
- A fully legal move generator built from pin and check masks, with a generator of the captures and promotions alone
  for the quiescence search, and a test of whether a move gives check read from squares worked out once a position
- Incremental [Zobrist](https://www.chessprogramming.org/Zobrist_Hashing) keys in the
  [Polyglot](http://hgm.nubati.net/book_format.html) format, plus keys for pawns, for the minor pieces and kings, and
  for each side's other pieces for the correction history
- FEN, [EPD](https://www.chessprogramming.org/Extended_Position_Description) and SAN reading and writing; the move
  generator is checked by perft tests, in Chess960 too. SAN marks a check with `+` and a mate with `#`, a castle's as
  any other move's, and reads a move with the mark or without it. A FEN that no game reaches is refused with a word
  about what is wrong, rather than read and failed on later: one short of its fields, without one king a side, with an
  en passant square no pawn has pushed past, with a clock the state cannot hold, with a pawn on the first or the last
  rank, with more pieces than a side's pawns could have become, or with the king of the side not to move in check. A
  file of EPD records may begin with the byte order mark some editors write
