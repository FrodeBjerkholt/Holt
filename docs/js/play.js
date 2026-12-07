/* Holt — the play page. The engine runs in a worker (play/holt-worker.js) as WebAssembly and is the only judge
   of the rules: every answer from it carries the position, the legal moves and whether the game is over, so this
   file only draws, takes the visitor's moves and asks. The board, the squares and the pieces are the board scene's
   (js/scenes/board.js shares them as window.HoltBoardKit, css/scenes/board.css styles them). */
(() => {
  'use strict';

  const mount = document.getElementById('play');
  const kit = window.HoltBoardKit;
  if (!mount || !kit) return;

  const { FILES, sqIndex, sqName, pieceSvg, piecesFromFen, h } = kit;
  const reduced = matchMedia('(prefers-reduced-motion: reduce)').matches;
  const NET = mount.dataset.net;
  const WORKER = mount.dataset.worker || 'play/holt-worker.js';
  const START = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';
  const FROM = new URLSearchParams(location.search).get('fen'); // play.html?fen=... starts from a position
  const TIMES = [[1000, '1 second'], [3000, '3 seconds'], [5000, '5 seconds'], [10000, '10 seconds'], [20000, '20 seconds']];

  /* ================================================================ State */

  let state = null;          // the engine's last answer: fen, turn, check, over, result, reason, legal, moves, last
  let human = 'w';           // the colour the visitor plays
  let flipped = false;       // true when Black is at the bottom
  let thinking = false;      // Holt is searching; nothing may be moved
  let ready = false;         // the network is loaded
  let millis = 3000;         // Holt's time a move
  let pending = null;        // a new game asked for while the worker was busy or loading: { human, fen }
  let selected = -1;         // the square of the piece the visitor picked, or -1
  let lastEval = null;       // the last score shown, from White's side: { white: 0..1, text }
  let evals = [];            // the score after each of Holt's moves, by the number of plies, for taking back
  let pieces = [];           // the pieces on the board: { sq, type, colour, el }
  let startFen = START;      // where the game began, for the move numbers

  /* ================================================================ DOM */

  const root = h('div', 'pl-root' + (reduced ? ' hb--reduced' : ''));

  const evalBar = h('div', 'pl-eval');
  const evalWhite = h('div', 'pl-eval__white');
  const evalTop = h('span', 'pl-eval__text pl-eval__text--top');
  const evalBottom = h('span', 'pl-eval__text pl-eval__text--bottom');
  evalBar.append(evalWhite, evalTop, evalBottom);

  const stage = h('div', 'pl-stage');
  const boardWrap = h('div', 'hb-board-wrap');
  const board = h('div', 'hb-board');
  board.setAttribute('role', 'application');
  board.setAttribute('aria-label', 'Chessboard. Pick up one of your pieces and put it where it may go.');
  const squaresEl = h('div', 'hb-squares');
  const piecesEl = h('div', 'hb-pieces is-in');
  const promo = h('div', 'pl-promo');
  board.append(squaresEl, piecesEl, promo);
  boardWrap.appendChild(board);
  stage.appendChild(boardWrap);

  const side = h('div', 'pl-side');
  const players = h('div', 'pl-players');
  const status = h('div', 'pl-status');
  status.setAttribute('role', 'status');
  status.setAttribute('aria-live', 'polite');
  const movesEl = h('div', 'pl-moves');
  const controls = h('div', 'pl-controls');
  const fenEl = h('div', 'pl-fen');

  const bWhite = h('button', 'btn btn--primary', 'Play as White');
  const bBlack = h('button', 'btn btn--ghost', 'Play as Black');
  const bBack = h('button', 'btn btn--ghost', 'Take back');
  const bFlip = h('button', 'btn btn--ghost', 'Flip board');
  const bPgn = h('button', 'btn btn--ghost', 'Copy PGN');
  const timeWrap = h('label', 'pl-select');
  timeWrap.appendChild(h('span', null, 'Holt thinks for'));
  const timeSel = document.createElement('select');
  TIMES.forEach(([ms, label]) => {
    const o = document.createElement('option');
    o.value = String(ms);
    o.textContent = label;
    if (ms === millis) o.selected = true;
    timeSel.appendChild(o);
  });
  timeWrap.appendChild(timeSel);
  controls.append(bWhite, bBlack, bBack, bFlip, bPgn, timeWrap);

  side.append(players, status, movesEl, controls, fenEl);
  root.append(evalBar, stage, side);
  mount.appendChild(root);

  /* The squares: a 64-cell grid, re-labelled when the board is flipped. */
  const squares = [];
  for (let i = 0; i < 64; i++) {
    const q = h('div', 'hb-sq');
    q.appendChild(h('span', 'pl-dot'));
    squares.push(q);
    squaresEl.appendChild(q);
  }

  /* The square index drawn at grid cell (col, row), row 0 at the top. */
  const squareAt = (col, row) => (flipped ? row * 8 + (7 - col) : (7 - row) * 8 + col);
  const cellOf = (sq) => (flipped ? { col: 7 - (sq & 7), row: sq >> 3 } : { col: sq & 7, row: 7 - (sq >> 3) });

  function labelSquares() {
    squares.forEach((q) => { [...q.querySelectorAll('.hb-coord')].forEach((c) => c.remove()); });
    for (let row = 0; row < 8; row++) {
      for (let col = 0; col < 8; col++) {
        const sq = squareAt(col, row);
        const q = squares[row * 8 + col];
        q.className = 'hb-sq ' + ((((sq & 7) + (sq >> 3)) % 2 === 1) ? 'hb-sq--light' : 'hb-sq--dark');
        q.dataset.sq = String(sq);
        if (row === 7) q.appendChild(h('span', 'hb-coord hb-coord--file', FILES[sq & 7]));
        if (col === 0) q.appendChild(h('span', 'hb-coord hb-coord--rank', String((sq >> 3) + 1)));
      }
    }
  }
  const squareEl = (sq) => { const c = cellOf(sq); return squares[c.row * 8 + c.col]; };

  function place(el, sq) {
    const c = cellOf(sq);
    el.style.transform = 'translate(' + (c.col * 100) + '%, ' + (c.row * 100) + '%)';
  }

  function makePiece(p) {
    const el = h('div', 'hb-piece hb-piece--' + p.colour);
    el.dataset.type = p.type;
    el.innerHTML = pieceSvg(p.type);
    place(el, p.sq);
    piecesEl.appendChild(el);
    return el;
  }

  /* Brings the pieces to the position in fen with as little movement as the difference allows: a piece that
     left one square while one of its kind came to another slides there, which covers castling and en passant
     without knowing them; a pawn that left while another piece of its colour arrived was promoted and changes
     its shape at the end of the slide; a piece that left with nothing arriving was taken and fades. */
  function applyPosition(fen) {
    const next = piecesFromFen(fen);
    const nextBySq = new Map(next.map((p) => [p.sq, p]));
    const prevBySq = new Map(pieces.map((p) => [p.sq, p]));
    const gone = [];
    const come = [];
    const kept = [];
    for (const p of pieces) {
      const q = nextBySq.get(p.sq);
      if (q && q.type === p.type && q.colour === p.colour) kept.push(p); else gone.push(p);
    }
    for (const q of next) {
      const p = prevBySq.get(q.sq);
      if (!(p && p.type === q.type && p.colour === q.colour)) come.push(q);
    }
    for (const q of come) {
      let i = gone.findIndex((p) => p.colour === q.colour && p.type === q.type);
      if (i < 0) i = gone.findIndex((p) => p.colour === q.colour && p.type === 'p');
      if (i >= 0) {
        const p = gone.splice(i, 1)[0];
        p.el.classList.remove('is-gone');
        p.el.classList.add('is-moving');
        place(p.el, q.sq);
        setTimeout(() => p.el.classList.remove('is-moving'), 500);
        if (p.type !== q.type) {
          const el = p.el;
          const type = q.type;
          setTimeout(() => { el.innerHTML = pieceSvg(type); el.dataset.type = type; }, reduced ? 0 : 420);
          p.type = type;
        }
        p.sq = q.sq;
        kept.push(p);
      } else {
        const p = { sq: q.sq, type: q.type, colour: q.colour, el: null };
        p.el = makePiece(p);
        p.el.classList.add('is-gone');
        requestAnimationFrame(() => p.el.classList.remove('is-gone'));
        kept.push(p);
      }
    }
    for (const p of gone) {
      const el = p.el;
      el.classList.add('is-gone');
      setTimeout(() => el.remove(), 420);
    }
    pieces = kept;
    pieces.forEach((p) => p.el.classList.toggle('is-own', p.colour === human));
  }

  function markSquares() {
    squares.forEach((q) => q.classList.remove('is-last', 'is-check', 'is-selected', 'is-target', 'is-capture'));
    if (!state) return;
    if (state.last && state.last.length >= 4) {
      squareEl(sqIndex(state.last.slice(0, 2))).classList.add('is-last');
      squareEl(sqIndex(state.last.slice(2, 4))).classList.add('is-last');
    }
    if (state.check) {
      const king = pieces.find((p) => p.type === 'k' && p.colour === state.turn);
      if (king) squareEl(king.sq).classList.add('is-check');
    }
    if (selected >= 0) {
      squareEl(selected).classList.add('is-selected');
      const from = sqName(selected);
      for (const uci of state.legal) {
        if (uci.slice(0, 2) !== from) continue;
        const to = sqIndex(uci.slice(2, 4));
        const q = squareEl(to);
        q.classList.add('is-target');
        if (pieces.some((p) => p.sq === to) || (pieces.find((p) => p.sq === selected) || {}).type === 'p' && (to & 7) !== (selected & 7)) {
          q.classList.add('is-capture');
        }
      }
    }
  }

  /* ================================================================ Panel */

  function renderPlayers() {
    players.innerHTML = '';
    const top = flipped ? 'w' : 'b';
    for (const colour of [top, top === 'w' ? 'b' : 'w']) {
      const isHolt = colour !== human;
      const row = h('div', 'pl-player pl-player--' + colour);
      row.appendChild(h('span', 'pl-player__chip'));
      row.appendChild(h('span', 'pl-player__name', isHolt ? 'Holt' : 'You'));
      if (isHolt) row.appendChild(h('span', 'pl-player__tag', 'engine'));
      if (state && !state.over && state.turn === colour) row.classList.add('is-turn');
      players.appendChild(row);
    }
  }

  function renderMoves() {
    movesEl.innerHTML = '';
    const moves = state ? state.moves : [];
    if (!moves.length) {
      movesEl.appendChild(h('div', 'pl-moves__empty', state && state.turn === 'b' && state.plies === 0 ? 'Black to move.' : 'No moves yet.'));
      return;
    }
    const start = startFen.split(' ');
    const startBlack = start[1] === 'b';
    let number = parseInt(start[5] || '1', 10);
    if (!Number.isFinite(number) || number < 1) number = 1;
    let row = null;
    moves.forEach((san, i) => {
      const white = startBlack ? i % 2 === 1 : i % 2 === 0;
      if (white || !row) {
        row = h('div', 'pl-mrow');
        row.appendChild(h('span', 'pl-mnum', number + '.'));
        if (!white) row.appendChild(h('span', 'pl-mv', '…'));
        movesEl.appendChild(row);
        number += 1;
      }
      const mv = h('span', 'pl-mv', san);
      if (i === moves.length - 1) mv.classList.add('is-last');
      row.appendChild(mv);
    });
    movesEl.scrollTop = movesEl.scrollHeight;
  }

  function setStatus(html, cls) {
    status.className = 'pl-status' + (cls ? ' ' + cls : '');
    status.innerHTML = html;
  }

  function describe() {
    if (!state) return;
    if (state.over) {
      const holtWon = (state.result === '1-0' && human === 'b') || (state.result === '0-1' && human === 'w');
      const youWon = (state.result === '1-0' && human === 'w') || (state.result === '0-1' && human === 'b');
      let text;
      if (state.result === '1/2-1/2') text = '<strong>Draw</strong> by ' + state.reason + '.';
      else if (youWon) text = '<strong>Checkmate. You win.</strong> Well played.';
      else text = '<strong>Checkmate.</strong> Holt wins' + (holtWon ? '.' : '.');
      setStatus(text, 'is-over');
      updateEval(youWon ? (human === 'w' ? 1 : 0) : holtWon ? (human === 'w' ? 0 : 1) : 0.5, state.result);
      return;
    }
    if (thinking) return;
    if (state.turn === human) {
      setStatus('<strong>Your move.</strong>' + (state.check ? ' You are in check.' : ''));
    } else {
      setStatus('Holt to move.');
    }
  }

  function render() {
    if (!state) return;
    applyPosition(state.fen);
    markSquares();
    renderPlayers();
    renderMoves();
    fenEl.textContent = state.fen;
    describe();
    bBack.disabled = thinking || !ready || state.plies === 0 || (state.turn !== human && !state.over);
    board.classList.toggle('is-waiting', thinking || !ready || state.over || state.turn !== human);
  }

  /* ================================================================ Evaluation */

  /* A score in centipawns, seen from White, as the share of the bar that is White's: the curve lichess uses. */
  const share = (cp) => 0.5 + 0.5 * (2 / (1 + Math.exp(-0.00368208 * cp)) - 1);

  function updateEval(white, text) {
    lastEval = { white, text };
    evalWhite.style.height = (Math.max(0.03, Math.min(0.97, white)) * 100) + '%';
    const whiteText = text, blackText = text;
    if (flipped) { evalTop.textContent = whiteText; evalBottom.textContent = ''; }
    else { evalBottom.textContent = whiteText; evalTop.textContent = ''; }
    evalBar.classList.toggle('is-flipped', flipped);
    void blackText;
  }

  function showInfo(info) {
    const mover = state.turn === 'w' ? 1 : -1;
    let text;
    let white;
    if (info.mate !== undefined) {
      const forWhite = info.mate * mover;
      text = (forWhite > 0 ? '+' : '−') + 'M' + Math.abs(info.mate);
      white = forWhite > 0 ? 1 : 0;
    } else {
      const cp = info.cp * mover;
      text = (cp >= 0 ? '+' : '−') + (Math.abs(cp) / 100).toFixed(1);
      white = share(cp);
    }
    updateEval(white, text);
    const line = (info.pv || []).join(' ');
    setStatus('<strong>Holt is thinking.</strong> Depth ' + info.depth + ', ' + text + ', ' +
      Math.round(info.nps / 1000) + 'k nodes a second.' +
      (line ? '<span class="pl-line">' + line + '</span>' : ''));
  }

  /* ================================================================ The engine */

  let worker = null;

  function startWorker() {
    if (worker) worker.terminate();
    ready = false;
    thinking = false;
    worker = new Worker(WORKER, { type: 'module' });
    worker.onmessage = (e) => onEngine(e.data || {});
    worker.onerror = (e) => setStatus('<strong>Holt could not start.</strong> ' + (e.message || ''), 'is-error');
    worker.postMessage({ cmd: 'init', net: new URL(NET, location.href).href });
    setStatus('Fetching Holt’s network…');
  }

  function send(msg) { if (worker) worker.postMessage(msg); }

  function onEngine(m) {
    switch (m.type) {
      case 'progress': {
        const mb = (n) => (n / 1048576).toFixed(m.total > 10 * 1048576 ? 0 : 1);
        setStatus('Fetching Holt’s network… ' + mb(m.got) + (m.total ? ' of ' + mb(m.total) : '') + ' MB.');
        break;
      }
      case 'ready':
        ready = true;
        mount.dataset.shape = m.shape;
        if (pending) { const p = pending; pending = null; beginGame(p.human, p.fen); }
        else beginGame(human, FROM || START);
        break;
      case 'state':
        state = m.state;
        selected = -1;
        if (m.tag === 'back' || m.tag === 'first') {
          const seen = evals[state.plies] || { white: 0.5, text: '' };
          updateEval(seen.white, seen.text);
        }
        render();
        if (m.tag === 'moved' || m.tag === 'new') afterMove();
        break;
      case 'info':
        if (thinking) showInfo(m.info);
        break;
      case 'moved':
        thinking = false;
        state = m.state;
        selected = -1;
        evals[state.plies] = lastEval;
        render();
        break;
      case 'error':
        thinking = false;
        setStatus('<strong>Something went wrong.</strong> ' + m.message, 'is-error');
        if (m.fatal) ready = false;
        break;
      default:
        break;
    }
  }

  /* After a move by either side: Holt's turn starts its search. */
  function afterMove() {
    if (!state || state.over || state.turn === human) return;
    thinking = true;
    render();
    setStatus('<strong>Holt is thinking.</strong>');
    send({ cmd: 'go', millis, depth: 99 });
  }

  function beginGame(colour, fen) {
    human = colour;
    flipped = colour === 'b';
    startFen = fen || START;
    evals = [];
    labelSquares();
    pieces.forEach((p) => place(p.el, p.sq));
    updateEval(0.5, '');
    if (!ready || thinking) {
      pending = { human: colour, fen: fen || START };
      if (thinking) startWorker();
      return;
    }
    send({ cmd: 'new', fen: fen || START, tag: 'new' });
  }

  /* ================================================================ Moving */

  function squareFromEvent(e) {
    const r = board.getBoundingClientRect();
    const col = Math.floor(((e.clientX - r.left) / r.width) * 8);
    const row = Math.floor(((e.clientY - r.top) / r.height) * 8);
    if (col < 0 || col > 7 || row < 0 || row > 7) return -1;
    return squareAt(col, row);
  }

  const mayMove = () => ready && state && !state.over && !thinking && state.turn === human;

  function legalTo(from, to) {
    const prefix = sqName(from) + sqName(to);
    return state.legal.filter((u) => u.slice(0, 4) === prefix);
  }

  function tryMove(from, to) {
    const options = legalTo(from, to);
    if (!options.length) return false;
    if (options.length === 1) { playMove(options[0]); return true; }
    openPromotion(from, to, options);
    return true;
  }

  function playMove(uci) {
    selected = -1;
    promo.className = 'pl-promo';
    promo.innerHTML = '';
    markSquares();
    send({ cmd: 'play', uci, tag: 'moved' });
  }

  function openPromotion(from, to, options) {
    promo.innerHTML = '';
    promo.className = 'pl-promo is-open hb-piece--' + human;
    const c = cellOf(to);
    promo.style.left = (c.col * 12.5) + '%';
    promo.classList.toggle('is-bottom', c.row > 3);
    for (const letter of ['q', 'r', 'b', 'n']) {
      const uci = options.find((u) => u[4] === letter);
      if (!uci) continue;
      const b = h('button', null);
      b.type = 'button';
      b.setAttribute('aria-label', { q: 'Queen', r: 'Rook', b: 'Bishop', n: 'Knight' }[letter]);
      b.innerHTML = pieceSvg(letter);
      b.addEventListener('click', (e) => { e.stopPropagation(); playMove(uci); });
      promo.appendChild(b);
    }
    selected = from;
    markSquares();
  }

  /* Closing the chooser without a choice puts the pawn back where it came from. */
  function closePromotion() {
    promo.className = 'pl-promo';
    promo.innerHTML = '';
    pieces.forEach((p) => place(p.el, p.sq));
  }

  let drag = null; // { piece, from, moved, offsetX, offsetY }

  board.addEventListener('pointerdown', (e) => {
    if (e.button !== 0) return;
    if (promo.contains(e.target)) return; // the chooser's own buttons answer the click
    if (promo.classList.contains('is-open')) { closePromotion(); selected = -1; markSquares(); return; }
    if (!mayMove()) return;
    const sq = squareFromEvent(e);
    if (sq < 0) return;
    const piece = pieces.find((p) => p.sq === sq);
    if (selected >= 0 && selected !== sq && (!piece || piece.colour !== human)) {
      if (!tryMove(selected, sq)) { selected = -1; markSquares(); }
      return;
    }
    if (!piece || piece.colour !== human) { selected = -1; markSquares(); return; }
    selected = sq;
    markSquares();
    drag = { piece, from: sq, moved: false };
    piece.el.classList.add('is-dragging');
    board.setPointerCapture(e.pointerId);
    e.preventDefault();
  });

  board.addEventListener('pointermove', (e) => {
    if (!drag) return;
    const r = board.getBoundingClientRect();
    const size = r.width / 8;
    const x = e.clientX - r.left - size / 2;
    const y = e.clientY - r.top - size / 2;
    drag.moved = true;
    drag.piece.el.style.transform = 'translate(' + (x / size * 100) + '%, ' + (y / size * 100) + '%)';
  });

  function endDrag(e, cancelled) {
    if (!drag) return;
    const d = drag;
    drag = null;
    d.piece.el.classList.remove('is-dragging');
    const to = cancelled ? -1 : squareFromEvent(e);
    if (d.moved && to >= 0 && to !== d.from && legalTo(d.from, to).length) {
      place(d.piece.el, to);
      tryMove(d.from, to);
      return;
    }
    place(d.piece.el, d.from);
    if (d.moved && to !== d.from) { selected = -1; markSquares(); }
  }
  board.addEventListener('pointerup', (e) => endDrag(e, false));
  board.addEventListener('pointercancel', (e) => endDrag(e, true));

  /* ================================================================ Controls */

  bWhite.addEventListener('click', () => beginGame('w', START));
  bBlack.addEventListener('click', () => beginGame('b', START));
  bFlip.addEventListener('click', () => {
    flipped = !flipped;
    labelSquares();
    pieces.forEach((p) => place(p.el, p.sq));
    markSquares();
    renderPlayers();
    if (lastEval) updateEval(lastEval.white, lastEval.text);
  });
  bBack.addEventListener('click', () => {
    if (!ready || thinking || !state || !state.plies) return;
    // Both the engine's reply and the visitor's move go, so that it is the visitor's turn again; after a
    // game the visitor ended, the last move alone.
    const twice = state.turn === human && state.moves.length >= 2;
    send({ cmd: 'undo', tag: twice ? 'first' : 'back' });
    if (twice) send({ cmd: 'undo', tag: 'back' });
  });
  timeSel.addEventListener('change', () => { millis = parseInt(timeSel.value, 10) || 3000; });
  bPgn.addEventListener('click', async () => {
    const text = pgn();
    try {
      await navigator.clipboard.writeText(text);
      const old = bPgn.textContent;
      bPgn.textContent = 'Copied';
      setTimeout(() => { bPgn.textContent = old; }, 1400);
    } catch (e) {
      fenEl.textContent = text;
    }
  });

  function pgn() {
    if (!state) return '';
    const d = new Date();
    const date = d.getFullYear() + '.' + String(d.getMonth() + 1).padStart(2, '0') + '.' + String(d.getDate()).padStart(2, '0');
    const white = human === 'w' ? 'You' : 'Holt';
    const black = human === 'b' ? 'You' : 'Holt';
    const head = [
      '[Event "A game against Holt in the browser"]',
      '[Site "https://frodebjerkholt.github.io/Holt/play.html"]',
      '[Date "' + date + '"]',
      '[White "' + white + '"]',
      '[Black "' + black + '"]',
      '[Result "' + state.result + '"]',
      '[TimeControl "-"]',
    ];
    if (startFen !== START) head.push('[SetUp "1"]', '[FEN "' + startFen + '"]');
    const parts = [];
    const start = startFen.split(' ');
    const startBlack = start[1] === 'b';
    let number = parseInt(start[5] || '1', 10) || 1;
    state.moves.forEach((san, i) => {
      const white = startBlack ? i % 2 === 1 : i % 2 === 0;
      if (white) parts.push((number++) + '.');
      else if (i === 0) parts.push((number++) + '...');
      parts.push(san);
    });
    parts.push(state.result);
    return head.join('\n') + '\n\n' + parts.join(' ') + '\n';
  }

  /* ================================================================ Go */

  if (FROM && FROM.split(' ')[1] === 'b') human = 'b';
  flipped = human === 'b';
  labelSquares();
  applyPosition(START);
  renderPlayers();
  renderMoves();
  updateEval(0.5, '');
  if (!NET) {
    setStatus('<strong>No network is set for this page.</strong>', 'is-error');
    return;
  }
  if (typeof WebAssembly === 'undefined' || typeof Worker === 'undefined') {
    setStatus('<strong>This browser cannot run Holt.</strong> It needs WebAssembly with garbage collection, which Chrome, Firefox and Safari have had since 2024.', 'is-error');
    return;
  }
  startWorker();
})();
