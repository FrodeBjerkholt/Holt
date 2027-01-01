# The Holt website

This folder is Holt's website: a page about the engine, its birch-grove identity and a few of the games it has
played, and a second page where the visitor plays against it, the engine itself running in the browser as
WebAssembly. It is plain HTML, CSS and JavaScript with no build step, so GitHub Pages can serve it as it is.

## Publishing

In the repository's settings on GitHub, under *Pages*, choose *Deploy from a branch*, the branch the site is on and
the `/docs` folder. The page is then served at `https://frodebjerkholt.github.io/Holt/`. Every push to that branch
publishes it again. The empty `.nojekyll` file keeps GitHub Pages from running Jekyll over the folder, so every file
is served as it is.

To look at it locally, serve this folder over HTTP (the scenes load as classic scripts and work from `file://` too,
but the fonts and the chess library come from the network). `dev/serve.py` is a small server that also takes the
images the banner page renders:

```bash
python3 docs/dev/serve.py 8766 docs
```

## When a new network ships

The generation count and the position total are written in several places, and three images carry them too.
To bring the site up to date:

1. `index.html`: the two `<meta>` descriptions, the hero's tagline, the heading, the aria-label and the two paragraphs
   of the *Inside* section, and the two `data-count` values of the stats.
2. `js/scenes/rings.js`: the `RINGS` constant and the final counter text; `dev/rings.html` and the tagline in
   `dev/banner.html` repeat the words.
3. The repository's `README.md` (the alt text of the rings and the *Evaluation* bullet) and `doc/features.md`.
4. Render the images again: start `dev/serve.py` as above, open `http://localhost:8766/dev/banner.html` in Chrome
   and press *Render and save all*. It writes `assets/banner-night.jpg`, `assets/banner-day.jpg`, `assets/rings.webp`
   and `assets/coffee.jpg` through the server's `/__save` endpoint. To redo some of them, call `window.__renderBanners()`,
   `window.__renderRings()` or `window.__renderCoffee()` from the console instead; a change to one scene needs only its own.

## Layout

| Path | What it is |
| --- | --- |
| `index.html` | The page: every section, its copy, and the mount points for the scenes (`data-scene="..."`) |
| `play.html` | The page that plays against Holt: the same nav, but for the Play pill that phones get on the front page, and footer, and the mount point `#play`, whose `data-net` names the network to fetch, `data-net-bytes` its size and `data-worker` the worker |
| `js/play.js` | The game: the board (the board scene's pieces and squares through `window.HoltBoardKit`), moving by drag or by two clicks, the promotion chooser, the evaluation bar, the panel with the moves and the controls, and the talk with the worker |
| `css/play.css` | What playing adds to the board scene's styles: the selected square and the dots, the chooser, the bar, the panel |
| `play/` | The engine for the browser: `holt.wasm` and the `.mjs` files beside it, built by `tools/web/build.sh` from the Kotlin sources; `holt-worker.js`, which runs it off the page's thread; and the network file the page fetches |
| `css/tokens.css` | The design tokens: type, spacing, motion, and the two themes, `night` (the polar night, the default) and `day` (the midnight sun) |
| `css/base.css` | Layout, typography, the nav, buttons, cards, the pinned grove, the terminal, the footer |
| `css/scenes/*.css` | Each scene's own styles, prefixed `hs-` or `hb-` |
| `js/main.js` | Theme switching (with a View Transitions sweep), the nav, reveals on scroll, mounting the scenes, the grove's scroll progress, counters, the terminal replay |
| `js/sound.js` | The ambient sound: wind, birds and fire synthesised with the Web Audio API, mixed by what is on screen; off until the visitor turns it on |
| `js/scenes/*.js` | The scenes: `forest` (the hero and the footer strip), `bark`, `rings`, `board`, `seasons`, `coffee` |
| `data/games.js` | Four real games with the engines' own `{score/depth time}` comments, as cutechess-cli wrote them |
| `data/terminal.js` | A real UCI session with the jar, replayed in the terminal |
| `dev/*.html` | A page for each scene on its own, for working on it, and `banner.html`, which renders the images the README shows; not linked from the site |
| `assets/` | The favicon, which is also the source of Holt's mark (the H as two birch trunks with kings' crosses and a snowy branch; the navigation and the banner page repeat its paths), and the images the repository's README shows: the banner in both themes, the rings and the cup |

## Playing against Holt

`play.html` loads `js/play.js`, which starts `play/holt-worker.js` as a module worker. The worker fetches the network
named by `data-net`, imports `play/holt.mjs`, the module the Kotlin/Wasm compiler wrote, and hands the network's
words to it; from then on the page sends it `new`, `play`, `undo` and `go`, and gets the position back as JSON after
each (the FEN, whose turn it is, check, whether the game is over and how, the legal moves and the moves so far in
SAN) and, while it thinks, a line per finished depth with the score, the speed and the principal variation. The
search runs on the worker's thread with one thread and a 32 MB table, to the time the visitor chose, and the page
stays responsive meanwhile. `play.html?fen=...` begins from a position instead of the start, with the visitor
playing the side to move, and it is the link the engine prints a position as (`PlayPage` in the core, with the
FEN's blanks as plus signs), so a position in a log is looked at with a click; *Play as White* and *Play as Black*
begin a fresh game from the start.

Under the two names the panel says how the visitor stands, in words and from their own side, whichever colour they
play: level under 0.3, slightly better or worse to 1.0, clearly to 2.5, and winning or losing past that or with a
mate in sight, with whose the lead is and a meter filled by the visitor's share of the bar. It is Holt's own score,
told as it searches and kept from its last move while the visitor thinks, so there is none before Holt's first move;
with *Analyse* on it follows the best line, as the bar does.

*Analyse* in the controls has Holt analyse the position while it is the visitor's move, for the number of lines
chosen beside it, one to five: the panel lists each line's score and moves, a click on a line plays its first move,
the bar follows the best line, and an arrow on the board shows each line's first move, drawn as lichess draws them,
the best line's thick, each line after it thinner and fainter by a fixed share, and thinner again the further its
score is from the best's. It goes on until a move is
made, and goes on again after Holt's reply. A call into the module cannot be interrupted, so the worker analyses
in slices: each slice is one call asked for one depth more than the last finished, with the next slice scheduled
behind the message queue, where a move or a stop is seen; the table keeps what the slices before found, so a slice
passes the depths already done quickly and goes on from where the one before was cut off, and a depth that does
not fit one slice is finished over several. A slice is capped at a second and a half while the depths come quickly
and at three times what the last depth took after that, up to four seconds, which is the longest a move waits to be
seen; a depth not finished in three such slices is where the analysis stays, and the panel then shows its depth
without the dots. Every ask carries a token, and an answer to an earlier ask is dropped. *Threats* beside it turns the
analysis to what the other side threatens: the engine gives it the move first, by a null move, and the lines are
what it would play, drawn in the colour of a check and with their scores from its side; the bar does not follow
them, and there are none while the visitor is in check, since a null move out of check is not a position.

When the site's sound is on, a move on the board sounds: a dry knock for a piece set down, a heavier one for a
capture, a high bell for a check and a low double bell for mate, all synthesised in `js/sound.js` as the ambience is
(see *Sound* below). They follow the same button, so a visitor who has not asked for sound hears none.

The engine in `play/` is rebuilt with `tools/web/build.sh` after a change to the core, the evaluation or the search
(see [doc/tools.md](../doc/tools.md)); the network is a file there, fetched by the page, and switching to another is a
change to `data-net` and `data-net-bytes`, not a rebuild. The page's network is the one the jar is built with,
`gen53-1024-k4x4p-o8.nn`, 25 MB (the same file as `src/main/resources`, so git keeps it once); the worker tells the
page how much of it has come, and the page shows that as a bar, out of `data-net-bytes` where the server compresses the
file, as GitHub Pages does, and so gives only the compressed length. Kotlin/Wasm has no SIMD, so the network's sums are
added up by `holtsimd.wasm`, a small module written by hand in WebAssembly's text format (`tools/web/holtsimd.wat`)
with its 128-bit vectors, which the engine imports and calls directly; the worker copies the network file into that
module's memory, where it keeps the running sums as well. The search visits the same nodes as the jar's. Measured on
the author's Mac with nothing else running in December 2026, the bench's sixteen positions searched one by one from an
emptied 32 MB table, in alternating pairs: the browser ran 979 thousand nodes a second at depth 14 and 956 thousand at
depth 16, the jar 1.92 and 1.88 million, so the browser searches at half the jar's speed (0.51 at both depths). The
vectors alone make it 2.8 times as fast as it was without them: the bench to depth 14 ran at 883 thousand against 319
thousand. The 256-wide network taught for the web, which the page used before, is in the history of `docs/play/`. A
browser without WebAssembly's vectors (Safari before 16.4) cannot run the engine and says so before it fetches the
network.

## Scenes

Each scene registers itself on `window.HoltScenes` and is mounted by `main.js` into the element that names it:

```js
window.HoltScenes.forest = {
  mount(el, { theme, reducedMotion, variant, data }) {
    return { setTheme(theme), setVisible(visible), setProgress(p) /* seasons only */, destroy() };
  },
};
```

Scenes pre-render what does not move, run their frame loop only while on screen, cap the device pixel ratio, crossfade
on a theme change, and draw a single still frame when the visitor prefers reduced motion. To add a scene, write one
under that contract, link its CSS in `index.html`, and put a `data-scene` element where it goes.

## Sound

The page has a layer of natural sound, off by default: browsers hold sound back until a gesture, and nobody should
be met by a crackling fire from a tab. The *Sound off* button beside the theme toggle turns it on, and the choice is
kept in `localStorage` under `holt-sound`; a remembered *on* still waits silently for the first click or key. The
play page has the same button and the same choice, and sounds like the front page's quiet sections: a faint wind far
off over the board, and the wind in the trunks over the footer. The board's own cues, a knock for a move, a heavier
one for a capture, a bell for check and a lower double bell for mate, are a few nodes each, written at the clock
through `window.HoltSound.cue(name)` and gone within two seconds; they go in beside the master, so the fade of the
ambience does not swallow a move just made.

Everything is synthesised in `js/sound.js` with the Web Audio API, from looping white noise through filters that
drift on slow oscillators and from a few oscillators for the tonal parts; no sound file is fetched. What plays is
mixed by how much of each section is on screen, crossfaded over about a second and a half: wind through the birch
trunks over the hero and the footer, thinner and colder by night; a faint wind far off between them; in the grove
the season of the scroll, birds in spring over a still lake, warmer wind, insects, more birdsong and a cuckoo in summer,
dry leaves rustling in autumn, a thin wind and the creak of frozen trunks in winter; and over the coffee the fire
in the stove, a low rumble, the flame's breath and crackles, which are embers by day. The master sits at a quiet
room's level under a 9 kHz lowpass. The context is suspended when the tab is hidden or the sound is off, so the
layer then costs nothing. `window.HoltSound` offers `enabled()`, `set(on)` and `level()`, the last the master's
output level, for tests.

## The games and numbers

The games come from the author's match folder, as cutechess-cli recorded them: three of the four shown from the
matches of 11 December 2026 against Calvin 6.1.1 and Bread 4.0.0 (560 games each), and one from the match of
24 December 2026 against Altair 7.0.0, all at two minutes and a second a move and begun from the book
`8moves_v3.pgn`, so each is shown from its ninth move; the scores beside the moves are what each engine reported
from its own side. The figures in the page will go stale as Holt goes on; they are written in `index.html` by hand.
The positions and the generations are those of the network put in the jar on 28 December 2026, and the number of games
is from the desktop's ledgers on 23 December 2026.
