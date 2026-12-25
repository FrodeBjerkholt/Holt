<p><a href="../README.md">Holt</a> · <a href="building.md">Build and run</a> · <a href="features.md">Features</a> · <a href="uci.md">UCI</a> · <a href="tools.md">Tools</a> · <a href="development.md">Development</a> · <a href="credits.md">Credits</a></p>

# UCI options

| Option | Default | What it does |
| --- | --- | --- |
| `Hash` | 256 | Transposition table size in MB, 1 to 16384, all of it used; the default, the size CCRL asks an engine to come with, is given to the table at the first `isready` or `go` only where no `Hash` came before it, and where it does not fit the table stays at 16; the Java heap (`-Xmx`) has to have room for it, in the old generation as one array, and a size it has no room for is said and keeps the old size, emptied |
| `Threads` | 1 | Search threads, 1 to 256; the heap has to have room for their searches, six to eight megabytes each, so 256 want a heap of two and a quarter gigabytes |
| `Clear Hash` | | Empties the transposition table |
| `SyzygyPath` | | Folders holding Syzygy tablebases, separated as in the system's path |
| `EvalFile` | | A network to use instead of the embedded one |
| `OwnBook` | false | Play from the opening book named by `BookFile` |
| `BookFile` | | A [Polyglot](http://hgm.nubati.net/book_format.html) opening book, moves drawn by weight |
| `UCI_Chess960` | false | Chess960 castling notation |
| `RandomizeRootMoves` | false | Play a move near the best rather than always the best, early in the game |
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

A file under `SyzygyPath` that is no table, or is cut short or written over past its header, is said as
`info string tablebase left out: ...` the first time a search needs it, with what was wrong, and the search goes on
without it; the other tables are read as before. A file written over in its pair table, so that a symbol leads back to
itself or past the table's end, is refused the same way as it is mapped, before any probe. `RunSuite` says the same on
the error stream.

`go` acts on `depth`, `nodes`, `movetime`, `wtime`, `btime`, `winc`, `binc`, `movestogo`, `infinite` and `ponder`;
`searchmoves` and `mate` are read past and not acted on. A `go infinite` or `go ponder` holds its `bestmove` back until
`stop`, or `ponderhit` for a pondering search, however soon the search has run out of depth, found a mate or found
there is no move, as the protocol asks. A pondering search is given its clock at the `ponderhit`, counted from then;
where the position has one move to play, the `ponderhit` is answered at once. A position with no move to play, a mate
or a stalemate, is answered `bestmove (none)` after one `info` line. One the rules call drawn but with moves left, at
the hundredth ply without a capture or pawn move, met for the third time or with too little material to mate, is
searched and answered with a move: the draw may still be for a player to claim, and a GUI that leaves it to the players
asks for a move. A `movetime` of nought is a clock that has run out, one millisecond, and one longer than the clock
counts, some three hundred years, runs until `stop`. An increment below nought is counted as none. `nodes` is each
thread's to search, not theirs to share: four threads told ten million nodes visit up to forty million between them,
and the first to reach its count stops the rest.

An option the search is built from or reads as it goes, `Hash`, `Threads`, `Clear Hash`, `SyzygyPath`, `EvalFile`,
`RandomizeRootMoves`, `RootMoveDelta` and `MultiPV`, stops a search that is running first, which answers with
`bestmove`. The others, `OwnBook`, `BookFile`, `UCI_Chess960`, `RandomizeUntilMove`, `MoveOverhead` and `Ponder`, are
taken without stopping it.

`position chess960 [N]` and `position chess324 [N]`, Holt's own words beside the protocol's `startpos` and `fen`, set
up a numbered starting position of the variant, `moves` following as after either; see [Features](features.md#variants)
for the numbering. Without a number they set up the ordinary game, and a number out of range is brought into it.

A FEN that no game reaches is refused, as [Features](features.md) lists. A move after `moves` that the position cannot
play ends the list there, with `info string unknown move ...`, and so does one with a letter after it that promotes
nothing, as `e2e4n`.

A command the engine cannot carry out is said as `info string <command> failed: ...` and the engine goes on, whether
it failed on what the GUI sent or on the engine's own account, the memory running out included: a `go` after a
`Threads` the heap has no room for is answered `info string go failed: Java heap space` and `bestmove (none)`, where
before it ended the engine with nothing said.

A search that fails on one of its threads says so as `info string search thread failed: ...`, and the other threads
search on to their own end. Where the thread that fails is the one whose lines are written, the move played is the best
the others have. Only a search where no other thread has a move, on one thread or with every thread fallen, ends in
`bestmove (none)`, after `info string search failed: ...`. The threads are built afresh at the next `go`, since what a
failed search left in them cannot be trusted.

Each iteration is reported in Stockfish's order of fields:
`info depth D seldepth S [multipv N] score cp X|mate M [lowerbound|upperbound] nodes N nps N hashfull H [tbhits T]
time T pv ...`. `seldepth` is the furthest from the root any node of the iteration reached, quiescence included, the
most of any thread; `hashfull` is the thousandths of the transposition table's first thousand clusters that hold an
entry of the search under way; `tbhits` is told only where tablebases are loaded. Once a search has run three seconds,
a pass of the aspiration window that fails is told as it fails, its score marked `lowerbound` or `upperbound`. Where
the clock stops the re-search after a fail high and the move that failed high is kept as the answer, its line is
marked `lowerbound` however long the search ran, since its score is only that. The last line before `bestmove` is
always an unmarked score for the move played: where that is a move drawn by `RandomizeRootMoves`, a helper thread's
answer, or the move after a bound, a line for it is written first.

The first `isready` warms the engine up before it is answered, so that a JVM that has just started does not play its
first moves at a fraction of its speed. It is work and not a wait, the same on every machine however fast it is or
whatever runs beside it: the bench's sixteen positions, the starting position first, searched to depth 11, about two
thirds of a second; then, where `SyzygyPath` has loaded tables, six endings of three to seven pieces searched with
them; and, where `BookFile` has loaded a book, 256 lines followed through it from the starting position. Tables or a
book named later are warmed at the next `isready`. Last it waits for the JVM to finish compiling what that work queued
up, which a runtime put together without the `java.management` module cannot be asked about and is not waited for. All
of it together is given two seconds and is left where they end, so that many engines started at once on too few cores
still answer in time; what was not reached is then met cold in the game. Nothing is written while it goes on, so the
first line after `isready` is `readyok`, apart from the first `isready`'s word on large pages below. Should the
warming up fail, `readyok` is sent all the same, and what failed is said after it as an `info string`.

At the first `isready`, after the warming up and before `readyok`, the engine says whether it would run faster on
large pages, since the virtual machine's own warning goes to the error stream, which a GUI does not show. On
Windows, started without `-XX:+UseLargePages`, it says
`info string Holt searches about five percent faster on large pages: ...`; started with it by a user without the
right to lock pages in memory, `info string large pages were asked for and not given: ...`, with where the right is
given. On Linux without huge pages it names `-XX:+UseTransparentHugePages`, or, where the kernel has them off, the
setting that turns them on. On large pages, with them turned off on purpose, where the kernel gives them to every
process, or on macOS, which has none for the heap, it says nothing. Started from a release package, which has no
command to add a flag to, it names instead the line to add at the end of the launcher's settings file, `Holt.cfg` beside the jar
(`Holt\app\Holt.cfg` on Windows), with the file's whole path. See [Large pages](building.md#large-pages).

`bench [depth]`, Holt's own command beside the protocol's, searches sixteen fixed positions to a depth (14 unless
given) on one thread, each from an emptied 64 MB table, and prints the nodes searched and the speed. The node count is
the same on every machine for one build and changes with any change to the search, so each commit that touches the
search records it; the speed is for setting two builds against each other on the same machine.

`tune` lists the numbers the search runs on that a tuning run may set, one a line with the value the engine plays with
(the command line's where it set one) and the number's range. A run sets them on the command line,
`-Dholt.tune.NullMoveReduction=3`, where they are read once as the engine starts, so that the search pays nothing for
them; a value that is no number, or out of its range, stops the engine rather than being passed over.
[`tools/spsa`](../tools/spsa) is the tuner that sets them by playing games.
