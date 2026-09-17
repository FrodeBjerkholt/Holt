# Stockfish NNUE labeller

`Nnue.java` reads the networks embedded in a Stockfish 17.1 executable and evaluates positions with the big one,
matching the NNUE evaluation Stockfish's own `eval` command reports. It is not part of the engine and the build does
not touch it.

Holt uses it for one thing: giving the evaluation tuner something less noisy than game results to fit to. A result is
one sample of what a position was worth; a far stronger evaluator's expected score is an estimate of the same thing.
`label` writes that expected score onto every record of an EPD file, and `RunTuner ... evals` fits to it. See
[`Tuner.kt`](../../src/main/kotlin/no/bjerkholt/frode/holt/Tuner.kt) and the account of the fits in
[`Weights.kt`](../../src/main/kotlin/no/bjerkholt/frode/holt/Weights.kt).

## Running it

A single file with no dependencies, run straight from source with the JDK Holt already needs. The first argument is
the Stockfish 17.1 executable, which carries the network inside it; nothing is downloaded and Stockfish is never
started.

```bash
java tools/nnue/Nnue.java stockfish-windows-x86-64-avx2.exe label quiet-labeled.epd > quiet-nnue.epd
```

`label` copies each record and appends two operations to it:

- `ce`, the evaluation in Stockfish's centipawns, from white's side;
- `c8`, the expected score for white, nought to one: the wins plus half the draws that Stockfish's own win rate model
  (`win_rate_params` in its `uci.cpp`) gives the evaluation at that material.

```
8/8/1p1k4/1P6/8/3p3P/1r4P1/5K2 w - - c9 "0-1"; ce -602; c8 "0.0000";
```

The 725 thousand positions of the tuning set take about a minute. The tuner then reads the labelled file like any
other, and the word `evals` points it at the expected scores rather than the results:

```bash
java -cp target/holt-DEV-SNAPSHOT.jar no.bjerkholt.frode.holt.RunTuner quiet-nnue.epd 2 default evals
```

## The other commands

They are what the network was probed with when its judgement was compared with Holt's evaluation term by term, and
are kept because the next term to be added will want the same questions asked of it.

- `verify FEN...` prints a position's evaluation bucket by bucket, for checking against Stockfish's `eval` trace.
- `evals FILE...` prints one line a position: the internal value, centipawns, material bucket, and whether it is quiet.
- `psqt` prints the network's piece-square weights as tables, by piece and material bucket.
- `epd FILE...` removes each piece in turn from every position and reports what the network says it was worth.
- `features FILE...` does the same by classical feature: isolated, doubled and passed pawns, shelter, open files.
- `probe` runs constructed pairs of positions that differ in one thing: tempo, an extra pawn by kind of ending, a
  threat with either side to move.

## Credit

The file format and every step of the arithmetic are [Stockfish](https://github.com/official-stockfish/Stockfish)'s,
from its `src/nnue`, and the win rate model is from its `src/uci.cpp`. Stockfish is licensed under the GPL version 3,
as Holt is.
