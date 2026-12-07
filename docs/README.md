# The Holt website

This folder is Holt's website: a single page about the engine, its birch-grove identity and a few of the games it has
played. It is plain HTML, CSS and JavaScript with no build step, so GitHub Pages can serve it as it is.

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
| `css/tokens.css` | The design tokens: type, spacing, motion, and the two themes, `night` (the polar night, the default) and `day` (the midnight sun) |
| `css/base.css` | Layout, typography, the nav, buttons, cards, the pinned grove, the terminal, the footer |
| `css/scenes/*.css` | Each scene's own styles, prefixed `hs-` or `hb-` |
| `js/main.js` | Theme switching (with a View Transitions sweep), the nav, reveals on scroll, mounting the scenes, the grove's scroll progress, counters, the terminal replay |
| `js/scenes/*.js` | The scenes: `forest` (the hero and the footer strip), `bark`, `rings`, `board`, `seasons`, `coffee` |
| `data/games.js` | Three real games with the engines' own `{score/depth time}` comments, as cutechess-cli wrote them |
| `data/terminal.js` | A real UCI session with the jar, replayed in the terminal |
| `dev/*.html` | A page for each scene on its own, for working on it, and `banner.html`, which renders the images the README shows; not linked from the site |
| `assets/` | The favicon, which is also the source of Holt's mark (the H as two birch trunks with kings' crosses and a snowy branch; the navigation and the banner page repeat its paths), and the images the repository's README shows: the banner in both themes, the rings and the cup |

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

## The games and numbers

The games come from the author's match folder, as cutechess-cli recorded them; the scores beside the moves are what
each engine reported from its own side. The figures in the page (positions, generations, games, the score against
Calvin 6.1.1) are from the README on 3 December 2026 and the match folder on 27 November 2026, and will go stale as Holt goes on; they are
written in `index.html` by hand.
