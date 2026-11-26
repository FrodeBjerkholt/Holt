# Holt

Holt is a [UCI](https://en.wikipedia.org/wiki/Universal_Chess_Interface) chess engine written in Kotlin by
[Frode Bjerkholt](https://github.com/FrodeBjerkholt). It evaluates positions with an
[NNUE](https://www.chessprogramming.org/NNUE) network trained on its own games, and plays standard chess,
[Chess960](https://en.wikipedia.org/wiki/Chess960) and [Chess324](https://www.chessprogramming.org/Chess324).

It has no GUI of its own: point a UCI chess GUI (e.g. [Arena](http://www.playwitharena.de/),
[CuteChess](https://cutechess.com/), [Banksia](https://banksiagui.com/)) at the built jar, or run it from a terminal
and talk UCI to it by hand.

## Building and running

Holt is built with Maven and needs JDK 26, for Maven itself too: `.mvn/jvm.config` gives Maven's JVM an option
(`--sun-misc-unsafe-memory-access=allow`) that older JDKs do not know, so that the Kotlin compiler can use
`sun.misc.Unsafe` without a warning on every build.

```bash
mvn package
```

This builds a shaded jar under `target/` holding the engine, the Kotlin runtime and the network it plays with:

```bash
java --add-modules jdk.incubator.vector -jar target/holt-DEV-SNAPSHOT.jar
```

**`--add-modules jdk.incubator.vector` is required.** The network is computed with the
[Vector API](https://openjdk.org/jeps/529), which is still an incubator module, and a jar cannot ask for one on its
own behalf. The flag belongs on every command that runs Holt, including the engine entry in a GUI and the tools
below. Started without it, Holt says so and stops rather than failing later with the clock running.

## Features

### Search

- Negamax alpha-beta with [principal variation search](https://www.chessprogramming.org/Principal_Variation_Search),
  iterative deepening and [aspiration windows](https://www.chessprogramming.org/Aspiration_Windows), the re-search
  after each fail high of the window a ply shallower
- [Quiescence search](https://www.chessprogramming.org/Quiescence_Search) that reads and writes the transposition
  table as the main search does
- A shared, lockless [transposition table](https://www.chessprogramming.org/Transposition_Table) of 32-byte clusters,
  three entries of eight bytes and a long holding a 16-bit check key for each, found by multiplying the key's high
  bits onto any number of clusters, with depth/age replacement that protects principal-variation entries; entries
  also keep the static evaluation, and the stored score stands in for it where the bound allows, in the quiescence
  search as well
- [Lazy SMP](https://www.chessprogramming.org/Lazy_SMP) on any number of threads sharing one table
- Pruning: [null move](https://www.chessprogramming.org/Null_Move_Pruning),
  [reverse futility](https://www.chessprogramming.org/Reverse_Futility_Pruning),
  [futility](https://www.chessprogramming.org/Futility_Pruning) of quiet moves and of captures,
  [late move pruning](https://www.chessprogramming.org/Futility_Pruning#MoveCountBasedPruning) and
  [SEE](https://www.chessprogramming.org/Static_Exchange_Evaluation) pruning of losing captures and quiet moves, all
  aware of whether the side to move is "improving", a quiet move's futility and exchange judged by the depth it is
  searched to once reduced, and futility pruning of the captures in the quiescence search
- [ProbCut](https://www.chessprogramming.org/ProbCut), off the principal variation from a depth of five: a capture
  whose exchange can bridge the gap, tried with the table's move first, that clears beta by a margin (less for an
  improving side) in the quiescence search and then three plies shallower (five for an improving side) ends the node,
  and the lower bound it found goes into the transposition table a ply deeper than it was searched
- [Late move reductions](https://www.chessprogramming.org/Late_Move_Reductions) in fractions of a ply, adjusted by
  history, improving, node type, captures and killers, with a deeper re-search for a reduced move that beats alpha
  clearly
- [Internal iterative reductions](https://www.chessprogramming.org/Internal_Iterative_Reductions) where the table has
  no move
- Singular extensions with double extensions, negative extensions and multi-cut
- [Correction history](https://www.chessprogramming.org/Static_Evaluation_Correction_History) by pawn structure, by
  the minor pieces and kings, by each side's other pieces, by the move just played, and by that move together with
  the one before it, each table read at a weight of its own
- A repetition inside the search tree counts as a draw at once; one reaching back into the game still has to occur
  twice
- [Syzygy](https://www.chessprogramming.org/Syzygy_Bases) tablebase probing in the search and at the root
- [Time management](https://www.chessprogramming.org/Time_Management) with a soft and a hard limit, the soft one
  scaled by how stable the best move and score are and by the share of the work spent on the best move; an
  interrupted iteration is kept when its best move overtook the old one with a score of its own, or broke the window
  high before its re-search was cut short, and a single legal move is played at once
- Twenty four search constants tuned together by [SPSA](https://www.chessprogramming.org/SPSA), fishtest style:
  +35.5 ± 20 Elo over 491 games against the hand-set values; twenty one of them, with the margins added since,
  tuned again over 20,000 game pairs: +8.0 ± 6.0 Elo over 4,006 games against the values before; thirty nine, the
  newer history and correction weights among them, tuned over 20,000 pairs more: +7.9 ± 5.9 Elo over 3,846 games

### Move ordering

- The transposition table move first, tried before any other moves are generated
- At the root, the moves after the best in the order of the nodes their searches took in the iteration before
- Captures by victim and attacker, with a capture history, and SEE to send the losing ones last
- Two killer moves per ply
- [History](https://www.chessprogramming.org/History_Heuristic), continuation history and a pawn history (by pawn
  structure, piece and square) for the quiet moves, all three read in the order and in the reductions
- The quiet tables are taught at every cutoff, and on two lesser occasions besides: the quiet move that led to a node
  that failed low is credited for the side that played it, and where the transposition table cuts a node off, its
  quiet move is credited and the quiet move before it held against where it came among the first few searched
- The quiet move that led to a node is also taught by how the static evaluation moved across it, once at every node:
  credited where it left the opponent worse off than its player stood, and held against where it did not
- History tables and killers are kept between the moves of a game, and cleared by `ucinewgame`

### Evaluation

- A `(768x4 -> 1024)x2 -> 1x8` [NNUE](https://www.chessprogramming.org/NNUE) network in integer arithmetic: four king
  buckets with horizontal mirroring, and eight output buckets chosen by the number of pieces left. It is embedded in
  the jar; the `EvalFile` option loads another
- The accumulators are kept by ply and updated lazily: a move only notes the pieces it moved, and when an evaluation
  is asked for, each ply still waiting is summed from the one below in a single pass, so taking a move back costs
  nothing. A king moving to another bucket is refreshed from a cache of the last sums for that bucket ("Finny tables")
- The plain `(768 -> n)x2 -> 1` shape in bullet's layout is still read
- The network was trained on 7,105.0 million positions from forty eight generations of self-play, each generation
  played by the network trained on everything before it. The networks through the fifteenth generation were
  trained by Holt's own trainer, all after them by [bullet](https://github.com/jw1912/bullet) on the GPU, set up as
  Holt's own trainer teaches the same shape; a network trained both ways from the same pile played level. Doubling the
  pile from seventeen generations to thirty two was worth 24 Elo at 512 wide, and 1024 wide on it 17 more. The
  hand-written evaluation it replaced (PeSTO tables with Texel-tuned terms) was removed in October 2026.
  From the thirty third generation on, a network taught from the whole pile has taken the jar's place for
  every billion positions added, without a match; this is the one taught from the first forty eight generations.
  From the forty eighth generation on, a generation is a billion positions, fifty runs of twenty million played on this
  machine and on a MacBook Pro M5 Max beside it, and a network is taught for each.

### Variants

- Chess960: castling is held as the king's square and the rook's, and FENs are read in X-FEN and Shredder-FEN and
  written back as `KQkq` where the rooks stand in their corners. With `UCI_Chess960` on, castling is written as the
  king taking its own rook
- Chess324, Larry Kaufman's variant: kings, rooks and pawns stand as in chess, while each side's queen, bishops and
  knights are shuffled independently, giving 324 starting positions
- `position chess960 N` and `position chess324 N` set up numbered starting positions (Holt's own extension of the
  protocol). Chess960 uses Scharnagl's numbering, 518 being the ordinary game; Chess324 has no published numbering,
  so Holt numbers it as white's back rank times eighteen plus black's, 247 being the ordinary game (see
  [`FEN.kt`](src/main/kotlin/no/bjerkholt/frode/holt/core/FEN.kt))

### Board representation

- [Bitboards](https://www.chessprogramming.org/Bitboards) with
  [magic bitboards](https://www.chessprogramming.org/Magic_Bitboards) for sliding pieces, the magics found at startup
- A fully legal move generator built from pin and check masks, with a generator of the captures and promotions alone
  for the quiescence search, and a test of whether a move gives check read from squares worked out once a position
- Incremental [Zobrist](https://www.chessprogramming.org/Zobrist_Hashing) keys in the
  [Polyglot](http://hgm.nubati.net/book_format.html) format, plus keys for pawns, for the minor pieces and kings, and
  for each side's other pieces for the correction history
- FEN, [EPD](https://www.chessprogramming.org/Extended_Position_Description) and SAN reading and writing; the move
  generator is checked by perft tests, in Chess960 too

## UCI options

| Option | Default | What it does |
| --- | --- | --- |
| `Hash` | 16 | Transposition table size in MB, 1 to 16384, all of it used; the Java heap (`-Xmx`) has to have room for it |
| `Threads` | 1 | Search threads |
| `Clear Hash` | | Empties the transposition table |
| `SyzygyPath` | | Folders holding Syzygy tablebases, separated as in the system's path |
| `EvalFile` | | A network to use instead of the embedded one |
| `OwnBook` | false | Play from the opening book named by `BookFile` |
| `BookFile` | | A [Polyglot](http://hgm.nubati.net/book_format.html) opening book, moves drawn by weight |
| `UCI_Chess960` | false | Chess960 castling notation |
| `RandomizeRootMoves` | true | Play a move near the best rather than always the best, early in the game |
| `RootMoveDelta` | 10 | How many centipawns below the best such a move may be |
| `RandomizeUntilMove` | 8 | The last move of the game that may be randomized |
| `MoveOverhead` | 30 | Milliseconds held back for the GUI on every move |
| `Ponder` | false | Name an expected reply with `bestmove`, and accept `go ponder` and `ponderhit` |
| `MultiPV` | 1 | Number of lines to search and report |

Root move randomization keeps games from repeating without costing strength: limited to the first eight moves it
played level with the search's own choice over 1,000 games (245-216-539), and a move the search could not vouch for
is never chosen. Turn it off for matches or test suites that need the same answer every time.

With `MultiPV` above one, each line is reported as `info ... multipv N`, and the first line's move is played. At one,
the search is exactly as without the option.

Each iteration is reported in Stockfish's order of fields:
`info depth D seldepth S [multipv N] score cp X|mate M [lowerbound|upperbound] nodes N nps N hashfull H [tbhits T]
time T pv ...`. `seldepth` is the furthest from the root any node of the iteration reached, quiescence included, the
most of any thread; `hashfull` is the thousandths of the transposition table's first thousand clusters that hold an
entry of the search under way; `tbhits` is told only where tablebases are loaded. Once a search has run three seconds,
a pass of the aspiration window that fails is told as it fails, its score marked `lowerbound` or `upperbound`. The last
line before `bestmove` is always an exact score for the move played: where that is a move drawn by
`RandomizeRootMoves`, a helper thread's answer, or the move after a bound, a line for it is written first.

The first `isready` runs a one-second warm-up, so that a JVM that has just started does not play its first moves at a
fraction of its speed.

`bench [depth]`, Holt's own command beside the protocol's, searches sixteen fixed positions to a depth (14 unless
given) on one thread, each from an emptied 64 MB table, and prints the nodes searched and the speed. The node count is
the same on every machine for one build and changes with any change to the search, so each commit that touches the
search records it; the speed is for setting two builds against each other on the same machine.

`tune` lists the numbers the search runs on that a tuning run may set, one a line with its value and its range. A
run sets them on the command line, `-Dholt.tune.NullMoveReduction=3`, where they are read once as the engine starts,
so that the search pays nothing for them; a value that is no number, or out of its range, stops the engine rather
than being passed over. [`tools/spsa`](tools/spsa) is the tuner that sets them by playing games.

## Tools

The jar holds four command-line tools beside the engine, each started by its class name, for example
`java --add-modules jdk.incubator.vector -cp target/holt-DEV-SNAPSHOT.jar RunSuite`.

- **`RunSuite <epd> [nodes] [hash] [threads] [words...]`** runs a test suite at a fixed node budget per position.
  Three suites are bundled in `src/test/resources`: the
  [Eigenmann Rapid Engine Test](https://www.chessprogramming.org/Eigenmann_Rapid_Engine_Test) (the default), the
  [Strategic Test Suite](https://www.chessprogramming.org/Strategic_Test_Suite) and Silent but Deadly. Besides
  `depth=N`, `net=FILE` and `syzygy=PATH`, it takes a switch word for every search technique (`nolmp`, `norfp`,
  `nosee`, `nocorr`, `nosingular`, `noprobcut`, `nopruning`, ...) that gives back the search as it was before that
  technique, and a few that turn optional ones on (`wide`, `nearbest`). Each correction table but the pawns' has one:
  `nominorcorr`, `nonpcorr`, `nocontcorr` and `nocont2corr`; `nopawnhist` leaves out the pawn history, and
  `nofaillowbonus` and `nottcutlearn` the two lesser occasions the quiet tables are taught on, and `noevaldiff` the
  teaching by how the evaluation moved. Two change only how fast the network's sums are kept, never a node count:
  `nofinny` and `noaccstack`. Two judge an iteration cut short, so they change a run to a node count but never one to
  a depth: `nopartial` and `noovertake`. Two are the root's: `nofhreduce` searches every pass of the aspiration window
  to the iteration's depth, and `norootnodes` keeps the root moves in the move picker's order. `RunSuite help` lists
  them all; an unknown word stops the run.
- **`RunDataGen <output> <positions> [nodes] [threads] [seed] [net=FILE] [vary=N] [start=chess324|chess960]`** plays
  the engine against itself and writes quiet positions as `FEN | score | result`, the text format
  [bullet](https://github.com/jw1912/bullet)'s tools read. Moves are drawn among those within `vary` centipawns of the
  best (30 by default) so that games diverge. Each thread's random sequence is drawn from the seed, so runs given seeds
  one apart play games of their own.
- **`RunShuffle <positions[,more]> <output.records> [seed] [keep=N]`** shuffles a pile of positions on disk without
  random reads, keeping the held-back validation positions at the end.
- **`RunTrainer <positions[,more]> <output> [hidden] [epochs] [threads] [result share] [kings=K] [outputs=N]
  [window=N]`** trains a network on the CPU: squared error against a blend of score and result, AdamW with a cosine
  step, and a fiftieth of the positions held back. The positions are memory-mapped as 28-byte records, and
  `window=N` streams a pile larger than memory through a sliding window of million-position blocks (shuffle it with
  `RunShuffle` first). `kings=4 outputs=8` trains the bucketed shape; without them it trains the plain one.

[`tools/nnue`](tools/nnue) holds a labeller, outside the build, that wrote Stockfish 17.1's expected score onto EPD
records for the tuner of the old hand-written evaluation.

[`tools/spsa`](tools/spsa) holds the SPSA tuner, outside the build too: it steps the numbers `tune` lists to either
side, plays the two sides against each other with fastchess, and moves each number towards the side that won, on
fishtest's schedule. A run is kept in a folder, can be stopped and gone on with, and can be tried out without games.

## Code layout

The code is in six packages under `no.bjerkholt.frode.holt`, each using only those before it:

| Package | Contents |
| --- | --- |
| `core` | Board, moves and rules, FEN, EPD and SAN; piece attacks in `core.piece` |
| `eval` | The network and its accumulators |
| `syzygy` | The tablebase reader |
| `search` | The search, its tables and the clock |
| `uci` | The protocol and the opening book |
| `tools` | Suite runner, data generator, shuffler and trainer |

The one exception is that a board keeps the network's accumulators up to date, so `core` and `eval` know each other
there. The root package holds only the launchers `Holt`, `RunSuite`, `RunDataGen`, `RunShuffle` and `RunTrainer`.

## How Holt is developed

Much of Holt's code, tests, tools and documentation has been written with [Claude Code](https://claude.com/claude-code),
Anthropic's AI coding assistant, under the author's direction. The author decides what is tried, what is kept and
what is published. Every change passes the test suite before it is committed, and every change meant to make the
engine stronger is first played against the engine without it. Commits the assistant wrote carry a `Co-Authored-By`
line naming the model.

Some cautions, stated plainly:

- Code written with an AI assistant can be wrong in ways that look right. The tests and matches catch much of that,
  not all of it. Read the code as you would any other contributor's, and report what you find.
- Code, data, file formats and ideas taken from elsewhere are credited below with the source's licence. A model
  trained on public code may still write something that resembles code it has seen. If a passage in Holt looks like
  yours, please open an issue, and it will be credited or rewritten.
- The Elo figures in this README come from matches on one desktop machine at short time controls, reported whether
  they favoured a change or not. Other hardware and time controls will give other numbers.
- As the licence says, Holt comes with no warranty of any kind, whoever or whatever wrote a given line.

## License

Holt is free software, licensed under the [GNU General Public License v3.0](LICENSE) or (at your option) any later
version. See [`LICENSE`](LICENSE) for the full text.

## Credits

Holt's code is its own, but it builds on published chess programming techniques and a few pieces of data and code
from elsewhere. Where code, data or a file format was taken, the source's licence is named; each of them allows
Holt's GPL-3.0-or-later.

- **[The Stockfish team](https://github.com/official-stockfish/Stockfish)** (GPL-3.0) — the compact 16-bit move
  encoding ([`Move.kt`](src/main/kotlin/no/bjerkholt/frode/holt/core/Move.kt)). The "improving" heuristic (also in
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
  ([`Search.kt`](src/main/kotlin/no/bjerkholt/frode/holt/search/Search.kt),
  [`PawnHistory.kt`](src/main/kotlin/no/bjerkholt/frode/holt/search/PawnHistory.kt),
  [`RootSearch.kt`](src/main/kotlin/no/bjerkholt/frode/holt/search/RootSearch.kt),
  [`TranspositionTable.kt`](src/main/kotlin/no/bjerkholt/frode/holt/search/TranspositionTable.kt)), as does the
  "Finny table" accumulator refresh and the accumulators kept by ply and brought up to date only when evaluated, as
  the [nnue-pytorch documentation](https://official-stockfish.github.io/docs/nnue-pytorch-wiki/docs/nnue.html)
  describes them ([`Accumulator.kt`](src/main/kotlin/no/bjerkholt/frode/holt/eval/Accumulator.kt)), and the test of
  whether a move gives check by the squares each kind of piece checks from and the pieces that uncover a check, worked
  out once a position for all its moves (its `checkSquares` and `blockersForKing`;
  [`Position.kt`](src/main/kotlin/no/bjerkholt/frode/holt/core/Position.kt)).
  The SPSA tuning follows [fishtest](https://github.com/official-stockfish/fishtest)'s schedule; the driver,
  [`tools/spsa`](tools/spsa), is Holt's own and no code was taken.
- **[Dan Kelsey](https://github.com/kelseyde/calvin-chess-engine)** (MIT) — from Calvin: linear history bonuses with a
  cap, the capture history and its indexing, node-type and capture reductions, time scaling by score stability (with
  his factors) and by best-move effort, the non-pawn and continuation correction tables, the double extension,
  and the king-bucketed, mirrored, output-bucketed network shape (in the line of Stockfish's king-relative inputs).
  No code was taken ([`HistoryHeuristic.kt`](src/main/kotlin/no/bjerkholt/frode/holt/search/HistoryHeuristic.kt),
  [`CaptureHistory.kt`](src/main/kotlin/no/bjerkholt/frode/holt/search/CaptureHistory.kt),
  [`Search.kt`](src/main/kotlin/no/bjerkholt/frode/holt/search/Search.kt)).
- **[Jamie Whiting](https://github.com/jw1912/bullet)** (MIT) — the network's plain shape, its integer arithmetic, its
  file layout and the training method (squared error through a sigmoid against blended score and result, AdamW with
  weights clipped to what sixteen bits hold) are those of the bullet trainer, so a bullet network loads as it is
  ([`Network.kt`](src/main/kotlin/no/bjerkholt/frode/holt/eval/Network.kt),
  [`Trainer.kt`](src/main/kotlin/no/bjerkholt/frode/holt/tools/Trainer.kt)). The network in the jar was itself
  trained by bullet, run outside the build.
- **[Andrew Grant](https://github.com/AndyGrant/Ethereal)** (no licence stated for the list) — the Chess960 perft
  positions in [`Chess960Test.kt`](src/test/kotlin/no/bjerkholt/frode/holt/core/Chess960Test.kt) are the first eight
  of his set, as the [Chess Programming Wiki](https://www.chessprogramming.org/Chess960_Perft_Results) lists them.
- **[Reinhard Scharnagl](https://www.chessprogramming.org/Reinhard_Scharnagl)** — the numbering of the Chess960
  starting positions ([`FEN.kt`](src/main/kotlin/no/bjerkholt/frode/holt/core/FEN.kt)).
- **[Larry Kaufman](https://www.chessprogramming.org/Larry_Kaufman)** — the Chess324 variant, as the
  [Chess Programming Wiki](https://www.chessprogramming.org/Chess324) describes it.
- **[Gigantua](https://github.com/Gigantua/Gigantua)** (no licence stated) — the approach of the legal move generator
  (`LegalMoves.kt`), generating only legal moves from pin and check masks; no code was taken.
- **[Ronald de Man](https://github.com/syzygy1/tb)** — the Syzygy file format and probing algorithm, as implemented in
  Stockfish's `tbprobe.cpp` (GPL-3.0; his own generator is GPL-2.0 and none of it is used):
  [`SyzygyIndex.kt`](src/main/kotlin/no/bjerkholt/frode/holt/syzygy/SyzygyIndex.kt),
  [`TablebaseFile.kt`](src/main/kotlin/no/bjerkholt/frode/holt/syzygy/TablebaseFile.kt),
  [`Tablebases.kt`](src/main/kotlin/no/bjerkholt/frode/holt/syzygy/Tablebases.kt) and
  [`SyzygyProbe.kt`](src/main/kotlin/no/bjerkholt/frode/holt/syzygy/SyzygyProbe.kt).
- **[Michael Buro](https://www.chessprogramming.org/ProbCut)** — ProbCut, in the form modern engines use, after his
  ProbCut for Othello; Holt follows Stockfish's shape of it without its code, and its depths are Holt's own
  ([`Search.kt`](src/main/kotlin/no/bjerkholt/frode/holt/search/Search.kt)).
- **Root move ordering** — taking the root moves after the best in the order of the nodes their searches took the
  iteration before is an old idea, as the Chess Programming Wiki's page on root move ordering describes; Holt orders by
  the count of each root move's nodes it already keeps for the clock
  ([`RootEffort.kt`](src/main/kotlin/no/bjerkholt/frode/holt/search/RootEffort.kt)).
- **[Fabien Letouzey](https://www.chessprogramming.org/Fabien_Letouzey) and the
  [Polyglot](https://www.chessprogramming.org/PolyGlot) project** (Polyglot is GPL; its
  [book format](http://hgm.nubati.net/book_format.html) is published as freely implementable, with its random numbers
  not covered by copyright, and only those are used) — the Zobrist keys use Polyglot's random numbers, and the book
  reader reads Polyglot's record layout; no Polyglot code is used
  ([`Polyglot.kt`](src/main/kotlin/no/bjerkholt/frode/holt/core/Polyglot.kt),
  [`Book.kt`](src/main/kotlin/no/bjerkholt/frode/holt/uci/Book.kt)).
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
  is kept in [`engine-interface.txt`](engine-interface.txt) (no licence stated for the text).
- The [Chess Programming Wiki](https://www.chessprogramming.org/) community, whose write-ups of the techniques linked
  throughout this README hold decades of engine-building knowledge.

If you believe something here is misattributed or missing a credit, please open an issue.
