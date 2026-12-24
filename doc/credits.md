<p><a href="../README.md">Holt</a> · <a href="building.md">Build and run</a> · <a href="features.md">Features</a> · <a href="uci.md">UCI</a> · <a href="tools.md">Tools</a> · <a href="development.md">Development</a> · <a href="credits.md">Credits</a></p>

# Credits

Holt's code is its own, but it builds on published chess programming techniques and on a few pieces of code, data
and file formats from elsewhere. The first table lists everything that was taken as it is, with its licence; each
licence allows Holt's GPL-3.0-or-later. The second part lists the techniques Holt follows without having taken any
code. If something here is misattributed or missing, please open an issue.

## Code, data and file formats taken

| Source | Licence | What Holt took | Where |
| --- | --- | --- | --- |
| [The Stockfish team](https://github.com/official-stockfish/Stockfish) | GPL-3.0 | The compact 16-bit move encoding | [`Move.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/core/Move.kt) |
| [The Stockfish team](https://github.com/official-stockfish/Stockfish), after Marcel van Kervinck's method | GPL-3.0 | The cuckoo table of the moves that can be taken back and the look one move ahead for a repetition (`upcoming_repetition` in `position.cpp`), over Polyglot's keys in place of Stockfish's own | [`Cuckoo.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/core/Cuckoo.kt), [`Chess.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/core/Chess.kt) |
| [Ronald de Man](https://github.com/syzygy1/tb), through Stockfish's `tbprobe.cpp` | GPL-3.0 (de Man's own generator is GPL-2.0 and none of it is used) | The Syzygy file format and probing algorithm | [`SyzygyIndex.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/syzygy/SyzygyIndex.kt), [`TablebaseFile.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/syzygy/TablebaseFile.kt), [`Tablebases.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/syzygy/Tablebases.kt), [`SyzygyProbe.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/syzygy/SyzygyProbe.kt) |
| [Jamie Whiting](https://github.com/jw1912/bullet), the bullet trainer | MIT | The network's plain shape, its integer arithmetic, its file layout and the training method (squared error through a sigmoid against blended score and result), so that a bullet network loads as it is and its held-back error is measured as bullet teaches; Holt's own trainer followed the same method, with AdamW and weights clipped to what sixteen bits hold, until it was taken out in November 2026. The network in the jar was itself trained by bullet, run outside the build | [`Network.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/eval/Network.kt), [`HeldBack.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/tools/HeldBack.kt) |
| [Fabien Letouzey](https://www.chessprogramming.org/Fabien_Letouzey) and the [Polyglot](https://www.chessprogramming.org/PolyGlot) project | Polyglot is GPL; its [book format](http://hgm.nubati.net/book_format.html) is published as freely implementable, with its random numbers not covered by copyright, and only those are used | The Zobrist keys use Polyglot's random numbers, and the book reader reads Polyglot's record layout; no Polyglot code | [`Polyglot.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/core/Polyglot.kt), [`Book.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/uci/Book.kt) |
| [Andrew Grant](https://github.com/AndyGrant/Ethereal) | No licence stated for the list | The first eight of his Chess960 perft positions, as the [Chess Programming Wiki](https://www.chessprogramming.org/Chess960_Perft_Results) lists them | [`Chess960Test.kt`](../src/test/kotlin/no/bjerkholt/frode/holt/core/Chess960Test.kt) |
| [Walter Eigenmann](https://www.chessprogramming.org/Eigenmann_Rapid_Engine_Test) | No licence stated | The Eigenmann Rapid Engine Test, as published in [Glarean Magazin](https://glarean-magazin.ch/2017/03/05/computerschach-testaufgaben-engines-eigenmann-rapid-engine-test-eret/) | `eret.epd` |
| [Dann Corbit](https://www.chessprogramming.org/Dann_Corbit) and [Swaminathan Natarajan](https://www.chessprogramming.org/Swaminathan_Natarajan) | No licence stated | The [Strategic Test Suite](https://www.chessprogramming.org/Strategic_Test_Suite), as published at its [site](https://sites.google.com/site/strategictestsuite/) and in Ferdinand Mosca's [STS-Rating](https://github.com/fsmosca/STS-Rating) (MIT), whose regression the runner's Elo estimate follows | `sts.epd` |
| [Dann Corbit](https://www.chessprogramming.org/Dann_Corbit) | No licence stated | The [Silent but Deadly](https://www.chessprogramming.org/Silent_but_Deadly) suite | `sbd.epd` |
| [Joost VandeVondele](https://github.com/official-stockfish/books) | CC0-1.0 | `UHO_Lichess_4852_v1.epd`, the unbalanced openings from Lichess games that the matches are played from, kept in the Stockfish project's collection of books | Outside this repository |
| [The Stockfish project's books](https://github.com/official-stockfish/books) | CC0-1.0 | `8moves_v3.pgn`, 34,700 balanced openings of eight moves a side, which the games on the website against Calvin, Bread and Altair begin from, and the training games of the fifty second generation's first twenty runs | Outside this repository |
| [CCRL, the Computer Chess Rating Lists](https://computerchess.org.uk/ccrl/4040/), and its testers | No licence stated for the games | The openings of the [CCRL 40/15 games](https://computerchess.org.uk/ccrl/4040/games.html), the book moves each commented game was played from, made into a book of 385,546 lines that the training games begin from after the fifty second generation's first twenty runs | Outside this repository |
| The Zurichess authors, in the [Zurichess tuner](https://bitbucket.org/zurichess/tuner) | BSD-3-Clause, the tuner repository's; the file states no terms of its own | `quiet-labeled.epd`, some 725,000 quiet positions from Zurichess's self-play whose results were played out by Stockfish 7, as its author described it on [TalkChess](https://talkchess.com/viewtopic.php?p=691051) in October 2016. The hand-written evaluation's Texel tuner fitted its weights to those results, and that evaluation played the first generation of the training games before it was taken out in October 2026 | Outside this repository |
| [Stefan Meyer-Kahlen](https://www.shredderchess.com/) and Rudolf Huber | No licence stated for the text, which is not kept here | The UCI protocol, as the [specification published by Shredder](https://www.shredderchess.com/chess-features/uci-universal-chess-interface.html) describes it | [`Uci.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/uci/Uci.kt) |

## Techniques followed, with no code taken

**[The Stockfish team](https://github.com/official-stockfish/Stockfish)** (GPL-3.0). Most of what shapes Holt's
search follows Stockfish:

- *In the search* ([`Search.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/Search.kt),
  [`RootSearch.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/RootSearch.kt)): the "improving" heuristic (also
  in [Ethereal](https://github.com/AndyGrant/Ethereal), GPL-3.0); probing tablebases no deeper than the root, where
  repetitions are called draws; holding quiet moves against a capture's cutoff; the deeper re-search and its margin;
  the static evaluation kept in the transposition table, and its score standing in for it, in the quiescence search
  too; negative extensions, and one double extension per line; futility pruning of the captures, in the quiescence
  search as well; pruning in the pawn endings; futility and SEE pruning of the quiet moves by the depth they are
  searched to once reduced; playing the best root move so far of an interrupted iteration; the re-search after a fail
  high of the aspiration window a ply shallower for each in a row (its `failedHighCnt`); no cutoff from the
  transposition table once the fifty move rule is near; a cutoff's move written into the table's entry even where the
  store is refused; a node raised to a draw before it searches where a move ahead repeats (see the table above); the
  pruning of a node's moves on the principal variation below the root as off it; no move asked to stand alone once a
  line has gone twice the iteration's depth; and ProbCut's shape (its margin less for an improving side, the quiescence
  search before the reduced one, the table's move first, and the lower bound written a ply deeper than its look with
  the evaluation beside it). ProbCut itself is [Michael Buro](https://www.chessprogramming.org/ProbCut)'s, after his
  ProbCut for Othello; Holt's depths are its own.
- *In the history and correction tables* ([`Histories.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/Histories.kt),
  [`Corrections.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/Corrections.kt),
  [`PawnHistory.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/PawnHistory.kt)): the correction tables by the
  minor pieces and kings and by the last two moves together, and the weights each table is read at; the pawn history
  (a quiet move's history by pawn structure, piece and destination square, read in the move order and the
  reductions); crediting the quiet move that led to a node that failed low; learning from a cutoff by the
  transposition table (its quiet move credited, and the move before it held against where it came early); and
  teaching the quiet move that led to a node by how the static evaluation moved across it, its numbers brought over
  into Holt's units.
- *The transposition table's layout*
  ([`TranspositionTable.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/TranspositionTable.kt)): a 16-bit
  check from the key's low bits for each entry, three to a 32-byte cluster, the cluster found by multiplying the
  key's high bits onto the cluster count.
- *The accumulators* ([`Accumulator.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/eval/Accumulator.kt)): the "Finny
  table" refresh, and accumulators kept by ply and brought up to date only when evaluated, as the
  [nnue-pytorch documentation](https://official-stockfish.github.io/docs/nnue-pytorch-wiki/docs/nnue.html)
  describes them.
- *Gives-check* ([`Position.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/core/Position.kt)): the squares each kind
  of piece checks from and the pieces that uncover a check, worked out once a position for all its moves (its
  `checkSquares` and `blockersForKing`).
- *The `info` line*: the order of its fields, `seldepth`, `hashfull` counted over the first thousand clusters, and
  aspiration bounds told only after three seconds.
- *Tuning*: the SPSA schedule is [fishtest](https://github.com/official-stockfish/fishtest)'s; the driver,
  [`tools/spsa`](../tools/spsa), is Holt's own.

**[Dan Kelsey](https://github.com/kelseyde/calvin-chess-engine)**, Calvin (MIT): linear history bonuses with a cap;
the capture history and its indexing; node-type and capture reductions; time scaling by score stability (with his
factors) and by best-move effort; the non-pawn and continuation correction tables; the double extension; and the
king-bucketed, mirrored, output-bucketed network shape, in the line of Stockfish's king-relative inputs
([`HistoryHeuristic.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/HistoryHeuristic.kt),
[`CaptureHistory.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/CaptureHistory.kt),
[`Corrections.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/Corrections.kt),
[`Search.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/Search.kt)).

**[Triumviratus](https://github.com/Tors3/Triumviratus)** (GPL-3.0): first-layer switches kept apart by stage of the
game, one set for each stage told by the count of pieces on the board, with its cuts at nine, fifteen and twenty three
pieces, as its 8.0 network does it, taught as a base shared by the stages plus each stage's own part
([`Shape.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/eval/Shape.kt),
[`Accumulator.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/eval/Accumulator.kt)).

**[Gigantua](https://github.com/Gigantua/Gigantua)** (no licence stated): the approach of the legal move generator,
generating only legal moves from pin and check masks (`LegalMoves.kt`).

**[Reinhard Scharnagl](https://www.chessprogramming.org/Reinhard_Scharnagl)**: the numbering of the Chess960 starting
positions ([`FEN.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/core/FEN.kt)).

**[Larry Kaufman](https://www.chessprogramming.org/Larry_Kaufman)**: the Chess324 variant, as the
[Chess Programming Wiki](https://www.chessprogramming.org/Chess324) describes it.

**Root move ordering**: taking the root moves after the best in the order of the nodes their searches took the
iteration before is an old idea, as the Chess Programming Wiki's page on it describes; Holt orders by the count of
each root move's nodes it already keeps for the clock
([`RootEffort.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/RootEffort.kt)).

**Evaluation cache**: evaluations kept by the position's key, the
[evaluation hash table](https://www.chessprogramming.org/Evaluation_Hash_Table) the Chess Programming Wiki describes
([`EvaluationCache.kt`](../src/main/kotlin/no/bjerkholt/frode/holt/search/EvaluationCache.kt)).

**The [Chess Programming Wiki](https://www.chessprogramming.org/) community**, whose write-ups of the techniques
linked throughout these pages hold decades of engine-building knowledge.
