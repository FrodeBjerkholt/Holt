<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/banner-night.jpg">
  <source media="(prefers-color-scheme: light)" srcset="docs/assets/banner-day.jpg">
  <img alt="Holt, a chess engine from the birch grove: white birch trunks under the aurora" src="docs/assets/banner-night.jpg" width="100%">
</picture>

<p align="center">
  <a href="https://frodebjerkholt.github.io/Holt/"><b>Website</b></a> ·
  <a href="doc/building.md">Build and run</a> ·
  <a href="doc/features.md">Features</a> ·
  <a href="doc/uci.md">UCI</a> ·
  <a href="doc/tools.md">Tools</a> ·
  <a href="doc/development.md">Development</a> ·
  <a href="doc/credits.md">Credits</a>
</p>

# Holt

Holt is a [UCI](https://en.wikipedia.org/wiki/Universal_Chess_Interface) chess engine written in Kotlin by
[Frode Bjerkholt](https://github.com/FrodeBjerkholt). It evaluates positions with an
[NNUE](https://www.chessprogramming.org/NNUE) network trained on its own games, and plays standard chess,
[Chess960](https://en.wikipedia.org/wiki/Chess960) and [Chess324](https://www.chessprogramming.org/Chess324).

It has no GUI of its own: point a UCI chess GUI (e.g. [Arena](http://www.playwitharena.de/),
[CuteChess](https://cutechess.com/), [Banksia](https://banksiagui.com/)) at the built jar, or run it from a terminal
and talk UCI to it by hand.

The name is the second half of the author's: *bjerk* is birch, and a *holt* is a small wood. So Holt has a birch
grove for a home at **[frodebjerkholt.github.io/Holt](https://frodebjerkholt.github.io/Holt/)**, where the house
stands among the birches under the aurora, a cup of coffee steams by the stove with the dog beside it, and the
engine replays a game or two it has played, with its own thoughts beside the moves. On the
[play page](https://frodebjerkholt.github.io/Holt/play.html) the visitor plays against Holt itself, compiled to
WebAssembly and running in the browser. The site is in [`docs/`](docs/) and needs nothing but a browser.

## Quick start

Each [release](https://github.com/FrodeBjerkholt/Holt/releases) has Holt for Windows and Linux with its own Java
runtime: unpack it and point the GUI at `Holt\Holt.exe` or `Holt/bin/Holt`. The jar is there too, for a Java 27 of
your own.

To build it yourself, Maven and JDK 27 are needed. The jar holds the engine, the Kotlin runtime and the network it
plays with:

```bash
mvn package
java --add-modules jdk.incubator.vector -jar target/holt-DEV-SNAPSHOT.jar
```

`--add-modules jdk.incubator.vector` is required on every command that runs Holt: the network is computed with the
Vector API, which is still an incubator module. `-Xmx512m -XX:+UseLargePages` beside it makes Holt about five
percent faster where the system allows large pages; on Windows that takes a right given once, as
[Large pages](doc/building.md#large-pages) shows step by step, and Holt says in an `info string` at the first
`isready` when it runs without them. [Build and run](doc/building.md) has the details.

## What is inside

<img align="right" width="300" src="docs/assets/rings.webp" alt="A birch cross-section with fifty two rings, one for each generation of Holt's games">

- **Search.** Negamax alpha-beta with principal variation search, iterative deepening and aspiration windows; null
  move, futility, late move and SEE pruning, ProbCut, singular extensions, and late move reductions in fractions of
  a ply; a lockless transposition table shared by any number of threads; correction history and time management
  scaled by how sure the search is.
- **Evaluation.** A `(768x4x4p -> 1024)x2 -> 1x8` NNUE network in integer arithmetic, its first layer kept apart by
  stage of the game, trained on 11.4 billion positions from fifty two generations of Holt's own games, each generation
  played by the network taught on everything before it. The rings on the right are those generations.
- **Variants.** Chess960 and Chess324 beside standard chess, Syzygy tablebases, Polyglot opening books, and numbered
  starting positions for both variants.
- **Board.** Bitboards with magic bitboards, a fully legal move generator from pin and check masks, incremental
  Zobrist keys in the Polyglot format, and FEN, EPD and SAN reading and writing.
- **Measured.** Every change to the search meant to make Holt stronger first plays the engine without it, and forty
  seven search constants were tuned by SPSA over tens of thousands of game pairs; a new network takes the jar's place
  as the training games grow.

[Features](doc/features.md) describes each of these in full.

<br clear="all">

## Where the network comes from

The network is Holt's own, taught only from Holt's own games. Every position it learnt from was scored by Holt's own
search, with the result of its game, and every move after any opening book was played by Holt; no other engine's
evaluations or networks went into it. The first generation was played by the evaluation Holt then had written by
hand, PeSTO's piece-square tables with terms Texel-tuned to Zurichess's `quiet-labeled.epd`, some 725,000 quiet
positions from Zurichess's self-play whose results were played out by Stockfish 7 ([credits](doc/credits.md));
weights fitted to Stockfish 17.1's expected scores for the same positions (the labeller in
[`tools/nnue`](tools/nnue)) were tried and not played. That evaluation was taken out in October 2026. Each later
generation was played by the network taught from all the generations before it.

Most of the pile, the second generation to the fiftieth, was played to a hard 2,000 nodes a move. The games played
since, from the fifty first generation on, are searched to a soft mark of 5,000 nodes (10,000 for its first three
runs), past which no further iteration is begun, and from the fifty second they begin from an opening book chosen for
each generation. The fifty second, 1.02 billion positions in 93 runs, began from `8moves_v3.pgn` and then from the
openings of CCRL 40/15 games, which the fifty third, now under way, begins from too. The networks through the
fifteenth generation were taught by Holt's own trainer, all after it by [bullet](https://github.com/jw1912/bullet)
(MIT).

## Documentation

| Page | What it covers |
| --- | --- |
| [Build and run](doc/building.md) | Maven, JDK 27, the jar, the Vector API flag, and how a release is made |
| [Features](doc/features.md) | The search, move ordering, the network, the variants and the board representation |
| [UCI](doc/uci.md) | The options, what each `info` line reports, root move randomization, `bench` and `tune` |
| [Tools](doc/tools.md) | `RunSuite`, `RunDataGen` and `RunHeldBack`, and the labeller and SPSA tuner outside the build |
| [Development](doc/development.md) | The code layout, and how Holt is developed with Claude Code under the author's direction |
| [Credits](doc/credits.md) | Every technique, piece of data and file format taken from elsewhere, with its source's licence |
| [The website](docs/README.md) | How the page in `docs/` is put together and published |

## License

Holt is free software, licensed under the [GNU General Public License v3.0](LICENSE) or (at your option) any later
version. See [`LICENSE`](LICENSE) for the full text.

<p align="center">
  <img width="260" src="docs/assets/coffee.jpg" alt="A cup of black coffee steaming on a birch table, a chessboard beside it, a stove burning behind it and a spaniel awake in its bed"><br>
  <sub>Made with black coffee, in Norway.</sub>
</p>
