# The Holt website

This folder is Holt's website: a single page about the engine, its birch-grove identity and a few of the games it has
played. It is plain HTML, CSS and JavaScript with no build step, so GitHub Pages can serve it as it is.

## Publishing

In the repository's settings on GitHub, under *Pages*, choose *Deploy from a branch*, the branch the site is on and
the `/docs` folder. The page is then served at `https://frodebjerkholt.github.io/Holt/`. Every push to that branch
publishes it again.

To look at it locally, serve this folder over HTTP (the scenes load as classic scripts and work from `file://` too,
but the fonts and the chess library come from the network):

```bash
python3 -m http.server 8765 --directory docs
```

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
| `dev/*.html` | A page for each scene on its own, for working on it; not linked from the site |
| `assets/` | The favicon |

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
Calvin 6.1.1) are from the README and the match folder on 27 November 2026, and will go stale as Holt goes on; they are
written in `index.html` by hand.
