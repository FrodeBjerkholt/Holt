# Holt

Holt is a [UCI](https://en.wikipedia.org/wiki/Universal_Chess_Interface) chess engine written in Kotlin by
[Frode Bjerkholt](https://github.com/FrodeBjerkholt).

It has no GUI of its own: point a UCI-compatible chess GUI (e.g. [Arena](http://www.playwitharena.de/),
[CuteChess](https://cutechess.com/), [Banksia](https://banksiagui.com/)) at the built jar, or run it directly from a
terminal and talk UCI to it by hand.

## Features

### Search

- Iterative deepening with [aspiration windows](https://www.chessprogramming.org/Aspiration_Windows)
- A choice among the moves nearly as good as the best, so that Holt does not play the same game twice: every root
  move after the first is scouted a tenth of a pawn below the best so far, so that one within that of it is scored
  exactly rather than merely dismissed, and `RandomizeRootMoves` then plays one of them drawn at random, for the
  first eight moves of a game and no further. The score and the line reported are the best move's, and a move the
  search could not vouch for is never chosen. Drawn through the whole game it lost 32.5 Elo, give or take 22, over
  493 games, one move in eight being a second choice; it is the opening that has to differ for the game to, and
  drawn for the first eight moves only it played level with the search's own choice, 245-216-539 over 1,000 games
- Negamax alpha-beta search with [principal variation search](https://www.chessprogramming.org/Principal_Variation_Search)
- [Quiescence search](https://www.chessprogramming.org/Quiescence_Search) at the leaves, which reads and writes the
  transposition table as the main search does: what a run of captures came to is kept for the next visit, and the
  capture that was best is tried first
- A shared [transposition table](https://www.chessprogramming.org/Transposition_Table) with lockless synchronization
  for safe concurrent access, clustered slots, and depth/age-based replacement that protects principal-variation
  entries. An entry carries the position's static evaluation as well, so a node the table knows is spared asking the
  network, and where the entry's bound says its score is the better guess, the score stands in for the evaluation in
  the pruning decisions
- [Null-move pruning](https://www.chessprogramming.org/Null_Move_Pruning)
- [Internal iterative reductions](https://www.chessprogramming.org/Internal_Iterative_Reductions): a node the
  transposition table has no move for is searched a ply shallower, and leaves one there for the next visit
- [Reverse futility (static null move) pruning](https://www.chessprogramming.org/Reverse_Futility_Pruning), trusting
  a side that is "improving" (its static evaluation higher than at its previous move) with a ply less of margin
- [Futility pruning](https://www.chessprogramming.org/Futility_Pruning)
- [Correction history](https://www.chessprogramming.org/Static_Evaluation_Correction_History): what the search
  has found the evaluation to be out by, in positions with the same pawns and the same side to move, is added to
  it before anything is pruned on its word; three more tables file the same by what white has besides its pawns, by
  what black has, and by the move just played
- [Late move pruning](https://www.chessprogramming.org/Futility_Pruning#MoveCountBasedPruning), stopping after half
  as many quiet moves for a side that is not improving
- [Late move reductions](https://www.chessprogramming.org/Late_Move_Reductions), worked out in fractions of a ply:
  less for a quiet move with a good history, and a ply more for a side that is not improving; a ply more at a node
  expected to be cut off and a ply less on the principal variation; a late capture and a killer reduced a ply less
  than the quiet moves around them; and a reduced move that beat alpha by a clear margin searched a ply deeper than
  asked rather than only at its full depth
- Pruning of captures and quiet moves that lose material, judged by
  [static exchange evaluation (SEE)](https://www.chessprogramming.org/Static_Exchange_Evaluation), near the horizon
  and in the quiescence search
- Check extensions and singular extensions with multi-cut: a move that stands far alone is given two plies off the
  principal variation, deep in the tree and once on a line, and the table's move is searched a ply shallower where it
  turns out not to stand alone at a node expected to be cut off (+13.6 Elo over 1,662 games)
- A line that comes back to a position it has passed through below the root is called a draw at once, without
  waiting for the third occurrence the rules ask for; a position from the game itself still has to come twice
- [ProbCut](https://www.chessprogramming.org/ProbCut), implemented but off by default
- [Lazy SMP](https://www.chessprogramming.org/Lazy_SMP) multi-threaded search sharing one transposition table
- [Time management](https://www.chessprogramming.org/Time_Management) with two limits: a soft one, past which no
  further iteration is begun, stretched while the best move or the score keeps changing and shortened once they have
  settled, and again by how much of the last iteration's work went into the best move, and a hard one several times
  as long that is only there to be safe. An iteration the clock interrupts is kept where it had scored a move above
  the one before it, a position with one legal move is played at once, and `MoveOverhead` says what to hold back
  for the GUI
- Pondering: with the `Ponder` option on, the engine names the reply it expects after its move, `bestmove e2e4
  ponder e7e5`, and a `go ponder` searches the position the GUI sends with no clock running, holds its answer back
  until the GUI says `ponderhit` or `stop` however soon the search has run out of depth or found a mate, and on
  `ponderhit` goes on with the very search it has, the time for the move counted from that moment
- [Syzygy endgame tablebase](https://www.chessprogramming.org/Syzygy_Bases) probing, both during search and to rank
  and choose the best move at the root
- Twenty four of the search's constants (the pruning margins and depths, the reduction table, the null move
  reduction, the history bonuses, the extension depths, the aspiration window and the time management factors)
  tuned together by [SPSA](https://www.chessprogramming.org/SPSA) in the way the Stockfish project's fishtest does
  it: 1,500 iterations of 28 games at 8+0.08 between two engines nudged opposite ways. The null move reduction
  moved furthest, from a ply for every six of depth to one for every three; late moves are reduced about a seventh
  less, and a move that stands far alone is given its second ply from six plies left rather than eight. Against the
  hand-set values they scored 129-79-283, 35.5 Elo, give or take 20, over 491 games

Most of these can be switched off individually from the command line (see [`Suite`](#test-suites--tuning) below),
which is how the engine's own strength gains have been measured.

### Move ordering

- Transposition table move first, and before the rest of the moves are so much as generated: the position vouches
  for it from the piece and the pin and check masks alone, and the list is built only if a second move is wanted
- Winning captures ordered by victim then attacker value, gated by SEE, and among captures of one kind of piece by a
  capture history: which of them have been cutting off, and which were tried and found wanting
- Two killer moves per ply
- [History heuristic](https://www.chessprogramming.org/History_Heuristic) and continuation ("counter-move") history
  for ordering the remaining quiet moves; a cutoff moves a score by a fixed amount a ply, capped, so that a table
  fills in a few dozen cutoffs, and the quiet moves tried before a capture cut off are held against as those tried
  before a quiet move are
- Losing captures last
- What the search has learned is kept from one move of a game to the next, not only the transposition table but
  the history tables, the killers and the pawn hash table as well, and cleared by `ucinewgame`

### Evaluation

- **A learnt evaluation, which is what the engine plays with**: a `(768x4 -> 256)x2 -> 1x8` neural network of the
  [NNUE](https://www.chessprogramming.org/NNUE) kind, in whole numbers throughout, whose running sums the board keeps
  up to date as pieces come and go. It is carried in the jar and needs no file; the `EvalFile` option names another
  one to play with instead. It is 256 wide with four king buckets and eight output buckets, and was trained on 850.2
  million positions of Holt's own play in nine generations, the first played by the written evaluation and each
  later one by the network taught from everything before it. Generation after generation added strength until the
  shape was full: at 128 wide the fifth
  generation's network played 35 Elo above the one taught from the first 230.4 million positions, and at 64 wide
  that pile played 41 above the same shape taught from the first 110.4 million, which played 24 above 97.9 million,
  which played 136 above the first 37.9 million, which in turn beat the written evaluation below by 121 Elo; the
  sixth generation, a third more positions at 128 wide, was worth 4 Elo over 2,000 games, which no match can see,
  the seventh, a quarter more at 256 wide and the first played with drawn moves, 8 over 1,000, and the eighth, a
  fifth more, 10 over 1,000. What paid next was the shape: on the nine generations' 850.2 million positions the
  network with king buckets and output buckets beat a plain 256-wide one taught from the same positions by 31 Elo
  over 664 games, at a seventh fewer nodes a second, and the eighth generation's plain network, which it replaced in
  the jar, by 38 over 541.
  Both halves of the data matter: at the same number of positions, games the network played teach a network 32 Elo
  more than games the written evaluation played, and keeping the older and weaker positions rather than starting
  afresh is worth another 45
- That shape, `(768x4 -> n)x2 -> 1x8`, is the second of two the engine reads: the 768 switches come in four sets
  chosen by where each side's own king stands, a side whose king is on the e to h files sees the board in a mirror
  so that both halves teach the same weights, and the last step has eight sets of weights chosen by how many pieces
  are left. A king move into another region marks that side's sums to be built again from the board before they are
  next read, which makes a move taken back free. They are built again from a cache rather than from nothing: each
  side keeps the sums it last had for each region and the pieces it had them for, and only the pieces that have come
  and gone since are added and taken away, which gives the same sums to the last bit. It saves about four percent of
  the time in endgames, where kings move, and nothing measurable in the middlegame, and against the engine without it
  it scored 170-118-409, 26 Elo, give or take 16.5, over 697 games, more than so small a saving can account for. The
  king buckets may also be eight, each of the four cut in two (the
  back rank from the second, the third from the fourth, the fifth and sixth from the seventh and eighth), which the
  trainer teaches with `kings=8`; the shipped network has four. A file of the first shape, `(768 -> n)x2 -> 1`, is
  still read and summed exactly as before, to the node; the second announces itself with an eight-short header
- How wide to make it is a question about the data and not about the shape, and the answer has changed twice as the
  pile grew. On the first generation's 37.9 million positions a 128-wide network fit them by a fraction more and
  cost more to ask at every node; it lost by 40 Elo over 663 games, and still by 16 over 800 once the Vector API had
  paid most of that cost back. On 230.4 million it won by 66 Elo over 334 games, and on 477.5 million a 256-wide
  network wins by 37 over 602 at a fifth fewer nodes a second: each width stops being able to use what it is given,
  which is what more positions paying less and less has meant both times. The held back error favoured the wider
  network on every pile, including the one where 128 wide lost, so it is the games that decide this and not the fit
- A tapered, material-and-piece-square evaluation built on
  [PeSTO](https://www.chessprogramming.org/PeSTO)'s tables, selectable on its own via the `pesto` flag
- A fuller evaluation written by hand, adding mobility, king safety, king activity, pawn structure (passed,
  candidate passed, isolated, doubled, backward, connected pawns), rooks on open and semi-open files, the bishop
  pair, outside pawn majorities, and threats (pieces attacked by pawns or by lesser pieces, and pieces left
  hanging), selectable via the `written` flag
- Weights fitted to game outcomes by a [Texel-style tuner](https://www.chessprogramming.org/Texel%27s_Tuning_Method)
  rather than hand-picked

### Board representation

- [Bitboards](https://www.chessprogramming.org/Bitboards) with [magic bitboard](https://www.chessprogramming.org/Magic_Bitboards)
  move generation for sliding pieces, with magic numbers found at startup
- A fully legal move generator built directly from pin and check masks, rather than generating pseudo-legal moves
  and filtering them
- Incrementally updated [Zobrist hashing](https://www.chessprogramming.org/Zobrist_Hashing), compatible with the
  [Polyglot](http://hgm.nubati.net/book_format.html) key format
- Incrementally updated piece-square and pawn-structure scores

### UCI protocol and tooling

- `Hash`, `Threads`, `Clear Hash`, `SyzygyPath`, `EvalFile`, `OwnBook`, `BookFile`, `UCI_Chess960`,
  `RandomizeRootMoves`, `RootMoveDelta`, `RandomizeUntilMove`, `MoveOverhead`, `Ponder` and `MultiPV` UCI options;
  `MultiPV` asks for that many lines, each reported as `info ... multipv N` with its own score and line: the best
  move is searched for as ever, then the best of the moves left, and so on down, each line inside a window around
  what it scored the iteration before, put in the order of their scores once all are in so that line one is the best,
  with every thread of a group searching them and the first thread's answer
  the one reported. Left at one the search and its reports are what they were, to the node. A search for several
  lines plays the first line's move, draws nothing among the near best, and does not stop at a mate on the first
  line, since the others are what was asked for;
  `EvalFile` names a network to play with in place of the one carried in the jar, and `RandomizeRootMoves`, on by
  default, plays a move within `RootMoveDelta` centipawns of the best rather than always the best until the game has
  passed move `RandomizeUntilMove`, which a match or a test suite wanting the search's own answer every time turns
  off
- [Chess960](https://en.wikipedia.org/wiki/Chess960): the king and the rooks may start anywhere on the back rank, and
  castling still puts the king on g or c with the rook beside it, wherever the two of them came from, a king that is
  already on its square staying put while the rook goes round it. The castling field of a FEN is read as chess
  writes it, as X-FEN, where `K` means the outermost rook on that side of the king, and as Shredder-FEN, where a
  file letter names the rook, and written back as `KQkq` where the rook is in its corner and as file letters where
  it is not, so that a position reads back as itself. Castling is read by either of its names, the king's two
  squares or the king onto its own rook, and written as the latter when `UCI_Chess960` is on, which is the one name
  that is never also a plain step of the king
- [Chess324](https://www.chessprogramming.org/Chess324), Larry Kaufman's variant, in which the kings, rooks and
  pawns stand where chess puts them and each side's queen, bishops and knights are shuffled on the five squares
  between, the bishops on different colours and the two sides shuffled without regard to each other: eighteen back
  ranks a side, 324 positions, chess in every rule. `position chess324 N` sets number N up, and `position chess960
  N` its Chess960 counterpart, both Holt's own words beside the protocol's; Chess960 is numbered as Reinhard
  Scharnagl numbered it, 518 being the ordinary game, and Chess324, which has no published numbering, as
  [`FEN.kt`](src/main/kotlin/no/bjerkholt/frode/holt/FEN.kt) says, white's back rank times eighteen plus black's,
  247 being the ordinary game
- An opening book in the [Polyglot](http://hgm.nubati.net/book_format.html) format, which `BookFile` names and
  `OwnBook` turns on, both needed and off by default since a GUI or a rating list running its own openings wants the
  engine's book quiet. The records for a position are found by halving the file's list of keys, and where it knows
  several moves one is drawn among them by their weights, for either colour. Without a book, and with
  `RandomizeRootMoves` off, the search is settled and Holt plays the same game every time against the same opponent;
  with a book it varies from the first move, and the move costs nothing of the clock because nobody had to search
  for it
- A one second warm-up on the first `isready`, so that a virtual machine that has only just started does not play
  its first moves at a fraction of its speed with the clock running
- `perft` and full-position perft for move generator verification, in Chess960 too
- FEN and [EPD](https://www.chessprogramming.org/Extended_Position_Description) reading and writing, and a SAN
  parser for interpreting EPD best/avoid-move fields

### Test suites & tuning

- A command-line test-suite runner (`Suite`) that plays a fixed node budget per position and scores results against
  three published EPD suites bundled in `src/test/resources`: the
  [Eigenmann Rapid Engine Test (ERET)](https://www.chessprogramming.org/Eigenmann_Rapid_Engine_Test), the
  [Strategic Test Suite (STS)](https://github.com/fsmosca/STS-Rating) by Dann Corbit and Swaminathan Natarajan, and
  Dann Corbit's Silent But Deadly (SBD) suite
- The same runner exposes flags to disable individual search and evaluation features (`nolmp`, `nofp`, `nosee`,
  `noimp`, `noimpred`, `noiir`, `notwofold`, `nocorr`, `noqtt`, `nocont`, `nolinhist`, `nocapthist`, `nocutmalus`,
  `nokindred`, `nocapred`, `nokillred`, `nodeeper`, `noeffort`, `noscorestab`, `nopartial`, `noonemove`, `notteval`,
  `nottscore`, `nonpcorr`, `nocontcorr`, `nostaged`, `nomerged`, `nodoubleext`, `nonegext`, `nosingular`,
  `nomulticut`, `probcut`, `nopruning`, `nofinny`, `pesto`, `written`, `wide`, `nearbest`, and more; `RunSuite help`
  lists every one with what it does, and a word it does not know stops the run rather than being passed over),
  used to measure what each one is worth
- A [Texel-style](https://www.chessprogramming.org/Texel%27s_Tuning_Method) evaluation tuner that fits the weights
  in `Weights.kt` by coordinate descent, either to how the games its positions came from finished or, with `evals`,
  to the expected scores a stronger engine gave the same positions, which is a far less noisy answer to what each
  one is worth
- A self-play data generator (`RunDataGen`) that plays the engine against itself at a few thousand nodes a move from
  random openings, out of the ordinary starting position or, with `start=chess324` or `start=chess960`, out of a
  starting position of the variant drawn for each game, drawing among the moves the search found nearly as good as
  the best so that games from like openings part company, and writes every quiet position with the search's score
  and the game's result, in the text form the [bullet](https://github.com/jw1912/bullet) trainer's tools read
- A trainer (`RunTrainer`) that teaches a network from those positions on the processor, several threads to a batch
  and the rows added a vector at a time: squared error against a blend of score and result, Adam with a cosine
  step, a fiftieth of the positions held back to show overfitting, and the network written after every pass, in
  bullet's format for the first shape and in Holt's second format with `kings=4 outputs=8`, which teaches each point
  of view from its own king and a set of output weights for each band of piece counts. The positions are not read into
  memory but mapped into it: each file of them gets a file of 28-byte records beside it, written the first time it
  is read and added to when it has grown, so the pile is bounded by neither the heap nor what one array holds, and
  is read once rather than at every run. A pile larger than memory is gone through with `window=N`: the positions
  are cut into blocks of a million and N of them are open at a time, each position being the next of a block chosen
  at random among them and a block that is used up replaced by the next, so that a batch still mixes positions from
  many places while the reading stays within a couple of gigabytes. For the blocks to be samples of the whole pile and
  not slices of one generation the pile is shuffled once on the disk first, by `RunShuffle`: a two-pass shuffle that
  scatters the positions over some dozens of files at random and shuffles each in memory, without a random read, and
  keeps the held back fiftieth where it is. On one pile a network taught from the shuffled records ended its ten
  passes at a held back error of 0.024429 against 0.024422 for a shuffle of everything, and was level with it at every
  pass between, where the blocks of the pile as it lay stayed 0.0007 behind for five passes
- [`tools/nnue`](tools/nnue), the labeller behind those expected scores: a single Java file that reads the network
  embedded in a Stockfish 17.1 executable and writes Stockfish's expected score onto every record of an EPD file

## Building and running

Holt is built with Maven and requires JDK 26, also for Maven itself: `.mvn/jvm.config` gives Maven's JVM an option
(`--sun-misc-unsafe-memory-access=allow`) that older JDKs do not know. It lets the Kotlin compiler, which runs inside
Maven, use `sun.misc.Unsafe` without JDK 26 warning about it on every build. The build is otherwise free of Maven and
compiler warnings, and should be kept so; the one line left is the test JVM saying it uses the incubator module (see
below), which the JDK has no way to turn off.

```bash
mvn package
```

This produces a shaded jar under `target/` containing the engine, its Kotlin runtime and the network it plays
with, which any UCI GUI can run directly, or which can be driven by hand over stdin/stdout:

```bash
java --add-modules jdk.incubator.vector -jar target/holt-DEV-SNAPSHOT.jar
```

**The `--add-modules jdk.incubator.vector` is required, not optional.** The network adds its rows up and weighs its
sums with the [Vector API](https://openjdk.org/jeps/508), which is still an incubator module, and a virtual machine
leaves such a module alone unless it is asked for it. A jar cannot ask on its own behalf, so the flag belongs on
every command that runs Holt, including the entry in a GUI's engine list and the `RunSuite`, `RunDataGen` and
`RunTrainer` tools. Started without it, Holt says so and stops rather than failing later with the clock running.

## How Holt is developed

Much of Holt's code, tests, tools and documentation has been written with [Claude Code](https://claude.com/claude-code),
Anthropic's AI coding assistant, working under the author's direction. The author decides what is tried, what is kept
and what is published. Every change has to pass the test suite before it is committed, and every change meant to make
the engine stronger is first played against the engine without it, in matches on the author's machine. Commits the
assistant wrote carry a `Co-Authored-By` line naming the model.

That way of working comes with some cautions, stated plainly:

- Code written with an AI assistant can be wrong in ways that look right. The tests and the matches catch much of
  that, not all of it. Read the code as you would any other contributor's, and report what you find.
- Where code, data or a file format was taken from elsewhere, or an idea followed, it is credited below with the
  source's licence, and the assistant works to that rule. A model trained on public code may still write something
  that resembles code it has seen. If a passage in Holt looks like yours, please open an issue, and it will be
  credited or rewritten.
- The strength figures in this README come from matches on one desktop machine at short time controls, reported
  whether they favoured a change or not. They are measurements, not guarantees: other hardware and other time
  controls will give other numbers.
- As the licence says, Holt comes with no warranty of any kind, whoever or whatever wrote a given line.

## License

Holt is free software, licensed under the [GNU General Public License v3.0](LICENSE) or (at your option) any later
version. See the [`LICENSE`](LICENSE) file for the full text.

## Credits

Holt's own search, evaluation, and board representation code is original, but it builds on published chess
programming techniques and a few pieces of data and code from elsewhere in the chess programming community. In the
spirit of the GPL's requirement to credit and preserve notices on work you build on, and simply because it is owed.
Where code or a file format was taken from a source rather than a technique, the source's licence is named; Holt is
itself under the GPL-3.0 or later, which each of them allows:

- **[Ronald Friederich](https://www.chessprogramming.org/PeSTO)** — the piece-square tables used by `PestoEvaluator`
  are [PeSTO](https://www.chessprogramming.org/PeSTO)'s, arrived at by tuning rather than by hand
  ([`PestoEvaluator.kt`](src/main/kotlin/no/bjerkholt/frode/holt/PestoEvaluator.kt)).
- **[Peter Österlund](https://www.chessprogramming.org/Texel%27s_Tuning_Method)** — the evaluation tuner
  (`Tuner.kt`) implements the tuning method from his engine Texel: fit weights by minimizing the mean-square error
  between a sigmoid of the static evaluation and each position's game result
  ([`Tuner.kt`](src/main/kotlin/no/bjerkholt/frode/holt/Tuner.kt)).
- **[The Stockfish team](https://github.com/official-stockfish/Stockfish)** (GPL-3.0) — `Move`'s compact 16-bit
  encoding is based on [Stockfish's](https://github.com/official-stockfish/Stockfish/blob/master/src/types.h)
  ([`Move.kt`](src/main/kotlin/no/bjerkholt/frode/holt/Move.kt)). The "improving" heuristic used to scale reverse
  futility pruning, late move pruning and late move reductions, and probing endgame tablebases no deeper than the
  root, and where the line is drawn for calling a repetition a draw the first time, follow the approach used in
  Stockfish (and, for the improving-side reduction, [Ethereal](https://github.com/AndyGrant/Ethereal), GPL-3.0, too)
  ([`Search.kt`](src/main/kotlin/no/bjerkholt/frode/holt/Search.kt)). The threat terms, pieces attacked by pawns or
  by lesser pieces and pieces left hanging, are a reduced form of those in Stockfish's classical evaluation
  ([`DefaultEvaluator.kt`](src/main/kotlin/no/bjerkholt/frode/holt/DefaultEvaluator.kt)). The expected scores the
  tuner can be pointed at are Stockfish 17.1's NNUE evaluation of each tuning position, passed through Stockfish's
  own win-rate model ([`Tuner.kt`](src/main/kotlin/no/bjerkholt/frode/holt/Tuner.kt)). The quiet moves tried
  before a capture cut a node off being held against them, as those tried before a quiet move are, is Stockfish's
  practice too, and searching a reduced move that beat alpha by a clear margin a ply deeper than asked, with the
  margin it has to beat alpha by, follows Stockfish's search, as do keeping the static evaluation in the
  transposition table, letting the table's score stand in for it where its bound allows, searching the table's move
  shallower where it turns out not to stand alone, and giving a lone move its second ply at most once along a line
  ([`Search.kt`](src/main/kotlin/no/bjerkholt/frode/holt/Search.kt),
  [`TranspositionTable.kt`](src/main/kotlin/no/bjerkholt/frode/holt/TranspositionTable.kt)). Building a king's new
  sums from a cache of the last ones for each region, rather than from nothing, follows the refresh table Stockfish's
  authors call Finny tables ([`Network.kt`](src/main/kotlin/no/bjerkholt/frode/holt/Network.kt)). The search's constants
  were tuned by SPSA as the project's [fishtest](https://github.com/official-stockfish/fishtest) runs it, with its
  schedule for the steps and the gains; the driver is Holt's own, kept outside the repository, and no code was taken.
- **[Dan Kelsey](https://github.com/kelseyde/calvin-chess-engine)** (MIT) — how far a cutoff moves a history score,
  a fixed amount for every ply of depth up to a cap rather than the square of the depth; the capture history, indexed
  by the piece capturing, the square and the kind of piece taken; reducing a late move a ply more at a node expected
  to be cut off and a ply less on the principal variation; reducing late captures as well as late quiet moves;
  scaling a move's time by how steady the score has been from one iteration to the next, with his factors, and by
  the share of the last iteration's work that went into the best move; and the correction tables filed by what each
  side has besides its pawns and by the move just played; and the second ply for a move that stands far alone, all
  follow Calvin, whose search and time management were read for the comparison, and Stockfish's before it for the
  share; and the network's second shape, the king buckets with the mirror and the output buckets by material, is
  Calvin's too, in the line of Stockfish's king-relative inputs; no code was taken
  ([`HistoryHeuristic.kt`](src/main/kotlin/no/bjerkholt/frode/holt/HistoryHeuristic.kt),
  [`CaptureHistory.kt`](src/main/kotlin/no/bjerkholt/frode/holt/CaptureHistory.kt),
  [`Search.kt`](src/main/kotlin/no/bjerkholt/frode/holt/Search.kt)).
- **[Jamie Whiting](https://github.com/jw1912/bullet)** (MIT) — the network's shape, its arithmetic in whole
  numbers, the file it is kept in and the way it is taught (squared error through a sigmoid against score and result
  blended, AdamW with its weights kept within what sixteen bits can hold) are those of his bullet trainer, so that a
  network trained with bullet can be read as it is
  ([`Network.kt`](src/main/kotlin/no/bjerkholt/frode/holt/Network.kt),
  [`Trainer.kt`](src/main/kotlin/no/bjerkholt/frode/holt/Trainer.kt)).
- **[Andrew Grant](https://github.com/AndyGrant/Ethereal)** (no licence is stated for the list) — the Chess960 perft
  positions the move generator is checked against are the first eight of the set he made for Ethereal by playing
  eight moves at random from every starting position, as the
  [Chess Programming Wiki](https://www.chessprogramming.org/Chess960_Perft_Results) lists them, with their counts
  ([`Chess960Test.kt`](src/test/kotlin/no/bjerkholt/frode/holt/Chess960Test.kt)).
- **[Reinhard Scharnagl](https://www.chessprogramming.org/Reinhard_Scharnagl)** — the numbering of the Chess960
  starting positions, unpacked bishop by bishop, queen, knights and then rooks and king, is his
  ([`FEN.kt`](src/main/kotlin/no/bjerkholt/frode/holt/FEN.kt)).
- **[Larry Kaufman](https://www.chessprogramming.org/Larry_Kaufman)** — Chess324 is his variant, followed as the
  [Chess Programming Wiki](https://www.chessprogramming.org/Chess324) describes it; the numbering of its positions
  is Holt's own, since none is published.
- **[Gigantua](https://github.com/Gigantua/Gigantua)** (no licence is stated) — the legal move generator
  (`LegalMoves.kt`) is mostly based on Gigantua's approach: generating only fully legal moves directly, using pin and
  check masks, rather than generating pseudo-legal moves and filtering them; no code was taken.
- **[Ronald de Man](https://github.com/syzygy1/tb)** — endgame tablebase probing follows the Syzygy tablebase file
  format and probing algorithm he designed, as implemented in Stockfish's `tbprobe.cpp` (GPL-3.0; his own generator is
  GPL-2.0 and none of it is used): the index in
  [`SyzygyIndex.kt`](src/main/kotlin/no/bjerkholt/frode/holt/SyzygyIndex.kt), the file format in
  [`TablebaseFile.kt`](src/main/kotlin/no/bjerkholt/frode/holt/TablebaseFile.kt), the set of tables in
  [`Tablebases.kt`](src/main/kotlin/no/bjerkholt/frode/holt/Tablebases.kt) and the probing in
  [`SyzygyProbe.kt`](src/main/kotlin/no/bjerkholt/frode/holt/SyzygyProbe.kt).
- **[Michael Buro](https://www.chessprogramming.org/ProbCut)** — the search's optional ProbCut pruning is his
  technique, in the form modern engines use it
  ([`Search.kt`](src/main/kotlin/no/bjerkholt/frode/holt/Search.kt)).
- **[Fabien Letouzey](https://www.chessprogramming.org/Fabien_Letouzey) and the
  [Polyglot](https://www.chessprogramming.org/PolyGlot) project** (Polyglot is GPL; its
  [book format](http://hgm.nubati.net/book_format.html) is published with the word that it may be freely
  implemented and that its table of random numbers is not covered by copyright, and only they are used) — Zobrist
  hashing follows
  the Polyglot opening book key format, so Holt's position keys are Polyglot-compatible, and the book reader reads
  Polyglot's own record layout, which is how a book published for any other engine can be played here. The random
  numbers the keys are built from are the ones Polyglot publishes; no Polyglot code is used
  ([`Zobrist.kt`](src/main/kotlin/no/bjerkholt/frode/holt/Zobrist.kt),
  [`Book.kt`](src/main/kotlin/no/bjerkholt/frode/holt/Book.kt)).
- **[Walter Eigenmann](https://www.chessprogramming.org/Eigenmann_Rapid_Engine_Test)** (no licence is stated) — the
  Eigenmann Rapid Engine Test (`eret.epd`) is bundled and used as the default test suite for benchmarking search
  changes, as he published it in
  [Glarean Magazin](https://glarean-magazin.ch/2017/03/05/computerschach-testaufgaben-engines-eigenmann-rapid-engine-test-eret/).
- **[Dann Corbit](https://www.chessprogramming.org/Dann_Corbit) and
  [Swaminathan Natarajan](https://www.chessprogramming.org/Swaminathan_Natarajan)** (no licence is stated) — the
  [Strategic Test Suite](https://www.chessprogramming.org/Strategic_Test_Suite) (`sts.epd`) is bundled and used to
  measure positional understanding, in the form published at its
  [site](https://sites.google.com/site/strategictestsuite/) and in Ferdinand Mosca's
  [STS-Rating](https://github.com/fsmosca/STS-Rating) (MIT), whose regression the suite runner's Elo estimate follows.
- **[Dann Corbit](https://www.chessprogramming.org/Dann_Corbit)** (no licence is stated) — the
  [Silent but Deadly](https://www.chessprogramming.org/Silent_but_Deadly) suite (`sbd.epd`) is bundled and used as a
  quiet-position test set.
- **[Stefan Meyer-Kahlen](https://www.shredderchess.com/) and Rudolf Huber** — Holt implements the
  [Universal Chess Interface](https://www.chessprogramming.org/UCI) protocol they specified for Shredder; a copy of
  that specification, as
  [published by Shredder](https://www.shredderchess.com/chess-features/uci-universal-chess-interface.html), is kept
  in [`engine-interface.txt`](engine-interface.txt) for reference (no licence is stated for the text).
- The wider [Chess Programming Wiki](https://www.chessprogramming.org/) community, whose write-ups of the
  techniques linked throughout this README document decades of collected engine-building knowledge.

If you believe something here is misattributed or missing a credit it deserves, please open an issue.
