<p><a href="../README.md">Holt</a> · <a href="building.md">Build and run</a> · <a href="features.md">Features</a> · <a href="uci.md">UCI</a> · <a href="tools.md">Tools</a> · <a href="development.md">Development</a> · <a href="credits.md">Credits</a></p>

# Developing Holt

## Code layout

The code is in six packages under `no.bjerkholt.frode.holt`, each using only those before it:

| Package | Contents |
| --- | --- |
| `core` | Board, moves and rules, FEN, EPD and SAN; piece attacks in `core.piece` |
| `eval` | The network and its accumulators |
| `syzygy` | The tablebase reader |
| `search` | The search, its tables and the clock |
| `uci` | The protocol and the opening book |
| `tools` | Suite runner, data generator and the held-back error of a network |

The one exception is that a board keeps the network's accumulators up to date, so `core` and `eval` know each other
there. The root package holds only the launchers `Holt`, `RunSuite`, `RunDataGen` and `RunHeldBack`.

## How Holt is developed

Much of Holt's code, tests, tools and documentation has been written with
[Claude Code](https://claude.com/claude-code), Anthropic's AI coding assistant, under the author's direction. The
author decides what is tried, what is kept and what is published. Every change passes the test suite before it is
committed, every change to the search meant to make the engine stronger is first played against the engine without
it, and a new network takes the jar's place, without a match, as the training games grow. Commits the assistant wrote
carry a `Co-Authored-By` line naming the model.

Some cautions, stated plainly:

- Code written with an AI assistant can be wrong in ways that look right. The tests and matches catch much of that,
  not all of it. Read the code as you would any other contributor's, and report what you find.
- Code, data, file formats and ideas taken from elsewhere are credited in [Credits](credits.md) with the source's licence. A model
  trained on public code may still write something that resembles code it has seen. If a passage in Holt looks like
  yours, please open an issue, and it will be credited or rewritten.
- The Elo figures in these pages come from matches on one desktop machine at short time controls, reported whether
  they favoured a change or not. Other hardware and time controls will give other numbers.
- As the licence says, Holt comes with no warranty of any kind, whoever or whatever wrote a given line.
