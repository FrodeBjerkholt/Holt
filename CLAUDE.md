# Holt: standing notes for Claude

Holt is a UCI chess engine written in Kotlin (Maven, JDK 26), package `no.bjerkholt.frode.holt`, licensed
GPL-3.0-or-later. These notes hold what every session needs whatever machine it runs on. The state of the work
is not kept here: it is in the session's plan and memory, or in a hand-over document the owner points to.

## The goal

Make Holt the strongest chess engine running on the JVM, which means beating
[Calvin](https://github.com/kelseyde/calvin-chess-engine) (6.1.1 is about 3620 Elo: NNUE, modern search, MIT).
Games decide what is an improvement. The test suites (ERET, STS, WAC) are sanity checks only. Prefer work that
carries over to a network engine: search, time management, speed, test tooling. The evaluation network is the
necessary big step, and the only evaluation: the one written by hand was taken out in October 2026.

## How the work goes

- One step at a time: implement, measure honestly, report with the numbers, and wait for the owner's decision.
- Commit only when the owner asks, one commit per accepted step. Never push; the owner pushes.
- Commit messages follow the existing ones: a past-tense title, a body that says what changed, why, and what was
  measured, ending with the `Co-Authored-By` line the session is given. Commits are GPG-signed, so pinentry may
  open and only the owner can type the passphrase: run the commit, say so, and wait.
- The documentation is brought in line in the same round as the change: README.md is the front page, and the
  details are in `doc/` (features, UCI options, RunSuite switch words in tools, credits).
- Code, data or a file format taken from outside gets a credit in `doc/credits.md` with the source's licence,
  checked at the source. A technique followed without copying needs the credit but no licence.
- Any download needs the owner's explicit permission first, with file name, source and size.
- Report failures and neutral results as plainly as gains. A change that shows no gain is taken out of the tree and
  its patch kept.

## Code conventions

- The code is in packages under `no.bjerkholt.frode.holt`: `core` (with `core.piece`), `eval`, `syzygy`, `search`,
  `uci` and `tools`, each using only those before it, apart from `core` and `eval` knowing each other through the
  accumulator a board keeps. The root package holds only the launchers `Holt`, `RunSuite`, `RunDataGen`, `RunShuffle`
  and `RunTrainer`, whose class names the jar and the scripts start, so they stay where they are.
- Every search technique has a field on `SearchOptions`, which `Search` is given, and a RunSuite switch word (`norfp`,
  `nolmp`, `noiir`, `notwofold`, `nocorr`, `noqtt`, ...) that gives the search before it back exactly. Check it: Win
  At Chess to a fixed depth of 10 must visit the same node count with the word as the build before visited without
  the change.
  Every number the search runs on that a run may tune is a field of `Tuning`, read once at start from
  `-Dholt.tune.<Name>=<value>` and folded into the compiled code like a constant; `tune` on the protocol lists them
  with their ranges. A new margin or depth goes there, not in a `const val`.
- A change to the search is checked for speed as well as for nodes, which say nothing of it. Time `bench` to depth
  14 and to depth 16 in nodes a second, as alternating pairs of the build before and the build after on a machine
  with nothing else running, and report the means and their standard error; Win At Chess to depth 10 in CPU seconds
  is given beside them and no longer decides (since 2026-11-21: a third of that run is the compiler and an eighth
  the suite emptying the table before each position, so half of it is not search). A node takes about a
  microsecond, so a value read from memory in place of an argument, or code moved to another class, can cost a
  percent or two in the nodes: the same work laid out otherwise by the compiler has measured that much either way,
  so a difference is believed where both depths agree and it is several standard errors. A change slower than that
  is taken out and its patch kept.
- Tests are kotest `FunSpec`s with sentence-like names. `mvn -o clean test` must pass before a change is offered
  for commit. Node-count tests over four positions are fragile: where a saving is thin, assert that turning the
  technique off changes the search, and record the numbers in a comment.
- Documentation comments are plain explanatory prose in the voice of the existing files. Say why, not only what.
- Spotless with ktfmt (width 119) reformats on compile, so scripted edits must match the reformatted text. Files
  are CRLF in the working tree on Windows (`core.autocrlf=true`); scripted edits must keep that.

## Measuring strength

- cutechess-cli, SPRT with elo0=0 elo1=10 alpha=beta=0.05, 8+0.08, Hash 64, Threads 1, the UHO book
  (`UHO_Lichess_4852_v1.epd`, CC0, since 2026-10-31; the balanced book before it) played with both colours, engines
  run with `-Xmx512m -XX:+UseSerialGC`. `RandomizeRootMoves` is set to false for both engines (since 2026-11-21; it
  is on unless set, and was on in every match before that): the book varies the games, and moves drawn in the first
  eight pull the two games of a pair apart. Adjudication: draw movenumber=40 movecount=8 score=10; resign movecount=4
  score=600 twosided. Gauntlets play the UHO book too, so their CCRL anchor is a guide and does not compare with
  the gauntlets before. The training data is never played from a book.
- Never more games at once than the machine plays without losing games on time, and check the forfeits of each
  side before trusting a result.
- Beside a running match, every build and test goes through `nice -n 19`. Data generation never runs beside a
  match: eight idle-priority generator threads raised forfeits from 1 to 7 percent.
- Build each candidate in its own git worktree on top of the accepted stack, snapshot it as a jar, and play the
  candidate against a snapshot of its base. An accepted change is rebuilt on `main` and gets a full test run
  before it is offered for commit. A match stopped by hand is reported as such, with its numbers.
- ERET is always run on 4 threads at `Suite.DEFAULT_NODES` a thread. After each step that budget is set again so
  that a position takes 10 to 15 seconds, worked out from the step's last run.

## Tools in the repository

- `Holt` (the UCI engine; options `Hash`, `Threads`, `Clear Hash`, `SyzygyPath`, `EvalFile`, `OwnBook`, `BookFile`,
  `UCI_Chess960`, `RandomizeRootMoves`, `RootMoveDelta`, `RandomizeUntilMove`, `MoveOverhead`, `Ponder`, `MultiPV`).
  Chess960 is played: castling is held as the king's square and its rook's, and FENs carry the castling rooks as
  X-FEN or Shredder-FEN letters.
  `position chess960 N` and `position chess324 N` set numbered starting positions up (`FEN.chess960`,
  `FEN.chess324`), Holt's own words beside the protocol's, as is `bench [depth]`: sixteen fixed positions to depth 14
  unless given, one thread, an emptied 64 MB table each, printing the nodes and the speed. The node count is the
  build's signature and goes in every commit message that touches the search; the speed is a check between two
  builds on one machine.
- `RunSuite <epd> [nodes] [hash] [threads] [words...]`: suites, with `depth=N`, `net=FILE`, `syzygy=PATH` and the
  switch words.
- `RunDataGen <output> <positions> [nodes] [threads] [seed] [net=FILE] [vary=N] [start=chess324|chess960]`:
  self-play training positions as `FEN | white score | white point`, the text form the bullet trainer's tools read;
  each move is drawn among those within `vary` centipawns of the best, 30 unless given, and `vary=0` plays the best
  every time; `start=` begins each game from a starting position of the variant drawn at random.
- `RunTrainer <positions[,more]> <output> [hidden] [epochs] [threads] [result share] [kings=K] [outputs=N]
  [window=N]`: trains
  a `(768 -> n)x2 -> 1` network on the processor and writes it in bullet's `quantised.bin` layout, which
  `Network.read` and the `EvalFile` option load; with `kings=4 outputs=8` it trains the second shape,
  `(768x4 -> n)x2 -> 1x8`, and writes Holt's format 2. Each file of positions gets a file of records beside it,
  `<name>.records`, which is what is mapped into memory and taught from; it is brought up to date by itself.
  `window=64` goes through the pile with sixty four million-position blocks open at a time, a sliding buffer, for a
  pile larger than memory; without it the order is a shuffle of everything, which gives the same network as always.
  Blocks of a pile as it was played are slices of one generation, so shuffle it first with `RunShuffle`.
- `RunShuffle <positions[,more]> <output.records> [seed] [keep=N]`: writes the positions as a file of records in a
  random order, by scattering them over files at random and shuffling each, without a random read; the last `keep`
  positions, the fiftieth the trainer holds back unless given, stay where they are. `RunTrainer` takes the output
  in place of positions.
- `tools/nnue`: a labeller that writes Stockfish 17.1's expected score onto EPD records, outside the build; it served
  the tuner that went with the written evaluation.

Training data is kept outside the repository. Measure every network by match against the evaluation it would
replace, not by training error alone.
