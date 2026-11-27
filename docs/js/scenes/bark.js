/* Holt — the bark band.
   A close-up of birch bark: cream paper, soft fibre streaks, peel lines, a few dark "eyes" where branches were,
   and the black horizontal lenticels. Many of those marks are the moves of the first game in HoltData.games,
   set small and roughened so they read as bark first and as notation second.

   The bark is painted once into a wide tile that repeats seamlessly along x, and the band scrolls through it
   very slowly. The lighting (an ember side light at night, cool even daylight by day) is a fixed overlay on top
   of the moving bark, so the light stays put while the trunk turns. */
(() => {
  'use strict';
  window.HoltScenes = window.HoltScenes || {};

  /* ---------------- Pure helpers (no DOM), testable in jsc ---------------- */

  // A small seeded generator, so the bark is the same every visit and both themes paint the same marks.
  function rng(seed) {
    let a = seed >>> 0;
    return function () {
      a = (a + 0x6d2b79f5) >>> 0;
      let t = a;
      t = Math.imul(t ^ (t >>> 15), t | 1);
      t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
  }

  function hash2(ix, iy, seed) {
    let h = Math.imul(ix, 374761393) ^ Math.imul(iy, 668265263) ^ Math.imul(seed + 1, 1442695041);
    h = Math.imul(h ^ (h >>> 13), 1274126177);
    h ^= h >>> 16;
    return (h >>> 0) / 4294967296;
  }

  // Value noise that repeats every `period` lattice cells along x, so the tile's right edge meets its left edge.
  function noise(x, y, period, seed) {
    const x0 = Math.floor(x);
    const y0 = Math.floor(y);
    const fx = x - x0;
    const fy = y - y0;
    const ux = fx * fx * (3 - 2 * fx);
    const uy = fy * fy * (3 - 2 * fy);
    const xa = ((x0 % period) + period) % period;
    const xb = (xa + 1) % period;
    const a = hash2(xa, y0, seed);
    const b = hash2(xb, y0, seed);
    const c = hash2(xa, y0 + 1, seed);
    const d = hash2(xb, y0 + 1, seed);
    return a + (b - a) * ux + (c - a) * uy + (a - b - c + d) * ux * uy;
  }

  // Each octave doubles both the frequency and the period, which keeps every octave periodic over the same tile.
  function fbm(x, y, period, seed, octaves) {
    let sum = 0;
    let amp = 0.5;
    let norm = 0;
    let f = 1;
    for (let o = 0; o < octaves; o++) {
      sum += amp * noise(x * f, y * f, period * f, seed + o * 17);
      norm += amp;
      amp *= 0.5;
      f *= 2;
    }
    return sum / norm;
  }

  // The SAN moves of a PGN movetext: tags, {comments}, ;comments, (variations), NAGs, move numbers and the
  // result are removed, and what is left is the moves in order.
  function parseSan(movetext) {
    if (typeof movetext !== 'string') return [];
    let s = movetext
      .replace(/\[[^\]]*\]/g, ' ')
      .replace(/\{[^}]*\}/g, ' ')
      .replace(/;[^\n]*/g, ' ');
    let prev;
    do { prev = s; s = s.replace(/\([^()]*\)/g, ' '); } while (s !== prev);
    s = s.replace(/\$\d+/g, ' ').replace(/\d+\.(\.\.)?/g, ' ');
    return s.split(/\s+/).filter((t) => t && !/^(1-0|0-1|1\/2-1\/2|\*)$/.test(t));
  }

  const smooth = (t) => t * t * (3 - 2 * t);
  const smoothstep = (a, b, x) => { const t = Math.min(1, Math.max(0, (x - a) / (b - a))); return t * t * (3 - 2 * t); };
  const rgba = (c, a) => 'rgba(' + c[0] + ',' + c[1] + ',' + c[2] + ',' + a + ')';

  /* ---------------- Palettes ---------------- */

  // The tile palette: the paper itself. Night is a dimmer cream with warm-dark shadows, day a bright cream with
  // cool blue-grey shadows. The overlay stops below carry the light.
  const PAL = {
    night: {
      ground: '#e2d9c7',
      tone1: [178, 150, 146],  // pinkish grey
      tone2: [150, 139, 122],  // warm grey
      fibreLight: [255, 248, 234],
      fibreDark: [118, 100, 84],
      shadow: [52, 30, 16],
      light: [255, 238, 212],
      under: [206, 138, 98],   // the salmon inner bark where the paper has gone
      markAlpha: 0.9,
      overlayH: [[0, '#ffe2bb'], [0.28, '#e3cfb3'], [0.62, '#93877a'], [1, '#34323a']],
      overlayV: [[0, '#d2c8bd'], [0.3, '#ffffff'], [0.72, '#ffffff'], [1, '#bdb2a6']],
      glow: [230, 164, 92],
    },
    day: {
      ground: '#f8f4ea',
      tone1: [210, 192, 192],
      tone2: [182, 188, 198],  // cool grey
      fibreLight: [255, 255, 255],
      fibreDark: [128, 134, 146],
      shadow: [48, 60, 84],
      light: [255, 255, 255],
      under: [224, 166, 136],
      markAlpha: 0.95,
      overlayH: [[0, '#fffcf6'], [0.55, '#f8f7f4'], [1, '#dce2ea']],
      overlayV: [[0, '#ffffff'], [0.72, '#fbfbfc'], [1, '#e1e6ee']],
      glow: null,
    },
  };

  const INK = '#17150f';
  const SPEED = 7;         // css px per second the trunk turns
  const PARALLAX = 0.16;   // css px of sideways shift per css px of scroll
  const FADE = 1.2;        // theme crossfade, seconds

  const FALLBACK_MOVES = ['e4', 'e5', 'Nf3', 'Nc6', 'Bb5', 'a6', 'Ba4', 'Nf6', 'O-O', 'Be7', 'Re1', 'b5', 'Bb3', 'd6'];

  function makeCanvas(w, h) {
    const c = document.createElement('canvas');
    c.width = Math.max(1, Math.round(w));
    c.height = Math.max(1, Math.round(h));
    return c;
  }

  // A lenticel: a thin horizontal lens, thicker in the middle and pointed at both ends.
  function lens(g, x, y, w, th, bend) {
    g.beginPath();
    g.moveTo(x, y);
    g.quadraticCurveTo(x + w * 0.5, y - th + bend, x + w, y + bend * 0.3);
    g.quadraticCurveTo(x + w * 0.5, y + th * 1.1 + bend, x, y);
    g.fill();
  }

  window.HoltScenes.bark = {
    parseSan, // exposed for tests and for anyone who wants the same parse

    mount(el, opts) {
      opts = opts || {};
      const reduced = !!opts.reducedMotion;
      const data = opts.data || window.HoltData || {};
      const games = Array.isArray(data.games) ? data.games : [];
      let moves = games.length ? parseSan(games[0].pgn || '') : [];
      if (!moves.length) moves = FALLBACK_MOVES;

      const canvas = document.createElement('canvas');
      canvas.className = 'hs-bark-canvas';
      canvas.setAttribute('aria-hidden', 'true');
      el.appendChild(canvas);
      el.classList.add('hs-bark');
      const ctx = canvas.getContext('2d', { alpha: false });
      if (!ctx) {
        return { setTheme() {}, setVisible() {}, setProgress() {}, destroy() { canvas.remove(); } };
      }

      let cssW = 0, cssH = 0, dpr = 1;
      let tileW = 0, tileH = 0, tileDpr = 0, fontSize = 12, fontUsedReal = false, builtBeforeFonts = false;
      let marks = null;
      let tiles = { night: null, day: null };
      const overlays = { night: null, day: null };
      let glowLayer = null;

      let mix = opts.theme === 'day' ? 1 : 0; // 0 = night, 1 = day
      let mixTarget = mix;
      let visible = false;
      let destroyed = false;
      let raf = 0;
      let last = 0;
      let pan = 0;
      let par = 0, parTarget = 0;
      let rebuildTimer = 0, idleTimer = 0;

      const monoFamily = "'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace";
      const fontFor = (px) => '500 ' + px + 'px ' + monoFamily;
      const monoReady = (px) => {
        try { return !!(document.fonts && document.fonts.check(fontFor(px))); } catch (e) { return false; }
      };

      /* ---------- The marks: eyes, lenticels and moves, in ink on a transparent layer ---------- */

      function buildMarks() {
        const m = makeCanvas(tileW * tileDpr, tileH * tileDpr);
        const g = m.getContext('2d');
        if (!g) return null;
        g.setTransform(tileDpr, 0, 0, tileDpr, 0, 0);
        const R = rng(1709);
        const fs = fontSize;
        g.fillStyle = INK;
        g.strokeStyle = INK;
        g.lineCap = 'round';

        // Eyes: two or three per tile, spread out so the band never shows two side by side.
        const eyes = [];
        const nEyes = tileW > 2100 ? 3 : 2;
        for (let i = 0; i < nEyes; i++) {
          const ew = tileH * (0.46 + R() * 0.22);
          const eh = ew * (0.34 + R() * 0.1);
          const x = tileW * ((i + 0.25 + R() * 0.5) / nEyes);
          const y = tileH * (0.36 + R() * 0.28);
          eyes.push({ x, y, ew, eh });
          drawEye(g, x, y, ew, eh, R);
        }
        const hitsEye = (x, y, w) => {
          for (let i = 0; i < eyes.length; i++) {
            const e = eyes[i];
            const padX = e.ew * 1.05, padY = e.eh * 0.75 + fs;
            if (x + w > e.x - padX && x < e.x + padX && y > e.y - padY && y < e.y + padY) return true;
          }
          return false;
        };

        // Moves are set condensed: the glyphs are squeezed to 86% width and spaced apart a little.
        g.font = fontFor(fs);
        g.textBaseline = 'middle';
        const squeeze = 0.86;
        const glyph = g.measureText('M').width;
        const adv = glyph + fs * 0.16 / squeeze; // advance in squeezed local units
        const wordW = (word) => word.length * adv * squeeze;

        let mi = 0;
        let y = tileH * 0.09 + R() * fs * 0.6;
        while (y < tileH * 0.93) {
          // Some rows carry many moves, some are almost all plain lenticels.
          const moveProb = 0.22 + R() * 0.4;
          let x = R() * 50;
          for (;;) {
            x += 12 + R() * R() * 110;
            const isMove = R() < moveProb;
            const word = isMove ? moves[mi % moves.length] : null;
            const w = isMove ? wordW(word) : 5 + R() * R() * 60;
            if (x + w > tileW - 14) break;
            const yy = y + (R() - 0.5) * fs * 0.4;
            if (hitsEye(x, yy, w)) { x += w; continue; }
            if (isMove) {
              drawMove(g, word, x, yy, w, adv, squeeze, R);
              mi++;
            } else {
              drawDash(g, x, yy, w, R);
            }
            x += w;
          }
          y += fs * (1.75 + R() * 0.9);
        }

        // Pores: tiny dark flecks all over, the fine grain between the big marks.
        for (let i = 0, n = Math.round(tileW * tileH / 260); i < n; i++) {
          const px = R() * tileW, py = R() * tileH;
          if (hitsEye(px, py, 2)) continue;
          g.globalAlpha = 0.2 + R() * 0.4;
          lens(g, px, py, 1.2 + R() * 4, 0.5 + R() * 0.7, 0);
        }

        // Roughen everything: knock out specks and a few hairline scratches, so the type gets broken edges
        // like ink that sits on paper with a grain.
        g.globalCompositeOperation = 'destination-out';
        for (let i = 0, n = Math.round(tileW * tileH / 18); i < n; i++) {
          g.globalAlpha = 0.25 + R() * 0.7;
          const s = 0.5 + R() * 1.1;
          g.fillRect(R() * tileW, R() * tileH, s, s * (0.6 + R() * 0.6));
        }
        for (let i = 0, n = Math.round(tileW / 9); i < n; i++) {
          g.globalAlpha = 0.15 + R() * 0.3;
          g.fillRect(R() * tileW, R() * tileH, 20 + R() * 220, 0.45 + R() * 0.4);
        }
        g.globalCompositeOperation = 'source-over';
        g.globalAlpha = 1;
        return m;
      }

      function drawMove(g, word, x, y, w, adv, squeeze, R) {
        const fs = fontSize;
        // A faint lens of darker bark behind the word: the lenticel it is written into.
        g.globalAlpha = 0.07 + R() * 0.06;
        lens(g, x - fs * 0.5, y + fs * 0.05, w + fs, fs * 0.42, (R() - 0.5) * 1.5);
        g.save();
        g.translate(x, y);
        g.rotate((R() - 0.5) * 0.03);
        g.scale(squeeze, 1);
        for (let i = 0; i < word.length; i++) {
          g.globalAlpha = 0.68 + R() * 0.26;
          g.fillText(word[i], i * adv, (R() - 0.5) * 0.5);
        }
        g.restore();
        g.globalAlpha = 1;
      }

      function drawDash(g, x, y, w, R) {
        const k = fontSize / 13;
        const th = (1.1 + R() * R() * 2.6) * k;
        const bend = (R() - 0.5) * 1.2;
        g.globalAlpha = 0.7 + R() * 0.25;
        if (w > 18 && R() < 0.3) {
          // Some lenticels are broken in two where the bark has stretched.
          const cut = w * (0.35 + R() * 0.3);
          const gap = 1.5 + R() * 3;
          lens(g, x, y, cut, th, bend);
          lens(g, x + cut + gap, y + (R() - 0.5), w - cut - gap, th * (0.7 + R() * 0.4), bend);
        } else {
          lens(g, x, y, w, th, bend);
        }
        g.globalAlpha = 1;
      }

      // An eye: the dark diamond a branch leaves behind, its side points drawn out into thin whiskers and a
      // paler healed scar across the middle.
      function drawEye(g, x, y, ew, eh, R) {
        const l = x - ew / 2, r = x + ew / 2, t = y - eh / 2, b = y + eh / 2;
        const sy = y + eh * 0.04;
        g.globalAlpha = 0.9;
        g.beginPath();
        g.moveTo(l, sy);
        g.quadraticCurveTo(x - ew * 0.16, t + eh * 0.14, x + (R() - 0.5) * ew * 0.06, t);
        g.quadraticCurveTo(x + ew * 0.16, t + eh * 0.14, r, sy);
        g.quadraticCurveTo(x + ew * 0.2, b - eh * 0.12, x, b);
        g.quadraticCurveTo(x - ew * 0.2, b - eh * 0.12, l, sy);
        g.fill();

        // Ragged edge: short strokes leaving the outline, like bark torn rather than cut.
        g.lineWidth = 0.9;
        for (let i = 0; i < 90; i++) {
          const a = R() * Math.PI * 2;
          const ex = x + Math.cos(a) * ew * 0.36 * (0.75 + R() * 0.25);
          const ey = y + Math.sin(a) * eh * 0.46 * (0.75 + R() * 0.25);
          const len = 1 + R() * 4;
          g.globalAlpha = 0.35 + R() * 0.4;
          g.beginPath();
          g.moveTo(ex, ey);
          g.lineTo(ex + Math.cos(a) * len * 1.8, ey + Math.sin(a) * len * 0.5);
          g.stroke();
        }

        // Whiskers, drooping a little.
        for (let s = -1; s <= 1; s += 2) {
          const px = s < 0 ? l : r;
          const len = ew * (0.35 + R() * 0.35);
          const droop = eh * (0.12 + R() * 0.25);
          const th = eh * 0.07;
          g.globalAlpha = 0.85;
          g.beginPath();
          g.moveTo(px + s * 2, sy - th);
          g.quadraticCurveTo(px + s * len * 0.5, sy - th * 0.2 + droop * 0.3, px + s * len, sy + droop);
          g.quadraticCurveTo(px + s * len * 0.5, sy + th * 1.4 + droop * 0.4, px + s * 2, sy + th);
          g.fill();
        }

        // The healed scar and a few cracks, taken out of the ink so the paper shows through.
        g.globalCompositeOperation = 'destination-out';
        g.globalAlpha = 0.42;
        lens(g, x - ew * 0.17, y, ew * 0.34, eh * 0.11, 0);
        g.lineWidth = 0.7;
        for (let i = 0; i < 6; i++) {
          const cy = y + (R() - 0.5) * eh * 0.7;
          const half = ew * 0.3 * (1 - Math.abs(cy - y) / eh) * (0.4 + R() * 0.6);
          g.globalAlpha = 0.25 + R() * 0.35;
          g.beginPath();
          g.moveTo(x - half, cy);
          g.lineTo(x + half, cy + (R() - 0.5) * 1.5);
          g.stroke();
        }
        g.globalCompositeOperation = 'source-over';
        g.globalAlpha = 1;
      }

      /* ---------- The paper, per theme ---------- */

      function renderTile(theme) {
        if (!marks) marks = buildMarks();
        const P = PAL[theme];
        const c = makeCanvas(tileW * tileDpr, tileH * tileDpr);
        const g = c.getContext('2d', { alpha: false });
        if (!g) return null;
        g.setTransform(tileDpr, 0, 0, tileDpr, 0, 0);
        const R = rng(4242); // same seed for both themes, so a theme change relights the same bark
        g.fillStyle = P.ground;
        g.fillRect(0, 0, tileW, tileH);

        // Soft tonal patches from periodic noise, painted at low resolution and smoothed up. The extra column
        // repeats column 0, and the half-cell offset puts sample i exactly at x = i * cell, so the tile wraps.
        const PER = 22;
        const lw = Math.max(16, Math.round(tileW / 7));
        const cellX = tileW / lw;
        const cellY = cellX;
        const lh = Math.ceil(tileH / cellY) + 1;
        const low = makeCanvas(lw + 1, lh + 1);
        const lg = low.getContext('2d');
        if (lg) {
          const img = lg.createImageData(lw + 1, lh + 1);
          const d = img.data;
          const scale = PER / lw;
          for (let j = 0; j <= lh; j++) {
            for (let i = 0; i <= lw; i++) {
              const X = (i % lw) * scale;
              const Y = j * scale * 1.6; // a little taller than wide: tones follow the vertical fibres
              const n1 = fbm(X, Y, PER, 11, 4);
              const n2 = fbm(X * 2, Y * 2 + 40, PER * 2, 29, 3);
              const a1 = smoothstep(0.46, 0.78, n1) * 0.42;
              const a2 = smoothstep(0.5, 0.8, n2) * 0.3;
              const a = a1 + a2 * (1 - a1);
              const o = (j * (lw + 1) + i) * 4;
              if (a > 0.001) {
                const w2 = a2 * (1 - a1);
                d[o] = (P.tone1[0] * a1 + P.tone2[0] * w2) / a;
                d[o + 1] = (P.tone1[1] * a1 + P.tone2[1] * w2) / a;
                d[o + 2] = (P.tone1[2] * a1 + P.tone2[2] * w2) / a;
              }
              d[o + 3] = a * 255;
            }
          }
          lg.putImageData(img, 0, 0);
          g.imageSmoothingEnabled = true;
          g.imageSmoothingQuality = 'high';
          g.drawImage(low, -cellX / 2, -cellY / 2, (lw + 1) * cellX, (lh + 1) * cellY);
        }

        // Draw something that may cross the right edge twice, once shifted back by a tile, so the seam is clean.
        const wrap = (x, w, fn) => { fn(x); if (x + w > tileW) fn(x - tileW); };

        // Vertical fibre streaks, light and dark.
        for (let i = 0, n = Math.round(tileW / 2.2); i < n; i++) {
          const x = R() * tileW;
          const w = 0.5 + R() * R() * 3.5;
          const light = R() < 0.55;
          const col = light ? P.fibreLight : P.fibreDark;
          const a = light ? 0.05 + R() * 0.12 : 0.025 + R() * 0.06;
          const full = R() < 0.4;
          const y0 = full ? 0 : R() * tileH * 0.7;
          const h = full ? tileH : tileH * (0.15 + R() * 0.6);
          if (full) {
            g.fillStyle = rgba(col, a);
          } else {
            const gr = g.createLinearGradient(0, y0, 0, y0 + h);
            gr.addColorStop(0, rgba(col, 0));
            gr.addColorStop(0.3, rgba(col, a));
            gr.addColorStop(0.7, rgba(col, a));
            gr.addColorStop(1, rgba(col, 0));
            g.fillStyle = gr;
          }
          wrap(x, w, (xx) => g.fillRect(xx, y0, w, h));
        }

        // Fine horizontal hairlines: the layers of paper the bark is made of.
        for (let i = 0, n = Math.round(tileW / 8); i < n; i++) {
          const x = R() * tileW, y = R() * tileH, len = 20 + R() * 260;
          const light = R() < 0.6;
          g.fillStyle = light ? rgba(P.fibreLight, 0.18 + R() * 0.25) : rgba(P.fibreDark, 0.04 + R() * 0.06);
          wrap(x, len, (xx) => g.fillRect(xx, y, len, 0.5 + R() * 0.4));
        }

        // Peel lines: where the paper has split and curled, a lit lip above and a small shadow under it.
        for (let i = 0, n = Math.max(6, Math.round(tileW / 110)); i < n; i++) {
          const x0 = R() * tileW;
          const len = 50 + R() * 360;
          const y = tileH * (0.04 + R() * 0.92);
          const amp = 0.3 + R() * 0.9, ph = R() * 6.283, fr = 0.015 + R() * 0.03;
          const hasPatch = R() < 0.3;
          const ps = R() * 0.3, pe = ps + 0.3 + R() * 0.4, depth = 2 + R() * 6;
          wrap(x0, len, (xx) => peel(g, xx, y, len, amp, ph, fr, hasPatch, ps, pe, depth, P));
        }

        // The marks, in ink.
        if (marks) {
          g.setTransform(1, 0, 0, 1, 0, 0);
          g.globalAlpha = P.markAlpha;
          g.drawImage(marks, 0, 0);
          g.globalAlpha = 1;
        }
        return c;
      }

      function peel(g, x0, y, len, amp, ph, fr, hasPatch, ps, pe, depth, P) {
        const step = 5;
        const yAt = (x) => y + Math.sin(ph + x * fr) * amp;
        const trace = (dy, from, to) => {
          g.beginPath();
          for (let x = from; x <= to; x += step) {
            const yy = yAt(x) + dy;
            if (x === from) g.moveTo(x0 + x, yy); else g.lineTo(x0 + x, yy);
          }
        };
        // Fade the ends, so a peel line starts and stops in the paper instead of being cut off.
        const fadeStroke = (col, a) => {
          const gr = g.createLinearGradient(x0, 0, x0 + len, 0);
          gr.addColorStop(0, rgba(col, 0));
          gr.addColorStop(0.15, rgba(col, a));
          gr.addColorStop(0.85, rgba(col, a));
          gr.addColorStop(1, rgba(col, 0));
          return gr;
        };
        if (hasPatch) {
          // The inner bark showing where a strip of paper has come away.
          const s = len * ps, e = Math.min(len, len * pe);
          g.beginPath();
          for (let x = s; x <= e; x += step) g.lineTo(x0 + x, yAt(x));
          for (let x = e; x >= s; x -= step) {
            const u = (x - s) / Math.max(1, e - s);
            g.lineTo(x0 + x, yAt(x) + depth * Math.sin(Math.PI * u));
          }
          g.closePath();
          g.fillStyle = rgba(P.under, 0.28);
          g.fill();
        }
        g.lineCap = 'round';
        g.lineWidth = 3.2;
        g.strokeStyle = fadeStroke(P.shadow, 0.09);
        trace(1.9, 0, len);
        g.stroke();
        g.lineWidth = 0.8;
        g.strokeStyle = fadeStroke(P.shadow, 0.34);
        trace(0.5, 0, len);
        g.stroke();
        g.lineWidth = 1;
        g.strokeStyle = fadeStroke(P.light, 0.6);
        trace(-0.7, 0, len);
        g.stroke();
      }

      /* ---------- The light, fixed to the band ---------- */

      function renderOverlay(theme) {
        const P = PAL[theme];
        const c = makeCanvas(cssW * dpr, cssH * dpr);
        const g = c.getContext('2d');
        if (!g) return null;
        g.setTransform(dpr, 0, 0, dpr, 0, 0);
        g.fillStyle = '#ffffff';
        g.fillRect(0, 0, cssW, cssH);
        g.globalCompositeOperation = 'multiply';
        const gh = g.createLinearGradient(0, 0, cssW, 0);
        P.overlayH.forEach((s) => gh.addColorStop(s[0], s[1]));
        g.fillStyle = gh;
        g.fillRect(0, 0, cssW, cssH);
        const gv = g.createLinearGradient(0, 0, 0, cssH);
        P.overlayV.forEach((s) => gv.addColorStop(s[0], s[1]));
        g.fillStyle = gv;
        g.fillRect(0, 0, cssW, cssH);
        return c;
      }

      // Night only: the ember glow from the left, added with 'screen' so it warms without greying.
      function renderGlow() {
        const c = makeCanvas(cssW * dpr, cssH * dpr);
        const g = c.getContext('2d');
        if (!g) return null;
        g.setTransform(dpr, 0, 0, dpr, 0, 0);
        const rad = Math.max(cssH * 1.7, cssW * 0.38);
        const gr = g.createRadialGradient(-cssH * 0.2, cssH * 0.45, 0, -cssH * 0.2, cssH * 0.45, rad);
        const col = PAL.night.glow;
        gr.addColorStop(0, rgba(col, 0.3));
        gr.addColorStop(0.45, rgba(col, 0.1));
        gr.addColorStop(1, rgba(col, 0));
        g.fillStyle = gr;
        g.fillRect(0, 0, cssW, cssH);
        return c;
      }

      /* ---------- Building and sizing ---------- */

      function rebuild() {
        rebuildTimer = 0;
        if (!cssW || !cssH) return;
        tileH = cssH;
        tileW = Math.max(1600, Math.ceil(cssW + Math.max(520, cssW * 0.45)));
        tileDpr = dpr;
        fontSize = Math.round(Math.min(14, Math.max(11, cssH * 0.052)));
        fontUsedReal = monoReady(fontSize);
        builtBeforeFonts = !!(document.fonts && document.fonts.status !== 'loaded');
        marks = null;
        tiles = { night: null, day: null };
        const cur = mixTarget > 0.5 ? 'day' : 'night';
        tiles[cur] = renderTile(cur);
        scheduleOther();
        if (!fontUsedReal) waitForFont();
      }

      // Paint the other theme's tile when the page is idle, so the first theme change does not stall.
      function scheduleOther() {
        clearTimeout(idleTimer);
        idleTimer = setTimeout(() => {
          idleTimer = 0;
          if (destroyed || !tileW) return;
          if (!tiles.night) tiles.night = renderTile('night');
          if (!tiles.day) tiles.day = renderTile('day');
          marks = null; // both tiles hold the marks now; the layer is rebuilt if it is needed again
        }, 700);
      }

      function waitForFont() {
        if (!document.fonts || !document.fonts.load) return;
        const px = fontSize;
        document.fonts.load(fontFor(px)).then(() => {
          if (destroyed || fontUsedReal || px !== fontSize || !monoReady(px)) return;
          rebuild();
          draw();
        }).catch(() => {});
      }

      function ensureTile(theme) {
        if (!tiles[theme] && tileW) tiles[theme] = renderTile(theme);
        return tiles[theme];
      }

      function resize() {
        const w = el.clientWidth, h = el.clientHeight; // layout size, unaffected by the reveal transform
        if (w < 2 || h < 2) return;
        dpr = Math.min(2, window.devicePixelRatio || 1);
        const changed = w !== cssW || h !== cssH;
        cssW = w;
        cssH = h;
        canvas.width = Math.round(w * dpr);
        canvas.height = Math.round(h * dpr);
        overlays.night = renderOverlay('night');
        overlays.day = renderOverlay('day');
        glowLayer = renderGlow();
        const fresh = !tiles.night && !tiles.day;
        const stale = Math.abs(h - tileH) > 1 || w * 1.15 > tileW || dpr !== tileDpr;
        if (fresh || w * 1.02 > tileW) {
          rebuild();                  // nothing usable yet: build now
        } else if (stale && changed) {
          // Keep drawing the old tile (stretched to fit) while the size settles, then repaint once.
          clearTimeout(rebuildTimer);
          rebuildTimer = setTimeout(() => { rebuild(); draw(); }, 160);
        }
        updateParallax();
        par = parTarget;
        draw();
      }

      /* ---------- Drawing ---------- */

      function strip(tile, off) {
        const scale = tile.width / tileW;      // tile device px per css px
        const sx = off * scale;
        const sw = cssW * scale;
        const sh = tile.height;
        const dk = canvas.width / sw;          // canvas px per tile px
        const first = Math.min(sw, tile.width - sx);
        if (first > 0.01) ctx.drawImage(tile, sx, 0, first, sh, 0, 0, first * dk, canvas.height);
        if (first < sw - 0.01) {
          const rest = sw - Math.max(0, first);
          ctx.drawImage(tile, 0, 0, rest, sh, Math.max(0, first) * dk, 0, rest * dk, canvas.height);
        }
      }

      function layer(theme, a, off) {
        const tile = ensureTile(theme);
        if (!tile) return;
        ctx.globalCompositeOperation = 'source-over';
        ctx.globalAlpha = a;
        strip(tile, off);
        const ov = overlays[theme];
        if (ov) {
          ctx.globalCompositeOperation = 'multiply';
          ctx.drawImage(ov, 0, 0);
        }
        if (theme === 'night' && glowLayer) {
          ctx.globalCompositeOperation = 'screen';
          ctx.drawImage(glowLayer, 0, 0);
        }
        ctx.globalCompositeOperation = 'source-over';
        ctx.globalAlpha = 1;
      }

      function draw() {
        if (!cssW || !tileW) return;
        ctx.setTransform(1, 0, 0, 1, 0, 0);
        const off = (((pan + par) % tileW) + tileW) % tileW;
        const e = smooth(mix);
        if (e < 1) layer('night', 1, off);
        if (e > 0) layer('day', e, off);
      }

      /* ---------- Motion ---------- */

      function updateParallax() {
        if (reduced) { parTarget = 0; return; }
        const r = el.getBoundingClientRect();
        const offset = r.top + r.height / 2 - (window.innerHeight || 0) / 2;
        parTarget = offset * PARALLAX;
      }

      const onScroll = () => { if (visible) updateParallax(); };

      function frame(now) {
        raf = 0;
        if (!visible || document.hidden || destroyed) { last = 0; return; }
        const dt = last ? Math.min(0.05, (now - last) / 1000) : 0;
        last = now;
        if (!reduced) {
          pan = (pan + SPEED * dt) % 1e6;
          par += (parTarget - par) * Math.min(1, dt * 3.5);
        }
        if (mix !== mixTarget) {
          const d = dt / FADE;
          mix = mix < mixTarget ? Math.min(mixTarget, mix + d) : Math.max(mixTarget, mix - d);
        }
        draw();
        if (!reduced || mix !== mixTarget) raf = requestAnimationFrame(frame);
      }

      function kick() {
        if (raf || !visible || document.hidden || destroyed || !cssW) return;
        if (reduced && mix === mixTarget) { draw(); return; }
        last = 0;
        raf = requestAnimationFrame(frame);
      }

      const onVis = () => { if (!document.hidden) kick(); };

      // A stable starting point in the tile, so the first frame shows a pleasant stretch rather than the seam.
      pan = 380;

      const ro = 'ResizeObserver' in window ? new ResizeObserver(() => resize()) : null;
      if (ro) ro.observe(el); else window.addEventListener('resize', resize);
      if (!reduced) window.addEventListener('scroll', onScroll, { passive: true });
      document.addEventListener('visibilitychange', onVis);
      resize();

      // If the tile was painted while the page's fonts were still arriving, paint it once more when they are in,
      // so the moves are set in JetBrains Mono and not in a fallback.
      if (document.fonts && document.fonts.ready) {
        document.fonts.ready.then(() => {
          if (destroyed || !tileW || !builtBeforeFonts) return;
          rebuild();
          draw();
        }).catch(() => {});
      }

      return {
        setTheme(theme) {
          mixTarget = theme === 'day' ? 1 : 0;
          ensureTile(theme === 'day' ? 'day' : 'night');
          if (!visible || document.hidden) { mix = mixTarget; draw(); return; }
          kick();
        },
        setVisible(v) {
          visible = !!v;
          if (visible) {
            updateParallax();
            par = parTarget;
            kick();
          } else if (raf) {
            cancelAnimationFrame(raf);
            raf = 0;
            last = 0;
            mix = mixTarget;
          }
        },
        setProgress() {},
        destroy() {
          destroyed = true;
          if (raf) cancelAnimationFrame(raf);
          clearTimeout(rebuildTimer);
          clearTimeout(idleTimer);
          if (ro) ro.disconnect(); else window.removeEventListener('resize', resize);
          window.removeEventListener('scroll', onScroll);
          document.removeEventListener('visibilitychange', onVis);
          canvas.remove();
          el.classList.remove('hs-bark');
          marks = null;
          tiles = { night: null, day: null };
        },
      };
    },
  };
})();
