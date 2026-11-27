<p><a href="../README.md">Holt</a> · <a href="building.md">Build and run</a> · <a href="features.md">Features</a> · <a href="uci.md">UCI</a> · <a href="tools.md">Tools</a> · <a href="development.md">Development</a> · <a href="credits.md">Credits</a></p>

# Credits

Holt's code is its own, but it builds on published chess programming techniques and a few pieces of data and code
from elsewhere. Where code, data or a file format was taken, the source's licence is named; each of them allows
Holt's GPL-3.0-or-later.

- **[The Stockfish team](https://github.com/official-stockfish/Stockfish)** (GPL-3.0) — the compact 16-bit move
  encoding ([`Move.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/core/Move.kt)). The "improving" heuristic (also in
  [Ethereal](https://github.com/AndyGrant/Ethereal), GPL-3.0), probing tablebases no deeper than the root, where
  repetitions are called draws, holding quiet moves against a capture's cutoff, the deeper re-search and its margin,
  the static evaluation in the transposition table and its score standing in for it, negative extensions, futility
  pruning of the captures, the quiescence search's futility pruning and its standing on the table's score, pruning in
  the pawn endings, the futility and SEE pruning of the quiet moves by the depth they are searched to once reduced,
  playing the best root move so far of an interrupted iteration, the re-search after a fail high of the aspiration
  window a ply shallower for each in a row (its `failedHighCnt`), one double extension per line, the correction tables
  by the minor pieces and kings and by the last two moves together and the weights each table is read at, the pawn
  history (a quiet move's history by pawn structure, piece and destination square, read in the move order and the
  reductions), crediting the quiet move that led to a node that failed low, learning from a cutoff by the transposition
  table (its quiet move credited, and the move before it held against where it came early), teaching the quiet move
  that led to a node by how the static evaluation moved across it (its numbers brought over into Holt's units), and
  ProbCut's shape (its margin less for an improving side, the quiescence search before the reduced one, the table's
  move first, and the lower bound it writes a ply deeper than its look with the evaluation beside it), and the
  transposition table's layout (a 16-bit check from the key's low bits for each entry, three to a 32-byte cluster,
  the cluster found by multiplying the key's high bits onto the cluster count) and what an `info` line reports (the
  order of its fields, `seldepth`, `hashfull` counted over the first thousand clusters, and aspiration bounds told
  only after three seconds) follow Stockfish
  ([`Search.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/Search.kt),
  [`PawnHistory.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/PawnHistory.kt),
  [`RootSearch.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/RootSearch.kt),
  [`TranspositionTable.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/TranspositionTable.kt)), as does the
  "Finny table" accumulator refresh and the accumulators kept by ply and brought up to date only when evaluated, as
  the [nnue-pytorch documentation](https://official-stockfish.github.io/docs/nnue-pytorch-wiki/docs/nnue.html)
  describes them ([`Accumulator.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/eval/Accumulator.kt)), and the test of
  whether a move gives check by the squares each kind of piece checks from and the pieces that uncover a check, worked
  out once a position for all its moves (its `checkSquares` and `blockersForKing`;
  [`Position.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/core/Position.kt)).
  The SPSA tuning follows [fishtest](https://github.com/official-stockfish/fishtest)'s schedule; the driver,
  [`tools/spsa`](../tools/spsa), is Holt's own and no code was taken.
- **[Dan Kelsey](https://github.com/kelseyde/calvin-chess-engine)** (MIT) — from Calvin: linear history bonuses with a
  cap, the capture history and its indexing, node-type and capture reductions, time scaling by score stability (with
  his factors) and by best-move effort, the non-pawn and continuation correction tables, the double extension,
  and the king-bucketed, mirrored, output-bucketed network shape (in the line of Stockfish's king-relative inputs).
  No code was taken ([`HistoryHeuristic.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/HistoryHeuristic.kt),
  [`CaptureHistory.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/CaptureHistory.kt),
  [`Search.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/Search.kt)).
- **[Jamie Whiting](https://github.com/jw1912/bullet)** (MIT) — the network's plain shape, its integer arithmetic, its
  file layout and the training method (squared error through a sigmoid against blended score and result, AdamW with
  weights clipped to what sixteen bits hold) are those of the bullet trainer, so a bullet network loads as it is
  ([`Network.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/eval/Network.kt),
  [`Trainer.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/tools/Trainer.kt)). The network in the jar was itself
  trained by bullet, run outside the build.
- **[Andrew Grant](https://github.com/AndyGrant/Ethereal)** (no licence stated for the list) — the Chess960 perft
  positions in [`Chess960Test.kt`](../src/test/kotlin/no/bjerkholt/frode/holt/core/Chess960Test.kt) are the first eight
  of his set, as the [Chess Programming Wiki](https://www.chessprogramming.org/Chess960_Perft_Results) lists them.
- **[Reinhard Scharnagl](https://www.chessprogramming.org/Reinhard_Scharnagl)** — the numbering of the Chess960
  starting positions ([`FEN.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/core/FEN.kt)).
- **[Larry Kaufman](https://www.chessprogramming.org/Larry_Kaufman)** — the Chess324 variant, as the
  [Chess Programming Wiki](https://www.chessprogramming.org/Chess324) describes it.
- **[Gigantua](https://github.com/Gigantua/Gigantua)** (no licence stated) — the approach of the legal move generator
  (`LegalMoves.kt`), generating only legal moves from pin and check masks; no code was taken.
- **[Ronald de Man](https://github.com/syzygy1/tb)** — the Syzygy file format and probing algorithm, as implemented in
  Stockfish's `tbprobe.cpp` (GPL-3.0; his own generator is GPL-2.0 and none of it is used):
  [`SyzygyIndex.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/syzygy/SyzygyIndex.kt),
  [`TablebaseFile.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/syzygy/TablebaseFile.kt),
  [`Tablebases.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/syzygy/Tablebases.kt) and
  [`SyzygyProbe.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/syzygy/SyzygyProbe.kt).
- **[Michael Buro](https://www.chessprogramming.org/ProbCut)** — ProbCut, in the form modern engines use, after his
  ProbCut for Othello; Holt follows Stockfish's shape of it without its code, and its depths are Holt's own
  ([`Search.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/Search.kt)).
- **Root move ordering** — taking the root moves after the best in the order of the nodes their searches took the
  iteration before is an old idea, as the Chess Programming Wiki's page on root move ordering describes; Holt orders by
  the count of each root move's nodes it already keeps for the clock
  ([`RootEffort.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/RootEffort.kt)).
- **[Fabien Letouzey](https://www.chessprogramming.org/Fabien_Letouzey) and the
  [Polyglot](https://www.chessprogramming.org/PolyGlot) project** (Polyglot is GPL; its
  [book format](http://hgm.nubati.net/book_format.html) is published as freely implementable, with its random numbers
  not covered by copyright, and only those are used) — the Zobrist keys use Polyglot's random numbers, and the book
  reader reads Polyglot's record layout; no Polyglot code is used
  ([`Polyglot.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/core/Polyglot.kt),
  [`Book.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/uci/Book.kt)).
- **[Walter Eigenmann](https://www.chessprogramming.org/Eigenmann_Rapid_Engine_Test)** (no licence stated) — the
  Eigenmann Rapid Engine Test (`eret.epd`), as published in
  [Glarean Magazin](https://glarean-magazin.ch/2017/03/05/computerschach-testaufgaben-engines-eigenmann-rapid-engine-test-eret/).
- **[Dann Corbit](https://www.chessprogramming.org/Dann_Corbit) and
  [Swaminathan Natarajan](https://www.chessprogramming.org/Swaminathan_Natarajan)** (no licence stated) — the
  [Strategic Test Suite](https://www.chessprogramming.org/Strategic_Test_Suite) (`sts.epd`), as published at its
  [site](https://sites.google.com/site/strategictestsuite/) and in Ferdinand Mosca's
  [STS-Rating](https://github.com/fsmosca/STS-Rating) (MIT), whose regression the runner's Elo estimate follows.
- **[Dann Corbit](https://www.chessprogramming.org/Dann_Corbit)** (no licence stated) — the
  [Silent but Deadly](https://www.chessprogramming.org/Silent_but_Deadly) suite (`sbd.epd`).
- **[Joost VandeVondele](https://github.com/official-stockfish/books)** (CC0-1.0) — `UHO_Lichess_4852_v1.epd`, the unbalanced
  openings from Lichess games that the matches are played from, kept in the Stockfish project's collection of books
  and outside this repository.
- **[Stefan Meyer-Kahlen](https://www.shredderchess.com/) and Rudolf Huber** — the UCI protocol; a copy of the
  [specification published by Shredder](https://www.shredderchess.com/chess-features/uci-universal-chess-interface.html)
  is kept in [`engine-interface.txt`](../engine-interface.txt) (no licence stated for the text).
- The [Chess Programming Wiki](https://www.chessprogramming.org/) community, whose write-ups of the techniques linked
  throughout these pages hold decades of engine-building knowledge.

If you believe something here is misattributed or missing a credit, please open an issue.
