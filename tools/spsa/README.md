# SPSA tuner

`Spsa.java` tunes the numbers Holt's search runs on, those `tune` lists, by playing games, and as well those of
[Bjerk](https://github.com/FrodeBjerkholt/Bjerk), Holt's port to Rust. It is not part of the engine and the build does
not touch it.

SPSA, simultaneous perturbation stochastic approximation, moves every number being tuned at once. Each is stepped to
one side or the other by the toss of a coin, and the engine with those values plays a batch of game pairs against the
engine with every number stepped the opposite way. Whichever side won more, each number is then moved a little towards
the value that side had. One batch says next to nothing of any one number; but a number that matters is on the
winning side more often than not, and over a thousand batches it drifts to where the engine plays best, while one that
does not matter wanders about where it started. A run costs the same games whether it tunes five numbers or fifty,
which is why the numbers a tier of search changes adds are tuned together rather than one match each.

The steps and the learning shrink over the run on the schedule
[fishtest](https://github.com/official-stockfish/fishtest) uses: the step by the tenth root of the pairs played,
nearly, and the learning by a little more than their square root, held back over the first tenth of the run.

## Running it

A single file with no dependencies, run straight from source with the JDK Holt already needs. The games are played by
[fastchess](https://github.com/Disservin/fastchess), under the conditions Holt's matches are played under: both
colours of each opening, one thread, a draw called after move 40 once both engines have stood within a tenth of a pawn
of level for eight moves, and a game called lost once both have agreed on six pawns for four.

A run lives in a folder of its own, and `spsa.properties` in it says what to tune and what to play with:

```properties
java = /usr/bin/java
javaOptions = --add-modules jdk.incubator.vector -Xmx512m -XX:+UseSerialGC
jar = /home/me/holt/target/holt-DEV-SNAPSHOT.jar
fastchess = /home/me/tools/fastchess
book = /home/me/books/UHO_Lichess_4852_v1.epd

# What follows may be left out; these are the values a run then has.
timeControl = 8+0.08
hash = 64
concurrency = 8
pairs = 20000
batchPairs = 16
seed = 1

parameters = ReverseFutilityMargin, ReducedFutilityBase, ReducedFutilityPerPly, LmrBaseHundredths
```

```bash
java tools/spsa/Spsa.java ~/tuning/tier3
```

`parameters` names the numbers to tune, or says `all`. `pairs` is the length of the run in game pairs, which the
schedule is laid out over, and `batchPairs` how many are played between one toss of the coins and the next. The paths
must not have spaces in them, since fastchess is given the engine's command as one line of words. On Windows they are
written with `/`, since a properties file reads a single `\` as something else.

The engine is asked for its numbers and their ranges, and each number starts where the engine has it. In the last
batch a number is stepped a twentieth of its range to either side, and never less than a half, so that the two sides
differ once the values are rounded; `step.<Name> = 4` gives a number another last step, and `stepShare` all of them
another share of their ranges. `rate.<Name>` gives a number another rate of learning than 0.002. These are fishtest's
`c_end` and `r_end`. A number with only a few values in its range, a depth or a count of moves, is stepped a whole
value to either side however small its share, which is a large change to play with: such numbers are better left out
and settled by a match each.

Bjerk is a program of its own, so `engine` names it, in place of `java`, `javaOptions` and `jar`:

```properties
engine = /home/me/bjerk/target/tune/release/bjerk
```

It has to be Bjerk's build for tuning, made with `cargo build --release --features tune --target-dir target/tune`. The
ordinary build lists its numbers but refuses to be given others, and a run with it stops at once and says so.

After every batch the run prints what it came to, writes where it stands to `state.properties`, and adds a line to
`history.csv` with every number as it then stood, which is the file to draw the run from. A batch in which a game was
lost on time or to a lost connection is played again and not counted, since such a game says nothing of the numbers,
and three such batches running stop the run: the machine is busy or asleep.

A run that is stopped goes on from its standing when it is started again with the same command. Ctrl-C stops it at
once and loses the batch being played; a file named `stop` put in the folder stops it when that batch is done.

```bash
java tools/spsa/Spsa.java ~/tuning/tier3 values
```

prints what each number started as and has come to, and the words that start the engine with the values,
`-Dholt.tune.<Name>=<value>` for Holt and `tune.<Name>=<value>` for Bjerk, at any time during a run or after it. A
run's values are a candidate like any other change: they are played against the values they would replace before they
are taken.

```bash
java tools/spsa/Spsa.java ~/tuning/tier3 simulate
```

tries the run out without playing a game. Each number is given a best value a quarter of its range from where it
starts, a side loses strength by the square of how far its numbers are from theirs, and the games are drawn by lot
from that. It takes a second, leaves the real run's files alone, and ends by saying how much nearer their best values
the numbers came, which is the check that the folder is set up right and that the schedule moves them.

## Credit

The schedule and the names `c_end` and `r_end` are [fishtest](https://github.com/official-stockfish/fishtest)'s, the
testing framework of Stockfish, which describes them in its wiki; the method is J. C. Spall's of 1992. The driver is
Holt's own and no code was taken.
