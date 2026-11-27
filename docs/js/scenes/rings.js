/* Holt — the rings.
   A sawn birch stump seen from above, with exactly 49 growth rings: one for every generation of self-play the
   network was trained on. The rings widen geometrically from the pith outward, as the generations grew from a
   few million positions to a billion. When the scene first comes into view the rings grow out one after another,
   with a small counter in the corner; afterwards the ring under the pointer lights softly and names its
   generation.

   The wood is painted once, twice over: "blank" (the cut face before any ring is drawn) and "full" (with all RINGS
   rings). Growth is the full layer clipped to the growing front. Light and shadow are per-theme layers on top. */
(() => {
  'use strict';
  window.HoltScenes = window.HoltScenes || {};

  const RINGS = 49;
  const SAMPLES = 256;        // points per ring outline
  const GROWTH = 1.04;        // each ring is 4% wider than the one before it
  const RING_MS = 70;         // growth time per ring
  const FADE = 1.2;           // theme crossfade, seconds
  const TAU = Math.PI * 2;

  /* ---------------- Pure helpers (no DOM), testable in jsc ---------------- */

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

  // Value noise, periodic in x (used for the angle) so the grain closes on itself around the stump.
  function noise(x, y, period, seed) {
    const x0 = Math.floor(x), y0 = Math.floor(y);
    const fx = x - x0, fy = y - y0;
    const ux = fx * fx * (3 - 2 * fx), uy = fy * fy * (3 - 2 * fy);
    const xa = ((x0 % period) + period) % period, xb = (xa + 1) % period;
    const a = hash2(xa, y0, seed), b = hash2(xb, y0, seed);
    const c = hash2(xa, y0 + 1, seed), d = hash2(xb, y0 + 1, seed);
    return a + (b - a) * ux + (c - a) * uy + (a - b - c + d) * ux * uy;
  }

  function fbm(x, y, period, seed, octaves) {
    let sum = 0, amp = 0.5, norm = 0, f = 1;
    for (let o = 0; o < octaves; o++) {
      sum += amp * noise(x * f, y * f, period * f, seed + o * 31);
      norm += amp;
      amp *= 0.5;
      f *= 2;
    }
    return sum / norm;
  }

  /* The stump's geometry for a box of W x H css px. Boundary k (0..RINGS) is the outer edge of ring k; boundary 0
     is the pith. Each boundary is a closed curve around its own centre: the centres drift from the off-centre
     pith towards the middle of the stump, as a tree that leaned once grows rounder with age.

     The outlines are kept nested in two ways. The shared low-frequency shape A(θ) changes very slowly from ring
     to ring, so neighbours bend together. The wobble that belongs to one ring alone is measured in that ring's
     own width (at most a fifth of it), so it can never reach the next boundary. */
  function buildRings(W, H, seed) {
    const R = rng(seed);
    const S = Math.min(W, H);
    const cx = W / 2, cy = H / 2 - S * 0.025;
    const Rb = S * 0.425;            // mean outer radius of the bark
    const barkW = S * 0.034;
    const Rw = Rb - barkW;           // mean radius of the wood, the outside of the last ring
    const w0 = Rw * (GROWTH - 1) / (Math.pow(GROWTH, RINGS) - 1);
    const pithX = cx - Rw * 0.075, pithY = cy + Rw * 0.05;

    const shared = [];
    for (let h = 2; h <= 5; h++) {
      shared.push({ h, a: [0, 0, 0.02, 0.012, 0.007, 0.004][h] * (0.7 + R() * 0.6), p: R() * TAU, drift: (R() - 0.5) * 1.2 });
    }
    const fine = [];
    for (let h = 7; h <= 11; h++) fine.push({ h, a: 0.0014 * (0.5 + R()), p: R() * TAU });

    const radius = [], ccx = [], ccy = [], xs = [], ys = [], width = [];
    let Rk = 0;
    for (let k = 0; k <= RINGS; k++) {
      if (k > 0) Rk += w0 * Math.pow(GROWTH, k - 1);
      const t = Rk / Rw;
      const kx = pithX + (cx - pithX) * t, ky = pithY + (cy - pithY) * t;
      ccx.push(kx);
      ccy.push(ky);
      width.push(k > 0 ? w0 * Math.pow(GROWTH, k - 1) : 0);
      const own = [];
      for (let j = 0; j < 3; j++) own.push({ h: 3 + Math.floor(R() * 6), a: R(), p: R() * TAU });
      const ownNorm = own.reduce((s, o) => s + o.a, 0) || 1;
      const wob = k > 0 ? 0.2 * width[k] : 0;
      const rad = new Float32Array(SAMPLES), px = new Float32Array(SAMPLES), py = new Float32Array(SAMPLES);
      for (let i = 0; i < SAMPLES; i++) {
        const th = (i / SAMPLES) * TAU;
        let A = 0;
        for (let j = 0; j < shared.length; j++) {
          const s = shared[j];
          A += s.a * Math.sin(s.h * th + s.p + s.drift * (k / RINGS));
        }
        let C = 0;
        for (let j = 0; j < fine.length; j++) C += fine[j].a * Math.sin(fine[j].h * th + fine[j].p);
        let n = 0;
        for (let j = 0; j < own.length; j++) n += own[j].a * Math.sin(own[j].h * th + own[j].p);
        const r = Rk * (1 + A + C) + wob * (n / ownNorm);
        rad[i] = r;
        px[i] = kx + Math.cos(th) * r;
        py[i] = ky + Math.sin(th) * r;
      }
      radius.push(rad);
      xs.push(px);
      ys.push(py);
    }

    // The bark: the outline of the last ring pushed out by a thickness that varies a little, with a few notches.
    const notches = [];
    for (let j = 0; j < 5; j++) notches.push({ at: R() * TAU, w: 0.04 + R() * 0.08, d: 0.25 + R() * 0.35 });
    const bp = [R() * TAU, R() * TAU];
    const barkR = new Float32Array(SAMPLES), bx = new Float32Array(SAMPLES), by = new Float32Array(SAMPLES);
    for (let i = 0; i < SAMPLES; i++) {
      const th = (i / SAMPLES) * TAU;
      let t = 1 + 0.18 * Math.sin(3 * th + bp[0]) + 0.1 * Math.sin(7 * th + bp[1]) + 0.12 * (hash2(i, 3, seed) - 0.5);
      for (let j = 0; j < notches.length; j++) {
        let d = Math.abs(th - notches[j].at);
        d = Math.min(d, TAU - d);
        if (d < notches[j].w) t -= notches[j].d * (1 - d / notches[j].w);
      }
      const r = radius[RINGS][i] + barkW * Math.max(0.45, t);
      barkR[i] = r;
      bx[i] = ccx[RINGS] + Math.cos(th) * r;
      by[i] = ccy[RINGS] + Math.sin(th) * r;
    }

    return { W, H, S, cx, cy, Rb, Rw, barkW, w0, pithX, pithY, radius, ccx, ccy, xs, ys, width, barkR, bx, by };
  }

  // The radius of boundary k in the direction of (x, y), seen from that boundary's own centre.
  function radiusToward(geo, k, x, y, rad) {
    const dx = x - geo.ccx[k], dy = y - geo.ccy[k];
    let th = Math.atan2(dy, dx);
    if (th < 0) th += TAU;
    const f = (th / TAU) * SAMPLES;
    const i0 = Math.floor(f) % SAMPLES, i1 = (i0 + 1) % SAMPLES, u = f - Math.floor(f);
    const arr = rad || geo.radius[k];
    return { d: Math.sqrt(dx * dx + dy * dy), r: arr[i0] * (1 - u) + arr[i1] * u };
  }

  // Which ring holds the point: 1..RINGS, 0 for none (outside the wood or beyond `maxRing`), RINGS + 1 for the bark.
  function ringAt(geo, x, y, maxRing) {
    const top = Math.min(RINGS, maxRing == null ? RINGS : maxRing);
    for (let k = 1; k <= top; k++) {
      const q = radiusToward(geo, k, x, y);
      if (q.d < q.r) return k;
    }
    if (top === RINGS) {
      const q = radiusToward(geo, RINGS, x, y, geo.barkR);
      if (q.d < q.r) return RINGS + 1;
    }
    return 0;
  }

  // The smallest gap, in css px, between each boundary and the one outside it. Positive means properly nested.
  function nestingMargin(geo) {
    let min = Infinity;
    for (let k = 1; k < RINGS; k++) {
      for (let i = 0; i < SAMPLES; i++) {
        const q = radiusToward(geo, k, geo.xs[k + 1][i], geo.ys[k + 1][i]);
        min = Math.min(min, q.d - q.r);
      }
    }
    return min;
  }

  /* ---------------- Drawing helpers ---------------- */

  // A smooth closed curve through the samples: quadratic segments between midpoints.
  function traceClosed(g, X, Y) {
    const n = X.length;
    let mx = (X[n - 1] + X[0]) * 0.5, my = (Y[n - 1] + Y[0]) * 0.5;
    g.moveTo(mx, my);
    for (let i = 0; i < n; i++) {
      const j = i + 1 < n ? i + 1 : 0;
      mx = (X[i] + X[j]) * 0.5;
      my = (Y[i] + Y[j]) * 0.5;
      g.quadraticCurveTo(X[i], Y[i], mx, my);
    }
    g.closePath();
  }

  function makeCanvas(w, h) {
    const c = document.createElement('canvas');
    c.width = Math.max(1, Math.round(w));
    c.height = Math.max(1, Math.round(h));
    return c;
  }

  const smooth = (t) => t * t * (3 - 2 * t);
  const easeInOut = (t) => (t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2);

  /* ---------------- Theme looks ---------------- */

  const LOOK = {
    night: {
      shadow: 'rgba(0, 0, 0, 0.62)', contact: 'rgba(0, 0, 0, 0.5)',
      // A multiply map: warm and nearly white on the lit side, falling to low-key brown on the far side.
      light: [[0, '#fff3e0'], [0.32, '#f2d2a2'], [0.6, '#977a5c'], [1, '#2a241f']],
      lightAt: [-1.05, -0.4], lightR: 2.35,
      glow: 'rgba(230, 164, 92, 0.2)',
      front: '#f2c58b', frontMode: 'lighter', frontA: 1,
      hover: '#f2c58b', hoverMode: 'screen', hoverA: 0.3,
    },
    day: {
      shadow: 'rgba(90, 60, 30, 0.22)', contact: 'rgba(90, 60, 30, 0.18)',
      light: [[0, '#ffffff'], [0.7, '#fcf8f1'], [1, '#ebe2d4']],
      lightAt: [-0.5, -0.6], lightR: 2.1,
      glow: null,
      front: '#c9792e', frontMode: 'source-over', frontA: 0.75,
      hover: '#c9792e', hoverMode: 'source-over', hoverA: 0.16,
    },
  };

  window.HoltScenes.rings = {
    // Exposed for tests.
    _geometry: { buildRings, ringAt, nestingMargin, RINGS },

    mount(el, opts) {
      opts = opts || {};
      const reduced = !!opts.reducedMotion;
      const finePointer = !!(window.matchMedia && matchMedia('(pointer: fine)').matches);

      const canvas = document.createElement('canvas');
      canvas.className = 'hs-rings-canvas';
      canvas.setAttribute('aria-hidden', 'true');
      el.appendChild(canvas);
      el.classList.add('hs-rings');

      const counter = document.createElement('div');
      counter.className = 'hs-rings-counter';
      counter.setAttribute('aria-hidden', 'true');
      const live = document.createElement('span');
      live.className = 'hs-rings-counter__live';
      const fin = document.createElement('span');
      fin.className = 'hs-rings-counter__final';
      fin.textContent = '49 generations · 8.1 billion positions';
      counter.appendChild(live);
      counter.appendChild(fin);
      el.appendChild(counter);

      const label = document.createElement('div');
      label.className = 'hs-rings-label';
      label.setAttribute('aria-hidden', 'true');
      el.appendChild(label);

      const ctx = canvas.getContext('2d');
      if (!ctx) {
        return { setTheme() {}, setVisible() {}, setProgress() {}, destroy() { canvas.remove(); counter.remove(); label.remove(); } };
      }

      let W = 0, H = 0, dpr = 1;
      let geo = null;
      let wood = { blank: null, full: null };
      const looks = { night: null, day: null }; // { shadow, light, glow } canvases

      let mix = opts.theme === 'day' ? 1 : 0;
      let mixTarget = mix;
      let visible = false, destroyed = false;
      let raf = 0, last = 0;

      // Growth state. front runs from 0 (only the pith) to RINGS (every ring drawn).
      let started = false, growing = false, grown = false;
      let growT = -250; // a short pause after first coming into view, before the first ring
      let front = 0, frontGlow = 0, shownGen = -1;

      // Hover state: the ring under the pointer fades in, the one it left fades out.
      let hoverCur = 0, hoverCurA = 0, hoverOn = 0, hoverPrev = 0, hoverPrevA = 0;
      let px = 0, py = 0, lx = 0, ly = 0, labelA = 0, labelShown = -1, labelPlaced = false;

      // Scratch buffers for the growing front, so the frame loop never allocates.
      const fx = new Float32Array(SAMPLES), fy = new Float32Array(SAMPLES);

      if (reduced) {
        started = true; grown = true; front = RINGS;
        counter.classList.add('is-on', 'is-done');
      }

      /* ---------- Painting the wood (theme independent) ---------- */

      function renderWood(withRings) {
        const c = makeCanvas(W * dpr, H * dpr);
        const g = c.getContext('2d');
        if (!g) return null;
        g.setTransform(dpr, 0, 0, dpr, 0, 0);
        const R = rng(808);
        const k48 = RINGS;

        // Outer bark: cream paper, a little greyer towards its outside edge.
        g.beginPath();
        traceClosed(g, geo.bx, geo.by);
        const bg = g.createRadialGradient(geo.ccx[k48], geo.ccy[k48], geo.Rw, geo.ccx[k48], geo.ccy[k48], geo.Rb * 1.04);
        bg.addColorStop(0, '#f1eadc');
        bg.addColorStop(1, '#d8cfbe');
        g.fillStyle = bg;
        g.fill();
        g.lineWidth = 1.1;
        g.strokeStyle = 'rgba(70, 58, 44, 0.4)';
        g.stroke();

        // Paper layers in the bark: thin lines that follow its outline between cambium and edge.
        const tx = new Float32Array(SAMPLES), ty = new Float32Array(SAMPLES);
        const between = (u) => {
          for (let i = 0; i < SAMPLES; i++) {
            const r = geo.radius[k48][i] + (geo.barkR[i] - geo.radius[k48][i]) * u;
            const th = (i / SAMPLES) * TAU;
            tx[i] = geo.ccx[k48] + Math.cos(th) * r;
            ty[i] = geo.ccy[k48] + Math.sin(th) * r;
          }
        };
        for (let j = 0; j < 4; j++) {
          between(0.35 + j * 0.15 + R() * 0.05);
          g.beginPath();
          traceClosed(g, tx, ty);
          g.lineWidth = 0.6;
          g.strokeStyle = j % 2 ? 'rgba(255, 252, 244, 0.55)' : 'rgba(120, 100, 80, 0.14)';
          g.stroke();
        }

        // Lenticels on the bark: short black dashes running around the trunk, so tangential from above.
        g.fillStyle = '#1b1812';
        for (let i = 0; i < 46; i++) {
          const ii = Math.floor(R() * SAMPLES);
          const th = (ii / SAMPLES) * TAU;
          const r0 = geo.radius[k48][ii], r1 = geo.barkR[ii];
          const r = r0 + (r1 - r0) * (0.45 + R() * 0.4);
          const len = (3 + R() * R() * 14) * (geo.S / 560);
          const thick = 0.6 + R() * 1.2;
          g.save();
          g.translate(geo.ccx[k48] + Math.cos(th) * r, geo.ccy[k48] + Math.sin(th) * r);
          g.rotate(th + Math.PI / 2);
          g.globalAlpha = 0.55 + R() * 0.4;
          g.beginPath();
          g.moveTo(-len / 2, 0);
          g.quadraticCurveTo(0, -thick, len / 2, 0);
          g.quadraticCurveTo(0, thick * 1.1, -len / 2, 0);
          g.fill();
          g.restore();
        }
        g.globalAlpha = 1;

        // Inner bark: a thin brown band just inside the paper.
        between(0.26);
        g.beginPath();
        traceClosed(g, tx, ty);
        g.fillStyle = '#b08865';
        g.fill();

        // The wood.
        g.save();
        g.beginPath();
        traceClosed(g, geo.xs[k48], geo.ys[k48]);
        const wg = g.createRadialGradient(geo.pithX, geo.pithY, 0, geo.pithX, geo.pithY, geo.Rw * 1.05);
        wg.addColorStop(0, '#f3e9d6');
        wg.addColorStop(0.55, '#eee1c8');
        wg.addColorStop(0.85, '#e5d4b6');
        wg.addColorStop(1, '#d9c7a6');
        g.fillStyle = wg;
        g.fill();
        g.clip();

        // Grain: periodic noise in (angle, radius), stretched along the radius so it reads as rays in the wood.
        const step = 3;
        const nw = Math.ceil(W / step), nh = Math.ceil(H / step);
        const low = makeCanvas(nw, nh);
        const lg = low.getContext('2d');
        if (lg) {
          const img = lg.createImageData(nw, nh);
          const d = img.data;
          for (let j = 0; j < nh; j++) {
            for (let i = 0; i < nw; i++) {
              const x = i * step - geo.pithX, y = j * step - geo.pithY;
              let th = Math.atan2(y, x);
              if (th < 0) th += TAU;
              const rr = Math.sqrt(x * x + y * y);
              const n1 = fbm((th / TAU) * 72, rr / 46, 72, 5, 3);
              const n2 = fbm((th / TAU) * 200, rr / 14, 200, 9, 2);
              const v = (n1 - 0.5) * 0.9 + (n2 - 0.5) * 0.6;
              const o = (j * nw + i) * 4;
              if (v > 0) { d[o] = 150; d[o + 1] = 116; d[o + 2] = 80; d[o + 3] = Math.min(255, v * 70); }
              else { d[o] = 255; d[o + 1] = 250; d[o + 2] = 238; d[o + 3] = Math.min(255, -v * 60); }
            }
          }
          lg.putImageData(img, 0, 0);
          g.imageSmoothingEnabled = true;
          g.imageSmoothingQuality = 'high';
          g.drawImage(low, 0, 0, nw * step, nh * step);
        }

        // Medullary rays: faint radial strokes from the pith.
        g.lineCap = 'round';
        for (let i = 0; i < 520; i++) {
          const th = R() * TAU;
          const r0 = geo.Rw * R() * 0.8, r1 = r0 + geo.Rw * (0.04 + R() * 0.25);
          g.lineWidth = 0.4 + R() * 0.8;
          g.strokeStyle = R() < 0.6 ? 'rgba(140, 108, 74, 0.06)' : 'rgba(255, 250, 238, 0.12)';
          const bend = (R() - 0.5) * 0.03;
          g.beginPath();
          g.moveTo(geo.pithX + Math.cos(th) * r0, geo.pithY + Math.sin(th) * r0);
          g.lineTo(geo.pithX + Math.cos(th + bend) * r1, geo.pithY + Math.sin(th + bend) * r1);
          g.stroke();
        }

        if (withRings) {
          for (let k = 1; k <= RINGS; k++) {
            const w = geo.width[k];
            const last = k === RINGS;
            g.beginPath();
            traceClosed(g, geo.xs[k], geo.ys[k]);
            // Latewood: a soft darker band along the outside of each ring.
            g.lineWidth = Math.max(0.8, w * 0.5);
            g.strokeStyle = 'rgba(168, 144, 110, ' + (last ? 0.2 : 0.1) + ')';
            g.stroke();
            // The boundary itself.
            g.lineWidth = last ? 1.7 : 0.45 + 0.35 * Math.min(1, w / 7);
            g.strokeStyle = 'rgba(168, 144, 110, ' + (last ? 0.75 : 0.42) + ')';
            g.stroke();
            // A broken second pass, so each line darkens and thins along its length like a drawn line.
            g.setLineDash([4 + R() * 30, 3 + R() * 22, 2 + R() * 12, 4 + R() * 20]);
            g.lineDashOffset = R() * 60;
            g.lineWidth = last ? 1.2 : 0.7;
            g.strokeStyle = 'rgba(128, 104, 74, ' + (last ? 0.35 : 0.18) + ')';
            g.stroke();
            g.setLineDash([]);
          }
        } else {
          // The uncut look: a cream wash over the plain wood, lifted as the rings arrive.
          g.fillStyle = 'rgba(248, 240, 224, 0.28)';
          g.fillRect(0, 0, W, H);
        }

        // Cracks: one long radial check from near the pith, one short one.
        drawCrack(g, R, geo.Rw * (0.06 + R() * 0.06), geo.Rw * (0.72 + R() * 0.22), 2.4, R() * TAU);
        drawCrack(g, R, geo.Rw * (0.35 + R() * 0.2), geo.Rw * (0.6 + R() * 0.15), 1.3, R() * TAU);

        // The pith: a small darker spot, not quite round.
        g.beginPath();
        for (let i = 0; i <= 12; i++) {
          const th = (i / 12) * TAU;
          const r = geo.Rw * 0.014 * (0.75 + R() * 0.5);
          const x = geo.pithX + Math.cos(th) * r, y = geo.pithY + Math.sin(th) * r;
          if (i === 0) g.moveTo(x, y); else g.lineTo(x, y);
        }
        g.closePath();
        g.fillStyle = 'rgba(122, 90, 58, 0.75)';
        g.fill();
        g.restore();

        // The cambium: a thin dark line where wood meets bark.
        g.beginPath();
        traceClosed(g, geo.xs[k48], geo.ys[k48]);
        g.lineWidth = 1.1;
        g.strokeStyle = 'rgba(70, 50, 32, 0.75)';
        g.stroke();
        return c;
      }

      function drawCrack(g, R, r0, r1, w0, th0) {
        const pts = [];
        let th = th0;
        for (let r = r0; r <= r1; r += 3) {
          th += (R() - 0.5) * 0.02;
          pts.push([geo.pithX + Math.cos(th) * r, geo.pithY + Math.sin(th) * r, th]);
        }
        if (pts.length < 2) return;
        // Tapered: widest a third of the way out, closing to a hairline at both ends.
        const left = [], right = [];
        for (let i = 0; i < pts.length; i++) {
          const u = i / (pts.length - 1);
          const w = w0 * Math.pow(Math.sin(Math.PI * Math.min(1, u * 1.4 + 0.02)), 0.7) * (0.7 + R() * 0.5) * 0.5;
          const nx = -Math.sin(pts[i][2]), ny = Math.cos(pts[i][2]);
          left.push([pts[i][0] + nx * w, pts[i][1] + ny * w]);
          right.push([pts[i][0] - nx * w, pts[i][1] - ny * w]);
        }
        g.beginPath();
        g.moveTo(left[0][0], left[0][1]);
        for (let i = 1; i < left.length; i++) g.lineTo(left[i][0], left[i][1]);
        for (let i = right.length - 1; i >= 0; i--) g.lineTo(right[i][0], right[i][1]);
        g.closePath();
        g.fillStyle = 'rgba(74, 54, 34, 0.72)';
        g.fill();
        g.beginPath();
        g.moveTo(left[0][0], left[0][1] - 0.6);
        for (let i = 1; i < left.length; i++) g.lineTo(left[i][0], left[i][1] - 0.6);
        g.lineWidth = 0.6;
        g.strokeStyle = 'rgba(255, 246, 228, 0.45)';
        g.stroke();
      }

      /* ---------- Per-theme light and shadow ---------- */

      function renderLook(theme) {
        const L = LOOK[theme];
        const out = { shadow: null, light: null, glow: null };

        // The shadow under the stump, cast by the bark outline. The shape is drawn far off to the left and only
        // its shadow is offset back into view (shadow offsets ignore the transform, so they are in device px).
        const s = makeCanvas(W * dpr, H * dpr);
        const sg = s.getContext('2d');
        if (sg) {
          const far = 10000;
          sg.setTransform(dpr, 0, 0, dpr, -far * dpr, 0);
          sg.fillStyle = '#000';
          sg.shadowColor = L.shadow;
          sg.shadowBlur = geo.S * 0.06 * dpr;
          sg.shadowOffsetX = far * dpr;
          sg.shadowOffsetY = geo.S * 0.03 * dpr;
          sg.beginPath();
          traceClosed(sg, geo.bx, geo.by);
          sg.fill();
          sg.shadowColor = L.contact;
          sg.shadowBlur = geo.S * 0.012 * dpr;
          sg.shadowOffsetY = geo.S * 0.008 * dpr;
          sg.fill();
          out.shadow = s;
        }

        const l = makeCanvas(W * dpr, H * dpr);
        const lg = l.getContext('2d');
        if (lg) {
          lg.setTransform(dpr, 0, 0, dpr, 0, 0);
          lg.beginPath();
          traceClosed(lg, geo.bx, geo.by);
          const ax = geo.cx + geo.Rb * L.lightAt[0], ay = geo.cy + geo.Rb * L.lightAt[1];
          const gr = lg.createRadialGradient(ax, ay, 0, ax, ay, geo.Rb * L.lightR);
          L.light.forEach((st) => gr.addColorStop(st[0], st[1]));
          lg.fillStyle = gr;
          lg.fill();
          out.light = l;
        }

        if (L.glow) {
          const c = makeCanvas(W * dpr, H * dpr);
          const cg = c.getContext('2d');
          if (cg) {
            cg.setTransform(dpr, 0, 0, dpr, 0, 0);
            cg.beginPath();
            traceClosed(cg, geo.bx, geo.by);
            const ax = geo.cx + geo.Rb * L.lightAt[0], ay = geo.cy + geo.Rb * L.lightAt[1];
            const gr = cg.createRadialGradient(ax, ay, 0, ax, ay, geo.Rb * 1.7);
            gr.addColorStop(0, L.glow);
            gr.addColorStop(1, 'rgba(230, 164, 92, 0)');
            cg.fillStyle = gr;
            cg.fill();
            out.glow = c;
          }
        }
        return out;
      }

      function ensureLook(theme) {
        if (!looks[theme] && geo) looks[theme] = renderLook(theme);
        return looks[theme];
      }

      /* ---------- Sizing ---------- */

      let rebuildTimer = 0, idleTimer = 0;

      function rebuild() {
        rebuildTimer = 0;
        if (!W || !H) return;
        geo = buildRings(W, H, RINGS);
        wood = { blank: grown ? null : renderWood(false), full: renderWood(true) };
        looks.night = looks.day = null;
        ensureLook(mixTarget > 0.5 ? 'day' : 'night');
        clearTimeout(idleTimer);
        idleTimer = setTimeout(() => { idleTimer = 0; if (!destroyed) { ensureLook('night'); ensureLook('day'); } }, 600);
      }

      function resize() {
        const w = el.clientWidth, h = el.clientHeight;
        if (w < 2 || h < 2) return;
        dpr = Math.min(2, window.devicePixelRatio || 1);
        if (w === W && h === H && canvas.width === Math.round(w * dpr)) return;
        const first = !geo;
        W = w; H = h;
        canvas.width = Math.round(w * dpr);
        canvas.height = Math.round(h * dpr);
        if (first) {
          rebuild();
        } else {
          // The old layers are drawn stretched to the new size until the size settles.
          clearTimeout(rebuildTimer);
          rebuildTimer = setTimeout(() => { rebuild(); draw(); }, 140);
        }
        draw();
      }

      /* ---------- Drawing a frame ---------- */

      function traceFront(f) {
        // The growing edge: between boundary k and k+1, interpolated point by point.
        const k = Math.min(RINGS - 1, Math.floor(f));
        const u = Math.min(1, f - k);
        const X0 = geo.xs[k], Y0 = geo.ys[k], X1 = geo.xs[k + 1], Y1 = geo.ys[k + 1];
        for (let i = 0; i < SAMPLES; i++) {
          fx[i] = X0[i] + (X1[i] - X0[i]) * u;
          fy[i] = Y0[i] + (Y1[i] - Y0[i]) * u;
        }
        ctx.beginPath();
        traceClosed(ctx, fx, fy);
      }

      function traceRing(n) {
        // Ring n as an annulus: its outer boundary and its inner one, filled even-odd.
        ctx.beginPath();
        traceClosed(ctx, geo.xs[n], geo.ys[n]);
        if (n > 1) traceClosed(ctx, geo.xs[n - 1], geo.ys[n - 1]);
      }

      function drawLayer(c, a, mode) {
        if (!c || a <= 0.001) return;
        ctx.globalAlpha = a;
        ctx.globalCompositeOperation = mode;
        ctx.drawImage(c, 0, 0, canvas.width, canvas.height);
      }

      function draw() {
        if (!geo || !wood.full) return;
        const e = smooth(mix);
        const wN = 1 - e, wD = e;
        const lN = wN > 0.001 ? ensureLook('night') : null;
        const lD = wD > 0.001 ? ensureLook('day') : null;
        const sx = canvas.width / W, sy = canvas.height / H;

        ctx.setTransform(1, 0, 0, 1, 0, 0);
        ctx.globalAlpha = 1;
        ctx.globalCompositeOperation = 'source-over';
        ctx.clearRect(0, 0, canvas.width, canvas.height);

        if (lN) drawLayer(lN.shadow, wN, 'source-over');
        if (lD) drawLayer(lD.shadow, wD, 'source-over');

        ctx.globalAlpha = 1;
        ctx.globalCompositeOperation = 'source-over';
        if (front >= RINGS || !wood.blank) {
          ctx.drawImage(wood.full, 0, 0, canvas.width, canvas.height);
        } else {
          ctx.drawImage(wood.blank, 0, 0, canvas.width, canvas.height);
          if (front > 0) {
            ctx.save();
            ctx.setTransform(sx, 0, 0, sy, 0, 0);
            traceFront(front);
            ctx.clip();
            ctx.setTransform(1, 0, 0, 1, 0, 0);
            ctx.drawImage(wood.full, 0, 0, canvas.width, canvas.height);
            ctx.restore();
          }
        }

        // The ring under the pointer, before the light so the night side keeps its shade.
        if (hoverPrevA > 0.002 && hoverPrev) hoverFill(hoverPrev, hoverPrevA, wN, wD, sx, sy);
        if (hoverCurA > 0.002 && hoverCur) hoverFill(hoverCur, hoverCurA, wN, wD, sx, sy);

        if (lN) { drawLayer(lN.light, wN, 'multiply'); drawLayer(lN.glow, wN, 'screen'); }
        if (lD) drawLayer(lD.light, wD, 'multiply');

        // A faint warm glow travelling on the growing ring.
        if (frontGlow > 0.002 && front > 0) {
          ctx.setTransform(sx, 0, 0, sy, 0, 0);
          traceFront(Math.min(front, RINGS));
          frontStroke(LOOK.night, wN);
          frontStroke(LOOK.day, wD);
        }

        ctx.setTransform(1, 0, 0, 1, 0, 0);
        ctx.globalAlpha = 1;
        ctx.globalCompositeOperation = 'source-over';
      }

      function frontStroke(L, w) {
        if (w <= 0.001) return;
        ctx.globalCompositeOperation = L.frontMode;
        ctx.strokeStyle = L.front;
        ctx.globalAlpha = 0.08 * frontGlow * w * L.frontA;
        ctx.lineWidth = 7;
        ctx.stroke();
        ctx.globalAlpha = 0.16 * frontGlow * w * L.frontA;
        ctx.lineWidth = 3;
        ctx.stroke();
        ctx.globalAlpha = 0.45 * frontGlow * w * L.frontA;
        ctx.lineWidth = 1;
        ctx.stroke();
      }

      function hoverFill(n, a, wN, wD, sx, sy) {
        ctx.setTransform(sx, 0, 0, sy, 0, 0);
        traceRing(n);
        hoverPaint(LOOK.night, a * wN);
        hoverPaint(LOOK.day, a * wD);
        ctx.globalCompositeOperation = 'source-over';
        ctx.globalAlpha = 1;
        ctx.setTransform(1, 0, 0, 1, 0, 0);
      }

      function hoverPaint(L, a) {
        if (a <= 0.001) return;
        ctx.globalCompositeOperation = L.hoverMode;
        ctx.fillStyle = L.hover;
        ctx.globalAlpha = L.hoverA * a;
        ctx.fill('evenodd');
      }

      /* ---------- The loop: runs only while something is changing ---------- */

      function setCounter(gen) {
        if (gen === shownGen) return;
        shownGen = gen;
        live.textContent = 'generation ' + gen + ' of ' + RINGS;
      }

      function step(dt) {
        let busy = false;
        if (growing) {
          growT += dt * 1000;
          if (growT > 0) {
            // Each ring takes RING_MS and eases in and out, so the front breathes outward ring by ring.
            const t = growT / RING_MS;
            const k = Math.floor(t);
            front = Math.min(RINGS, k + easeInOut(t - k));
            frontGlow = Math.min(1, frontGlow + dt * 4);
            setCounter(Math.max(1, Math.min(RINGS, Math.ceil(front))));
            if (t >= RINGS) {
              front = RINGS;
              growing = false;
              grown = true;
              counter.classList.add('is-done');
              wood.blank = null; // not needed once every ring is drawn
            }
          }
          busy = true;
        } else if (frontGlow > 0) {
          frontGlow = Math.max(0, frontGlow - dt / 0.9);
          busy = true;
        }
        if (mix !== mixTarget) {
          const d = dt / FADE;
          mix = mix < mixTarget ? Math.min(mixTarget, mix + d) : Math.max(mixTarget, mix - d);
          busy = true;
        }
        const k = Math.min(1, dt * 7);
        const tgt = hoverOn ? 1 : 0;
        hoverCurA += (tgt - hoverCurA) * k;
        hoverPrevA += (0 - hoverPrevA) * k;
        if (Math.abs(tgt - hoverCurA) > 0.003 || hoverPrevA > 0.003) busy = true;
        else { hoverCurA = tgt; hoverPrevA = 0; }

        const ka = Math.min(1, dt * 12);
        lx += (px - lx) * ka;
        ly += (py - ly) * ka;
        labelA += (tgt - labelA) * Math.min(1, dt * 8);
        if (Math.abs(px - lx) > 0.3 || Math.abs(py - ly) > 0.3 || Math.abs(tgt - labelA) > 0.01) busy = true;
        else labelA = tgt;
        label.style.transform = 'translate3d(' + lx.toFixed(1) + 'px,' + ly.toFixed(1) + 'px,0)';
        label.style.opacity = labelA.toFixed(3);
        return busy;
      }

      function frame(now) {
        raf = 0;
        if (!visible || document.hidden || destroyed) { last = 0; return; }
        const dt = last ? Math.min(0.05, (now - last) / 1000) : 0.016;
        last = now;
        const busy = step(dt);
        draw();
        if (busy) raf = requestAnimationFrame(frame);
      }

      function kick() {
        if (raf || !visible || document.hidden || destroyed || !geo) return;
        last = 0;
        raf = requestAnimationFrame(frame);
      }

      const onVis = () => { if (!document.hidden) kick(); };

      /* ---------- Pointer ---------- */

      function onMove(e) {
        if (!geo || e.pointerType === 'touch') return;
        const r = el.getBoundingClientRect();
        // The reveal transform may scale the element; map back to layout px.
        const x = (e.clientX - r.left) * (W / (r.width || W));
        const y = (e.clientY - r.top) * (H / (r.height || H));
        const maxRing = grown ? RINGS : Math.floor(front);
        let n = ringAt(geo, x, y, maxRing);
        if (n > RINGS) n = 0; // the bark is not a generation
        px = x + 16;
        py = y + 14;
        if (!labelPlaced) { lx = px; ly = py; labelPlaced = true; }
        if (n !== hoverCur) {
          if (hoverCur) { hoverPrev = hoverCur; hoverPrevA = hoverCurA; }
          hoverCur = n;
          hoverCurA = 0;
        }
        hoverOn = n ? 1 : 0;
        if (n && n !== labelShown) {
          labelShown = n;
          label.textContent = 'Generation ' + n;
        }
        if (!n) labelPlaced = labelA > 0.05;
        kick();
      }

      function onLeave() {
        hoverOn = 0;
        labelPlaced = false;
        kick();
      }

      if (finePointer) {
        el.addEventListener('pointermove', onMove);
        el.addEventListener('pointerleave', onLeave);
      }

      const ro = 'ResizeObserver' in window ? new ResizeObserver(() => resize()) : null;
      if (ro) ro.observe(el); else window.addEventListener('resize', resize);
      document.addEventListener('visibilitychange', onVis);
      resize();

      return {
        setTheme(theme) {
          mixTarget = theme === 'day' ? 1 : 0;
          ensureLook(theme === 'day' ? 'day' : 'night');
          if (!visible || document.hidden) { mix = mixTarget; draw(); return; }
          kick();
        },
        setVisible(v) {
          visible = !!v;
          if (visible) {
            if (!started) {
              started = true;
              growing = true;
              setCounter(1);
              counter.classList.add('is-on');
            }
            kick();
          } else {
            if (raf) cancelAnimationFrame(raf);
            raf = 0;
            last = 0;
            if (mix !== mixTarget) { mix = mixTarget; draw(); }
          }
        },
        setProgress() {},
        destroy() {
          destroyed = true;
          if (raf) cancelAnimationFrame(raf);
          clearTimeout(rebuildTimer);
          clearTimeout(idleTimer);
          if (ro) ro.disconnect(); else window.removeEventListener('resize', resize);
          document.removeEventListener('visibilitychange', onVis);
          el.removeEventListener('pointermove', onMove);
          el.removeEventListener('pointerleave', onLeave);
          canvas.remove();
          counter.remove();
          label.remove();
          el.classList.remove('hs-rings');
          wood = { blank: null, full: null };
          looks.night = looks.day = null;
        },
      };
    },
  };
})();
