<p><a href="../README.md">Holt</a> · <a href="building.md">Build and run</a> · <a href="features.md">Features</a> · <a href="uci.md">UCI</a> · <a href="tools.md">Tools</a> · <a href="development.md">Development</a> · <a href="credits.md">Credits</a></p>

# Tools

The jar holds three command-line tools beside the engine, each started by its class name in the root package, for
example `java --add-modules jdk.incubator.vector -cp target/holt-DEV-SNAPSHOT.jar no.bjerkholt.frode.holt.RunSuite`.

- **`RunSuite <epd> [nodes] [hash] [threads] [words...]`** runs a test suite at a fixed node budget per position,
  12,000,000 nodes a thread unless given, or with `depth=N` to a fixed depth, where the node budget is lifted unless
  one is given beside it. Three suites are bundled in `src/test/resources`: the
  [Eigenmann Rapid Engine Test](https://www.chessprogramming.org/Eigenmann_Rapid_Engine_Test) (the default), the
  [Strategic Test Suite](https://www.chessprogramming.org/Strategic_Test_Suite) and Silent but Deadly. Besides
  `depth=N`, `delta=N` (the aspiration window), `net=FILE` and `syzygy=PATH`, it takes a switch word for every search
  technique (`nonull`, `nolmr`, `nokillers`, `nolmp`, `norfp`, `nosee`, `nocorr`, `nosingular`, `noprobcut`,
  `nopruning`, ...) that gives back the search as it was before that technique, and a few that turn optional ones on
  (`wide`, `nearbest`). Each correction table but the pawns' has one: `nominorcorr`, `nonpcorr`, `nocontcorr` and
  `nocont2corr`; `nocont` leaves out the continuation history and with it the two continuation corrections, which find
  the moves before a node the same way; `nopawnhist` leaves out the pawn history, and
  `nofaillowbonus` and `nottcutlearn` the two lesser occasions the quiet tables are taught on, and `noevaldiff` the
  teaching by how the evaluation moved; `nostaged` generates every move before the first is tried, `nolategen`
  the rest at once after the table's move, and `nolmpdrop` passes the quiet moves past the late move limit over one at
  a time. Three change only how fast the network answers, never a node count: `nofinny`, `noaccstack` and
  `noevalcache`. Two judge an iteration cut short, so they change a run to a node count but never one to
  a depth: `nopartial` and `noovertake`. Two are the root's: `nofhreduce` searches every pass of the aspiration window
  to the iteration's depth, and `norootnodes` keeps the root moves in the move picker's order. `RunSuite help` lists
  them all; an unknown word stops the run.
- **`RunDataGen <output> <positions> [nodes] [threads] [seed] [net=FILE] [vary=N] [start=chess|chess324|chess960|FILE]`**
  plays the engine against itself and writes quiet positions as `FEN | score | result`, the text format
  [bullet](https://github.com/jw1912/bullet)'s tools read. Each move is searched to a soft mark of `nodes` (5,000 by
  default): past it no further iteration is begun and the one under way is finished, with a hard stop at ten times
  the mark; the generations through the fiftieth were played to a hard count, 2,000 for all but the first few. Moves
  are drawn among those within `vary` centipawns of the best (5 by default, 30 through the fiftieth generation) so
  that games diverge. Each thread's random sequence is drawn from the seed, so runs given seeds one apart play games
  of their own. Each line it prints on how it is going gives the shares of all moves played that were drawn among
  several and that were not the best. A game is written whole or not at all, and a run stopped by hand closes the
  file before it goes, so what it leaves reads whole, a `.gz` with its trailer, and a later run adds to it; a thread
  that fails stops the run the same way and the failure is thrown with the count written. An argument the run does
  not know, a setting mistyped as `vray=3` among them, stops it before a game is played, naming the argument. With
  `start=FILE` each game begins from a position of an opening book drawn at random, and then none to two random moves
  where it would otherwise play eight or nine from the starting position. The file's name decides how it is read: a
  name ending in `.pgn` is PGN, each game played to its end from its `FEN` tag or the starting position, and any other
  is a FEN or EPD record to a line, with `#` beginning a line to pass over; a book named like a variant is given with
  its folder, `./chess960`. The book is read whole before the first game, so a move or a line that cannot be played
  stops the run then, naming it, as a book that is not there does. A position where the game is already over, by mate
  or a draw by rule, is left out and counted, and a book of nothing else is refused. A thread whose openings are given
  up a thousand times in a row, over or too one-sided to play from, as the ends of whole games would be, stops the run
  rather than search for ever with nothing written. The generations from the fifty second on are played from a book
  the owner chooses, `8moves_v3.pgn` for the first twenty runs of the fifty second and a book of the openings of CCRL
  40/15 games after them.
- **`RunHeldBack <positions[,more]> <network> [network...]`** prints each network's error over the positions given, the
  held-back error every network of the pile is measured by: the mean squared error, through the curve that turns a
  score into a result, against half the game's result and half the search's score, worked out from the network as it is
  written in whole numbers. The positions are memory-mapped as 28-byte records, written beside them the first time and
  gone on with as the positions grow; positions written over with others are told by a fingerprint of the last bytes
  read, and their records written again. Holt's own CPU trainer, which taught the networks through the fifteenth
  generation, and its shuffler were taken out in November 2026: bullet has taught every network since.

[`tools/nnue`](../tools/nnue) holds a labeller, outside the build, that wrote Stockfish 17.1's expected score onto EPD
records for the tuner of the old hand-written evaluation.

[`tools/web`](../tools/web) builds Holt for the browser, for the website's play page (`docs/play.html`): `build.sh`
copies the `core`, `eval` and `search` packages, the UCI move parser and the Syzygy `Wdl` type, lets `patch.py` rewrite the few places
written for the JVM (`java.io`, `System.nanoTime`,
`Math.unsignedMultiplyHigh`, threads, the annotations the JVM wants, and the Vector API in the network and the
accumulator, whose sums are handed to `holtsimd.wat`, WebAssembly's 128-bit vectors written by hand, since Kotlin/Wasm
has none: the engine imports its functions with `@WasmImport` and calls them directly), adds the small sources under `tools/web/src`
(a `Platform.kt` with those names on top of the browser's `performance.now()`, a Syzygy stub that never finds a
table, and `Web.kt`, the API the page calls: `loadNetwork`, `newGame`, `play`, `undo`, `search`, `analyse`, for several
lines at once and, with a null move first, for the other side's threats, and `state`, each answering JSON), and compiles the lot to WebAssembly with the Kotlin compiler IntelliJ IDEA bundles, in the two steps
the K2 compiler wants; Binaryen's `wasm-opt` then shrinks the module to a third and makes it half again as fast. The
result goes to `docs/play/` beside the worker and the network the page fetches. The engine so built is the same
search over the same network, visiting the same nodes, with one thread and no tablebases: about half the JVM's speed. The build assembles `holtsimd.wat` with Binaryen's `wasm-as` beside the module.

[`tools/spsa`](../tools/spsa) holds the SPSA tuner, outside the build too: it steps the numbers `tune` lists to either
side, plays the two sides against each other with fastchess, and moves each number towards the side that won, on
fishtest's schedule. A run is kept in a folder, can be stopped and gone on with, and can be tried out without games. It
tunes Bjerk, the port of Holt to Rust, as well.
