<p><a href="../README.md">Holt</a> · <a href="building.md">Build and run</a> · <a href="features.md">Features</a> · <a href="uci.md">UCI</a> · <a href="tools.md">Tools</a> · <a href="development.md">Development</a> · <a href="credits.md">Credits</a></p>

# Tools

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

[`tools/nnue`](../tools/nnue) holds a labeller, outside the build, that wrote Stockfish 17.1's expected score onto EPD
records for the tuner of the old hand-written evaluation.

[`tools/spsa`](../tools/spsa) holds the SPSA tuner, outside the build too: it steps the numbers `tune` lists to either
side, plays the two sides against each other with fastchess, and moves each number towards the side that won, on
fishtest's schedule. A run is kept in a folder, can be stopped and gone on with, and can be tried out without games.
