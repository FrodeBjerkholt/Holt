/* Holt: the seasons scene.

   A birch holt on a gentle rise above a Nordic lake, with rounded fjell behind, carried through one year by
   scroll progress p: 0 is the first thaw of spring, 1 is deep winter in the polar night. Nothing in the
   picture cuts; every colour, snow line, leaf and light is a continuous function of p.

   How it is put together:
   - Everything that depends only on the size of the stage (ridges, trunks and branches, ground texture,
     the house, star fields, aurora curtains, mist) is painted once per size into offscreen canvases.
   - Everything that depends on p or on the theme (colours, snow lines, the canopy, ice on the lake, the
     ground's snow patches and shadows) is composited from those into "tinted" canvases by tint(). That runs
     only when p or the theme has moved, so a still scroll position costs nothing there.
   - The frame loop stacks the tinted canvases with parallax offsets, composes the lake's reflection and
     moves the particles (snow, leaves, birds, seeds, chimney smoke).
*/
(() => {
  'use strict';

  /* ---------------- Small maths ---------------- */

  const TAU = Math.PI * 2;
  const clamp = (x, a, b) => (x < a ? a : x > b ? b : x);
  const lerp = (a, b, t) => a + (b - a) * t;
  const sstep = (a, b, x) => {
    const t = clamp((x - a) / (b - a), 0, 1);
    return t * t * (3 - 2 * t);
  };
  // A soft bump: 1 at u = 0, 0 beyond |u| = 1, with flat shoulders.
  const bell = (u) => (u > -1 && u < 1 ? (1 - u * u) * (1 - u * u) : 0);
  // Polynomial smooth maximum: joins two domes with a rounded valley instead of a cusp.
  const smax = (a, b, k) => {
    const h = clamp(0.5 + 0.5 * (b - a) / k, 0, 1);
    return lerp(a, b, h) + k * h * (1 - h);
  };
  // Smoothstep softened towards linear, so keyframes ease without feeling like stops.
  const softEase = (t) => lerp(t, t * t * (3 - 2 * t), 0.65);

  function rng(seed) {
    let s = seed >>> 0;
    return () => {
      s = (s + 0x6d2b79f5) >>> 0;
      let t = s;
      t = Math.imul(t ^ (t >>> 15), t | 1);
      t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
  }

  // 1D value noise, deterministic per seed, smooth between integer lattice points.
  function makeNoise(seed) {
    const r = rng(seed);
    const T = new Float32Array(256);
    for (let i = 0; i < 256; i++) T[i] = r();
    return (x) => {
      const i = Math.floor(x);
      const f = x - i;
      const u = f * f * (3 - 2 * f);
      return lerp(T[i & 255], T[(i + 1) & 255], u);
    };
  }

  function fbm(n, x, oct) {
    let s = 0, a = 0.5, f = 1, norm = 0;
    for (let o = 0; o < oct; o++) {
      s += a * n(x * f + o * 17.31);
      norm += a;
      a *= 0.5;
      f *= 2.03;
    }
    return s / norm;
  }

  // Scalar keyframes: a list of [p, value] pairs, eased between neighbours, held beyond the ends.
  function kf(p, K) {
    const n = K.length;
    if (p <= K[0][0]) return K[0][1];
    if (p >= K[n - 1][0]) return K[n - 1][1];
    for (let i = 0; i < n - 1; i++) {
      const a = K[i], b = K[i + 1];
      if (p <= b[0]) return a[1] + (b[1] - a[1]) * softEase((p - a[0]) / (b[0] - a[0]));
    }
    return K[n - 1][1];
  }

  const lum = (c) => (0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]) / 255;
  function mix(out, a, b, t) {
    out[0] = a[0] + (b[0] - a[0]) * t;
    out[1] = a[1] + (b[1] - a[1]) * t;
    out[2] = a[2] + (b[2] - a[2]) * t;
    return out;
  }
  function css(c, a) {
    const r = clamp(c[0] | 0, 0, 255), g = clamp(c[1] | 0, 0, 255), b = clamp(c[2] | 0, 0, 255);
    return a === undefined ? 'rgb(' + r + ',' + g + ',' + b + ')' : 'rgba(' + r + ',' + g + ',' + b + ',' + a + ')';
  }

  /* ---------------- The year's palette ----------------
     Colour keyframes across p. Spring and summer are light frames, late autumn and winter dark ones.
     `light` is the colour of the light falling on near things (trunks, house, ground) and lightK how strongly
     it washes over them: a little warm in the midnight sun, a lot of cold blue in mørketid. */

  const PAL_KEYS = ['skyTop', 'skyMid', 'skyLow', 'sun', 'rock', 'haze', 'snow', 'water', 'grass', 'light'];
  const PALETTE = [
    { p: 0.00, skyTop: [150, 178, 206], skyMid: [198, 213, 224], skyLow: [234, 231, 222], sun: [255, 248, 228], rock: [100, 110, 122], haze: [206, 214, 226], snow: [242, 244, 247], water: [92, 118, 138], grass: [132, 124, 98], light: [255, 248, 236], lightK: 0.06 },
    { p: 0.13, skyTop: [128, 168, 210], skyMid: [190, 212, 230], skyLow: [238, 234, 220], sun: [255, 246, 226], rock: [94, 106, 112], haze: [196, 212, 226], snow: [246, 246, 244], water: [70, 110, 142], grass: [118, 134, 84], light: [255, 246, 228], lightK: 0.06 },
    { p: 0.25, skyTop: [136, 162, 202], skyMid: [214, 206, 210], skyLow: [248, 222, 192], sun: [255, 232, 196], rock: [92, 100, 104], haze: [216, 204, 208], snow: [250, 238, 230], water: [96, 108, 126], grass: [94, 128, 68], light: [255, 234, 206], lightK: 0.10 },
    { p: 0.36, skyTop: [112, 122, 164], skyMid: [226, 170, 150], skyLow: [250, 192, 128], sun: [255, 214, 150], rock: [110, 90, 98], haze: [232, 178, 158], snow: [252, 222, 204], water: [152, 110, 96], grass: [94, 116, 60], light: [255, 188, 138], lightK: 0.22 },
    { p: 0.47, skyTop: [100, 106, 148], skyMid: [222, 160, 146], skyLow: [248, 178, 116], sun: [255, 206, 140], rock: [100, 82, 94], haze: [226, 166, 152], snow: [250, 214, 200], water: [142, 98, 90], grass: [100, 110, 58], light: [250, 176, 126], lightK: 0.25 },
    { p: 0.57, skyTop: [120, 136, 160], skyMid: [194, 190, 182], skyLow: [226, 206, 170], sun: [250, 228, 190], rock: [88, 90, 96], haze: [196, 194, 192], snow: [236, 236, 234], water: [90, 102, 112], grass: [122, 116, 64], light: [246, 222, 174], lightK: 0.12 },
    { p: 0.66, skyTop: [98, 108, 124], skyMid: [148, 154, 162], skyLow: [184, 182, 176], sun: [240, 226, 200], rock: [72, 78, 86], haze: [160, 166, 174], snow: [220, 224, 230], water: [68, 80, 92], grass: [102, 96, 64], light: [198, 206, 216], lightK: 0.16 },
    { p: 0.76, skyTop: [34, 44, 68], skyMid: [66, 78, 104], skyLow: [112, 114, 126], sun: [220, 210, 200], rock: [44, 50, 62], haze: [88, 100, 122], snow: [164, 178, 198], water: [36, 46, 62], grass: [72, 78, 72], light: [88, 102, 140], lightK: 0.42 },
    { p: 0.88, skyTop: [9, 13, 24], skyMid: [18, 28, 50], skyLow: [34, 48, 76], sun: [200, 200, 200], rock: [26, 32, 46], haze: [44, 58, 86], snow: [94, 110, 142], water: [20, 28, 42], grass: [58, 66, 86], light: [40, 56, 96], lightK: 0.66 },
    { p: 1.00, skyTop: [7, 10, 18], skyMid: [13, 21, 40], skyLow: [28, 44, 70], sun: [200, 200, 200], rock: [22, 28, 42], haze: [38, 52, 80], snow: [86, 104, 136], water: [16, 22, 36], grass: [52, 60, 80], light: [34, 50, 90], lightK: 0.70 },
  ];

  // The page's day theme only nudges the scene's own time of day: it lifts the darkest colours a little
  // towards a dusk blue and warms everything slightly. tm is 0 for night, 1 for day.
  function adjust(c, tm) {
    if (tm <= 0) return;
    const L = lum(c);
    const lift = tm * 0.24 * (1 - L) * (1 - L);
    c[0] = clamp(lerp(c[0], 86, lift) + tm * 7, 0, 255);
    c[1] = clamp(lerp(c[1], 88, lift) + tm * 2, 0, 255);
    c[2] = clamp(lerp(c[2], 116, lift) - tm * 5, 0, 255);
  }

  function samplePalette(p, tm, out) {
    let i = 0;
    while (i < PALETTE.length - 2 && p > PALETTE[i + 1].p) i++;
    const a = PALETTE[i], b = PALETTE[i + 1];
    const t = softEase(clamp((p - a.p) / (b.p - a.p), 0, 1));
    for (let k = 0; k < PAL_KEYS.length; k++) {
      const key = PAL_KEYS[k];
      mix(out[key], a[key], b[key], t);
      adjust(out[key], tm);
    }
    out.lightK = lerp(a.lightK, b.lightK, t) * (1 - 0.22 * tm);
  }

  /* ---------------- The year's scalars ----------------
     Everything that is not a colour: how much snow lies where, how far the leaves have come, which lights
     are on. Each is a keyframe list over p. */

  const SK = {
    leafDensity: [[0.02, 0], [0.30, 1]],
    leafGrow: [[0.02, 0.25], [0.27, 1]],
    leafFall: [[0.60, 0], [0.79, 1]],
    leavesFalling: [[0.55, 0], [0.63, 1], [0.76, 1], [0.83, 0]],
    groundSnow: [[0, 0.62], [0.19, 0], [0.755, 0], [0.86, 1]],
    ice: [[0, 0.97], [0.21, 0], [0.74, 0], [0.83, 1]],
    snowIce: [[0, 0.35], [0.07, 0], [0.80, 0], [0.90, 1]],
    fjellFull: [[0, 0.15], [0.10, 0], [0.76, 0], [0.90, 1]],
    flowers: [[0.25, 0], [0.32, 1], [0.46, 1], [0.54, 0]],
    frost: [[0.64, 0], [0.74, 1], [0.80, 1], [0.86, 0]],
    mist: [[0.52, 0], [0.62, 1], [0.72, 0.9], [0.82, 0.3], [1, 0.2]],
    haze: [[0.22, 0], [0.32, 1], [0.48, 1], [0.56, 0]],
    sunVis: [[0, 1], [0.62, 1], [0.71, 0]],
    sunWarm: [[0.12, 0], [0.30, 1], [0.50, 1], [0.62, 0.35]],
    sunR: [[0, 0.026], [0.30, 0.040], [0.50, 0.043], [0.66, 0.034]],
    sunXf: [[0, 0.47], [0.25, 0.535], [0.50, 0.665], [0.72, 0.80]],
    sunYf: [[0, 0.20], [0.22, 0.30], [0.32, 0.44], [0.50, 0.43], [0.62, 0.47], [0.72, 0.62]],
    sunHold: [[0.24, 0], [0.30, 1], [0.52, 1], [0.60, 0]],
    glint: [[0.10, 0.15], [0.28, 1], [0.50, 1], [0.62, 0]],
    moon: [[0.70, 0], [0.84, 1]],
    stars: [[0.68, 0], [0.86, 1]],
    aurora: [[0.77, 0], [0.85, 0.22], [0.93, 0.6], [1, 1]],
    windowGlow: [[0.66, 0], [0.80, 1]],
    smoke: [[0.70, 0], [0.82, 1]],
    shadow: [[0, 0.3], [0.22, 0.5], [0.30, 1], [0.50, 1], [0.60, 0.35], [0.70, 0]],
    shadowLen: [[0, 0.9], [0.30, 1.7], [0.50, 1.8], [0.65, 1.2]],
    birds: [[0, 0], [0.08, 1], [0.46, 1], [0.55, 0]],
    seeds: [[0.16, 0], [0.24, 1], [0.42, 0.8], [0.50, 0]],
    snowfall: [[0.73, 0], [0.84, 1]],
    snowTrees: [[0, 0.12], [0.05, 0], [0.80, 0], [0.90, 0.9]],
    // The house: snow on it builds through the first snowfalls and lingers into the thaw; its roof is wet and
    // dark while the thaw lasts; leaves lie on its terrace and roof until the snow covers them.
    snowHouse: [[0, 0.4], [0.14, 0], [0.76, 0], [0.90, 1]],
    roofWet: [[0, 1], [0.17, 0]],
    leavesHouse: [[0.60, 0], [0.72, 1], [0.82, 1], [0.90, 0]],
    hazeMul: [[0, 1], [0.40, 1.1], [0.70, 0.92], [1, 0.82]],
  };
  const SK_NAMES = Object.keys(SK);

  function seasonAt(p, S) {
    for (let i = 0; i < SK_NAMES.length; i++) S[SK_NAMES[i]] = kf(p, SK[SK_NAMES[i]]);
    S.moonX = lerp(0.73, 0.82, sstep(0.7, 1, p));
    S.moonY = lerp(0.21, 0.14, sstep(0.7, 1, p));
  }

  /* ---------------- Fixed parts of the composition ---------------- */

  // Three layers of fjell, far to near. A is the height of the tallest dome as a fraction of the stage height;
  // `gap` opens a broad valley where the midnight sun sits low over the lake. sig is the snow line
  // (0 = none, 1 = down to the shore) over p, per layer, since the far high fjell keep snow longest.
  const FJ = [
    { A: 0.27, haze: 0.58, depth: 0.10, seed: 11, domes: 7, gap: 0.78, gapW: 0.17, full: 0.92,
      sig: [[0, 0.62], [0.26, 0.30], [0.58, 0.28], [0.70, 0.46], [0.86, 1]] },
    { A: 0.185, haze: 0.36, depth: 0.20, seed: 23, domes: 6, gap: 0.85, gapW: 0.21, full: 0.86,
      sig: [[0, 0.48], [0.22, 0.10], [0.60, 0.04], [0.72, 0.30], [0.86, 1]] },
    { A: 0.10, haze: 0.15, depth: 0.32, seed: 37, domes: 8, gap: 0.70, gapW: 0.25, full: 0.78, forest: true,
      sig: [[0, 0.30], [0.18, 0], [0.66, 0], [0.76, 0.16], [0.88, 1]] },
  ];

  // Aurora curtains: centre and width as fractions of the stage width, top as a fraction of its height.
  const AUR = [
    { cx: 0.60, w: 0.95, y: 0.02, a: 1.0, seed: 5 },
    { cx: 0.30, w: 0.60, y: -0.01, a: 0.45, seed: 9 },
    { cx: 0.88, w: 0.52, y: 0.06, a: 0.75, seed: 13 },
  ];
  const AUR_GREEN = [95, 227, 185];

  // The holt: x as a fraction of the width, height as a fraction of the stage height, d how far down the
  // near slope the front trees stand. The back row stands on the crest of the rise.
  const TREES_FRONT = [
    { x: 0.455, h: 0.80, d: 0.10 }, { x: 0.715, h: 0.90, d: 0.15 }, { x: 0.800, h: 0.72, d: 0.19 },
    { x: 0.885, h: 1.04, d: 0.12 }, { x: 0.965, h: 0.86, d: 0.17 },
  ];
  const TREES_BACK = [
    { x: 0.415, h: 0.40 }, { x: 0.505, h: 0.50 }, { x: 0.745, h: 0.47 },
    { x: 0.835, h: 0.55 }, { x: 0.925, h: 0.50 }, { x: 0.990, h: 0.44 },
  ];

  const SNOW_N = [110, 70, 34];          // far, middle, near flakes
  const SNOW_DEPTH = [0.4, 0.75, 1.15];  // parallax depth of each snow layer
  const SNOW_ALPHA = [0.55, 0.75, 0.9];
  const SNOW_SPEED = [16, 30, 52];      // px/s at a 900 px tall stage
  const SNOW_SIZE = [0.8, 1.4, 2.4];
  const SNOW_SWAY = [5, 11, 18];
  const SNOW_DRIFT = [-3, -6, -10];
  const LEAF_N = 56;
  const BIRD_N = 7;
  const MOTE_N = 36;
  const SMOKE_N = 12;
  const GLINT_N = 28;

  /* ---------------- The scene ---------------- */

  window.HoltScenes = window.HoltScenes || {};
  window.HoltScenes.seasons = {
    mount(el, opts) {
      opts = opts || {};
      const reduced = !!opts.reducedMotion;
      const stage = el.parentElement;

      const canvas = document.createElement('canvas');
      canvas.className = 'hs-seasons-canvas';
      canvas.setAttribute('aria-hidden', 'true');
      el.appendChild(canvas);
      const ctx = canvas.getContext('2d');

      const pal = { lightK: 0 };
      for (let k = 0; k < PAL_KEYS.length; k++) pal[PAL_KEYS[k]] = [0, 0, 0];
      const S = {};
      const str = { leaf: ['', '', ''], canopyBack: new Array(10), canopyFront: new Array(10) };
      const tmpA = [0, 0, 0], tmpB = [0, 0, 0];

      let pTarget = 0, pShown = 0, dirty = true, pTinted = 0, tmTinted = 0;
      let tm = opts.theme === 'day' ? 1 : 0, tmFrom = tm, tmTo = tm, tmT0 = 0, tmAnim = false;
      let W = 0, H = 0, DPR = 1, built = false, lowMem = false;
      let visible = false, raf = 0, staticRaf = 0, last = 0;
      let time = reduced ? 40 : 0;  // reduced motion freezes ambient time at a pleasant moment
      let parX = 0, parY = 0, parTX = 0, parTY = 0;
      let G = null;       // geometry for the current size
      let Ls = null;      // offscreen layers for the current size
      let sceneL = 0.7;   // overall brightness of the current frame, 0..1
      let ink = null;     // 'light' or 'dark' frame, for the captions
      let pool = [];      // every offscreen canvas made for this size, released on rebuild
      let destroyed = false;
      // Costs, for the dev page: the last size build, and running totals of tint() and of the frame's
      // compositing (particles and drawing, without the tint), so a sweep can be averaged.
      const stats = { buildMs: 0, tintMs: 0, tintN: 0, tintTotal: 0, frameMs: 0, frameN: 0, frameTotal: 0 };

      /* ---------- Caption legibility ---------- */

      function sceneLum() {
        const groundL = lerp(lum(pal.grass), lum(pal.snow), S.groundSnow);
        const waterL = lerp(lum(pal.water), lum(pal.snow), Math.max(S.ice * 0.8, S.snowIce));
        return 0.45 * lum(pal.skyMid) + 0.30 * waterL + 0.25 * groundL;
      }

      // With a little hysteresis, so a frame near the threshold does not flicker the captions.
      function updateInk(l) {
        sceneL = l;
        let next;
        if (ink === 'light') next = l < 0.33 ? 'dark' : 'light';
        else if (ink === 'dark') next = l > 0.39 ? 'light' : 'dark';
        else next = l > 0.36 ? 'light' : 'dark';
        if (next === ink) return;
        ink = next;
        if (stage && stage.style) {
          stage.style.setProperty('--grove-ink', next === 'light' ? '#1c1a16' : '#f1ece2');
          stage.style.setProperty('--grove-accent', next === 'light' ? '#c9792e' : '#e6a45c');
        }
      }

      samplePalette(0, tm, pal);
      seasonAt(0, S);
      updateInk(sceneLum());

      if (!ctx) {
        return { setTheme() {}, setVisible() {}, setProgress() {}, destroy() { canvas.remove(); } };
      }

      /* ---------- Offscreen layers ----------
         A layer is a canvas covering a rectangle of the stage (in CSS pixels) at its own resolution scale. */

      function makeCanvas(w, h) {
        const cv = document.createElement('canvas');
        cv.width = Math.max(1, Math.ceil(w));
        cv.height = Math.max(1, Math.ceil(h));
        const c = cv.getContext('2d');
        if (!c) throw new Error('no 2d context for an offscreen canvas');
        pool.push(cv);
        return { cv, c };
      }
      function layer(x0, y0, w, h, s) {
        const o = makeCanvas(w * s, h * s);
        o.x0 = x0; o.y0 = y0; o.w = w; o.h = h; o.s = s;
        return o;
      }
      function sameAs(L) { return layer(L.x0, L.y0, L.w, L.h, L.s); }
      const world = (L) => L.c.setTransform(L.s, 0, 0, L.s, -L.x0 * L.s, -L.y0 * L.s);
      const pix = (L) => L.c.setTransform(1, 0, 0, 1, 0, 0);
      function resetC(c) {
        c.globalCompositeOperation = 'source-over';
        c.globalAlpha = 1;
      }
      function clearL(L) {
        pix(L);
        resetC(L.c);
        L.c.clearRect(0, 0, L.cv.width, L.cv.height);
      }
      const blit = (c, L, ox, oy) => c.drawImage(L.cv, L.x0 + ox, L.y0 + oy, L.w, L.h);

      function radialSprite(rgb, stops) {
        const o = makeCanvas(128, 128);
        const g = o.c.createRadialGradient(64, 64, 0, 64, 64, 64);
        for (let i = 0; i < stops.length; i++) g.addColorStop(stops[i][0], 'rgba(' + rgb + ',' + stops[i][1] + ')');
        o.c.fillStyle = g;
        o.c.fillRect(0, 0, 128, 128);
        return o.cv;
      }

      /* ---------- Geometry ---------- */

      function groundY(x) {
        const u = (x - G.crestX) / (x < G.crestX ? G.crestL : G.crestR);
        return H * (0.905 - G.rise * bell(u)) + (G.gNoise(x / (W * 0.05)) - 0.5) * H * 0.014;
      }

      function makeRidge(spec, x0, w) {
        const r = rng(spec.seed);
        const n = makeNoise(spec.seed * 13 + 5);
        const domes = [];
        for (let k = 0; k < spec.domes; k++) {
          domes.push({ c: x0 + (k + 0.15 + r() * 0.7) * w / spec.domes, w: w * (0.09 + 0.13 * r()), h: 0.5 + 0.5 * r() });
        }
        const step = 2, N = Math.ceil(w / step) + 1, arr = new Float32Array(N);
        const A = spec.A * H * G.fjellK, base = G.hY + 1;
        for (let j = 0; j < N; j++) {
          const x = x0 + j * step;
          let f = 0.05;
          for (let d = 0; d < domes.length; d++) {
            const u = (x - domes[d].c) / domes[d].w;
            if (u > -1 && u < 1) f = smax(f, domes[d].h * Math.pow(1 - u * u, 1.4), 0.1);
          }
          const env = (0.55 + 0.45 * sstep(-0.1 * W, 0.4 * W, x)) * (1 - spec.gap * bell((x - G.gapX) / (spec.gapW * W)));
          arr[j] = base - A * (0.1 + 0.9 * f * env) - A * 0.07 * (fbm(n, x / (W * 0.03), 3) - 0.5);
        }
        return { arr, step, x0, N, base, A };
      }
      const ridgeAt = (R, x) => R.arr[clamp(Math.round((x - R.x0) / R.step), 0, R.N - 1)];

      function buildGeometry() {
        const portrait = W / H < 0.95;
        const mapX = portrait ? (x) => lerp(0.14, 1.04, (x - 0.4) / 0.6) : (x) => x;
        G = {};
        G.portrait = portrait;
        G.hY = H * 0.56;
        G.fjellK = clamp((W / H) / 1.6, 0.55, 1);
        G.gapX = W * mapX(0.6);
        G.crestX = W * mapX(0.78);
        // The house's metre comes from the stage's height, bounded by its width (u also sizes the smoke), and
        // the rise is shaped so that the house stands on grass. On a stage held upright the rise's share of
        // the width is narrower than the house and the captions sit right under it, so there the house is
        // bounded tighter, the rise is a little higher and as wide as the house needs for the grass to reach
        // well past both of its ends, and the house stands nearer the crest.
        const u = clamp(H * 0.115, 44, W * (portrait ? 0.17 : 0.2)), m = u * 0.09;
        G.rise = portrait ? 0.23 : 0.18;
        G.crestL = portrait ? Math.max(W * 0.45, 60 * m) : W * 0.45;
        G.crestR = portrait ? Math.max(W * 0.42, 50 * m) : W * 0.42;
        G.PAR = clamp(W / 90, 6, 18);
        G.mg = G.PAR * 1.3 + 10;
        G.sc = H / 900;
        // Resolution of the pre-rendered layers. On small or low-memory devices they are painted below 1x
        // (they are soft, painterly layers and stand it well) so the whole scene stays near 30 MB there.
        G.sT = lowMem ? Math.min(DPR, 1) * 0.8 : Math.min(DPR, 1.25);   // trees and house
        G.sG = lowMem ? Math.min(DPR, 1) * 0.7 : G.sT;                  // ground
        G.sF = lowMem ? 0.45 : Math.min(DPR, 1.5) * 0.55;               // fjell: far and soft
        G.sStars = lowMem ? 0.75 : DPR;
        G.sIce = lowMem ? 0.7 : 1;
        G.gNoise = makeNoise(4242);

        const r = rng(77);
        const trees = [];
        const add = (t, back) => {
          const x = W * mapX(t.x);
          const h = t.h * H;
          const by = back ? groundY(x) + H * 0.012 : Math.min(groundY(x) + t.d * H, H * 0.975);
          trees.push({ x, h, by, back, seed: Math.floor(r() * 1e6),
            w0: Math.min(h * (back ? 0.028 : 0.03), W * (back ? 0.026 : 0.034)) });
        };
        TREES_BACK.forEach((t) => add(t, true));
        TREES_FRONT.forEach((t) => add(t, false));
        G.trees = trees;

        // The house stands on the near slope below the crest, where the cabin stood before it, a metre right
        // of where it stood so that its footprint, which the projection throws to the left, is centred on the
        // rise. Its metre keeps it a little larger than that cabin, at the scene's loose scale: a true one would
        // fill a third of the stage. It stands far enough down the slope for grass to show behind every wall:
        // the back wall is drawn 1.44 m up the screen from the front, and the shore falls away at both ends
        // of an 18 m house, so a small offset left its corners in the lake. Upright, the captions beneath
        // allow less, and the wider, higher rise makes up for it.
        const cx = W * mapX(0.775) + m;
        G.house = { u, cx, yb: groundY(cx) + H * (portrait ? 0.045 : 0.07), m };
      }

      /* ---------- Building the static layers ---------- */

      function buildLayers() {
        for (let i = 0; i < pool.length; i++) { pool[i].width = 0; pool[i].height = 0; }
        pool = [];
        Ls = {};
        const hY = G.hY;

        // Sprites.
        Ls.glowWarm = radialSprite('255,190,120', [[0, 0.9], [0.12, 0.6], [0.35, 0.22], [0.7, 0.05], [1, 0]]);
        Ls.glowPale = radialSprite('255,250,236', [[0, 0.9], [0.12, 0.55], [0.35, 0.18], [0.7, 0.04], [1, 0]]);
        Ls.ember = radialSprite('230,164,92', [[0, 0.9], [0.2, 0.45], [0.5, 0.12], [1, 0]]);
        Ls.puff = radialSprite('255,255,255', [[0, 0.55], [0.5, 0.25], [1, 0]]);
        Ls.black = radialSprite('0,0,0', [[0, 1], [0.5, 0.55], [1, 0]]);
        Ls.paper = radialSprite('244,239,230', [[0, 1], [0.5, 0.55], [1, 0]]);
        Ls.moonGlow = radialSprite('210,222,255', [[0, 0.5], [0.3, 0.15], [1, 0]]);
        {
          const o = makeCanvas(256, 256);
          const g = o.c.createRadialGradient(128, 128, 60, 128, 128, 182);
          g.addColorStop(0, 'rgba(0,0,0,0)');
          g.addColorStop(1, 'rgba(0,0,0,0.6)');
          o.c.fillStyle = g;
          o.c.fillRect(0, 0, 256, 256);
          Ls.vignette = o.cv;
        }
        {
          const o = makeCanvas(4, 64);
          const g = o.c.createLinearGradient(0, 0, 0, 64);
          g.addColorStop(0, 'rgba(0,0,0,0)');
          g.addColorStop(1, 'rgba(0,0,0,0.5)');
          o.c.fillStyle = g;
          o.c.fillRect(0, 0, 4, 64);
          Ls.depth = o.cv;
        }

        // The sky is a 4 x 128 strip repainted from the palette in tint() and stretched over the stage.
        {
          const o = makeCanvas(4, 128);
          Ls.sky = o.cv;
          Ls.skyC = o.c;
          Ls.skyData = o.c.createImageData(4, 128);
        }

        buildStars();
        buildAurora();
        buildFjell();
        buildLake();
        buildMist();
        buildGround();
        buildTrees();
        buildHouse();

        // The lake's reflection buffer, half resolution: reflections are soft anyway.
        Ls.lb = makeCanvas(W * 0.5, (H - hY) * 0.5);
        Ls.lb.s = 0.5;

        // Glitter on the water under the sun: fixed per-streak randomness.
        const r = rng(31);
        Ls.glintH = new Float32Array(GLINT_N);
        for (let i = 0; i < GLINT_N; i++) Ls.glintH[i] = r();
      }

      function buildStars() {
        const hY = G.hY, s = G.sStars;
        const r = rng(3);
        Ls.stars = [layer(0, 0, W, hY, s), layer(0, 0, W, hY, s)];
        const count = Math.round(W * hY / 4200);
        for (let i = 0; i < count; i++) {
          const L = Ls.stars[i & 1];
          world(L);
          const x = r() * W, y = hY * Math.pow(r(), 1.7) * 0.92;
          const sz = 0.35 + Math.pow(r(), 3) * 1.1;
          const warm = r();
          L.c.fillStyle = warm < 0.3 ? '#ffe9c8' : warm > 0.8 ? '#d6e2ff' : '#f6f3ea';
          L.c.globalAlpha = 0.4 + 0.6 * r();
          L.c.beginPath();
          L.c.arc(x, y, sz, 0, TAU);
          L.c.fill();
          if (sz > 1.05) {
            L.c.globalAlpha = 0.12;
            L.c.beginPath();
            L.c.arc(x, y, sz * 3.2, 0, TAU);
            L.c.fill();
          }
        }
      }

      // Each curtain is painted once as a band of vertical rays: bright green at the hem, blue above,
      // a violet fringe at the top. The frame loop draws it in thin slices with a slow vertical wave.
      function buildAurora() {
        const ray = makeCanvas(4, 128);
        const g = ray.c.createLinearGradient(0, 0, 0, 128);
        g.addColorStop(0, 'rgba(196,123,255,0)');
        g.addColorStop(0.22, 'rgba(196,123,255,0.28)');
        g.addColorStop(0.48, 'rgba(110,141,255,0.45)');
        g.addColorStop(0.76, 'rgba(95,227,185,0.85)');
        g.addColorStop(0.93, 'rgba(95,227,185,1)');
        g.addColorStop(1, 'rgba(95,227,185,0)');
        ray.c.fillStyle = g;
        ray.c.fillRect(0, 0, 4, 128);

        Ls.aur = AUR.map((spec) => {
          const w = W * spec.w, h = H * 0.38, s = 0.5;
          const L = layer(W * spec.cx - w / 2, H * spec.y, w, h, s);
          const n = makeNoise(spec.seed), n2 = makeNoise(spec.seed + 100);
          const pw = L.cv.width, ph = L.cv.height;
          const ph1 = n(3.3) * TAU;
          for (let x = 0; x < pw; x++) {
            const u = x / pw;
            const hem = ph * (0.80 + 0.07 * Math.sin(u * 7.0 + ph1) + 0.06 * (fbm(n2, u * 6, 2) - 0.5));
            const len = ph * (0.38 + 0.42 * fbm(n, u * 9 + 40, 2));
            const env = Math.pow(Math.sin(Math.PI * u), 0.8);
            const rays = Math.pow(fbm(n, u * 70, 3), 1.6) * 1.5;
            const folds = 0.45 + 0.55 * fbm(n2, u * 3.5, 2);
            L.c.globalAlpha = clamp(rays * folds * env, 0, 1);
            L.c.drawImage(ray.cv, 0, 0, 4, 128, x, hem - len, 1.3, len);
          }
          L.c.globalAlpha = 1;
          return L;
        });
      }

      function buildFjell() {
        const mg = G.mg, x0 = -mg, w = W + 2 * mg;
        Ls.fjell = [];
        let tmpW = 1, tmpH = 1;
        for (let i = 0; i < FJ.length; i++) {
          const spec = FJ[i];
          const R = makeRidge(spec, x0, w);
          let top = Infinity;
          for (let j = 0; j < R.N; j++) top = Math.min(top, R.arr[j]);
          const edge = (R.base - top) * 0.12 + 2;
          const y0 = top - edge - 6;
          const L0 = layer(x0, y0, w, R.base + 10 - y0, G.sF);
          const F = { R, M: L0, S: sameAs(L0), N: sameAs(L0), T: sameAs(L0), spec };
          paintFjell(F, edge);
          tmpW = Math.max(tmpW, L0.cv.width);
          tmpH = Math.max(tmpH, L0.cv.height);
          Ls.fjell.push(F);
        }
        Ls.fjTmp = makeCanvas(tmpW, tmpH);

        // The sun must stay clear of the frontmost silhouette in summer: precompute, for each x, the highest
        // ridge point within a sun's width.
        const step = 6, N = Math.ceil(W / step) + 1, floor = new Float32Array(N);
        const rad = H * 0.045;
        for (let j = 0; j < N; j++) {
          const x = j * step;
          let m = Infinity;
          for (let i = 0; i < Ls.fjell.length; i++) {
            for (let dx = -rad; dx <= rad; dx += 4) m = Math.min(m, ridgeAt(Ls.fjell[i].R, x + dx));
          }
          floor[j] = m;
        }
        Ls.sunFloor = { arr: floor, step, x0: 0, N };
      }

      function paintFjell(F, edge) {
        const { R, M, S: Sh, N, spec } = F;
        const r = rng(spec.seed + 1);
        const n2 = makeNoise(spec.seed + 2), n3 = makeNoise(spec.seed + 3);
        const base = R.base, x0 = R.x0, step = R.step;
        const H0 = G.hY;

        // Silhouette mask.
        world(M);
        const m = M.c;
        m.fillStyle = '#fff';
        m.beginPath();
        m.moveTo(x0, base + 10);
        for (let j = 0; j < R.N; j++) m.lineTo(x0 + j * step, R.arr[j]);
        m.lineTo(x0 + (R.N - 1) * step, base + 10);
        m.closePath();
        m.fill();

        // Forest along the far shore at the foot of the nearest fjell: small spruce and birch tops.
        const forest = [];
        if (spec.forest) {
          const bandTop = (x) => H0 - H * (0.011 + 0.009 * fbm(n2, x / (W * 0.02), 2));
          for (let x = x0; x < x0 + (R.N - 1) * step; x += 2.5 + r() * 2.5) {
            const bt = bandTop(x), t = H * (0.004 + 0.011 * r()), spruce = r() < 0.6;
            forest.push(x, bt, t, spruce ? 1 : 0);
          }
          const paintForest = (c) => {
            c.beginPath();
            c.moveTo(x0, base + 10);
            for (let k = 0; k < forest.length; k += 4) c.lineTo(forest[k], forest[k + 1]);
            c.lineTo(x0 + (R.N - 1) * step, base + 10);
            c.closePath();
            c.fill();
            c.beginPath();
            for (let k = 0; k < forest.length; k += 4) {
              const x = forest[k], bt = forest[k + 1], t = forest[k + 2];
              if (forest[k + 3]) {
                c.moveTo(x - t * 0.28, bt + 1);
                c.lineTo(x, bt - t);
                c.lineTo(x + t * 0.28, bt + 1);
              } else {
                c.moveTo(x + t * 0.4, bt + 1);
                c.ellipse(x, bt - t * 0.35, t * 0.4, t * 0.55, 0, 0, TAU);
              }
            }
            c.fill();
          };
          paintForest(m);
          F.paintForest = paintForest;
        }

        // Shading, colour-neutral: right-facing slopes catch the light, left-facing ones fall into shadow.
        world(Sh);
        const c = Sh.c;
        for (let j = 2; j < R.N - 2; j++) {
          const x = x0 + j * step, ry = R.arr[j];
          const slope = (R.arr[j + 2] - R.arr[j - 2]) / (4 * step);
          const lit = clamp(slope * 2.4, -1, 1);
          if (Math.abs(lit) < 0.04) continue;
          const depth = (base - ry) * 0.6 + 4;
          c.fillStyle = lit > 0 ? '#fff' : '#000';
          const a0 = lit > 0 ? 0.15 * lit : -0.26 * lit;
          for (let q = 0; q < 4; q++) {
            c.globalAlpha = a0 * (1 - q / 4);
            c.fillRect(x, ry + depth * q / 4 - 1, step + 0.6, depth / 4 + 1);
          }
        }
        // Gullies running down the slopes, with a pale lip beside each.
        const gullies = Math.round((R.N * step) / 15);
        const pts = new Float32Array(14);
        for (let g = 0; g < gullies; g++) {
          const x = x0 + r() * (R.N - 1) * step;
          const j = clamp(Math.round((x - x0) / step), 2, R.N - 3);
          const ry = R.arr[j], hgt = base - ry;
          if (hgt < 8) continue;
          const slope = (R.arr[j + 2] - R.arr[j - 2]) / (4 * step);
          const len = hgt * (0.25 + 0.5 * r());
          let px = x, py = ry + 2 + r() * hgt * 0.1;
          for (let k = 0; k < 7; k++) {
            pts[k * 2] = px; pts[k * 2 + 1] = py;
            py += len / 6;
            px += (clamp(slope, -1.5, 1.5) * 0.5 + (r() - 0.5) * 0.6) * len / 6;
          }
          const lw = 0.8 + r() * 1.6;
          for (let pass = 0; pass < 2; pass++) {
            c.beginPath();
            for (let k = 0; k < 7; k++) {
              const qx = pts[k * 2] + (pass ? lw * 1.2 : 0);
              if (k === 0) c.moveTo(qx, pts[1]); else c.lineTo(qx, pts[k * 2 + 1]);
            }
            c.strokeStyle = pass ? '#fff' : '#000';
            c.globalAlpha = pass ? 0.08 : 0.15;
            c.lineWidth = lw;
            c.stroke();
          }
        }
        // Haze gathers at the foot of the fjell.
        c.globalAlpha = 1;
        const hz = c.createLinearGradient(0, base - R.A * 0.45, 0, base);
        hz.addColorStop(0, 'rgba(255,255,255,0)');
        hz.addColorStop(1, 'rgba(255,255,255,0.2)');
        c.fillStyle = hz;
        c.fillRect(x0, base - R.A * 0.45, (R.N - 1) * step, R.A * 0.45 + 10);
        if (F.paintForest) {
          c.fillStyle = 'rgb(16,30,22)';
          c.globalAlpha = 0.62;
          F.paintForest(c);
          c.globalAlpha = 1;
        }

        // Full snow cover: a solid cap below each ridge and streaks lower down. The snow line is cut from
        // this per frame by sliding the ragged mask below.
        world(N);
        const s = N.c;
        s.fillStyle = '#fff';
        for (let j = 0; j < R.N; j++) {
          const x = x0 + j * step, ry = R.arr[j], hgt = base - ry;
          s.fillRect(x, ry - 1, step + 0.6, hgt * (0.16 + 0.24 * fbm(n3, x / (W * 0.018), 3)));
        }
        s.lineCap = 'round';
        const streaks = Math.round((R.N * step) / 5);
        for (let g = 0; g < streaks; g++) {
          const x = x0 + r() * (R.N - 1) * step;
          const j = clamp(Math.round((x - x0) / step), 2, R.N - 3);
          const ry = R.arr[j], hgt = base - ry;
          if (hgt < 6) continue;
          const slope = (R.arr[j + 2] - R.arr[j - 2]) / (4 * step);
          let px = x, py = ry + hgt * (0.1 + 0.2 * r());
          const len = hgt * (0.15 + 0.6 * r());
          s.beginPath();
          s.moveTo(px, py);
          for (let k = 0; k < 5; k++) {
            py += len / 5;
            px += (clamp(slope, -1.5, 1.5) * 0.5 + (r() - 0.5) * 0.5) * len / 5;
            s.lineTo(px, py);
          }
          s.globalAlpha = 0.6 + 0.35 * r();
          s.lineWidth = 0.8 + r() * 2;
          s.strokeStyle = '#fff';
          s.stroke();
        }
        s.globalAlpha = 1;

        // The ragged snow line: opaque above, clear below, a noisy edge between. Twice the layer's height so it
        // can slide from above the highest peak down to the shore. Low resolution: its edge should be soft.
        const pw = M.cv.width, ph = M.cv.height;
        const gw = Math.ceil(pw / 4), gh = Math.ceil(ph * 2 / 4);
        const Gm = makeCanvas(gw, gh);
        const edgePx = edge * M.s / 4;
        const n4 = makeNoise(spec.seed + 4);
        Gm.c.fillStyle = '#fff';
        Gm.c.beginPath();
        Gm.c.moveTo(0, 0);
        for (let i = 0; i <= gw; i++) Gm.c.lineTo(i, gh / 2 + (fbm(n4, i * 0.09, 3) - 0.5) * 2 * edgePx);
        Gm.c.lineTo(gw, 0);
        Gm.c.closePath();
        Gm.c.fill();
        F.G = Gm.cv;
      }

      function buildLake() {
        const hY = G.hY, mg = G.mg, lakeH = H - hY;
        const r = rng(51);

        // Ripples: thin horizontal light and dark lines, denser and longer towards the viewer.
        const RP = layer(-mg, hY, W + 2 * mg, lakeH, 0.5);
        world(RP);
        for (let i = 0; i < 420; i++) {
          const v = Math.pow(r(), 1.3);
          const y = hY + v * lakeH;
          const len = (12 + 150 * r()) * (0.25 + v * 1.2) * G.sc;
          const x = -mg + r() * (W + 2 * mg);
          RP.c.fillStyle = r() < 0.5 ? '#fff' : '#000';
          RP.c.globalAlpha = 0.05 + 0.09 * r();
          RP.c.fillRect(x, y, len, (0.6 + 1.4 * v) * G.sc);
        }
        Ls.ripple = RP;

        // Ice floes, in lake coordinates: where they sit, how big, and when they vanish as the ice goes out.
        const floes = [];
        for (let i = 0; i < 74; i++) {
          const v = Math.pow(r(), 0.8);
          const rx = W * (0.012 + 0.05 * r()) * (0.25 + 1.2 * v);
          const rad = new Float32Array(9);
          for (let k = 0; k < 9; k++) rad[k] = 0.62 + 0.45 * r();
          floes.push({ x: -mg + r() * (W + 2 * mg), y: hY + 2 + v * lakeH * 0.78, rx, ry: rx * (0.10 + 0.22 * v),
            thr: r() * 0.7, dx: (r() - 0.5) * rx * 1.2, rot: r() * TAU, rad, v });
        }
        floes.sort((a, b) => a.y - b.y);
        Ls.floes = floes;
        // Cracks across the whole sheet.
        const cracks = [];
        for (let i = 0; i < 16; i++) {
          const pts = new Float32Array(16);
          let x = -mg + r() * (W + 2 * mg), y = hY + Math.pow(r(), 0.8) * lakeH * 0.85;
          const dir = r() < 0.5 ? -1 : 1;
          for (let k = 0; k < 8; k++) {
            pts[k * 2] = x; pts[k * 2 + 1] = y;
            x += dir * (W * 0.02 + r() * W * 0.04);
            y += (r() - 0.5) * H * 0.012;
          }
          cracks.push(pts);
        }
        Ls.cracks = cracks;
        Ls.ice = layer(-mg, hY, W + 2 * mg, lakeH, G.sIce);
        Ls.iceOn = false;
      }

      function buildMist() {
        const L = layer(0, 0, W * 1.6, H * 0.16, 0.5);
        world(L);
        const r = rng(61);
        for (let i = 0; i < 70; i++) {
          const w = W * (0.1 + 0.25 * r()), h = H * (0.02 + 0.045 * r());
          const x = r() * W * 1.6 - w / 2, y = H * 0.08 + (r() - 0.5) * H * 0.07 - h / 2;
          L.c.globalAlpha = 0.15 + 0.25 * r();
          L.c.drawImage(Ls.puff, x, y, w, h);
        }
        L.c.globalAlpha = 1;
        Ls.mist = L;
      }

      function buildGround() {
        const mg = G.mg, x0 = -mg, w = W + 2 * mg;
        let top = Infinity;
        for (let x = x0; x <= x0 + w; x += 4) top = Math.min(top, groundY(x));
        const y0 = top - H * 0.03;
        const M = layer(x0, y0, w, H + 14 - y0, G.sG);
        const TX = sameAs(M), FL = sameAs(M), FR = sameAs(M), T = sameAs(M);
        const r = rng(71);
        const sc = G.sc;

        // Silhouette with grass tufts along the skyline of the rise.
        world(M);
        M.c.fillStyle = '#fff';
        M.c.beginPath();
        M.c.moveTo(x0, H + 14);
        for (let x = x0; x <= x0 + w; x += 3) M.c.lineTo(x, groundY(x));
        M.c.lineTo(x0 + w, H + 14);
        M.c.closePath();
        M.c.fill();
        M.c.strokeStyle = '#fff';
        M.c.lineWidth = 1.1 * sc;
        M.c.lineCap = 'round';
        M.c.beginPath();
        for (let x = x0; x <= x0 + w; x += 2 + r() * 3) {
          const y = groundY(x) + 1, t = H * (0.003 + 0.009 * r());
          M.c.moveTo(x, y);
          M.c.lineTo(x + (r() - 0.5) * t * 0.8, y - t);
        }
        M.c.stroke();

        // Texture, colour-neutral: the far edge of the rise a little lighter, the foreground darker,
        // and blades of grass that grow with nearness.
        world(TX);
        const tc = TX.c;
        const gr = tc.createLinearGradient(0, y0, 0, H);
        gr.addColorStop(0, 'rgba(255,255,255,0.10)');
        gr.addColorStop(0.35, 'rgba(0,0,0,0)');
        gr.addColorStop(1, 'rgba(0,0,0,0.30)');
        tc.fillStyle = gr;
        tc.fillRect(x0, y0, w, H + 14 - y0);
        const blades = Math.min(5200, Math.round(W * H / 380));
        const paths = [[], [], [], []];
        for (let i = 0; i < blades; i++) {
          const x = x0 + r() * w, gy = groundY(x);
          const y = gy + (H - gy) * Math.pow(r(), 0.75);
          const v = (y - gy) / (H - gy + 1);
          const len = (2 + 12 * Math.pow(v, 1.2)) * sc;
          const k = (r() < 0.6 ? 0 : 2) + (v > 0.5 ? 1 : 0);
          paths[k].push(x, y, x + (r() - 0.5) * len * 0.7, y - len);
        }
        const bladeStyle = [['rgba(10,14,8,0.22)', 0.8], ['rgba(10,14,8,0.22)', 1.4], ['rgba(255,248,220,0.12)', 0.8], ['rgba(255,248,220,0.12)', 1.4]];
        tc.lineCap = 'round';
        for (let k = 0; k < 4; k++) {
          tc.beginPath();
          const a = paths[k];
          for (let i = 0; i < a.length; i += 4) { tc.moveTo(a[i], a[i + 1]); tc.lineTo(a[i + 2], a[i + 3]); }
          tc.strokeStyle = bladeStyle[k][0];
          tc.lineWidth = bladeStyle[k][1] * sc;
          tc.stroke();
        }
        // Darker ground under each tree and the house.
        for (let i = 0; i < G.trees.length; i++) {
          const t = G.trees[i];
          tc.globalAlpha = t.back ? 0.35 : 0.45;
          tc.drawImage(Ls.black, t.x - t.w0 * 4, t.by - t.w0 * 1.1, t.w0 * 8, t.w0 * 2.2);
        }
        tc.globalAlpha = 0.4;
        tc.drawImage(Ls.black, G.house.cx - 14.5 * G.house.m, G.house.yb - 1.6 * G.house.m, 26 * G.house.m, 3.2 * G.house.m);
        // A few stones by the shore.
        for (let i = 0; i < 4; i++) {
          const x = W * (0.24 + 0.14 * r()), y = groundY(x) + H * (0.01 + 0.03 * r());
          const rr = (3 + 6 * r()) * sc;
          tc.globalAlpha = 0.32;
          tc.fillStyle = '#000';
          tc.beginPath();
          tc.ellipse(x, y, rr, rr * 0.55, 0, 0, TAU);
          tc.fill();
          tc.globalAlpha = 0.14;
          tc.fillStyle = '#fff';
          tc.beginPath();
          tc.ellipse(x - rr * 0.15, y - rr * 0.2, rr * 0.6, rr * 0.25, 0, 0, TAU);
          tc.fill();
        }
        tc.globalAlpha = 1;

        // Wildflowers, white and purple, fewer under the captions on the left.
        world(FL);
        for (let i = 0; i < 420; i++) {
          const x = x0 + r() * w;
          if (x < W * 0.32 && r() < 0.65) continue;
          const gy = groundY(x);
          const y = gy + 4 + (H - gy) * Math.pow(r(), 0.85);
          const v = (y - gy) / (H - gy + 1);
          const sz = (0.7 + 2.2 * v) * sc * (0.7 + 0.5 * r());
          const white = r() < 0.55;
          FL.c.fillStyle = white ? '#f5f1e8' : (r() < 0.5 ? '#8d6ec0' : '#a37ccf');
          FL.c.beginPath();
          FL.c.arc(x, y, sz, 0, TAU);
          FL.c.fill();
          if (sz > 1.2) {
            FL.c.fillStyle = white ? '#e8c34a' : '#5e4688';
            FL.c.beginPath();
            FL.c.arc(x, y, sz * 0.35, 0, TAU);
            FL.c.fill();
          }
        }

        // Hoarfrost: a pale veil and rimed blades.
        world(FR);
        FR.c.fillStyle = 'rgba(225,235,248,0.30)';
        FR.c.fillRect(x0, y0, w, H + 14 - y0);
        FR.c.strokeStyle = 'rgba(238,244,252,0.55)';
        FR.c.lineWidth = 0.7 * sc;
        FR.c.beginPath();
        for (let i = 0; i < 2600; i++) {
          const x = x0 + r() * w, gy = groundY(x);
          const y = gy + (H - gy) * Math.pow(r(), 0.75);
          const v = (y - gy) / (H - gy + 1);
          const len = (1.5 + 7 * v) * sc;
          FR.c.moveTo(x, y);
          FR.c.lineTo(x + (r() - 0.5) * len, y - len);
        }
        FR.c.stroke();

        // Snow patches that linger longest in the shade of the trees.
        const blobs = [];
        for (let i = 0; i < 28; i++) {
          let x, y;
          if (i % 2 === 0) {
            const t = G.trees[Math.floor(r() * G.trees.length)];
            x = t.x + (r() - 0.5) * t.w0 * 14;
            y = t.by + (r() - 0.3) * H * 0.03;
          } else {
            x = x0 + r() * w;
            const gy = groundY(x);
            y = gy + 6 + (H - gy) * Math.pow(r(), 0.9);
          }
          const v = clamp((y - G.hY) / (H - G.hY), 0, 1);
          const rx = (16 + 60 * r()) * (0.4 + v) * G.sc;
          const rad = new Float32Array(14);
          for (let k = 0; k < 14; k++) rad[k] = 0.7 + 0.45 * r();
          blobs.push({ x, y, rx, ry: rx * (0.2 + 0.2 * v), thr: r() * 0.72, rad });
        }
        Ls.blobs = blobs;
        Ls.ground = { M, TX, FL, FR, T };
      }

      /* ---------- Birches ---------- */

      function buildTrees() {
        const mk = (back) => {
          const trees = G.trees.filter((t) => t.back === back).sort((a, b) => a.by - b.by);
          let minX = Infinity, minY = Infinity;
          for (let i = 0; i < trees.length; i++) {
            minX = Math.min(minX, trees[i].x - trees[i].h * 0.32);
            minY = Math.min(minY, trees[i].by - trees[i].h);
          }
          const x0 = Math.max(-G.mg, minX), y0 = Math.max(-14, minY - 10);
          const base = layer(x0, y0, W + G.mg - x0, H + 14 - y0, G.sT);
          const grp = { base, T: sameAs(base), back, branches: [], dabs: [] };
          world(base);
          for (let i = 0; i < trees.length; i++) paintTree(base.c, trees[i], grp);
          // Pack the canopy dabs into typed arrays for the per-tint pass.
          const n = grp.dabs.length / 8;
          const D = { n, x: new Float32Array(n), y: new Float32Array(n), r: new Float32Array(n), rot: new Float32Array(n),
            rank: new Float32Array(n), turn: new Float32Array(n), fall: new Float32Array(n), tone: new Uint8Array(n),
            rad: new Float32Array(n), b: new Int8Array(n) };
          for (let i = 0; i < n; i++) {
            const o = i * 8, a = grp.dabs;
            D.x[i] = a[o]; D.y[i] = a[o + 1]; D.r[i] = a[o + 2]; D.rot[i] = a[o + 3];
            D.rank[i] = a[o + 4]; D.turn[i] = a[o + 5]; D.fall[i] = a[o + 6]; D.tone[i] = a[o + 7];
          }
          grp.D = D;
          grp.dabs = null;
          return grp;
        };
        Ls.back = mk(true);
        Ls.front = mk(false);
      }

      function paintTree(c, t, grp) {
        const r = rng(t.seed);
        const n = makeNoise(t.seed + 1);
        const h = t.h, w0 = t.w0, N = 40;
        const scT = clamp(w0 / 18, 0.45, 1.4);
        const ds = G.sc * (t.back ? 0.75 : 1);   // canopy dab scale
        const lean = (r() - 0.5) * 0.07, bend = (r() - 0.5) * 0.05;

        // Centre line and width.
        const lx = new Float32Array(N + 1), ly = new Float32Array(N + 1), lw = new Float32Array(N + 1);
        for (let i = 0; i <= N; i++) {
          const tt = i / N;
          lx[i] = t.x + lean * h * tt + bend * h * Math.sin(Math.PI * tt) + (n(tt * 4) - 0.5) * w0 * 0.6;
          ly[i] = t.by + 4 - (h + 4) * tt;
          lw[i] = w0 * (1 - 0.86 * Math.pow(tt, 0.9)) * (1 + 0.3 * (1 - sstep(0, 0.07, tt)));
        }
        const at = (tt) => {
          const f = clamp(tt, 0, 1) * N, i = Math.min(N - 1, Math.floor(f)), u = f - i;
          return [lerp(lx[i], lx[i + 1], u), lerp(ly[i], ly[i + 1], u), lerp(lw[i], lw[i + 1], u)];
        };

        // Branches first, so their junctions can be marked on the bark.
        const nb = 8 + Math.floor(r() * 5);
        let side = r() < 0.5 ? -1 : 1;
        const branches = [];
        const twigs = [];
        for (let k = 0; k < nb; k++) {
          const tt = 0.34 + 0.62 * (k + r() * 0.6) / nb;
          side = -side;
          const [px, py, pw] = at(tt);
          const ang = side * (0.5 + 0.45 * r() + 0.35 * (1 - tt));
          let len = h * (0.07 + 0.15 * (1 - tt * 0.75)) * (0.75 + 0.5 * r());
          if (tt > 0.9) len *= 0.6;
          const sx = px + side * pw * 0.35;
          const cx = sx + Math.sin(ang) * len * 0.45, cy = py - Math.cos(ang) * len * 0.65;
          const ex = sx + Math.sin(ang) * len, ey = py - Math.cos(ang) * len * 0.7 + len * 0.28;
          const pts = new Float32Array(18);
          for (let q = 0; q <= 8; q++) {
            const u = q / 8, iu = 1 - u;
            pts[q * 2] = iu * iu * sx + 2 * iu * u * cx + u * u * ex;
            pts[q * 2 + 1] = iu * iu * py + 2 * iu * u * cy + u * u * ey;
          }
          const wb = Math.max(0.8, pw * 0.32);
          branches.push({ pts, wb, side, tt, px, py, pw });
          grp.branches.push({ pts, wb });

          // Pendulous twigs hang from the outer part of each branch; the leaves sit along them.
          for (let q = 2; q <= 8; q += 2) {
            const bx = pts[q * 2], by = pts[q * 2 + 1];
            const count = 1 + (r() < 0.45 ? 1 : 0);
            for (let m = 0; m < count; m++) {
              const tl = h * (0.035 + 0.07 * r()) * (1.1 - tt * 0.4);
              const tx = bx + side * tl * (0.1 + 0.3 * r()) + (r() - 0.5) * tl * 0.2, ty = by + tl;
              const qx = bx + side * tl * 0.35, qy = by + tl * 0.05;
              twigs.push(bx, by, qx, qy, tx, ty);
              const dabs = 2 + Math.floor(tl / (10 * G.sc));
              for (let d = 1; d <= dabs; d++) {
                const u = d / dabs, iu = 1 - u;
                const dx = iu * iu * bx + 2 * iu * u * qx + u * u * tx + (r() - 0.5) * 5 * ds;
                const dy = iu * iu * by + 2 * iu * u * qy + u * u * ty + (r() - 0.5) * 5 * ds;
                pushDab(grp, r, dx, dy, (2.0 + 1.9 * r()) * ds, tt);
              }
            }
          }
          // A few leaves along the branch itself.
          for (let q = 4; q <= 8; q++) {
            pushDab(grp, r, pts[q * 2] + (r() - 0.5) * 6 * ds, pts[q * 2 + 1] + (r() - 0.6) * 6 * ds, (1.8 + 1.6 * r()) * ds, tt);
          }
        }
        // The crown: twigs from the very top of the trunk.
        for (let m = 0; m < 6; m++) {
          const [bx, by] = at(0.93 + 0.07 * r());
          const s = m % 2 ? 1 : -1, tl = h * (0.04 + 0.05 * r());
          const tx = bx + s * tl * 0.4, ty = by + tl * 0.8, qx = bx + s * tl * 0.4, qy = by - tl * 0.1;
          twigs.push(bx, by, qx, qy, tx, ty);
          for (let d = 1; d <= 4; d++) {
            const u = d / 4, iu = 1 - u;
            pushDab(grp, r, iu * iu * bx + 2 * iu * u * qx + u * u * tx + (r() - 0.5) * 5 * ds,
              iu * iu * by + 2 * iu * u * qy + u * u * ty + (r() - 0.5) * 5 * ds, (1.8 + 1.6 * r()) * ds, 1);
          }
        }

        // Trunk outline.
        const outline = new Path2D();
        outline.moveTo(lx[0] - lw[0] / 2, ly[0]);
        for (let i = 1; i <= N; i++) outline.lineTo(lx[i] - lw[i] / 2, ly[i]);
        for (let i = N; i >= 0; i--) outline.lineTo(lx[i] + lw[i] / 2, ly[i]);
        outline.closePath();

        // The body: round, lit from the right, in short slices each with its own gradient across.
        for (let i = 0; i < N; i++) {
          const xm = (lx[i] + lx[i + 1]) / 2, wm = (lw[i] + lw[i + 1]) / 2;
          const g = c.createLinearGradient(xm - wm / 2, 0, xm + wm / 2, 0);
          g.addColorStop(0, '#8e8a84');
          g.addColorStop(0.18, '#cfc9bd');
          g.addColorStop(0.5, '#f1ece2');
          g.addColorStop(0.78, '#fbf8f1');
          g.addColorStop(0.93, '#e3ddd1');
          g.addColorStop(1, '#a9a397');
          c.fillStyle = g;
          c.beginPath();
          c.moveTo(lx[i] - lw[i] / 2, ly[i] + 0.6);
          c.lineTo(lx[i + 1] - lw[i + 1] / 2, ly[i + 1] - 0.6);
          c.lineTo(lx[i + 1] + lw[i + 1] / 2, ly[i + 1] - 0.6);
          c.lineTo(lx[i] + lw[i] / 2, ly[i] + 0.6);
          c.closePath();
          c.fill();
        }

        c.save();
        c.clip(outline);
        // Black at the foot, rough and fissured, as old birch bark is.
        const baseH = h * (0.05 + 0.06 * r());
        c.fillStyle = '#1f1b15';
        c.beginPath();
        c.moveTo(lx[0] - w0 * 1.5, t.by + 6);
        for (let k = 0; k <= 10; k++) {
          const u = k / 10;
          c.lineTo(lx[0] + (u - 0.5) * w0 * 1.5, t.by - baseH * (0.4 + 0.6 * r()) * (k % 2 ? 1 : 0.6));
        }
        c.lineTo(lx[0] + w0 * 1.5, t.by + 6);
        c.closePath();
        c.fill();
        c.strokeStyle = 'rgba(207,200,186,0.4)';
        c.lineWidth = 0.8 * scT;
        c.beginPath();
        for (let k = 0; k < 7; k++) {
          const x = lx[0] + (r() - 0.5) * w0;
          c.moveTo(x, t.by);
          c.lineTo(x + (r() - 0.5) * 2, t.by - baseH * (0.3 + 0.6 * r()));
        }
        c.stroke();
        // The black marks: horizontal dashes bowing slightly round the trunk, more of them low down.
        const marks = Math.floor(h / 9);
        for (let k = 0; k < marks; k++) {
          const tt = Math.pow(r(), 1.15) * 0.9 + 0.04;
          const [x, y, wt] = at(tt);
          const long = tt < 0.3 && r() < 0.25;
          const half = wt * (long ? 0.55 : 0.12 + 0.4 * r());
          const cx = x + (r() - 0.5) * wt * (long ? 0.2 : 0.7);
          const th = (0.8 + 2.4 * r()) * scT * (long ? 1.4 : 1);
          c.globalAlpha = 0.75 + 0.2 * r();
          c.fillStyle = '#17150f';
          c.beginPath();
          c.moveTo(cx - half, y + th * 0.3);
          c.quadraticCurveTo(cx, y - th * 1.2, cx + half, y + th * 0.3);
          c.quadraticCurveTo(cx, y + th * 0.8, cx - half, y + th * 0.3);
          c.fill();
        }
        // Lenticels: fine grey lines.
        c.globalAlpha = 0.35;
        c.strokeStyle = '#5a544b';
        c.lineWidth = 0.6;
        c.beginPath();
        for (let k = 0; k < h / 4; k++) {
          const [x, y, wt] = at(0.05 + r() * 0.9);
          const cx = x + (r() - 0.5) * wt * 0.8, hl = wt * (0.03 + 0.08 * r());
          c.moveTo(cx - hl, y);
          c.lineTo(cx + hl, y);
        }
        c.stroke();
        // The dark "eyes" below each branch junction.
        c.globalAlpha = 0.85;
        c.fillStyle = '#17150f';
        for (let k = 0; k < branches.length; k++) {
          const b = branches[k];
          const jx = b.px + b.side * b.pw * 0.5, jy = b.py, w = b.pw;
          c.beginPath();
          c.moveTo(jx, jy - w * 0.12);
          c.lineTo(jx - b.side * w * 0.95, jy + w * 0.65);
          c.quadraticCurveTo(jx - b.side * w * 0.4, jy + w * 0.3, jx, jy + w * 0.42);
          c.closePath();
          c.fill();
        }
        c.restore();
        c.globalAlpha = 1;

        // Branches: dark and tapering, white for a short way out from the trunk.
        c.lineCap = 'round';
        for (let k = 0; k < branches.length; k++) {
          const b = branches[k], pts = b.pts;
          for (let q = 0; q < 8; q++) {
            c.beginPath();
            c.moveTo(pts[q * 2], pts[q * 2 + 1]);
            c.lineTo(pts[q * 2 + 2], pts[q * 2 + 3]);
            c.lineWidth = b.wb * (1 - (q / 8) * 0.8);
            c.strokeStyle = '#2b2420';
            c.stroke();
          }
          for (let q = 0; q < 3; q++) {
            c.beginPath();
            c.moveTo(pts[q * 2], pts[q * 2 + 1]);
            c.lineTo(pts[q * 2 + 2], pts[q * 2 + 3]);
            c.lineWidth = b.wb * (1 - (q / 8) * 0.8) * 0.6;
            c.strokeStyle = '#d6cfc2';
            c.stroke();
          }
        }
        c.globalAlpha = 0.75;
        c.strokeStyle = '#3a2f27';
        c.lineWidth = clamp(0.7 * scT, 0.5, 1.1);
        c.beginPath();
        for (let k = 0; k < twigs.length; k += 6) {
          c.moveTo(twigs[k], twigs[k + 1]);
          c.quadraticCurveTo(twigs[k + 2], twigs[k + 3], twigs[k + 4], twigs[k + 5]);
        }
        c.stroke();
        c.globalAlpha = 1;
      }

      // One leaf dab: position, size, rotation, when it unfolds (rank), when it turns gold, when it falls.
      function pushDab(grp, r, x, y, rad, tt) {
        const turn = 0.50 + r() * 0.12 - (tt > 0.85 ? 0.015 : 0);
        const fall = clamp(0.6 * ((turn - 0.5) / 0.12) + 0.4 * r(), 0, 1);
        grp.dabs.push(x, y, rad, r() * Math.PI, r() * 0.88, turn, fall, r() < 0.45 ? 1 : 0);
      }

      /* ---------- The house ----------
         The owner's home on the rise, the same house as in the hero's forest, both laid out from the same
         photograph: a white Norwegian house of vertical boards and battens under a steep roof of red
         pantiles, gabled at both ends, a red-rendered chimney astride the ridge, and the entrance in the
         middle of the long side, in a cross gable turned to us. The house is symmetric about that gable: the
         upper floor is inside the roof, so the main eave sits low, just above the one window of the front
         wall on each side of it; the gable is a full-height wall with two windows side by side up under its
         peak, and below them a window to the left and the glazed double door to the right, the lamp between
         them, over a landing and two steps down to the flagstone terrace, where a table and two chairs stand
         on the lawn. Every window has one cross, four panes a little taller than wide. It is laid out in
         metres and projected a little from the front left (what lies farther back moves up and to the left),
         which is what makes the left half look the longer. What never changes is painted once
         here, into a few canvases: the house itself, its lamp-lit panes for the dark months, the leaves that
         lie on it in autumn, and its snow in two depths, a dusting and the full blanket, so that tint() can
         let the winter build on it by p. */

      const KA = 0.38; // screen metres leftwards per metre of depth
      const KV = 0.16; // screen metres upwards per metre of depth

      function buildHouse() {
        const Hs = G.house, { cx, yb, m } = Hs;
        const base = layer(cx - 15.5 * m, yb - 11.4 * m, 26 * m, 14.2 * m, G.sT);
        const glow = sameAs(base), leaves = sameAs(base), dust = sameAs(base), drift = sameAs(base), T = sameAs(base);
        const fine = m * G.sT >= 8;  // battens, muntins and tile columns only where they are more than a pixel apart
        const hair = Math.max(0.5 / G.sT, m * 0.04);
        const X = (x, a) => cx + (x - KA * a) * m;
        const Y = (y, a) => yb - (y + KV * a) * m;
        // A wall as a mapping from its own two coordinates to the screen: a wall facing us at depth a is
        // reached along x, the left end wall along its depth, so what is drawn on the end wall comes out
        // leaning and foreshortened as the projection foreshortens the wall itself.
        const front = (a) => (h, y) => [X(h, a), Y(y, a)];
        const end = (x) => (h, y) => [X(x, h), Y(y, h)];
        const r = rng(4040);
        const C = {
          wall: '#f3eee6', wallWarm: '#f8e8d4', wallShade: '#b6acba', board: '#c6bcb2', trim: '#ffffff',
          roof: '#b2452b', roofLit: '#dc6c40', roofLine: '#6a281a', chimney: '#bc5536', chimneyShade: '#7d3826',
          glass: ['#a3b7ca', '#6f8399'], muntin: '#f6f2ea', stone: '#b3ac9f', stoneLight: '#cdc6b8', stoneLine: '#89827a',
          furniture: '#48404a', lawn: '#9fbb6a',
          pane: ['#ffe4aa', '#ffb75f'], paneDim: ['#dcac6c', '#b27c40'], muntinLit: '#6e4420', lamp: '#ffd98a', glowRgb: [255, 184, 106],
          snow: '#f2f5fa', snowShade: '#c6d0e2',
        };
        const golds = ['#d9a441', '#c4852e', '#e8c15a', '#b86b2a'];

        let c = null;
        const path = (pts) => {
          c.beginPath();
          for (let i = 0; i < pts.length; i++) {
            const q = pts[i];
            if (i === 0) c.moveTo(X(q[0], q[2]), Y(q[1], q[2])); else c.lineTo(X(q[0], q[2]), Y(q[1], q[2]));
          }
          c.closePath();
        };
        const line = (x0, y0, a0, x1, y1, a1) => {
          c.beginPath();
          c.moveTo(X(x0, a0), Y(y0, a0));
          c.lineTo(X(x1, a1), Y(y1, a1));
          c.stroke();
        };
        // A rectangle on a wall, h0..h1 along it and y0..y1 up it, as a path to fill.
        const quad = (at, h0, y0, h1, y1) => {
          const p0 = at(h0, y0), p1 = at(h1, y0), p2 = at(h1, y1), p3 = at(h0, y1);
          c.beginPath();
          c.moveTo(p0[0], p0[1]);
          c.lineTo(p1[0], p1[1]);
          c.lineTo(p2[0], p2[1]);
          c.lineTo(p3[0], p3[1]);
          c.closePath();
        };
        const battens = (x0, x1, a, y0, y1) => {
          if (!fine) return;
          c.strokeStyle = C.board;
          c.lineWidth = hair;
          c.globalAlpha = 0.3;
          for (let x = x0 + 0.3; x < x1 - 0.05; x += 0.3) line(x, y0, a, x, y1, a);
          c.globalAlpha = 1;
        };

        // The roof slopes, as quads along the eaves and back up to the ridge, shared by every canvas. The
        // gable's eave is higher than the main one, so its left slope runs back over the main roof until the
        // main slope has climbed to its height, and from there the two meet in the valley up to the ridge.
        const mainSlope = [[-9.4, 3.4, -0.45], [9.4, 3.4, -0.45], [9.4, 8.3, 4.5], [-9.4, 8.3, 4.5]];
        const wingSlope = [[-3.45, 5.2, -3.4], [-3.45, 5.2, 1.37], [0, 8.3, 4.5], [0, 8.3, -3.4]];
        const quadPts = (q) => q.map((v) => [X(v[0], v[2]), Y(v[1], v[2])]);
        const roofPath = new Path2D();
        for (const q of [mainSlope, wingSlope]) {
          const pts = quadPts(q);
          roofPath.moveTo(pts[0][0], pts[0][1]);
          for (let i = 1; i < 4; i++) roofPath.lineTo(pts[i][0], pts[i][1]);
          roofPath.closePath();
        }
        Hs.roofPath = roofPath;
        Hs.lawn = [X(0, -3), Y(0, -3), 12.5 * m, 1.6 * m];

        // The windows: cols x rows of panes on the wall `at`, h0..h1 along it and y0..y1 up it. Each goes into
        // the house (white frame, sky in the glass, white muntins, a white sill) and into the glow canvas
        // (lamp-lit panes, dark muntins, a warm spill on the boards round it), and is noted for the halo the
        // frame draws. Everything is a quad on the wall, so on the end wall the whole window leans with it.
        const win = [];
        const casement = (h0, y0, h1, y1, at, cols, rows, dim) => {
          const f = 0.1, p0 = at(h0, y0), p1 = at(h1, y0), p2 = at(h1, y1);
          const gw = Math.hypot(p1[0] - p0[0], p1[1] - p0[1]), gh = p0[1] - p2[1];
          const ccx = (p0[0] + p2[0]) * 0.5, ccy = (p0[1] + p2[1]) * 0.5;
          const sill = Math.max(hair / m, 0.09);
          for (let pass = 0; pass < 2; pass++) {
            c = pass ? glow.c : base.c;
            if (pass) {
              const rad = Math.max(gw, gh) * 1.3;
              const sg = c.createRadialGradient(ccx, ccy, 0, ccx, ccy, rad);
              sg.addColorStop(0, css(C.glowRgb, dim ? 0.12 : 0.26));
              sg.addColorStop(1, css(C.glowRgb, 0));
              c.fillStyle = sg;
              c.fillRect(ccx - rad, ccy - rad, rad * 2, rad * 2);
            } else {
              c.fillStyle = C.trim;
              quad(at, h0 - f, y0 - f, h1 + f, y1 + f);
              c.fill();
            }
            const pane = pass ? (dim ? C.paneDim : C.pane) : C.glass;
            const pg = c.createLinearGradient(0, p2[1], 0, p0[1]);
            pg.addColorStop(0, pane[0]);
            pg.addColorStop(1, pane[1]);
            c.fillStyle = pg;
            quad(at, h0, y0, h1, y1);
            c.fill();
            if (fine) {
              c.strokeStyle = pass ? C.muntinLit : C.muntin;
              c.lineWidth = Math.max(hair, 0.05 * m);
              c.globalAlpha = pass ? 0.65 : 0.9;
              c.beginPath();
              for (let i = 1; i < cols; i++) {
                const h = h0 + ((h1 - h0) * i) / cols, q0 = at(h, y0), q1 = at(h, y1);
                c.moveTo(q0[0], q0[1]);
                c.lineTo(q1[0], q1[1]);
              }
              for (let j = 1; j < rows; j++) {
                const y = y0 + ((y1 - y0) * j) / rows, q0 = at(h0, y), q1 = at(h1, y);
                c.moveTo(q0[0], q0[1]);
                c.lineTo(q1[0], q1[1]);
              }
              c.stroke();
              c.globalAlpha = 1;
            }
            if (!pass) {
              c.fillStyle = C.trim;
              quad(at, h0 - 0.18, y0 - f - sill, h1 + 0.18, y0 - f);
              c.fill();
            }
          }
          win.push([ccx, ccy, Math.max(gw, gh) * 1.8, dim ? 0.45 : 1]);
          // The sill's snow: a dusting first, a thicker line later, when a line settles on the frame's top too.
          c = dust.c;
          c.fillStyle = C.snow;
          quad(at, h0 - 0.18, y0 - f - 0.04, h1 + 0.18, y0 - f + Math.max(hair / m, 0.06));
          c.fill();
          c = drift.c;
          c.fillStyle = C.snow;
          quad(at, h0 - 0.2, y0 - f - 0.06, h1 + 0.2, y0 - f + Math.max(hair / m, 0.16));
          c.fill();
          quad(at, h0 - f, y1 + f - 0.02, h1 + f, y1 + f + 0.08);
          c.fill();
        };

        // A roof slope in the house canvas: pantiles reddening towards the right, the courses as lines across,
        // the columns of tiles up it. Its snow goes into the two snow canvases: a dusting that keeps the
        // courses, and the blanket, stopping short of the eaves where a course of red still shows.
        const slope = (q, lightK) => {
          const [b0, b1, t1, t0] = quadPts(q);
          const px = (A, B, t) => A[0] + (B[0] - A[0]) * t, py = (A, B, t) => A[1] + (B[1] - A[1]) * t;
          const outline = () => {
            c.beginPath();
            c.moveTo(b0[0], b0[1]);
            c.lineTo(b1[0], b1[1]);
            c.lineTo(t1[0], t1[1]);
            c.lineTo(t0[0], t0[1]);
            c.closePath();
          };
          c = base.c;
          outline();
          const xl = Math.min(b0[0], t0[0]), xr = Math.max(b1[0], t1[0]);
          const rg = c.createLinearGradient(xl, 0, xr, 0);
          rg.addColorStop(0, C.roof);
          rg.addColorStop(1, css(mix(tmpA, [178, 69, 43], [220, 108, 64], lightK)));
          c.fillStyle = rg;
          c.fill();
          const n = fine ? 12 : 5;
          c.strokeStyle = C.roofLine;
          c.lineWidth = hair;
          c.globalAlpha = 0.4;
          c.beginPath();
          for (let i = 1; i < n; i++) {
            const t = i / n;
            c.moveTo(px(b0, t0, t), py(b0, t0, t));
            c.lineTo(px(b1, t1, t), py(b1, t1, t));
          }
          c.stroke();
          if (fine) {
            c.globalAlpha = 0.14;
            c.beginPath();
            const len = Math.hypot(b1[0] - b0[0], b1[1] - b0[1]);
            const nc = Math.floor(len / (0.3 * m));
            for (let i = 1; i < nc; i++) {
              const u = i / nc;
              c.moveTo(px(b0, b1, u), py(b0, b1, u));
              c.lineTo(px(t0, t1, u), py(t0, t1, u));
            }
            c.stroke();
          }
          c.globalAlpha = 1;
          c = dust.c;
          outline();
          c.fillStyle = C.snow;
          c.globalAlpha = 0.32;
          c.fill();
          c.globalAlpha = 1;
          c = drift.c;
          c.beginPath();
          const nb = 9;
          for (let i = 0; i <= nb; i++) {
            const u = i / nb;
            const t = 0.1 + 0.07 * r();
            c.lineTo(px(b0, b1, u) + (px(t0, t1, u) - px(b0, b1, u)) * t, py(b0, b1, u) + (py(t0, t1, u) - py(b0, b1, u)) * t);
          }
          c.lineTo(t1[0], t1[1]);
          c.lineTo(t0[0], t0[1]);
          c.closePath();
          const sg = c.createLinearGradient(0, Math.min(t0[1], t1[1]), 0, Math.max(b0[1], b1[1]));
          sg.addColorStop(0, C.snow);
          sg.addColorStop(1, C.snowShade);
          c.fillStyle = sg;
          c.fill();
        };

        for (const L of [base, glow, leaves, dust, drift]) world(L);

        // The terrace: flagstones along the whole front, out past the gable, where the chairs stand.
        c = base.c;
        c.lineCap = 'butt';
        c.fillStyle = C.stone;
        path([[-8, 0, 0], [8, 0, 0], [8, 0, -6.5], [-8, 0, -6.5]]);
        c.fill();
        if (fine) {
          c.strokeStyle = C.stoneLine;
          c.lineWidth = hair;
          c.globalAlpha = 0.45;
          for (let x = -7.4; x < 8; x += 0.6) line(x, 0, 0, x, 0, -6.5);
          for (let a = -0.6; a > -6.5; a -= 0.6) line(-8, 0, a, 8, 0, a);
          c.globalAlpha = 1;
        }
        c = drift.c;
        c.fillStyle = C.snow;
        path([[-8.3, 0, 0.2], [8.3, 0, 0.2], [8.3, 0, -6.9], [-8.3, 0, -6.9]]);
        c.fill();

        // The main block, long and low, the same length each side of the gable. Its left end wall is in
        // shade, with a window up in the gable and one on the ground floor towards the back, and the railing
        // of the small deck along its foot; the right end wall is hidden by the projection apart from its
        // verge. The front is white under the low eave, with one window in the middle of each half.
        c = base.c;
        c.fillStyle = C.wallShade;
        path([[-9, 0, 0], [-9, 0, 9], [-9, 3.4, 9], [-9, 8.3, 4.5], [-9, 3.4, 0]]);
        c.fill();
        casement(4.0, 4.6, 5.0, 5.9, end(-9), 2, 2, true);
        casement(5.6, 1.0, 6.8, 2.4, end(-9), 2, 2, false);
        c = base.c;
        c.strokeStyle = C.trim;
        c.lineWidth = Math.max(hair, 0.08 * m);
        line(-9.9, 1.0, 0.8, -9.9, 1.0, 8.2);
        if (fine) {
          c.lineWidth = Math.max(hair, 0.05 * m);
          for (let a = 0.8; a <= 8.2; a += 0.925) line(-9.9, 0.1, a, -9.9, 1.0, a);
        }
        const wg = c.createLinearGradient(X(-9, 0), 0, X(9, 0), 0);
        wg.addColorStop(0, C.wall);
        wg.addColorStop(1, C.wallWarm);
        c.fillStyle = wg;
        path([[-9, 0, 0], [9, 0, 0], [9, 3.4, 0], [-9, 3.4, 0]]);
        c.fill();
        battens(-9, 9, 0, 0, 3.4);
        casement(-6.6, 1.0, -5.5, 2.4, front(0), 2, 2, false);
        casement(5.5, 1.0, 6.6, 2.4, front(0), 2, 2, false);

        slope(mainSlope, 1);
        // The fascia along the eave, the bargeboards of the left gable, an inverted V seen from the side, and
        // the front verge of the right one, all that shows of it.
        c = base.c;
        c.strokeStyle = C.trim;
        c.lineWidth = Math.max(hair, 0.2 * m);
        line(-9.4, 3.45, -0.45, 9.4, 3.45, -0.45);
        c.lineWidth = Math.max(hair, 0.24 * m);
        line(-9.4, 3.35, -0.45, -9.4, 8.4, 4.5);
        line(-9.4, 8.4, 4.5, -9.4, 3.35, 9.45);
        line(9.4, 3.35, -0.45, 9.4, 8.4, 4.5);

        // The chimney, red-rendered, astride the ridge with a thin cap; the smoke rises from its top. Its
        // shaded side stops at the ridge line, where the back slope hides the rest of it.
        c.fillStyle = C.chimneyShade;
        path([[-5.3, 7.9, 4.1], [-5.3, 9.9, 4.1], [-5.3, 9.9, 4.9], [-5.3, 8.3, 4.5]]);
        c.fill();
        c.fillStyle = C.chimney;
        path([[-5.3, 7.9, 4.1], [-4.5, 7.9, 4.1], [-4.5, 9.9, 4.1], [-5.3, 9.9, 4.1]]);
        c.fill();
        c.fillStyle = C.trim;
        path([[-5.42, 9.9, 4.0], [-4.38, 9.9, 4.0], [-4.38, 10.05, 4.0], [-5.42, 10.05, 4.0]]);
        c.fill();
        for (const L of [dust, drift]) {
          c = L.c;
          c.fillStyle = C.snow;
          path([[-5.45, 9.9, 4.0], [-4.35, 9.9, 4.0], [-4.35, L === dust ? 10.1 : 10.3, 4.0], [-5.45, L === dust ? 10.1 : 10.3, 4.0]]);
          c.fill();
        }
        Hs.chx = X(-4.9, 4.3);
        Hs.chy = Y(10.05, 4.3);

        // The cross gable: its left wall in shade, which the main roof simply dies into, its left slope a
        // narrow red face with a fascia along its eave, then the gable itself: the two windows up under the
        // peak, the window and the glazed double door below with the lamp between them, and white bargeboards
        // along the verges.
        c = base.c;
        c.fillStyle = C.wallShade;
        path([[-3, 0, -3], [-3, 0, 0], [-3, 5.2, 0], [-3, 5.2, -3]]);
        c.fill();
        slope(wingSlope, 0.35);
        c = base.c;
        c.strokeStyle = C.trim;
        c.lineWidth = Math.max(hair, 0.16 * m);
        line(-3.45, 5.25, -3.4, -3.45, 5.25, 1.37);
        const fg = c.createLinearGradient(X(-3, -3), 0, X(3, -3), 0);
        fg.addColorStop(0, C.wall);
        fg.addColorStop(1, C.wallWarm);
        c.fillStyle = fg;
        path([[-3, 0, -3], [3, 0, -3], [3, 5.2, -3], [0, 8.3, -3], [-3, 5.2, -3]]);
        c.fill();
        battens(-3, 3, -3, 0, 5.2);
        if (fine) {
          c.strokeStyle = C.board;
          c.lineWidth = hair;
          c.globalAlpha = 0.3;
          for (let x = -2.7; x < 2.9; x += 0.3) line(x, 5.2, -3, x, 8.3 - 1.033 * Math.abs(x), -3);
          c.globalAlpha = 1;
        }
        casement(-1.45, 5.4, -0.45, 6.6, front(-3), 2, 2, false);
        casement(0.45, 5.4, 1.45, 6.6, front(-3), 2, 2, true);
        casement(-2.3, 1.0, -1.2, 2.4, front(-3), 2, 2, false);
        // The double door: a white surround, then two leaves glazed over most of their height, a rail across
        // each, so that by night they are lit like the windows.
        c = base.c;
        c.fillStyle = C.trim;
        path([[-0.05, 0.45, -3], [2.05, 0.45, -3], [2.05, 2.65, -3], [-0.05, 2.65, -3]]);
        c.fill();
        casement(0.15, 0.5, 0.95, 2.45, front(-3), 1, 2, false);
        casement(1.05, 0.5, 1.85, 2.45, front(-3), 1, 2, false);
        c = base.c;
        c.strokeStyle = C.trim;
        c.lineWidth = Math.max(hair, 0.26 * m);
        line(-3.55, 5.1, -3.45, 0, 8.4, -3.45);
        line(0, 8.4, -3.45, 3.55, 5.1, -3.45);
        c.strokeStyle = C.roofLine;
        c.lineWidth = hair;
        c.globalAlpha = 0.35;
        line(-3.55, 4.95, -3.45, 0, 8.25, -3.45);
        line(0, 8.25, -3.45, 3.55, 4.95, -3.45);
        c.globalAlpha = 1;
        // Snow along the top of the bargeboards.
        c = drift.c;
        c.strokeStyle = C.snow;
        c.lineWidth = Math.max(hair, 0.18 * m);
        line(-3.55, 5.25, -3.45, 0, 8.55, -3.45);
        line(0, 8.55, -3.45, 3.55, 5.25, -3.45);

        // The landing and two steps down to the terrace before the door, and the lamp on the wall left of it.
        const step = (y, a0, a1, ySide) => {
          c = base.c;
          c.fillStyle = C.stoneLight;
          path([[-0.45, y, a0], [2.45, y, a0], [2.45, y, a1], [-0.45, y, a1]]);
          c.fill();
          c.fillStyle = C.stoneLine;
          path([[-0.45, y, a1], [2.45, y, a1], [2.45, ySide, a1], [-0.45, ySide, a1]]);
          c.fill();
          c = drift.c;
          c.fillStyle = C.snow;
          path([[-0.5, y + 0.1, a0], [2.5, y + 0.1, a0], [2.5, y + 0.1, a1], [-0.5, y + 0.1, a1]]);
          c.fill();
          c = dust.c;
          c.fillStyle = C.snow;
          c.globalAlpha = 0.6;
          path([[-0.45, y, a0], [2.45, y, a0], [2.45, y, a1], [-0.45, y, a1]]);
          c.fill();
          c.globalAlpha = 1;
        };
        step(0.45, -3, -4.1, 0.22);
        step(0.22, -4.1, -4.8, 0);
        c = base.c;
        c.fillStyle = C.furniture;
        c.fillRect(X(-0.57, -3), Y(2.3, -3), 0.14 * m, 0.22 * m);
        c = glow.c;
        c.fillStyle = C.lamp;
        c.beginPath();
        c.arc(X(-0.5, -3), Y(2.2, -3), Math.max(1 / G.sT, 0.11 * m), 0, TAU);
        c.fill();
        win.push([X(-0.5, -3), Y(2.2, -3), 0.5 * m, 0.5]);

        // The table and its two chairs on the terrace, capped with snow in winter.
        const seat = (x, a) => {
          c = base.c;
          c.fillStyle = C.furniture;
          c.beginPath();
          c.ellipse(X(x, a), Y(0.45, a), 0.3 * m, 0.11 * m, 0, 0, TAU);
          c.fill();
          c.fillRect(X(x - 0.27, a), Y(1.0, a), 0.54 * m, 0.5 * m);
          c.fillRect(X(x - 0.22, a), Y(0.45, a), 0.06 * m, 0.45 * m);
          c.fillRect(X(x + 0.16, a), Y(0.45, a), 0.06 * m, 0.45 * m);
          c = drift.c;
          c.fillStyle = C.snow;
          c.fillRect(X(x - 0.27, a), Y(1.08, a), 0.54 * m, 0.1 * m);
          c = dust.c;
          c.fillStyle = C.snow;
          c.fillRect(X(x - 0.27, a), Y(1.04, a), 0.54 * m, 0.05 * m);
        };
        seat(-6.9, -4.6);
        seat(-4.7, -4.6);
        c = base.c;
        c.fillStyle = C.furniture;
        c.fillRect(X(-5.83, -4.6), Y(0.7, -4.6), 0.06 * m, 0.7 * m);
        c.beginPath();
        c.ellipse(X(-5.8, -4.6), Y(0.72, -4.6), 0.5 * m, 0.17 * m, 0, 0, TAU);
        c.fill();
        for (const L of [dust, drift]) {
          c = L.c;
          c.fillStyle = C.snow;
          c.beginPath();
          c.ellipse(X(-5.8, -4.6), Y(L === dust ? 0.76 : 0.82, -4.6), 0.46 * m, L === dust ? 0.1 * m : 0.15 * m, 0, 0, TAU);
          c.fill();
        }
        // Snow banked along the foot of the walls, in the blanket only.
        c = drift.c;
        c.fillStyle = C.snow;
        path([[-9, 0.3, 0], [-3, 0.3, 0], [-3, 0.3, -3], [3, 0.3, -3], [3, 0.3, 0], [9, 0.3, 0],
          [9.2, 0, -0.2], [3.2, 0, -0.2], [3.2, 0, -3.2], [-3.2, 0, -3.2], [-3.2, 0, -0.2], [-9.2, 0, -0.2]]);
        c.fill();

        // Autumn leaves, lying on the terrace, the lawn and the lower courses of the roof.
        c = leaves.c;
        for (let i = 0; i < 90; i++) {
          let x, y;
          if (i < 30) {
            // On the roof: more of them low on the slopes and in the valley by the gable.
            const onWing = i % 4 === 0;
            const u = r(), t = Math.pow(r(), 2.2) * 0.6;
            const q = quadPts(onWing ? wingSlope : mainSlope);
            const bx = q[0][0] + (q[1][0] - q[0][0]) * u, by = q[0][1] + (q[1][1] - q[0][1]) * u;
            const tx = q[3][0] + (q[2][0] - q[3][0]) * u, ty = q[3][1] + (q[2][1] - q[3][1]) * u;
            x = bx + (tx - bx) * t;
            y = by + (ty - by) * t;
          } else if (i < 65) {
            const ax = -8 + 16 * r(), aa = -6.5 * r();
            if (ax > -3 && ax < 3 && aa > -3) continue;
            x = X(ax, aa);
            y = Y(0, aa);
          } else {
            const ang = r() * TAU, rr = Math.sqrt(r());
            x = Hs.lawn[0] + Math.cos(ang) * Hs.lawn[2] * rr;
            y = Hs.lawn[1] + Math.sin(ang) * Hs.lawn[3] * rr;
          }
          c.fillStyle = golds[i & 3];
          c.globalAlpha = 0.75 + 0.25 * r();
          c.beginPath();
          c.ellipse(x, y, (0.14 + 0.1 * r()) * m, (0.07 + 0.05 * r()) * m, r() * Math.PI, 0, TAU);
          c.fill();
        }
        c.globalAlpha = 1;

        Hs.win = win;
        // Light on the ground before the ground-floor windows and the door: centre, radii, strength. The
        // end wall's window lays a fainter one on the grass beyond the deck.
        Hs.pools = [
          [X(-6.05, -1.9), Y(0, -1.9), 2.3 * m, 0.7 * m, 0.3], [X(6.05, -1.9), Y(0, -1.9), 2.3 * m, 0.7 * m, 0.3],
          [X(-1.75, -4.9), Y(0, -4.9), 2.3 * m, 0.7 * m, 0.3], [X(1.0, -5.8), Y(0, -5.8), 3.0 * m, 1.0 * m, 0.36],
          [X(-10.8, 6.2), Y(0, 6.2), 1.8 * m, 0.55 * m, 0.16],
        ];
        Ls.house = { base, glow, leaves, dust, drift, T };
      }

      /* ---------- Particles ---------- */

      let snow = null, leaves = null, birds = null, motes = null, smoke = null;

      function initParticles() {
        const r = rng(99);
        snow = SNOW_N.map((n, li) => {
          const o = { n, x: new Float32Array(n), y: new Float32Array(n), sp: new Float32Array(n), ph: new Float32Array(n),
            sz: new Float32Array(n), rank: new Float32Array(n), a: new Float32Array(n) };
          for (let i = 0; i < n; i++) {
            o.x[i] = r() * W;
            o.y[i] = r() * H;
            o.sp[i] = SNOW_SPEED[li] * (0.8 + 0.4 * r()) * G.sc;
            o.ph[i] = r() * TAU;
            o.sz[i] = SNOW_SIZE[li] * (0.75 + 0.6 * r()) * G.sc;
            o.rank[i] = r();
            o.a[i] = o.rank[i] < S.snowfall ? 1 : 0;
          }
          return o;
        });
        const nl = LEAF_N;
        leaves = { n: nl, x: new Float32Array(nl), y: new Float32Array(nl), vy: new Float32Array(nl), rot: new Float32Array(nl),
          spin: new Float32Array(nl), sz: new Float32Array(nl), ph: new Float32Array(nl), rank: new Float32Array(nl),
          a: new Float32Array(nl), landY: new Float32Array(nl), alive: new Uint8Array(nl), landed: new Uint8Array(nl),
          col: new Uint8Array(nl), live: 0 };
        for (let i = 0; i < nl; i++) {
          leaves.rank[i] = r();
          leaves.col[i] = Math.floor(r() * 3);
          leaves.ph[i] = r() * TAU;
          leaves.sz[i] = (2.4 + 2.4 * r()) * G.sc;
        }
        const nb = BIRD_N;
        birds = { n: nb, x: new Float32Array(nb), y: new Float32Array(nb), sp: new Float32Array(nb), ph: new Float32Array(nb),
          sz: new Float32Array(nb), rank: new Float32Array(nb), a: new Float32Array(nb) };
        const flockX = r() * W, flockY = H * (0.31 + 0.06 * r());
        for (let i = 0; i < nb; i++) {
          birds.x[i] = flockX + (r() - 0.5) * W * 0.12;
          birds.y[i] = flockY + (r() - 0.5) * H * 0.06;
          birds.sp[i] = (11 + 4 * r()) * G.sc;
          birds.ph[i] = r() * TAU;
          birds.sz[i] = (2.6 + 1.6 * r()) * G.sc;
          birds.rank[i] = r();
        }
        const nm = MOTE_N;
        motes = { n: nm, x: new Float32Array(nm), y: new Float32Array(nm), ph: new Float32Array(nm), sz: new Float32Array(nm),
          rank: new Float32Array(nm), a: new Float32Array(nm), sp: new Float32Array(nm) };
        for (let i = 0; i < nm; i++) {
          motes.x[i] = W * (0.3 + 0.7 * r());
          motes.y[i] = H * (0.25 + 0.6 * r());
          motes.ph[i] = r() * TAU;
          motes.sz[i] = (0.8 + 1.3 * r()) * G.sc;
          motes.rank[i] = r();
          motes.sp[i] = (4 + 6 * r()) * G.sc;
        }
        smoke = { n: SMOKE_N, age: new Float32Array(SMOKE_N), ph: new Float32Array(SMOKE_N), life: 7 };
        for (let i = 0; i < SMOKE_N; i++) {
          smoke.age[i] = (i / SMOKE_N) * smoke.life;
          smoke.ph[i] = r() * TAU;
        }
      }

      const approach = (a, target, rate) => (a < target ? Math.min(target, a + rate) : Math.max(target, a - rate));

      function respawnLeaf(i) {
        const D = (Math.random() < 0.7 ? Ls.front : Ls.back).D;
        const o = leaves;
        if (D.n > 0) {
          const k = Math.floor(Math.random() * D.n);
          o.x[i] = D.x[k];
          o.y[i] = D.y[k];
        } else {
          o.x[i] = W * (0.5 + 0.5 * Math.random());
          o.y[i] = H * (0.15 + 0.3 * Math.random());
        }
        o.vy[i] = (16 + 18 * Math.random()) * G.sc;
        o.rot[i] = Math.random() * TAU;
        o.spin[i] = (Math.random() - 0.5) * 3;
        o.landY[i] = Math.min(H + 10, groundY(o.x[i]) + H * (0.02 + 0.16 * Math.random()));
        o.alive[i] = 1;
        o.landed[i] = 0;
        o.a[i] = 0;
      }

      function stepParticles(dt) {
        const t = time;
        // Snow: each flake fades in or out by its rank against the snowfall, and falls with a slow sway.
        const amt = S.snowfall;
        for (let li = 0; li < 3; li++) {
          const o = snow[li];
          const sway = SNOW_SWAY[li] * G.sc, drift = SNOW_DRIFT[li] * G.sc;
          for (let i = 0; i < o.n; i++) {
            o.a[i] = approach(o.a[i], o.rank[i] < amt ? 1 : 0, dt * 0.8);
            o.y[i] += o.sp[i] * dt;
            o.x[i] += (Math.cos(t * 0.7 + o.ph[i]) * sway + drift) * dt;
            if (o.y[i] > H + 6) { o.y[i] = -6; o.x[i] = Math.random() * W; }
            if (o.x[i] < -8) o.x[i] += W + 16; else if (o.x[i] > W + 8) o.x[i] -= W + 16;
          }
        }
        // Leaves: they let go of the canopy, flutter down drifting left with the wind, lie a moment, fade.
        const la = S.leavesFalling, o = leaves, gust = Math.sin(t * 0.15) * 10 * G.sc;
        let live = 0;
        for (let i = 0; i < o.n; i++) {
          if (!o.alive[i]) {
            if (o.rank[i] < la && Math.random() < dt * 0.6) respawnLeaf(i);
            else continue;
          }
          live++;
          if (!o.landed[i]) {
            o.y[i] += o.vy[i] * dt;
            o.x[i] += (-14 * G.sc + gust + Math.cos(t * 1.7 + o.ph[i]) * 22 * G.sc) * dt;
            o.rot[i] += o.spin[i] * dt;
            if (o.y[i] >= o.landY[i] || o.x[i] < -20) o.landed[i] = 1;
          }
          const want = !o.landed[i] && o.rank[i] < la + 0.1 ? 1 : 0;
          o.a[i] = approach(o.a[i], want, dt * (want ? 2.5 : 0.9));
          if (!want && o.a[i] <= 0) o.alive[i] = 0;
        }
        o.live = live;
        // Birds drift across far away above the lake.
        const ba = S.birds;
        for (let i = 0; i < birds.n; i++) {
          birds.a[i] = approach(birds.a[i], birds.rank[i] < ba ? 1 : 0, dt * 0.5);
          birds.x[i] += birds.sp[i] * dt;
          birds.y[i] += Math.sin(t * 0.3 + birds.ph[i]) * 1.5 * dt;
          if (birds.x[i] > W + 30) birds.x[i] -= W + 60;
        }
        // Birch seeds and motes hang in the summer light.
        const ma = S.seeds;
        for (let i = 0; i < motes.n; i++) {
          motes.a[i] = approach(motes.a[i], motes.rank[i] < ma ? 1 : 0, dt * 0.5);
          motes.x[i] += (-motes.sp[i] + Math.cos(t * 0.4 + motes.ph[i]) * 6 * G.sc) * dt;
          motes.y[i] += Math.sin(t * 0.5 + motes.ph[i] * 1.3) * 5 * G.sc * dt;
          if (motes.x[i] < W * 0.2) motes.x[i] += W * 0.85;
        }
        for (let i = 0; i < smoke.n; i++) {
          smoke.age[i] += dt;
          if (smoke.age[i] > smoke.life) smoke.age[i] -= smoke.life;
        }
      }

      /* ---------- Tint: everything that depends on p and the theme ---------- */

      function deriveSun() {
        S.sunX = S.sunXf * W;
        S.sunRpx = S.sunR * H;
        let sy = S.sunYf * H;
        if (S.sunHold > 0) {
          const F = Ls.sunFloor;
          const floor = F.arr[clamp(Math.round(S.sunX / F.step), 0, F.N - 1)] - S.sunRpx * 0.85;
          sy = lerp(sy, Math.min(sy, floor), S.sunHold);
        }
        S.sunY = sy;
      }

      function makeStrings() {
        str.rock = css(pal.rock);
        str.haze = css(pal.haze);
        // Snow catches a little of the aurora's green.
        mix(tmpA, pal.snow, AUR_GREEN, S.aurora * 0.10);
        str.snow = css(tmpA);
        str.flake = css(mix(tmpB, tmpA, [255, 255, 255], 0.35));
        str.grass = css(pal.grass);
        str.light = css(pal.light);
        str.water = css(pal.water);
        str.sun = css(pal.sun);
        str.sunCore = css(mix(tmpA, pal.sun, [255, 255, 255], 0.6));
        str.glint = css(mix(tmpA, pal.sun, [255, 255, 255], 0.4));
        str.ice = css(mix(tmpA, pal.snow, pal.water, 0.3));
        str.crack = css(mix(tmpA, pal.water, [0, 0, 0], 0.3));
        str.shore = css(mix(tmpA, pal.haze, [255, 255, 255], 0.3));
        str.bird = css(mix(tmpA, pal.rock, [0, 0, 0], 0.45));
        str.mote = css(mix(tmpA, pal.sun, [255, 255, 255], 0.5));
        str.moon = css(mix(tmpA, [236, 232, 220], pal.light, 0.08));
        const golds = [[232, 186, 64], [212, 150, 46], [240, 208, 104]];
        for (let i = 0; i < 3; i++) str.leaf[i] = css(mix(tmpA, golds[i], pal.light, pal.lightK * 0.8));
      }

      function tint() {
        const t0 = performance.now();
        const p = pShown;
        samplePalette(p, tm, pal);
        seasonAt(p, S);
        deriveSun();
        makeStrings();
        updateInk(sceneLum());

        // Sky strip.
        {
          const d = Ls.skyData.data;
          for (let row = 0; row < 128; row++) {
            const t = row / 127;
            if (t < 0.6) mix(tmpA, pal.skyTop, pal.skyMid, sstep(0, 0.6, t));
            else mix(tmpA, pal.skyMid, pal.skyLow, sstep(0.6, 1, t));
            for (let x = 0; x < 4; x++) {
              const k = (row * 4 + x) * 4;
              d[k] = tmpA[0]; d[k + 1] = tmpA[1]; d[k + 2] = tmpA[2]; d[k + 3] = 255;
            }
          }
          Ls.skyC.putImageData(Ls.skyData, 0, 0);
        }

        for (let i = 0; i < Ls.fjell.length; i++) tintFjell(Ls.fjell[i], p);
        tintGround();
        tintIce();
        tintTrees(Ls.back, p);
        tintTrees(Ls.front, p);
        tintHouse();
        pTinted = p;
        tmTinted = tm;
        dirty = false;
        stats.tintMs = performance.now() - t0;
        stats.tintN++;
        stats.tintTotal += stats.tintMs;
      }

      function tintFjell(F, p) {
        const T = F.T, c = T.c, w = T.cv.width, h = T.cv.height;
        clearL(T);
        c.drawImage(F.M.cv, 0, 0);
        c.globalCompositeOperation = 'source-atop';
        c.fillStyle = str.rock;
        c.fillRect(0, 0, w, h);
        const full = S.fjellFull * F.spec.full;
        if (full > 0.003) {
          c.globalAlpha = full;
          c.fillStyle = str.snow;
          c.fillRect(0, 0, w, h);
          c.globalAlpha = 1;
        }
        const sig = kf(p, F.spec.sig);
        if (sig > 0.002) {
          // Cut the snow line: full snow, masked by the ragged edge slid down to the snow line, tinted.
          const tmp = Ls.fjTmp, tc = tmp.c;
          tc.setTransform(1, 0, 0, 1, 0, 0);
          resetC(tc);
          tc.clearRect(0, 0, w, h);
          tc.drawImage(F.N.cv, 0, 0);
          tc.globalCompositeOperation = 'destination-in';
          const ys = sig * h;
          tc.drawImage(F.G, 0, ys - h, w, 2 * h);
          tc.globalCompositeOperation = 'source-atop';
          tc.fillStyle = str.snow;
          tc.fillRect(0, 0, w, h);
          tc.globalCompositeOperation = 'source-over';
          c.drawImage(tmp.cv, 0, 0, w, h, 0, 0, w, h);
        }
        c.drawImage(F.S.cv, 0, 0);
        // Atmospheric perspective: the farther the layer, the more it takes the colour of the air.
        c.globalAlpha = clamp(F.spec.haze * S.hazeMul, 0, 0.9);
        c.fillStyle = str.haze;
        c.fillRect(0, 0, w, h);
        resetC(c);
      }

      function tintGround() {
        const Gd = Ls.ground, T = Gd.T, c = T.c, w = T.cv.width, h = T.cv.height;
        clearL(T);
        c.drawImage(Gd.M.cv, 0, 0);
        c.globalCompositeOperation = 'source-atop';
        c.fillStyle = str.grass;
        c.fillRect(0, 0, w, h);
        if (S.flowers > 0.005) { c.globalAlpha = S.flowers; c.drawImage(Gd.FL.cv, 0, 0); }
        if (S.frost > 0.005) { c.globalAlpha = S.frost; c.drawImage(Gd.FR.cv, 0, 0); }
        c.globalAlpha = 1;

        const cov = S.groundSnow;
        if (cov > 0.002) {
          world(T);
          c.fillStyle = str.snow;
          c.beginPath();
          const B = Ls.blobs;
          for (let i = 0; i < B.length; i++) {
            const b = B[i];
            const k = Math.pow(sstep(b.thr, b.thr + 0.28, cov), 0.6);
            if (k <= 0.01) continue;
            for (let v = 0; v <= 14; v++) {
              const a = (v % 14) / 14 * TAU, rr = b.rad[v % 14] * k;
              const x = b.x + Math.cos(a) * b.rx * rr, y = b.y + Math.sin(a) * b.ry * rr;
              if (v === 0) c.moveTo(x, y); else c.lineTo(x, y);
            }
            c.closePath();
          }
          c.fill();
          const fullA = sstep(0.7, 1, cov);
          if (fullA > 0) {
            c.globalAlpha = fullA;
            c.fillRect(T.x0, T.y0, T.w, T.h);
            c.globalAlpha = 1;
          }
          pix(T);
        }
        c.drawImage(Gd.TX.cv, 0, 0);

        // Long shadows of the trunks, radiating towards the viewer from where the low sun stands.
        if (S.shadow * S.sunVis > 0.01) {
          world(T);
          c.fillStyle = '#000';
          const len0 = S.shadowLen * 0.55;
          for (let pass = 0; pass < 2; pass++) {
            c.globalAlpha = S.shadow * S.sunVis * (pass ? 0.16 : 0.1);
            c.beginPath();
            for (let i = 0; i < G.trees.length; i++) {
              const tr = G.trees[i];
              const dx = tr.x - S.sunX, dy = Math.max(8, tr.by - G.hY);
              const d = Math.hypot(dx, dy), ux = dx / d, uy = dy / d;
              const len = tr.h * len0, wb = tr.w0 * (pass ? 0.5 : 0.8), we = tr.w0 * (pass ? 1.4 : 2.6);
              c.moveTo(tr.x - uy * wb, tr.by + ux * wb);
              c.lineTo(tr.x + ux * len - uy * we, tr.by + uy * len + ux * we);
              c.lineTo(tr.x + ux * len + uy * we, tr.by + uy * len - ux * we);
              c.lineTo(tr.x + uy * wb, tr.by - ux * wb);
              c.closePath();
            }
            // The house throws its shadow the same way, from the whole of its front.
            {
              const Hs = G.house;
              const dx = Hs.cx - S.sunX, dy = Math.max(8, Hs.yb - G.hY);
              const d = Math.hypot(dx, dy), ux = dx / d, uy = dy / d;
              const len = 9.0 * Hs.m * len0 * 0.8;
              const xa = Hs.cx - 9.2 * Hs.m, xb = Hs.cx + 9.4 * Hs.m, yb = Hs.yb;
              c.moveTo(xa, yb);
              c.lineTo(xb, yb);
              c.lineTo(xb + ux * len, yb + uy * len);
              c.lineTo(xa + ux * len, yb + uy * len);
              c.closePath();
            }
            c.fill();
          }
          pix(T);
        }
        c.globalAlpha = pal.lightK * 0.8;
        c.fillStyle = str.light;
        c.fillRect(0, 0, w, h);
        resetC(c);
      }

      function tintIce() {
        const I = Ls.ice, c = I.c;
        clearL(I);
        const ice = S.ice, snowI = S.snowIce;
        Ls.iceOn = ice > 0.002 || snowI > 0.002;
        if (!Ls.iceOn) return;
        world(I);
        const sheet = sstep(0.72, 1, ice);
        c.fillStyle = str.ice;
        if (sheet > 0) {
          c.globalAlpha = sheet * 0.92;
          c.fillRect(I.x0, I.y0, I.w, I.h);
          c.strokeStyle = str.crack;
          c.globalAlpha = sheet * 0.35;
          c.lineWidth = 0.8 * G.sc;
          c.beginPath();
          for (let i = 0; i < Ls.cracks.length; i++) {
            const pts = Ls.cracks[i];
            c.moveTo(pts[0], pts[1]);
            for (let k = 1; k < 8; k++) c.lineTo(pts[k * 2], pts[k * 2 + 1]);
          }
          c.stroke();
        }
        // Floes: the sheet breaks into them, they drift apart and shrink as the ice goes out.
        if (sheet < 1) {
          const F = Ls.floes;
          c.globalAlpha = 0.9;
          c.beginPath();
          for (let i = 0; i < F.length; i++) {
            const f = F[i];
            const k = Math.pow(sstep(f.thr, f.thr + 0.3, ice), 0.7);
            if (k <= 0.01) continue;
            const cx = f.x + f.dx * (1 - ice), cy = f.y;
            for (let v = 0; v <= 9; v++) {
              const a = f.rot + (v % 9) / 9 * TAU, rr = f.rad[v % 9] * k;
              const x = cx + Math.cos(a) * f.rx * rr, y = cy + Math.sin(a) * f.ry * rr;
              if (v === 0) c.moveTo(x, y); else c.lineTo(x, y);
            }
            c.closePath();
          }
          c.fill();
        }
        if (snowI > 0.002) {
          c.globalAlpha = snowI;
          c.fillStyle = str.snow;
          c.fillRect(I.x0, I.y0, I.w, I.h);
          pix(I);
          c.globalAlpha = snowI * 0.6;
          c.drawImage(Ls.ripple.cv, 0, 0, Ls.ripple.cv.width, Ls.ripple.cv.height, 0, 0, I.cv.width, I.cv.height);
        }
        resetC(c);
      }

      function tintTrees(grp, p) {
        const T = grp.T, c = T.c, w = T.cv.width, h = T.cv.height;
        clearL(T);
        c.drawImage(grp.base.cv, 0, 0);
        c.globalCompositeOperation = 'source-atop';
        c.globalAlpha = pal.lightK;
        c.fillStyle = str.light;
        c.fillRect(0, 0, w, h);
        if (grp.back) {
          c.globalAlpha = 0.12;
          c.fillStyle = str.haze;
          c.fillRect(0, 0, w, h);
        }
        resetC(c);
        world(T);

        // Snow along the upper side of the branches.
        if (S.snowTrees > 0.01) {
          c.globalAlpha = S.snowTrees;
          c.strokeStyle = str.snow;
          c.lineCap = 'round';
          const B = grp.branches;
          for (let i = 0; i < B.length; i++) {
            const pts = B[i].pts, wb = B[i].wb;
            c.beginPath();
            c.moveTo(pts[0], pts[1] - wb * 0.45);
            for (let q = 1; q <= 8; q++) c.lineTo(pts[q * 2], pts[q * 2 + 1] - wb * 0.45 * (1 - q / 10));
            c.lineWidth = wb * 0.55 + 0.6;
            c.stroke();
          }
          c.globalAlpha = 1;
        }

        // The canopy: dabs unfold in spring, turn gold one by one in autumn, then fall.
        const D = grp.D, dens = S.leafDensity, grow = S.leafGrow, fallA = S.leafFall;
        if (dens <= 0.001 || fallA >= 0.999 || D.n === 0) { resetC(c); return; }
        for (let i = 0; i < D.n; i++) {
          const rank = D.rank[i], fall = D.fall[i];
          if (rank >= dens || fall < fallA) { D.b[i] = -1; continue; }
          const appear = clamp((dens - rank) / 0.12, 0, 1);
          const going = clamp((fall - fallA) / 0.06, 0, 1);
          const rr = D.r[i] * grow * appear * (0.65 + 0.35 * going);
          if (rr < 0.35) { D.b[i] = -1; continue; }
          D.rad[i] = rr;
          const turned = sstep(D.turn[i], D.turn[i] + 0.05, p);
          D.b[i] = Math.round(turned * 4) * 2 + D.tone[i];
        }
        // Ten colours: five steps from green to gold, in a light and a dark tone.
        const green = mix(tmpA, [176, 206, 104], [88, 130, 62], sstep(0.12, 0.34, p));
        mix(green, green, [106, 124, 60], sstep(0.42, 0.56, p));
        const golds = [[232, 186, 64], [208, 146, 46]];
        const out = grp.back ? str.canopyBack : str.canopyFront;
        for (let L = 0; L < 5; L++) {
          for (let tone = 0; tone < 2; tone++) {
            mix(tmpB, green, [0, 0, 0], tone ? 0.18 : 0);
            mix(tmpB, tmpB, golds[tone], L / 4);
            mix(tmpB, tmpB, pal.light, pal.lightK * 0.9);
            if (grp.back) mix(tmpB, tmpB, pal.haze, 0.16);
            out[L * 2 + tone] = css(tmpB);
          }
        }
        c.globalAlpha = 0.92;
        for (let bk = 0; bk < 10; bk++) {
          let any = false;
          c.beginPath();
          for (let i = 0; i < D.n; i++) {
            if (D.b[i] !== bk) continue;
            const x = D.x[i], y = D.y[i], rr = D.rad[i], rot = D.rot[i];
            c.moveTo(x + rr * Math.cos(rot), y + rr * Math.sin(rot));
            c.ellipse(x, y, rr, rr * 0.62, rot, 0, TAU);
            any = true;
          }
          if (any) {
            c.fillStyle = out[bk];
            c.fill();
          }
        }
        resetC(c);
      }

      function tintHouse() {
        const Hs = G.house, Hl = Ls.house, T = Hl.T, c = T.c;
        clearL(T);
        world(T);
        // The lawn takes the meadow's colour of the season, mown a shade lighter, and goes under the snow.
        const lawnA = 0.7 * (1 - sstep(0.25, 0.85, S.groundSnow));
        if (lawnA > 0.01) {
          const L = Hs.lawn;
          mix(tmpA, pal.grass, [172, 204, 104], 0.3);
          c.save();
          c.translate(L[0], L[1]);
          c.scale(1, L[3] / L[2]);
          const g = c.createRadialGradient(0, 0, 0, 0, 0, L[2]);
          g.addColorStop(0, css(tmpA, lawnA));
          g.addColorStop(0.6, css(tmpA, lawnA * 0.8));
          g.addColorStop(1, css(tmpA, 0));
          c.fillStyle = g;
          c.fillRect(-L[2], -L[2], L[2] * 2, L[2] * 2);
          c.restore();
        }
        pix(T);
        c.drawImage(Hl.base.cv, 0, 0);
        // The roof: wet and dark through the thaw, catching the low sun through the light months.
        world(T);
        if (S.roofWet > 0.01) {
          c.fillStyle = 'rgba(26,16,18,' + (0.45 * S.roofWet).toFixed(3) + ')';
          c.fill(Hs.roofPath);
        }
        const sun = S.sunWarm * S.sunVis;
        if (sun > 0.01) {
          c.fillStyle = 'rgba(255,168,88,' + (0.28 * sun).toFixed(3) + ')';
          c.fill(Hs.roofPath);
        }
        pix(T);
        if (S.leavesHouse > 0.01) {
          c.globalAlpha = S.leavesHouse;
          c.drawImage(Hl.leaves.cv, 0, 0);
        }
        // Winter builds on the house as it does on the ground: a dusting on sills, caps and courses first,
        // then the blanket on the roof, the terrace and the steps.
        const dustA = sstep(0, 0.45, S.snowHouse), driftA = sstep(0.3, 1, S.snowHouse);
        if (dustA > 0.01) {
          c.globalAlpha = dustA;
          c.drawImage(Hl.dust.cv, 0, 0);
        }
        if (driftA > 0.01) {
          c.globalAlpha = driftA;
          c.drawImage(Hl.drift.cv, 0, 0);
        }
        c.globalCompositeOperation = 'source-atop';
        c.globalAlpha = pal.lightK * 0.85;
        c.fillStyle = str.light;
        c.fillRect(0, 0, T.cv.width, T.cv.height);
        resetC(c);
      }

      /* ---------- Drawing a frame ---------- */

      function drawSun(c, ox) {
        const vis = S.sunVis;
        if (vis <= 0.005) return;
        const sx = S.sunX + ox, sy = S.sunY, R = S.sunRpx;
        const gR = R * (6 + 5 * S.sunWarm);
        c.globalCompositeOperation = 'screen';
        c.globalAlpha = vis * S.sunWarm * 0.9;
        c.drawImage(Ls.glowWarm, sx - gR, sy - gR, gR * 2, gR * 2);
        c.globalAlpha = vis * (1 - S.sunWarm) * 0.8;
        c.drawImage(Ls.glowPale, sx - gR, sy - gR, gR * 2, gR * 2);
        c.globalAlpha = vis * (0.2 + 0.4 * S.sunWarm);
        c.drawImage(Ls.glowWarm, sx - W * 0.8, sy - H * 0.1, W * 1.6, H * 0.2);
        c.globalCompositeOperation = 'source-over';
        c.globalAlpha = vis;
        c.fillStyle = str.sun;
        c.beginPath();
        c.arc(sx, sy, R, 0, TAU);
        c.fill();
        c.globalAlpha = vis * 0.6;
        c.fillStyle = str.sunCore;
        c.beginPath();
        c.arc(sx, sy, R * 0.72, 0, TAU);
        c.fill();
        c.globalAlpha = 1;
      }

      function drawCurtain(c, i, refl) {
        const A = Ls.aur[i], spec = AUR[i];
        const breath = reduced ? 0.9 : 0.75 + 0.25 * Math.sin(time * 0.21 + i * 2.1);
        const a = S.aurora * spec.a * breath * (refl ? 0.4 : 1);
        if (a < 0.003) return;
        c.globalAlpha = a;
        const x0 = A.x0 - parX * G.PAR * 0.04 + Math.sin(time * 0.031 + i) * W * 0.02;
        if (refl) {
          c.drawImage(A.cv, x0, A.y0, A.w, A.h);
          return;
        }
        // Thin slices, each lifted by a slow travelling wave, so the curtain folds and sways.
        const M = 80, pw = A.cv.width, sw = pw / M, dw = A.w / M;
        for (let j = 0; j < M; j++) {
          const dy = Math.sin(j * 0.21 + time * 0.23 + i * 1.7) * H * 0.016 + Math.sin(j * 0.07 - time * 0.11 + i) * H * 0.012;
          const sx = j * sw;
          c.drawImage(A.cv, sx, 0, Math.min(sw + 1, pw - sx), A.cv.height, x0 + j * dw, A.y0 + dy, dw + 0.8, A.h);
        }
      }

      // Sky things: drawn on the stage, and again (reflected) into the lake buffer.
      function drawCelestial(c, refl) {
        const ox = -parX * G.PAR * 0.04;
        if (!refl && S.stars > 0.01) {
          const tw = reduced ? 0.5 : 0.5 + 0.5 * Math.sin(time * 0.7);
          c.globalAlpha = S.stars * (0.7 + 0.3 * tw);
          blit(c, Ls.stars[0], ox, 0);
          c.globalAlpha = S.stars * (0.7 + 0.3 * (1 - tw));
          blit(c, Ls.stars[1], ox, 0);
        }
        if (S.aurora > 0.004) {
          c.globalCompositeOperation = 'lighter';
          for (let i = 0; i < AUR.length; i++) drawCurtain(c, i, refl);
          c.globalCompositeOperation = 'source-over';
        }
        if (S.moon > 0.01) {
          const mx = S.moonX * W + ox, my = S.moonY * H, r = H * 0.02;
          c.globalCompositeOperation = 'screen';
          c.globalAlpha = S.moon * 0.6;
          c.drawImage(Ls.moonGlow, mx - r * 6, my - r * 6, r * 12, r * 12);
          c.globalCompositeOperation = 'source-over';
          if (!refl) {
            // A thin waxing crescent: the right half of the disc less an inner half-ellipse.
            c.globalAlpha = S.moon;
            c.fillStyle = str.moon;
            c.beginPath();
            c.arc(mx, my, r, -Math.PI / 2, Math.PI / 2, false);
            c.ellipse(mx, my, r * 0.62, r, 0, Math.PI / 2, -Math.PI / 2, true);
            c.closePath();
            c.fill();
          }
        }
        drawSun(c, -parX * G.PAR * 0.05);
        c.globalAlpha = 1;
      }

      function drawLake(c) {
        const hY = G.hY, lakeH = H - hY, LB = Ls.lb, lc = LB.c, F = Ls.fjell;
        // Compose the reflection: the world above the horizon, flipped about it, at half resolution.
        lc.setTransform(1, 0, 0, 1, 0, 0);
        resetC(lc);
        lc.setTransform(LB.s, 0, 0, -LB.s, 0, LB.s * hY);
        lc.drawImage(Ls.sky, 1, 0, 2, 128, -2, -2, W + 4, hY + 6);
        drawCelestial(lc, true);
        for (let i = 0; i < F.length; i++) blit(lc, F[i].T, -parX * G.PAR * F[i].spec.depth, 0);
        resetC(lc);

        // Lay it on the water in strips that sway a little, more so towards the viewer.
        const N = 32, bw = LB.cv.width, bh = LB.cv.height;
        const wob = reduced ? 0 : 2.2 * G.sc * (1 - S.ice);
        for (let j = 0; j < N; j++) {
          const sy = j * bh / N;
          const dx = wob * Math.sin(j * 1.37 + time * 1.1) * (0.25 + j / N);
          c.drawImage(LB.cv, 0, sy, bw, bh / N, dx - 3, hY + j * lakeH / N, W + 6, lakeH / N + 0.8);
        }
        // Body of the water, deeper towards the viewer.
        c.globalAlpha = 0.32;
        c.fillStyle = str.water;
        c.fillRect(0, hY, W, lakeH);
        c.globalAlpha = 0.8;
        c.drawImage(Ls.depth, 0, 0, 4, 64, 0, hY, W, lakeH);
        const lox = -parX * G.PAR * 0.3;
        const rip = 1 - S.ice;
        if (rip > 0.01) {
          c.globalAlpha = rip * 0.8;
          blit(c, Ls.ripple, lox + (reduced ? 0 : Math.sin(time * 0.05) * 16), 0);
        }
        // The sun's road on the water.
        const gl = S.glint * S.sunVis * rip;
        if (gl > 0.01) {
          const R = S.sunRpx, sx = S.sunX - parX * G.PAR * 0.05, reach = Math.max(H * 0.1, (hY - S.sunY) * 2.4);
          c.globalCompositeOperation = 'screen';
          c.fillStyle = str.glint;
          for (let k = 0; k < GLINT_N; k++) {
            const v = (k + 0.5) / GLINT_N, hk = Ls.glintH[k];
            const y = hY + 1 + Math.pow(v, 1.4) * reach;
            const wv = R * (0.5 + 2.6 * v) * (0.6 + 0.4 * hk);
            const tw = reduced ? 0.7 : Math.abs(Math.sin(time * (1.1 + hk * 1.6) + k * 2.3));
            c.globalAlpha = gl * (0.25 + 0.75 * tw) * (1 - v * 0.5);
            const jx = reduced ? 0 : Math.sin(time * 0.7 + k) * R * 0.2;
            c.fillRect(sx - wv / 2 + jx + (hk - 0.5) * R * 0.6, y, wv, (0.8 + 2.2 * v) * G.sc);
          }
          c.globalCompositeOperation = 'source-over';
        }
        // A pale line where the far shore meets the water.
        c.globalAlpha = 0.35 * (1 - S.snowIce);
        c.fillStyle = str.shore;
        c.fillRect(0, hY - 0.5, W, 1.2);
        if (Ls.iceOn) {
          c.globalAlpha = 1;
          blit(c, Ls.ice, lox, 0);
        }
        c.globalAlpha = 1;
      }

      function drawMist(c) {
        const m = Math.max(S.mist, S.haze * 0.45);
        if (m <= 0.01) return;
        const L = Ls.mist, hY = G.hY;
        const t = reduced ? 0 : time;
        c.globalAlpha = m * 0.75;
        c.drawImage(L.cv, -0.3 * W + Math.sin(t * 0.017) * 0.15 * W - parX * G.PAR * 0.3, hY - H * 0.1, W * 1.6, H * 0.16);
        c.globalAlpha = m * 0.55 * (S.mist > S.haze * 0.45 ? 1 : 0.4);
        c.drawImage(L.cv, -0.3 * W + Math.sin(t * 0.013 + 2) * 0.15 * W - parX * G.PAR * 0.4, hY - H * 0.035, W * 1.6, H * 0.12);
        c.globalAlpha = 1;
      }

      function drawBirds(c) {
        let any = false;
        for (let i = 0; i < birds.n; i++) if (birds.a[i] > 0.01) { any = true; break; }
        if (!any) return;
        const ox = -parX * G.PAR * 0.15;
        c.strokeStyle = str.bird;
        c.lineWidth = 1.1 * G.sc;
        c.lineCap = 'round';
        for (let b = 1; b <= 3; b++) {
          const lo = (b - 1) / 3, hi = b / 3;
          let has = false;
          c.beginPath();
          for (let i = 0; i < birds.n; i++) {
            const a = birds.a[i];
            if (a <= lo || a > hi) continue;
            const x = birds.x[i] + ox, y = birds.y[i], s = birds.sz[i];
            const flap = Math.sin(time * 4.2 + birds.ph[i]) * s * 0.55;
            c.moveTo(x - s, y - flap);
            c.quadraticCurveTo(x - s * 0.45, y - s * 0.35, x, y);
            c.quadraticCurveTo(x + s * 0.45, y - s * 0.35, x + s, y - flap);
            has = true;
          }
          if (has) { c.globalAlpha = hi * 0.8; c.stroke(); }
        }
        c.globalAlpha = 1;
      }

      function drawSnowLayer(c, li) {
        if (!snow) return;
        const o = snow[li], ox = -parX * G.PAR * SNOW_DEPTH[li];
        c.fillStyle = str.flake;
        for (let b = 1; b <= 4; b++) {
          const lo = (b - 1) / 4, hi = b / 4;
          let has = false;
          c.beginPath();
          for (let i = 0; i < o.n; i++) {
            const a = o.a[i];
            if (a <= lo || a > hi) continue;
            const x = o.x[i] + ox, y = o.y[i], s = o.sz[i];
            if (li === 0) c.rect(x, y, s, s);
            else { c.moveTo(x + s, y); c.arc(x, y, s, 0, TAU); }
            has = true;
          }
          if (has) { c.globalAlpha = SNOW_ALPHA[li] * hi; c.fill(); }
        }
        c.globalAlpha = 1;
      }

      function drawLeaves(c) {
        const o = leaves;
        if (!o || !o.live) return;
        const ox = -parX * G.PAR;
        for (let col = 0; col < 3; col++) {
          c.fillStyle = str.leaf[col];
          for (let b = 1; b <= 3; b++) {
            const lo = (b - 1) / 3, hi = b / 3;
            let has = false;
            c.beginPath();
            for (let i = 0; i < o.n; i++) {
              if (!o.alive[i] || o.col[i] !== col) continue;
              const a = o.a[i];
              if (a <= lo || a > hi) continue;
              const x = o.x[i] + ox, y = o.y[i], s = o.sz[i], rot = o.rot[i];
              const flip = o.landed[i] ? 0.5 : 0.2 + 0.8 * Math.abs(Math.sin(time * 2.2 + o.ph[i]));
              c.moveTo(x + s * Math.cos(rot), y + s * Math.sin(rot));
              c.ellipse(x, y, s, s * 0.45 * flip + 0.3, rot, 0, TAU);
              has = true;
            }
            if (has) { c.globalAlpha = hi; c.fill(); }
          }
        }
        c.globalAlpha = 1;
      }

      function drawMotes(c) {
        let any = false;
        for (let i = 0; i < motes.n; i++) if (motes.a[i] > 0.01) { any = true; break; }
        if (!any) return;
        const ox = -parX * G.PAR * 0.8;
        c.fillStyle = str.mote;
        c.globalCompositeOperation = 'screen';
        for (let b = 1; b <= 3; b++) {
          const lo = (b - 1) / 3, hi = b / 3;
          let has = false;
          c.beginPath();
          for (let i = 0; i < motes.n; i++) {
            const a = motes.a[i];
            if (a <= lo || a > hi) continue;
            const x = motes.x[i] + ox, y = motes.y[i];
            const s = motes.sz[i] * (0.7 + 0.3 * Math.sin(time * 1.3 + motes.ph[i]));
            c.moveTo(x + s, y);
            c.arc(x, y, s, 0, TAU);
            has = true;
          }
          if (has) { c.globalAlpha = hi * 0.7; c.fill(); }
        }
        c.globalCompositeOperation = 'source-over';
        c.globalAlpha = 1;
      }

      function drawHouse(c, ox, oy) {
        const Hs = G.house, Hl = Ls.house, u = Hs.u;
        blit(c, Hl.T, ox, oy);
        const g = S.windowGlow;
        if (g > 0.005) {
          // The lamp-lit panes breathe very slightly, as lamplight does; each gets a halo, and the ground-floor
          // windows and the door lay their light on the ground before them.
          const fl = reduced ? 1 : 0.9 + 0.06 * Math.sin(time * 7.3) + 0.04 * Math.sin(time * 13.1 + 1.3);
          c.globalAlpha = g * fl;
          blit(c, Hl.glow, ox, oy);
          c.globalCompositeOperation = 'lighter';
          const Wn = Hs.win;
          for (let i = 0; i < Wn.length; i++) {
            const w = Wn[i], R = w[2];
            c.globalAlpha = g * 0.5 * fl * w[3];
            c.drawImage(Ls.ember, w[0] + ox - R, w[1] + oy - R, R * 2, R * 2);
          }
          const Po = Hs.pools;
          for (let i = 0; i < Po.length; i++) {
            const q = Po[i];
            c.globalAlpha = g * q[4] * fl;
            c.drawImage(Ls.ember, q[0] + ox - q[2], q[1] + oy - q[3], q[2] * 2, q[3] * 2);
          }
          c.globalCompositeOperation = 'source-over';
          c.globalAlpha = 1;
        }
        // Smoke from the chimney: slow puffs rising, widening and leaning away on the air.
        if (!reduced && S.smoke > 0.01) {
          for (let i = 0; i < smoke.n; i++) {
            const k = smoke.age[i] / smoke.life;
            const x = Hs.chx + ox + k * u * 0.9 + Math.sin(time * 0.6 + smoke.ph[i]) * u * 0.05 * k;
            const y = Hs.chy + oy - k * u * 1.6;
            const s = u * (0.05 + 0.3 * k);
            c.globalAlpha = S.smoke * 0.32 * sstep(0, 0.12, k) * (1 - k);
            c.drawImage(Ls.puff, x - s, y - s, s * 2, s * 2);
          }
          c.globalAlpha = 1;
        }
      }

      // Soft veils keep the caption corner and the heading calm: darker on dark frames, paler on light ones.
      function drawVeils(c) {
        const dark = 1 - sstep(0.25, 0.55, sceneL);
        c.globalAlpha = 0.30 * dark;
        c.drawImage(Ls.black, -W * 0.25, H * 0.45, W * 0.85, H * 0.9);
        c.drawImage(Ls.black, -W * 0.2, -H * 0.12, W * 0.62, H * 0.42);
        c.globalAlpha = 0.20 * (1 - dark);
        c.drawImage(Ls.paper, -W * 0.25, H * 0.45, W * 0.85, H * 0.9);
        c.drawImage(Ls.paper, -W * 0.2, -H * 0.12, W * 0.62, H * 0.42);
        c.globalAlpha = 0.25 + 0.35 * dark;
        c.drawImage(Ls.vignette, 0, 0, W, H);
        c.globalAlpha = 1;
      }

      function drawScene() {
        const c = ctx, PAR = G.PAR, F = Ls.fjell;
        c.setTransform(DPR, 0, 0, DPR, 0, 0);
        resetC(c);
        c.drawImage(Ls.sky, 1, 0, 2, 128, -2, -2, W + 4, G.hY + 6);
        drawCelestial(c, false);
        blit(c, F[0].T, -parX * PAR * F[0].spec.depth, 0);
        if (!reduced) drawBirds(c);
        blit(c, F[1].T, -parX * PAR * F[1].spec.depth, 0);
        blit(c, F[2].T, -parX * PAR * F[2].spec.depth, 0);
        drawLake(c);
        drawMist(c);
        if (!reduced) drawSnowLayer(c, 0);
        const vy = parY * 4;
        blit(c, Ls.ground.T, -parX * PAR * 0.7, -vy * 0.7);
        blit(c, Ls.back.T, -parX * PAR * 0.76, -vy * 0.76);
        drawHouse(c, -parX * PAR * 0.8, -vy * 0.8);
        if (!reduced) drawSnowLayer(c, 1);
        blit(c, Ls.front.T, -parX * PAR * 0.92, -vy * 0.92);
        if (!reduced) {
          drawLeaves(c);
          drawMotes(c);
          drawSnowLayer(c, 2);
        }
        drawVeils(c);
      }

      /* ---------- Loop, size, lifecycle ---------- */

      function renderFrame(dt) {
        if (!built) return;
        if (dirty || Math.abs(pShown - pTinted) > 0.0003 || Math.abs(tm - tmTinted) > 0.002) tint();
        const t0 = performance.now();
        if (dt > 0 && !reduced) stepParticles(dt);
        drawScene();
        stats.frameMs = performance.now() - t0;
        stats.frameN++;
        stats.frameTotal += stats.frameMs;
      }

      function running() { return visible && !document.hidden && built && !reduced && !destroyed; }

      function loop(now) {
        raf = 0;
        if (!running()) return;
        const dt = last ? clamp((now - last) / 1000, 0, 0.05) : 1 / 60;
        last = now;
        time += dt;
        // Scroll arrives in steps; ease towards it so the year turns smoothly.
        pShown += (pTarget - pShown) * (1 - Math.exp(-dt * 6.5));
        if (Math.abs(pTarget - pShown) < 0.0002) pShown = pTarget;
        if (tmAnim) {
          const u = clamp((now - tmT0) / 1200, 0, 1);
          tm = lerp(tmFrom, tmTo, u * u * (3 - 2 * u));
          if (u >= 1) tmAnim = false;
        }
        const kp = 1 - Math.exp(-dt * 3);
        parX += (parTX - parX) * kp;
        parY += (parTY - parY) * kp;
        renderFrame(dt);
        raf = requestAnimationFrame(loop);
      }

      function renderStatic() {
        pShown = pTarget;
        tm = tmTo;
        tmAnim = false;
        renderFrame(0);
      }
      function requestStatic() {
        if (staticRaf || !built || destroyed) return;
        staticRaf = requestAnimationFrame(() => { staticRaf = 0; renderStatic(); });
      }

      function schedule() {
        if (running()) {
          if (!raf) {
            // Coming back into view: jump to where the scroll is rather than sweeping through the seasons.
            pShown = pTarget;
            last = 0;
            raf = requestAnimationFrame(loop);
          }
        } else if (raf) {
          cancelAnimationFrame(raf);
          raf = 0;
        }
        if (reduced && visible) requestStatic();
      }

      function build(w, h) {
        W = w;
        H = h;
        // Small viewports and devices reporting little memory get a lighter scene: main canvas at most
        // 1.25x and the offscreen layers below 1x. Larger devices keep full quality.
        const nav = window.navigator || {};
        lowMem = W < 900 || (typeof nav.deviceMemory === 'number' && nav.deviceMemory < 4);
        DPR = Math.min(window.devicePixelRatio || 1, lowMem ? 1.25 : 1.5);
        canvas.width = Math.max(1, Math.round(W * DPR));
        canvas.height = Math.max(1, Math.round(H * DPR));
        const t0 = performance.now();
        try {
          buildGeometry();
          buildLayers();
          initParticles();
          built = true;
        } catch (err) {
          console.error('[holt] seasons: could not build the scene', err);
          built = false;
        }
        stats.buildMs = performance.now() - t0;
        dirty = true;
        if (built) renderStatic();
        schedule();
      }

      let rebuildTimer = 0;
      function measure() {
        const r = el.getBoundingClientRect();
        return [r.width, r.height];
      }
      function onResize() {
        if (destroyed) return;
        const [w, h] = measure();
        if (w < 2 || h < 2) return;
        if (built && Math.abs(w - W) < 1 && Math.abs(h - H) < 1) return;
        if (!built) { build(w, h); return; }
        // Rebuilding the static layers takes a few tens of milliseconds: wait until resizing settles.
        // Meanwhile the canvas simply stretches.
        clearTimeout(rebuildTimer);
        rebuildTimer = setTimeout(() => {
          const [w2, h2] = measure();
          if (w2 >= 2 && h2 >= 2) build(w2, h2);
        }, 160);
      }

      let ro = null;
      if ('ResizeObserver' in window) {
        ro = new ResizeObserver(onResize);
        ro.observe(el);
      } else {
        window.addEventListener('resize', onResize);
      }
      onResize();

      function onPointerMove(e) {
        if (e.pointerType && e.pointerType !== 'mouse') return;
        const r = el.getBoundingClientRect();
        if (r.width < 1 || r.height < 1) return;
        parTX = clamp(((e.clientX - r.left) / r.width) * 2 - 1, -1, 1);
        parTY = clamp(((e.clientY - r.top) / r.height) * 2 - 1, -1, 1);
      }
      function onPointerLeave() { parTX = 0; parTY = 0; }
      if (!reduced) {
        el.addEventListener('pointermove', onPointerMove, { passive: true });
        el.addEventListener('pointerleave', onPointerLeave);
      }
      const onVisibility = () => schedule();
      document.addEventListener('visibilitychange', onVisibility);

      return {
        stats,
        // For the dev page: tint and draw one frame at p now, outside the animation loop, and say what each
        // cost, so the scene can be measured on a page whose frames the browser is throttling.
        probe(p) {
          if (!built) return null;
          pShown = pTarget = clamp(+p || 0, 0, 1);
          tm = tmTo;
          tmAnim = false;
          tint();
          const t0 = performance.now();
          if (!reduced) stepParticles(1 / 60);
          drawScene();
          return { tintMs: stats.tintMs, frameMs: performance.now() - t0 };
        },
        setTheme(theme) {
          const to = theme === 'day' ? 1 : 0;
          if (to === tmTo && !tmAnim) return;
          if (running()) {
            tmFrom = tm;
            tmTo = to;
            tmT0 = performance.now();
            tmAnim = true;
          } else {
            tm = tmFrom = tmTo = to;
            tmAnim = false;
            dirty = true;
            if (reduced) requestStatic();
          }
        },
        setVisible(v) {
          visible = !!v;
          schedule();
        },
        setProgress(p) {
          const next = clamp(+p || 0, 0, 1);
          if (next === pTarget) return;
          pTarget = next;
          if (reduced) requestStatic();
          else if (!running()) dirty = true;
        },
        destroy() {
          destroyed = true;
          if (raf) cancelAnimationFrame(raf);
          if (staticRaf) cancelAnimationFrame(staticRaf);
          raf = staticRaf = 0;
          clearTimeout(rebuildTimer);
          if (ro) ro.disconnect(); else window.removeEventListener('resize', onResize);
          el.removeEventListener('pointermove', onPointerMove);
          el.removeEventListener('pointerleave', onPointerLeave);
          document.removeEventListener('visibilitychange', onVisibility);
          for (let i = 0; i < pool.length; i++) { pool[i].width = 0; pool[i].height = 0; }
          pool = [];
          Ls = null;
          canvas.remove();
          if (stage && stage.style) {
            stage.style.removeProperty('--grove-ink');
            stage.style.removeProperty('--grove-accent');
          }
        },
      };
    },
  };
})();
