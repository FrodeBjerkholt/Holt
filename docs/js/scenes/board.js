/* Holt — the board scene. It replays real games Holt played, move by move, with the evaluation each engine
   reported as it moved. DOM and SVG rather than canvas: the board is a CSS grid of squares, the pieces are small
   absolutely positioned SVGs that slide with CSS transitions, and the colours come from custom properties so the
   page's theme switch recolours everything with its own transitions.

   The pure parts (PGN parsing, playing the moves through chess.js, the evaluation series) sit at the top and need
   no DOM, so they can be tested in JavaScriptCore. */
(() => {
  'use strict';

  /* ================================================================ Pure helpers (no DOM) */

  const FILES = 'abcdefgh';
  const sqIndex = (alg) => (alg.charCodeAt(1) - 49) * 8 + (alg.charCodeAt(0) - 97); // a1 = 0, h8 = 63
  const sqName = (i) => FILES[i & 7] + ((i >> 3) + 1);

  /* A cutechess comment reads "+1.79/13 0.242s", "+M11/19 0.027s" or "-M8/7 0.004s", sometimes followed by
     ", Black mates". Scores are in pawns from the mover's own side. */
  function parseScore(text) {
    const m = /^\s*([+-]?)(M?)(\d+(?:\.\d+)?)\/(\d+)\s+(\d+(?:\.\d+)?)s/.exec(text);
    if (!m) return null;
    const sign = m[1] === '-' ? -1 : 1;
    const mate = m[2] === 'M';
    const n = parseFloat(m[3]);
    return {
      mate: mate ? sign * n : 0,         // signed moves to mate, 0 when this is not a mate score
      pawns: mate ? 0 : sign * n,        // the score in pawns, mover's point of view
      depth: parseInt(m[4], 10),
      time: parseFloat(m[5]),
      raw: m[1] + m[2] + m[3],
    };
  }

  /* Tokenise PGN movetext: comments in braces, move numbers ("10." or "8..."), the result, and SAN moves.
     Each comment belongs to the move just before it. */
  function parseMovetext(text) {
    const moves = [];
    let result = null;
    let number = 1;
    let colour = 'w';
    const re = /\{([^}]*)\}|(1-0|0-1|1\/2-1\/2|\*)(?=\s|$)|(\d+)\s*\.(\.\.)?|([^\s{}]+)/g;
    let m;
    while ((m = re.exec(text))) {
      if (m[1] !== undefined) {
        const last = moves[moves.length - 1];
        if (last) {
          last.comment = m[1].trim();
          last.score = parseScore(m[1]);
        }
      } else if (m[2] !== undefined) {
        result = m[2];
      } else if (m[3] !== undefined) {
        number = parseInt(m[3], 10);
        colour = m[4] ? 'b' : 'w';
      } else if (m[5] !== undefined) {
        const san = m[5].replace(/[!?]+$/, '');
        if (!san || /^\$\d+$/.test(san)) continue; // NAGs carry nothing we show
        moves.push({ san, number, colour, comment: '', score: null });
        if (colour === 'b') number += 1;
        colour = colour === 'w' ? 'b' : 'w';
      }
    }
    return { moves, result };
  }

  /* Pieces placed by a FEN, each with a stable id so that the same DOM element can follow a piece through the game. */
  function piecesFromFen(fen) {
    const rows = fen.split(' ')[0].split('/');
    const out = [];
    for (let r = 0; r < 8; r++) {
      let file = 0;
      for (const ch of rows[r] || '') {
        if (ch >= '1' && ch <= '8') { file += +ch; continue; }
        const lower = ch.toLowerCase();
        out.push({ sq: (7 - r) * 8 + file, type: lower, colour: ch === lower ? 'b' : 'w', alive: true });
        file += 1;
      }
    }
    return out;
  }

  /* White-perspective value for the graph, clipped to ±10; mates sit on the clip and are flagged. */
  function whiteValue(score, colour) {
    if (!score) return null;
    const s = colour === 'w' ? 1 : -1;
    if (score.mate) return { v: 10 * Math.sign(score.mate) * s, mate: true };
    return { v: Math.max(-10, Math.min(10, score.pawns * s)), mate: false };
  }

  /* A small deterministic generator, so the ghost arrows for a ply are the same every time it is played. */
  function mulberry32(seed) {
    let a = seed >>> 0;
    return () => {
      a = (a + 0x6d2b79f5) >>> 0;
      let t = a;
      t = Math.imul(t ^ (t >>> 15), t | 1);
      t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
  }

  /* Play the whole game once: per ply the pieces (by id), the move, whether it gives check, and the legal moves of
     the position it was played from (for the ghost arrows). Without chess.js only the start position is known. */
  function buildGame(game, ChessCtor) {
    const parsed = parseMovetext(game.pgn || '');
    const start = piecesFromFen(game.fen);
    const fenParts = game.fen.split(' ');
    const g = {
      meta: game,
      parsed,
      moves: parsed.moves,
      states: [start],
      last: [null],
      check: [-1],
      cands: [null],
      values: [null],
      legal: !!ChessCtor,
      error: null,
      startFullmove: parseInt(fenParts[5] || '1', 10),
      startColour: fenParts[1] || 'w',
    };
    if (!ChessCtor) return g;

    const chess = new ChessCtor(game.fen);
    let cur = start;
    for (let i = 0; i < parsed.moves.length; i++) {
      const pm = parsed.moves[i];
      const cands = chess.moves({ verbose: true });
      const mv = chess.move(pm.san, { sloppy: true });
      if (!mv) {
        g.legal = false;
        g.error = 'Move ' + (i + 1) + ' (' + pm.san + ') was not accepted from ' + chess.fen();
        parsed.moves.length = i;
        break;
      }
      pm.move = mv;
      const next = cur.map((p) => ({ sq: p.sq, type: p.type, colour: p.colour, alive: p.alive }));
      const from = sqIndex(mv.from);
      const to = sqIndex(mv.to);
      // The captured piece: on the target square, or for en passant beside it.
      let capSq = -1;
      if (mv.flags.indexOf('e') >= 0) capSq = (from & 56) | (to & 7);
      else if (mv.captured) capSq = to;
      if (capSq >= 0) {
        const victim = next.find((p) => p.alive && p.sq === capSq);
        if (victim) victim.alive = false;
      }
      const mover = next.find((p) => p.alive && p.sq === from);
      if (mover) {
        mover.sq = to;
        if (mv.promotion) mover.type = mv.promotion;
      }
      // Castling moves the rook as well.
      if (mv.flags.indexOf('k') >= 0 || mv.flags.indexOf('q') >= 0) {
        const rank = from & 56;
        const king = mv.flags.indexOf('k') >= 0;
        const rook = next.find((p) => p.alive && p.sq === rank + (king ? 7 : 0));
        if (rook) rook.sq = rank + (king ? 5 : 3);
      }
      let checkSq = -1;
      if (chess.in_check()) {
        const side = chess.turn();
        const k = next.find((p) => p.alive && p.type === 'k' && p.colour === side);
        if (k) checkSq = k.sq;
      }
      g.states.push(next);
      g.last.push({ from, to, capture: capSq >= 0, check: checkSq >= 0, castle: /[kq]/.test(mv.flags) });
      g.check.push(checkSq);
      g.cands.push(cands);
      g.values.push(whiteValue(pm.score, pm.colour));
      g.finalFen = chess.fen();
      cur = next;
    }
    // The position before the first move has no score of its own; it borrows the first one so the graph is whole.
    g.values[0] = g.values[1] || { v: 0, mate: false };
    for (let i = 1; i < g.values.length; i++) if (!g.values[i]) g.values[i] = g.values[i - 1];
    return g;
  }

  /* ================================================================ Pieces */

  /* A minimalist piece set drawn on a 45 × 45 grid with a 1.5 stroke. Shapes are painted in order, so a later shape
     covers the outline of an earlier one where they overlap; `d` entries are detail strokes with no fill. Every
     piece shares the same plinth and collar so the set reads as one family. */
  const PLINTH = 'M11 35h23a1.75 1.75 0 0 1 0 3.5H11a1.75 1.75 0 0 1 0-3.5z';
  const COLLAR = 'M15 31.5h15a1.6 1.6 0 0 1 0 3.5H15a1.6 1.6 0 0 1 0-3.5z';
  const PIECES = {
    p: [
      ['f', 'M15.5 35.5c0-5.6 2.8-10 7-11.6 4.2 1.6 7 6 7 11.6z'],
      ['f', 'M18.2 21.8h8.6a1.6 1.6 0 0 1 0 3.2h-8.6a1.6 1.6 0 0 1 0-3.2z'],
      ['c', '22.5', '16.2', '4.9'],
      ['f', 'M13 35h19a1.75 1.75 0 0 1 0 3.5H13a1.75 1.75 0 0 1 0-3.5z'],
    ],
    r: [
      ['f', 'M15.8 31.8 16.8 18h11.4l1 13.8z'],
      ['f', 'M13.5 18.5V10h4.4v3.2h3.1V10h3v3.2h3.1V10h4.4v8.5z'],
      ['d', 'M16.6 21.5h11.8'],
      ['f', COLLAR],
      ['f', PLINTH],
    ],
    n: [
      ['f', 'M14.5 35.5c-.3-5.2 1.6-8.6 5.2-11.4-2.2.9-4.7 1.4-7 .8-2.2-.6-3.2-2.6-2.4-4.6.6-1.6 2.6-3.6 4.4-5.2l3.9-5.2.6-4.4 3.6 3.4c5.8.4 10.3 5 10.8 12.6.4 5.6-.8 10.4-1.6 14z'],
      ['d', 'M23.4 10.6c3.8 1.4 6.6 5.4 6.9 10.6'],
      ['d', 'M11.4 20.9h2'],
      ['e', '17.6', '15.6', '1.05'],
      ['f', COLLAR],
      ['f', PLINTH],
    ],
    b: [
      ['f', 'M19.6 31.8c-2.2-2.4-4.3-5.2-4.3-9.2 0-4.3 2.6-8.4 7.2-12.4 4.6 4 7.2 8.1 7.2 12.4 0 4-2.1 6.8-4.3 9.2z'],
      ['c', '22.5', '7.9', '2.1'],
      ['d', 'M25.6 15.4 21.2 20.6'],
      ['f', COLLAR],
      ['f', PLINTH],
    ],
    q: [
      ['f', 'M14 31.8 10.6 15.6l5 8.4 1-11.8 4 10.6 1.9-12.3 1.9 12.3 4-10.6 1 11.8 5-8.4L31 31.8z'],
      ['c', '10.6', '13.7', '1.8'], ['c', '16.6', '10.4', '1.8'], ['c', '22.5', '9', '1.8'],
      ['c', '28.4', '10.4', '1.8'], ['c', '34.4', '13.7', '1.8'],
      ['d', 'M14.8 28.2c5-1.6 10.4-1.6 15.4 0'],
      ['f', COLLAR],
      ['f', PLINTH],
    ],
    k: [
      ['f', 'M21.2 2.6h2.6v2.7h2.6v2.6h-2.6v4.4h-2.6V7.9h-2.6V5.3h2.6z'],
      ['f', 'M15.4 31.8c-1.6-6.4-2.6-11.6.6-15.4 1.6-1.9 4-2.8 6.5-2.8s4.9.9 6.5 2.8c3.2 3.8 2.2 9 .6 15.4z'],
      ['d', 'M15.6 26.6c4.6-1.5 9.2-1.5 13.8 0'],
      ['f', COLLAR],
      ['f', PLINTH],
    ],
  };

  function pieceSvg(type) {
    let s = '<svg viewBox="0 0 45 45" aria-hidden="true" focusable="false">';
    for (const part of PIECES[type] || []) {
      if (part[0] === 'f') s += '<path class="hb-pf" d="' + part[1] + '"/>';
      else if (part[0] === 'd') s += '<path class="hb-pd" d="' + part[1] + '"/>';
      else if (part[0] === 'c') s += '<circle class="hb-pf" cx="' + part[1] + '" cy="' + part[2] + '" r="' + part[3] + '"/>';
      else if (part[0] === 'e') s += '<circle class="hb-pe" cx="' + part[1] + '" cy="' + part[2] + '" r="' + part[3] + '"/>';
    }
    return s + '</svg>';
  }

  const ICONS = {
    start: '<path d="M7 6v12M18 6l-8 6 8 6z"/>',
    back: '<path d="M16 6l-8 6 8 6z"/>',
    play: '<path d="M8 5.5v13l10.5-6.5z"/>',
    pause: '<path d="M8.5 6v12M15.5 6v12"/>',
    fwd: '<path d="M8 6l8 6-8 6z"/>',
    end: '<path d="M17 6v12M6 6l8 6-8 6z"/>',
  };
  const icon = (name) => '<svg viewBox="0 0 24 24" aria-hidden="true" focusable="false">' + ICONS[name] + '</svg>';

  /* ================================================================ Small DOM helpers */

  function h(tag, cls, text) {
    const e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text != null) e.textContent = text;
    return e;
  }
  const SVGNS = 'http://www.w3.org/2000/svg';
  function s(tag, attrs) {
    const e = document.createElementNS(SVGNS, tag);
    for (const k in attrs) e.setAttribute(k, attrs[k]);
    return e;
  }
  const fmtPawns = (p) => (p > 0 ? '+' : p < 0 ? '−' : '') + Math.abs(p).toFixed(2);
  const fmtTime = (t) => (t <= 0 ? 'under a millisecond' : t.toFixed(3) + ' s');

  /* ================================================================ The scene */

  const TIMING = { move: 1400, heavy: 1900, hold: 4000, slide: 450, think: 520 };

  function mount(el, opts) {
    opts = opts || {};
    const reduced = !!opts.reducedMotion;
    const data = opts.data || window.HoltData || {};
    const games = Array.isArray(data.games) ? data.games : [];
    const ChessCtor = typeof window.Chess === 'function' ? window.Chess : null;

    const built = games.map((g) => {
      try { return buildGame(g, ChessCtor); }
      catch (err) { console.error('[holt] board: could not build game', g && g.id, err); return null; }
    });

    let gi = 0;          // current game index
    let ply = 0;         // current position index (0 = the book position)
    let playing = false;
    let speed = 1;
    let started = false; // has autoplay been started by the first setVisible(true)
    let visible = false;
    let autoPaused = false;
    let playTimer = 0;
    let holdTimer = 0;
    let thinkTimers = [];
    let destroyed = false;

    /* ---------- Skeleton ---------- */

    const root = h('div', 'hb-root' + (reduced ? ' hb--reduced' : ''));
    root.tabIndex = 0;
    root.setAttribute('role', 'group');
    root.setAttribute('aria-label', 'Replay of a game Holt played. Left and right arrows step through the moves, space plays or pauses.');

    const tabs = h('div', 'hb-tabs');
    tabs.setAttribute('role', 'tablist');
    tabs.setAttribute('aria-label', 'Choose a game');
    const tabEls = games.map((g, i) => {
      const b = h('button', 'hb-tab', g.title || ('Game ' + (i + 1)));
      b.type = 'button';
      b.setAttribute('role', 'tab');
      b.addEventListener('click', () => { if (i !== gi) loadGame(i, true); });
      tabs.appendChild(b);
      return b;
    });

    const main = h('div', 'hb-main');
    const stage = h('div', 'hb-stage');
    const boardWrap = h('div', 'hb-board-wrap');
    const board = h('div', 'hb-board');
    board.setAttribute('role', 'img');
    const squaresEl = h('div', 'hb-squares');
    const piecesEl = h('div', 'hb-pieces');
    const thinkSvg = s('svg', { class: 'hb-think', viewBox: '0 0 8 8', 'aria-hidden': 'true' });
    board.append(squaresEl, piecesEl, thinkSvg);
    boardWrap.appendChild(board);

    const squareEls = [];
    for (let i = 0; i < 64; i++) {
      const q = h('div', 'hb-sq');
      squareEls.push(q);
      squaresEl.appendChild(q);
    }

    const controls = h('div', 'hb-controls');
    const mkBtn = (name, label, fn) => {
      const b = h('button', 'hb-btn hb-btn--' + name);
      b.type = 'button';
      b.innerHTML = icon(name);
      b.setAttribute('aria-label', label);
      b.title = label;
      b.addEventListener('click', fn);
      controls.appendChild(b);
      return b;
    };
    const bStart = mkBtn('start', 'To the start', () => { pause(); go(0, false); });
    const bBack = mkBtn('back', 'Back one move', () => { pause(); go(ply - 1, false); });
    const bPlay = mkBtn('play', 'Play', () => (playing ? pause() : play()));
    const bFwd = mkBtn('fwd', 'Forward one move', () => { pause(); go(ply + 1, true); });
    const bEnd = mkBtn('end', 'To the end', () => { pause(); go(maxPly(), false); });
    const bSpeed = h('button', 'hb-btn hb-btn--speed', '1×');
    bSpeed.type = 'button';
    bSpeed.setAttribute('aria-label', 'Playback speed');
    bSpeed.addEventListener('click', () => {
      speed = speed === 1 ? 2 : 1;
      bSpeed.textContent = speed + '×';
      bSpeed.classList.toggle('is-on', speed === 2);
    });
    controls.appendChild(bSpeed);
    stage.append(boardWrap, controls);

    const side = h('div', 'hb-side');
    const panel = h('div', 'hb-panel');
    const head = h('div', 'hb-head');
    const story = h('p', 'hb-story');
    const movesEl = h('div', 'hb-moves');
    movesEl.setAttribute('aria-label', 'Moves');
    const readout = h('div', 'hb-readout');
    const roMove = h('span', 'hb-readout__move');
    const roText = h('span', 'hb-readout__text');
    readout.append(roMove, roText);

    const graph = h('div', 'hb-graph');
    const graphSvg = s('svg', { class: 'hb-graph__svg', preserveAspectRatio: 'none', 'aria-hidden': 'true' });
    const gPos = s('path', { class: 'hb-graph__pos' });
    const gNeg = s('path', { class: 'hb-graph__neg' });
    const gLine = s('path', { class: 'hb-graph__line', 'vector-effect': 'non-scaling-stroke' });
    const gOpp = s('path', { class: 'hb-graph__opp', 'vector-effect': 'non-scaling-stroke' });
    const gZero = s('line', { class: 'hb-graph__zero', 'vector-effect': 'non-scaling-stroke' });
    const gDepth = s('path', { class: 'hb-graph__depth' });
    graphSvg.append(gDepth, gNeg, gPos, gZero, gLine, gOpp);
    const legend = h('p', 'hb-legend');
    const gCursor = h('span', 'hb-graph__cursor');
    const gDot = h('span', 'hb-graph__dot');
    const gMarks = h('div', 'hb-graph__marks');
    const gLabels = h('div', 'hb-graph__labels');
    gLabels.innerHTML = '<span>+10</span><span>0</span><span>−10</span>';
    graph.append(graphSvg, gMarks, gCursor, gDot, gLabels);
    graph.setAttribute('title', 'Evaluation from White’s side, clipped at ±10 pawns. Faint bars: search depth.');

    panel.append(head, story, movesEl, graph, legend, readout);
    side.appendChild(panel);
    main.append(stage, side);
    root.append(tabs, main);
    el.appendChild(root);

    let pieceEls = [];
    let moveEls = [];
    let flipped = false;
    let lastHighlighted = null;

    const G = () => built[gi];
    const maxPly = () => (G() ? G().states.length - 1 : 0);

    /* ---------- Building per game ---------- */

    function placeSquares() {
      for (let i = 0; i < 64; i++) {
        const file = i & 7;
        const rank = i >> 3;
        const col = flipped ? 7 - file : file;
        const row = flipped ? rank : 7 - rank;
        const q = squareEls[i];
        q.style.gridColumn = String(col + 1);
        q.style.gridRow = String(row + 1);
        q.className = 'hb-sq ' + ((file + rank) % 2 === 0 ? 'hb-sq--dark' : 'hb-sq--light');
        q.innerHTML = '';
        // Soft coordinates in the corners of the edge squares, the way a printed board has them.
        if (row === 7) q.appendChild(h('span', 'hb-coord hb-coord--file', FILES[file]));
        if (col === 0) q.appendChild(h('span', 'hb-coord hb-coord--rank', String(rank + 1)));
      }
    }

    function buildPieces(g) {
      piecesEl.innerHTML = '';
      pieceEls = g.states[0].map((p) => {
        const e = h('div', 'hb-piece hb-piece--' + p.colour);
        e.innerHTML = pieceSvg(p.type);
        e._type = p.type;
        piecesEl.appendChild(e);
        return e;
      });
    }

    function buildHeader(g) {
      const m = g.meta;
      head.innerHTML = '';
      const players = h('div', 'hb-players');
      const mk = (colour, name) => {
        const row = h('div', 'hb-player hb-player--' + colour);
        row.appendChild(h('span', 'hb-player__chip'));
        row.appendChild(h('span', 'hb-player__name', name || (colour === 'w' ? 'White' : 'Black')));
        const isHolt = m.holt === 'both' || (m.holt === 'white' && colour === 'w') || (m.holt === 'black' && colour === 'b');
        if (isHolt) row.appendChild(h('span', 'hb-player__tag', 'Holt'));
        return row;
      };
      players.append(mk('w', m.white), mk('b', m.black));
      const result = h('div', 'hb-result', (m.result || g.parsed.result || '').replace('1/2', '½').replace('1/2', '½'));
      if (m.termination) result.title = m.termination;
      const top = h('div', 'hb-head__top');
      top.append(players, result);
      const meta = h('p', 'hb-meta');
      meta.textContent = [m.event, m.date, m.timeControl].filter(Boolean).join(' · ');
      head.append(top, meta);
      story.textContent = m.story || '';
    }

    function buildMoves(g) {
      movesEl.innerHTML = '';
      moveEls = [null];
      let row = null;
      g.moves.forEach((mv, i) => {
        if (mv.colour === 'w' || !row) {
          row = h('div', 'hb-mrow');
          row.appendChild(h('span', 'hb-mnum', mv.number + '.'));
          if (mv.colour === 'b') row.appendChild(h('span', 'hb-mv hb-mv--empty', '…'));
          movesEl.appendChild(row);
        }
        const b = h('button', 'hb-mv', mv.san);
        b.type = 'button';
        if (mv.score) b.title = (mv.score.mate ? (mv.score.mate > 0 ? '+M' : '−M') + Math.abs(mv.score.mate) : fmtPawns(mv.score.pawns)) + ' at depth ' + mv.score.depth;
        if (g.legal) b.addEventListener('click', () => { pause(); go(i + 1, false); });
        else b.disabled = true;
        row.appendChild(b);
        moveEls.push(b);
        if (mv.colour === 'b') row = null;
      });
      if (g.parsed.result) {
        const r = h('div', 'hb-mrow hb-mrow--result');
        r.appendChild(h('span', 'hb-mnum', ''));
        r.appendChild(h('span', 'hb-mresult', g.parsed.result + (g.meta.termination ? ' · ' + g.meta.termination : '')));
        movesEl.appendChild(r);
      }
    }

    /* The graph lives in a viewBox one unit per ply wide and 24 tall: 0..20 is +10..−10 pawns, 21..24 the depth
       strip. It stretches with preserveAspectRatio="none"; lines keep their width through non-scaling-stroke and
       the dot is HTML so it stays round. */
    function buildGraph(g) {
      graph.style.display = g.legal ? '' : 'none';
      const n = Math.max(1, g.values.length - 1);
      graphSvg.setAttribute('viewBox', '0 0 ' + n + ' 24');
      // Two series, both from White's side: Holt's own reports as the filled area, the opponent's as a dotted
      // line. Joining the two engines into one series would zigzag between their disagreeing views. When Holt
      // plays both sides, White's reports take the area.
      const areaSide = g.meta.holt === 'black' ? 'b' : 'w';
      const ptsOf = (colour) => {
        const out = [];
        g.moves.forEach((mv, k) => {
          const v = g.values[k + 1];
          if (mv.colour === colour && mv.score && v) out.push([k + 1, 10 - v.v]);
        });
        return out;
      };
      const pts = ptsOf(areaSide);
      const opp = ptsOf(areaSide === 'w' ? 'b' : 'w');
      // Split the series where it crosses zero, so the two areas meet exactly on the zero line.
      const split = [];
      for (let i = 0; i < pts.length; i++) {
        if (i > 0) {
          const a = pts[i - 1], b = pts[i];
          if ((a[1] - 10) * (b[1] - 10) < 0) {
            const t = (10 - a[1]) / (b[1] - a[1]);
            split.push([a[0] + t * (b[0] - a[0]), 10]);
          }
        }
        split.push(pts[i]);
      }
      const area = (above) => {
        if (!split.length) return '';
        let d = 'M' + split[0][0] + ' 10';
        for (const p of split) d += 'L' + p[0].toFixed(3) + ' ' + (above ? Math.min(p[1], 10) : Math.max(p[1], 10)).toFixed(3);
        return d + 'L' + split[split.length - 1][0] + ' 10Z';
      };
      const line = (list) => list.map((p, i) => (i ? 'L' : 'M') + p[0] + ' ' + p[1].toFixed(3)).join('');
      gPos.setAttribute('d', area(true));
      gNeg.setAttribute('d', area(false));
      gLine.setAttribute('d', line(pts));
      gOpp.setAttribute('d', line(opp));
      const both = g.meta.holt === 'both';
      const areaName = both ? 'Holt as White' : 'Holt';
      const oppName = both ? 'Holt as Black' : (areaSide === 'w' ? g.meta.black : g.meta.white) || 'the opponent';
      legend.innerHTML = '';
      const item = (cls, text) => {
        const sp = h('span', 'hb-legend__item');
        sp.append(h('span', 'hb-legend__key ' + cls), document.createTextNode('what ' + text + ' saw'));
        return sp;
      };
      legend.append(item('is-area', areaName), h('span', 'hb-legend__sep', '·'), item('is-opp', oppName));
      legend.style.display = graph.style.display;
      gZero.setAttribute('x1', '0'); gZero.setAttribute('x2', String(n));
      gZero.setAttribute('y1', '10'); gZero.setAttribute('y2', '10');
      let maxDepth = 1;
      g.moves.forEach((mv) => { if (mv.score) maxDepth = Math.max(maxDepth, mv.score.depth); });
      let dd = '';
      const w = 0.42; // bar width in plies
      g.moves.forEach((mv, i) => {
        if (!mv.score) return;
        const hgt = 0.4 + 2.6 * (mv.score.depth / maxDepth);
        dd += 'M' + (i + 1 - w / 2).toFixed(3) + ' 24h' + w + 'v-' + hgt.toFixed(3) + 'h-' + w + 'z';
      });
      gDepth.setAttribute('d', dd);
      // "M" where a run of mate scores begins.
      gMarks.innerHTML = '';
      let prevSign = 0;
      g.moves.forEach((mv, i) => {
        const v = g.values[i + 1];
        const sign = v && v.mate ? Math.sign(v.v) : 0;
        if (sign && sign !== prevSign) {
          const m = h('span', 'hb-graph__m' + (sign > 0 ? ' is-top' : ' is-bottom'), 'M');
          m.style.left = ((i + 1) / n * 100) + '%';
          gMarks.appendChild(m);
        }
        prevSign = sign;
      });
    }

    function loadGame(i, userAction) {
      clearTimers();
      gi = i;
      const g = G();
      tabEls.forEach((t, k) => {
        t.classList.toggle('is-active', k === i);
        t.setAttribute('aria-selected', k === i ? 'true' : 'false');
      });
      if (!g) { roText.textContent = 'This game could not be read.'; return; }
      const holt = g.meta.holt;
      flipped = holt === 'black';
      root.classList.toggle('hb--static', !g.legal);
      placeSquares();
      buildPieces(g);
      buildHeader(g);
      buildMoves(g);
      buildGraph(g);
      lastHighlighted = null;
      movesEl.scrollTop = 0;
      // The new set of pieces fades in rather than appearing at once.
      piecesEl.classList.remove('is-in');
      ply = 0;
      render(false);
      void piecesEl.offsetWidth;
      piecesEl.classList.add('is-in');
      if (userAction && g.legal && !reduced) play();
      else setPlaying(false);
    }

    /* ---------- Rendering a position ---------- */

    function placePiece(e, p) {
      const file = p.sq & 7;
      const rank = p.sq >> 3;
      const col = flipped ? 7 - file : file;
      const row = flipped ? rank : 7 - rank;
      e.style.transform = 'translate(' + col * 100 + '%,' + row * 100 + '%) scale(' + (p.alive ? 1 : 0.55) + ')';
      e.classList.toggle('is-gone', !p.alive);
    }

    function render(stepForward) {
      const g = G();
      if (!g) return;
      const state = g.states[ply];
      const last = g.last[ply];
      const moverSq = last ? last.to : -1;
      state.forEach((p, i) => {
        const e = pieceEls[i];
        if (!e) return;
        e.classList.toggle('is-moving', !!stepForward && p.alive && p.sq === moverSq);
        if (e._type !== p.type) {
          // A promotion: swap the drawing once the pawn has arrived when we are watching it happen.
          const swap = () => { e.innerHTML = pieceSvg(p.type); e._type = p.type; };
          if (stepForward && !reduced) thinkTimers.push(setTimeout(swap, TIMING.slide));
          else swap();
        }
        placePiece(e, p);
      });

      for (let i = 0; i < 64; i++) {
        const q = squareEls[i];
        q.classList.toggle('is-last', !!last && (i === last.from || i === last.to));
        q.classList.toggle('is-check', g.check[ply] === i);
      }

      // Move list: highlight and keep the current move in view, scrolling only the list itself.
      if (lastHighlighted) lastHighlighted.classList.remove('is-current');
      const cur = moveEls[ply] || null;
      if (cur) {
        cur.classList.add('is-current');
        const row = cur.parentElement;
        const top = row.offsetTop; // the list is position: relative, so this is measured inside it
        const want = top - movesEl.clientHeight / 2 + row.offsetHeight / 2;
        movesEl.scrollTo({ top: Math.max(0, want), behavior: reduced ? 'auto' : 'smooth' });
      } else if (ply === 0) {
        movesEl.scrollTo({ top: 0, behavior: reduced ? 'auto' : 'smooth' });
      }
      lastHighlighted = cur;

      // Graph cursor.
      const n = Math.max(1, g.values.length - 1);
      gCursor.style.left = (ply / n * 100) + '%';
      const v = g.values[ply];
      gDot.style.left = (ply / n * 100) + '%';
      gDot.style.top = ((10 - (v ? v.v : 0)) / 24 * 100) + '%';

      renderReadout(g);
      bBack.disabled = bStart.disabled = ply <= 0 || !g.legal;
      bFwd.disabled = bEnd.disabled = ply >= maxPly() || !g.legal;
      bPlay.disabled = !g.legal;
      board.setAttribute('aria-label', 'Chess board. ' + (ply ? 'After ' + moveLabel(g, ply) : 'The starting position of the game') + '.');
    }

    const moverName = (g, colour) => {
      const m = g.meta;
      const name = colour === 'w' ? m.white : m.black;
      return m.white === m.black ? name + ' (' + (colour === 'w' ? 'White' : 'Black') + ')' : name;
    };
    const moveLabel = (g, p) => {
      const mv = g.moves[p - 1];
      return mv.number + (mv.colour === 'w' ? '. ' : '… ') + mv.san;
    };

    function renderReadout(g) {
      if (!g.legal && !g.error) {
        roMove.textContent = '';
        roText.textContent = 'The board could not load its rules, so it shows the position the game began from.';
        return;
      }
      if (ply === 0) {
        roMove.textContent = 'Book';
        roText.textContent = 'The game begins from an opening-book position, ' + (g.startColour === 'w' ? 'White' : 'Black') + ' to move.';
        return;
      }
      const mv = g.moves[ply - 1];
      roMove.textContent = moveLabel(g, ply);
      const sc = mv.score;
      const who = moverName(g, mv.colour);
      if (!sc) { roText.textContent = who + ' gave no evaluation for this move.'; return; }
      let what;
      if (sc.mate > 0) what = 'mate in ' + sc.mate;
      else if (sc.mate < 0) what = 'its own mate in ' + (-sc.mate);
      else what = fmtPawns(sc.pawns);
      roText.textContent = who + ' saw ' + what + ' at depth ' + sc.depth + ' in ' + fmtTime(sc.time) + '.';
    }

    /* ---------- The engine thinking ---------- */

    /* A brief overlay as a move is played: thin ghost arrows for some of the moves the side to move could have
       made, chosen from the legal moves of that position, flicker and fade while the arrow of the move it did make
       resolves in ember. */
    function arrow(from, to, cls) {
      const c = (i) => {
        const file = i & 7, rank = i >> 3;
        return [(flipped ? 7 - file : file) + 0.5, (flipped ? rank : 7 - rank) + 0.5];
      };
      const a = c(from), b = c(to);
      const dx = b[0] - a[0], dy = b[1] - a[1];
      const len = Math.hypot(dx, dy) || 1;
      const ux = dx / len, uy = dy / len;
      const head = cls === 'is-chosen' ? 0.34 : 0.24;
      const x0 = a[0] + ux * 0.18, y0 = a[1] + uy * 0.18;
      const x1 = b[0] - ux * (head + 0.08), y1 = b[1] - uy * (head + 0.08);
      const tipx = b[0] - ux * 0.08, tipy = b[1] - uy * 0.08;
      const wing = head * 0.6;
      const gEl = s('g', { class: 'hb-arrow ' + cls });
      gEl.appendChild(s('line', { x1: x0.toFixed(3), y1: y0.toFixed(3), x2: x1.toFixed(3), y2: y1.toFixed(3) }));
      gEl.appendChild(s('polygon', {
        points: [tipx, tipy, x1 - uy * wing, y1 + ux * wing, x1 + uy * wing, y1 - ux * wing].map((v) => v.toFixed(3)).join(' '),
      }));
      return gEl;
    }

    function think(g, p) {
      if (reduced) return;
      const cands = g.cands[p];
      const last = g.last[p];
      if (!cands || !last) return;
      while (thinkSvg.firstChild) thinkSvg.removeChild(thinkSvg.firstChild);
      const rnd = mulberry32(gi * 7919 + p * 104729 + 17);
      const pool = cands.filter((c) => !(sqIndex(c.from) === last.from && sqIndex(c.to) === last.to));
      for (let i = pool.length - 1; i > 0; i--) {
        const j = Math.floor(rnd() * (i + 1));
        const t = pool[i]; pool[i] = pool[j]; pool[j] = t;
      }
      const k = Math.min(pool.length, 4 + Math.floor(rnd() * 4));
      for (let i = 0; i < k; i++) {
        const a = arrow(sqIndex(pool[i].from), sqIndex(pool[i].to), 'is-ghost');
        a.style.animationDelay = Math.round(rnd() * 160) + 'ms';
        a.style.setProperty('--hb-peak', (0.35 + rnd() * 0.35).toFixed(2));
        thinkSvg.appendChild(a);
      }
      thinkSvg.appendChild(arrow(last.from, last.to, 'is-chosen'));
      thinkSvg.classList.remove('is-on');
      void thinkSvg.getBoundingClientRect();
      thinkSvg.classList.add('is-on');
      thinkTimers.push(setTimeout(() => {
        thinkSvg.classList.remove('is-on');
        while (thinkSvg.firstChild) thinkSvg.removeChild(thinkSvg.firstChild);
      }, TIMING.think + 500));
    }

    /* ---------- Navigation and playback ---------- */

    function go(target, animateStep) {
      const g = G();
      if (!g || !g.legal) return;
      target = Math.max(0, Math.min(maxPly(), target));
      if (target === ply) return;
      const step = target === ply + 1 && animateStep;
      clearThink();
      ply = target;
      if (step) think(g, ply);
      render(step);
    }

    function clearThink() {
      thinkTimers.forEach(clearTimeout);
      thinkTimers = [];
      thinkSvg.classList.remove('is-on');
    }

    function clearTimers() {
      clearTimeout(playTimer);
      clearTimeout(holdTimer);
      playTimer = holdTimer = 0;
      clearThink();
    }

    function setPlaying(on) {
      playing = on;
      bPlay.innerHTML = icon(on ? 'pause' : 'play');
      bPlay.setAttribute('aria-label', on ? 'Pause' : 'Play');
      bPlay.title = on ? 'Pause' : 'Play';
      root.classList.toggle('is-playing', on);
    }

    function delayAfter(p) {
      const last = G().last[p];
      const base = last && (last.capture || last.check) ? TIMING.heavy : TIMING.move;
      return base / speed;
    }

    function schedule(ms) {
      clearTimeout(playTimer);
      playTimer = setTimeout(tick, ms);
    }

    function tick() {
      playTimer = 0;
      if (!playing || destroyed) return;
      if (ply >= maxPly()) return;
      go(ply + 1, true);
      if (ply >= maxPly()) {
        // Hold on the final position for a while, then stop for good.
        holdTimer = setTimeout(() => { holdTimer = 0; setPlaying(false); }, TIMING.hold);
      } else {
        schedule(delayAfter(ply));
      }
    }

    function play() {
      const g = G();
      if (!g || !g.legal) return;
      clearTimeout(holdTimer);
      autoPaused = false;
      if (ply >= maxPly()) { clearThink(); ply = 0; render(false); }
      setPlaying(true);
      schedule(ply === 0 ? 700 : 450);
    }

    function pause() {
      clearTimeout(playTimer);
      clearTimeout(holdTimer);
      playTimer = holdTimer = 0;
      autoPaused = false;
      if (playing) setPlaying(false);
    }

    /* ---------- Input ---------- */

    root.addEventListener('keydown', (e) => {
      const tag = e.target && e.target.tagName;
      if ((e.key === ' ' || e.key === 'Enter') && tag === 'BUTTON') return; // the button handles its own press
      if (e.key === 'ArrowLeft') { pause(); go(ply - 1, false); }
      else if (e.key === 'ArrowRight') { pause(); go(ply + 1, true); }
      else if (e.key === ' ' || e.key === 'Spacebar') { playing ? pause() : play(); }
      else if (e.key === 'Home') { pause(); go(0, false); }
      else if (e.key === 'End') { pause(); go(maxPly(), false); }
      else return;
      e.preventDefault();
    });

    // Clicking the graph jumps to that ply.
    graph.addEventListener('click', (e) => {
      const g = G();
      if (!g || !g.legal) return;
      const r = graph.getBoundingClientRect();
      const n = Math.max(1, g.values.length - 1);
      pause();
      go(Math.round((e.clientX - r.left) / Math.max(1, r.width) * n), false);
    });

    const onVis = () => {
      if (document.hidden) {
        if (playing) { const resume = ply < maxPly(); pause(); autoPaused = resume; }
      } else if (visible && autoPaused) {
        play();
      }
    };
    document.addEventListener('visibilitychange', onVis);

    /* ---------- First paint ---------- */

    loadGame(0, false);
    const g0 = G();
    if (g0 && !g0.legal && g0.error) console.warn('[holt] board:', g0.error);
    if (reduced && g0 && g0.legal) {
      // One still frame: the moment the game is remembered for, or its end.
      const hl = typeof g0.meta.highlight === 'number'
        ? g0.meta.highlight - (2 * (g0.startFullmove - 1) + (g0.startColour === 'b' ? 1 : 0))
        : -1;
      ply = hl > 0 && hl <= maxPly() ? hl : maxPly();
      render(false);
    }

    return {
      setTheme() { /* Colours are custom properties; the page's data-theme change recolours the scene through CSS transitions. */ },
      setVisible(v) {
        visible = !!v;
        if (visible) {
          if (!started) {
            started = true;
            if (!reduced) play();
          } else if (autoPaused && !document.hidden) {
            play();
          }
        } else if (playing) {
          // Resume later only if the game was still going; a finished game stays finished.
          const resume = ply < maxPly();
          pause();
          autoPaused = resume;
        }
      },
      setProgress() {},
      destroy() {
        destroyed = true;
        clearTimers();
        document.removeEventListener('visibilitychange', onVis);
        root.remove();
      },
    };
  }

  window.HoltScenes = window.HoltScenes || {};
  window.HoltScenes.board = {
    mount,
    // Exposed for tests; the page does not use these.
    _internals: { parseMovetext, parseScore, buildGame, piecesFromFen, whiteValue, sqIndex, sqName },
  };

  /* The pieces and the small helpers are shared with the play page (js/play.js), which draws the same board. */
  window.HoltBoardKit = { FILES, sqIndex, sqName, pieceSvg, piecesFromFen, h };
})();
