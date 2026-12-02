/* Holt — the forest: a birch holt in the Nordic north.
   Night (mørketid): a blue-black sky with stars and a slow aurora, snow falling through five depths of birch,
   mist between them, the owner's house lit among the middle trunks right of centre, and a warmer light still
   somewhere off to the lower right.
   Day (midnattssol): the same trees under a low sun, a green canopy, pollen in the air and moss underfoot.

   Everything that does not move is painted once into offscreen canvases (one per depth layer, per theme), and
   the frame only blits those with a little parallax and draws what moves: stars, aurora, snow or motes, fog.
   The forest is seeded, so it is the same grove on every load and at every size. */
(() => {
  'use strict';

  const TAU = Math.PI * 2;
  const HALF_PI = Math.PI / 2;

  /* ---------------- Seeded randomness and noise ---------------- */

  // A small, fast, good-enough PRNG. The same seed always grows the same forest.
  function mulberry32(seed) {
    let a = seed >>> 0;
    return function () {
      a = (a + 0x6d2b79f5) | 0;
      let t = Math.imul(a ^ (a >>> 15), 1 | a);
      t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
  }

  function hash1(i, seed) {
    let h = Math.imul((i | 0) ^ seed, 0x27d4eb2d);
    h ^= h >>> 15;
    h = Math.imul(h, 0x85ebca6b);
    h ^= h >>> 13;
    return (h >>> 0) / 4294967296;
  }

  // Smooth 1D value noise in 0..1.
  function noise1(x, seed) {
    const i = Math.floor(x);
    const f = x - i;
    const u = f * f * (3 - 2 * f);
    return hash1(i, seed) * (1 - u) + hash1(i + 1, seed) * u;
  }

  const clamp01 = (v) => (v < 0 ? 0 : v > 1 ? 1 : v);
  const lerp = (a, b, t) => a + (b - a) * t;
  const sq = (v) => v * v;
  function smoothstep(a, b, x) {
    const t = clamp01((x - a) / (b - a));
    return t * t * (3 - 2 * t);
  }

  function hexRgb(hex) {
    const n = parseInt(hex.slice(1), 16);
    return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
  }
  function rgba(c, a) {
    return 'rgba(' + c[0] + ',' + c[1] + ',' + c[2] + ',' + (Math.round(a * 1000) / 1000) + ')';
  }
  function mixRgb(a, b, t) {
    return [Math.round(lerp(a[0], b[0], t)), Math.round(lerp(a[1], b[1], t)), Math.round(lerp(a[2], b[2], t))];
  }

  /* ---------------- Palettes ----------------
     Both are complete: the theme crossfade blends two fully painted pictures, never a half-built one. */

  const NIGHT = {
    skyStops: [[0, '#0a0e15'], [0.42, '#0d1524'], [0.78, '#122037'], [1, '#182843']],
    horizonGlow: ['#2a3c5e', 0.34],
    sun: null,
    birch: '#e6e1d6',
    streakDark: '#7b766d',
    streakLight: '#ffffff',
    peelDark: '#665e55',
    peelTan: '#b79a7d',
    bark: '#141317',
    bark2: '#25222a',
    ridge: '#6c6762',
    // Cylinder shading across the trunk, left to right: [position, colour, alpha]. Sky light from the upper left.
    shade: [[0, '#38446a', 0.66], [0.13, '#3a4669', 0.28], [0.34, '#3a4669', 0], [0.6, '#323c5c', 0.06], [0.85, '#283152', 0.46], [1, '#1f2745', 0.76]],
    bounce: ['#8a9bc0', 0.16],
    rim: '#e6a45c',
    limb: '#a29e98',
    twig: '#2a292e',
    limbSnow: '#dde5f2',
    fog: '#24324c',
    fogLow: '#33435f',
    mist: '#7a8bb0',
    shadow: '#16203f',
    shadowA: 0.62,
    moundTop: '#8f9bb6',
    moundBottom: '#4b5876',
    ground: [[0, '#25314a'], [0.22, '#313e59'], [1, '#4d5a78']],
    crest: '#8692ae',
    trough: '#151d33',
    fleck: '#d5def3',
    groundTint: ['#e6a45c', 0.22],
    wash: ['#0b0f16', 0.52],
    fogTex: '#95a4c4',
    fogTexA: 1,
    bloom: null,
    canopy: null,
    // The house by night: boards blue in the starlight, snow on the roof, the panes lamp-lit from inside.
    house: {
      wall: '#aeb8cf', wallWarm: '#b9bfd2', wallShade: '#6c7794', board: '#4b5670', trim: '#d8dfee',
      roof: '#5b322f', roofLit: null, roofLine: '#2c1817', chimney: '#6a3d38', chimneyShade: '#452826',
      snow: '#dbe3f2', snowShade: '#a9b7d1', pane: ['#ffe4aa', '#ffb75f'], paneDim: ['#d9a86a', '#b07a3e'],
      muntin: '#6e4420', glass: null, glow: '#ffb86a', lamp: '#ffd98a', stone: '#aab6cd', stoneLight: null,
      stoneLine: '#7d89a6', furniture: '#262b38', smoke: '#b9c3d6', lawn: null,
    },
  };

  const DAY = {
    // Pale blue overhead, through rose, to apricot at the horizon.
    skyStops: [[0, '#b9d0de'], [0.38, '#d7d0da'], [0.66, '#edb9b8'], [0.87, '#f5bd93'], [1, '#fadbb6']],
    horizonGlow: ['#ffe5c2', 0.5],
    sun: { core: '#fffaf0', halo: '#ffe6bf', haze: '#f7c08e' },
    birch: '#f8f4ec',
    streakDark: '#9b9183',
    streakLight: '#ffffff',
    peelDark: '#877c6d',
    peelTan: '#c9a27f',
    bark: '#1a1813',
    bark2: '#34302a',
    ridge: '#857d72',
    // The sun is low on the right: the right flank is lit, the left in lilac shade.
    shade: [[0, '#6c6284', 0.5], [0.16, '#776d8f', 0.22], [0.42, '#776d8f', 0], [0.8, '#ffe6c4', 0], [1, '#a1838a', 0.22]],
    bounce: ['#9fb782', 0.14],
    rim: '#ffd29c',
    limb: '#d7cfc2',
    twig: '#4a4038',
    limbSnow: null,
    fog: '#f0dbcb',
    fogLow: '#f6e6d5',
    mist: '#fbe8d4',
    shadow: '#5a4b6c',
    shadowA: 0.34,
    moundTop: '#89a66c',
    moundBottom: '#587a4d',
    ground: [[0, '#d1c9a3'], [0.2, '#abb687'], [1, '#6e8f5e']],
    crest: '#c5d597',
    trough: '#4d7046',
    fleck: '#eee6ad',
    groundTint: ['#ffd49c', 0.32],
    wash: ['#f4efe6', 0.5],
    fogTex: '#fff1e1',
    fogTexA: 0.85,
    bloom: ['#fff0d6', 0.42],
    canopy: ['#4c7145', '#6e8f5e', '#8eac6a', '#b2ca84', '#d8d78c'],
    // The house by day: white boards warming towards the sun, the tiles catching it, glass holding the sky.
    house: {
      wall: '#f8f1e8', wallWarm: '#ffe4c2', wallShade: '#ae9fb8', board: '#bdb1a7', trim: '#ffffff',
      roof: '#9a3620', roofLit: '#f48e4c', roofLine: '#5e2316', chimney: '#b8522f', chimneyShade: '#7d3521',
      snow: null, snowShade: null, pane: null, paneDim: null,
      muntin: null, glass: ['#aabfd2', '#6f839c'], glow: '#ffb86a', lamp: null, stone: '#b6afa1', stoneLight: '#cfc8ba',
      stoneLine: '#8a8377', furniture: '#4a3d44', smoke: null, lawn: '#a3c070',
    },
  };

  // Derived strings, worked out once.
  [NIGHT, DAY].forEach((P) => {
    P.shadeStops = P.shade.map((s) => [s[0], rgba(hexRgb(s[1]), s[2])]);
    P.rimRgb = hexRgb(P.rim);
    P.mistRgb = hexRgb(P.mist);
    P.fogRgb = hexRgb(P.fog);
    P.fogLowRgb = hexRgb(P.fogLow);
    P.shadowRgb = hexRgb(P.shadow);
    P.bounceRgb = hexRgb(P.bounce[0]);
    P.barkRgb = hexRgb(P.bark);
    P.house.glowRgb = hexRgb(P.house.glow);
  });
  const PALETTES = [NIGHT, DAY];

  /* ---------------- Composition ----------------
     Heights and positions are fractions of the scene height (and width for x); trunk widths are fractions of a
     size reference so a phone does not get trunks as wide as a laptop's. Layer 0 is the farthest. */

  const HERO = {
    seed: 0x401d,
    horizon: 0.62,
    scroll: true,
    dprCap: 1.5,
    stars: 320,
    aurora: true,
    snow: [130, 80, 24],
    motes: [46, 24],
    unit: 0.014,              // twig spacing and leaf size, as a fraction of height
    light: [1.06, 0.9],       // the cabin window, off-screen to the lower right
    sun: [0.72, 0.075, 0.064],// x, height above the horizon, radius (fractions of W, H, H)
    calm: true,               // keep the lower left quiet for the title
    // The house: which layer it stands in, where (a fraction of W; a narrow frame moves it towards the middle,
    // since the near trunks are a palisade over the right of a phone's frame), and its metre as a fraction of
    // the size reference.
    house: { layer: 1, x: 0.6, narrow: -0.1, m: 0.02 },
    sizeRef: (W, H) => Math.min(H, 0.5 * (H + W)),
    layers: [
      { n: 48, base: [0.612, 0.632], h: [0.2, 0.36], w: [0.0042, 0.0068], fog: 0.72, par: 0.008, sp: 0.11, dk: 0.3, ds: 0.2, detail: 0, res: 0.5, rimN: 0, rimD: 0.15, mist: 0, minS: 0.5, maxDepth: 2, leafPer: 1, leafKeep: 0.5 },
      { n: 30, base: [0.64, 0.665], h: [0.38, 0.58], w: [0.008, 0.013], fog: 0.52, par: 0.013, sp: 0.09, dk: 0.45, ds: 0.33, detail: 1, res: 0.6, rimN: 0.12, rimD: 0.3, mist: 0.3, minS: 0.5, maxDepth: 3, leafPer: 1, leafKeep: 0.3 },
      { n: 17, base: [0.685, 0.73], h: [0.72, 1.05], w: [0.016, 0.024], fog: 0.33, par: 0.02, sp: 0.065, dk: 0.6, ds: 0.5, detail: 2, res: 0.75, rimN: 0.3, rimD: 0.5, mist: 0.26, minS: 0.55, maxDepth: 3, leafPer: 1, leafKeep: 0.65 },
      { n: 8, allow: [[-0.02, 0.05], [0.6, 1.03]], base: [0.78, 0.85], h: [1.0, 1.2], w: [0.032, 0.046], fog: 0.14, par: 0.03, sp: 0.035, dk: 0.8, ds: 0.75, detail: 3, res: 0.9, rimN: 0.7, rimD: 0.75, mist: 0.2, minS: 0.62, maxDepth: 4, leafPer: 2, leafKeep: 0.5 },
      { n: 3, anchors: [-0.008, 0.81, 0.955], base: [0.97, 1.04], h: [1.3, 1.4], w: [0.07, 0.1], fog: 0, par: 0.04, sp: 0, dk: 1, ds: 1, detail: 3, res: 1, rimN: 1, rimD: 0.9, mist: 0.12, minS: 0.66, maxDepth: 4, leafPer: 2, leafKeep: 0.5 },
    ],
  };

  const STRIP = {
    seed: 0x5717,
    horizon: 0.74,
    scroll: false,
    dprCap: 2,
    stars: 90,
    aurora: false,
    snow: [90, 50, 12],
    motes: [28, 14],
    unit: 0.04,
    light: [1.04, 0.95],
    sun: [0.72, 0.22, 0.11],
    calm: false,
    house: { layer: 1, x: 0.64, narrow: 0, m: 0.02 },
    sizeRef: (W, H) => H * Math.min(1, Math.max(0.55, W / H / 5)),
    layers: [
      { n: 70, base: [0.72, 0.76], h: [0.32, 0.55], w: [0.007, 0.011], fog: 0.7, par: 0.008, sp: 0, dk: 0.3, ds: 0.2, detail: 0, res: 0.6, rimN: 0, rimD: 0.15, mist: 0, minS: 0.5, maxDepth: 2, leafPer: 1, leafKeep: 0.5 },
      { n: 46, base: [0.77, 0.81], h: [0.6, 0.95], w: [0.014, 0.022], fog: 0.5, par: 0.013, sp: 0, dk: 0.45, ds: 0.33, detail: 1, res: 0.7, rimN: 0.12, rimD: 0.3, mist: 0.28, minS: 0.5, maxDepth: 3, leafPer: 1, leafKeep: 0.3 },
      { n: 28, base: [0.83, 0.88], h: [0.95, 1.2], w: [0.028, 0.04], fog: 0.32, par: 0.02, sp: 0, dk: 0.6, ds: 0.5, detail: 2, res: 0.8, rimN: 0.3, rimD: 0.5, mist: 0.24, minS: 0.55, maxDepth: 3, leafPer: 1, leafKeep: 0.65 },
      { n: 15, base: [0.9, 0.96], h: [1.1, 1.3], w: [0.055, 0.075], fog: 0.15, par: 0.03, sp: 0, dk: 0.8, ds: 0.75, detail: 3, res: 1, rimN: 0.7, rimD: 0.75, mist: 0.18, minS: 0.6, maxDepth: 3, leafPer: 2, leafKeep: 0.5 },
      { n: 7, base: [1.0, 1.06], h: [1.2, 1.4], w: [0.1, 0.14], fog: 0, par: 0.04, sp: 0, dk: 1, ds: 1, detail: 3, res: 1, rimN: 1, rimD: 0.9, mist: 0.1, minS: 0.6, maxDepth: 3, leafPer: 2, leafKeep: 0.5 },
    ],
  };

  // Aurora curtains. Angular speeds are 2π over 20–40 s and mutually incommensurate, so the sky never repeats.
  const CURTAINS = [
    { a: '#5fe3b9', b: '#c47bff', y: 0.36, amp: 0.05, h: 0.34, x0: 0.0, x1: 0.66, k1: 5.3, k2: 11.7, k3: 8.1, w1: 0.193, w2: 0.157, w3: 0.231, ph: 0.4, I: 0.36 },
    { a: '#58d6c8', b: '#6e8dff', y: 0.21, amp: 0.04, h: 0.24, x0: 0.34, x1: 1.08, k1: 4.1, k2: 9.3, k3: 6.7, w1: 0.171, w2: 0.211, w3: 0.163, ph: 2.1, I: 0.235 },
    { a: '#6e8dff', b: '#c47bff', y: 0.14, amp: 0.035, h: 0.19, x0: -0.08, x1: 0.46, k1: 3.3, k2: 7.9, k3: 5.2, w1: 0.247, w2: 0.181, w3: 0.29, ph: 4.4, I: 0.16 },
  ];
  const AURORA_SAMPLES = 60;

  const FADE_MS = 1200;
  const STATIC_TIME = 37; // the moment a reduced-motion visitor sees

  function makeCanvas(w, h) {
    const c = document.createElement('canvas');
    c.width = Math.max(1, Math.ceil(w));
    c.height = Math.max(1, Math.ceil(h));
    return c;
  }

  function mapAllowed(allow, u) {
    if (!allow) return lerp(-0.02, 1.02, u);
    let total = 0;
    for (const iv of allow) total += iv[1] - iv[0];
    let v = clamp01(u) * total;
    for (const iv of allow) {
      const len = iv[1] - iv[0];
      if (v <= len) return iv[0] + v;
      v -= len;
    }
    return allow[allow.length - 1][1];
  }

  function makeDotSprite(size, rgb, hardness) {
    const c = makeCanvas(size, size);
    const g = c.getContext('2d');
    if (!g) return c;
    const r = size / 2;
    const gr = g.createRadialGradient(r, r, 0, r, r, r);
    gr.addColorStop(0, rgba(rgb, 1));
    gr.addColorStop(hardness, rgba(rgb, 0.75));
    gr.addColorStop(1, rgba(rgb, 0));
    g.fillStyle = gr;
    g.fillRect(0, 0, size, size);
    return c;
  }

  // One vertical ray of an aurora curtain: a bright lower hem fading upwards into a second colour.
  function makeAuroraSprite(hexA, hexB) {
    const w = 48;
    const h = 256;
    const c = makeCanvas(w, h);
    const g = c.getContext('2d');
    if (!g) return c;
    const A = hexRgb(hexA);
    const B = hexRgb(hexB);
    const v = g.createLinearGradient(0, 0, 0, h);
    v.addColorStop(0, rgba(B, 0));
    v.addColorStop(0.32, rgba(B, 0.1));
    v.addColorStop(0.62, rgba(A, 0.4));
    v.addColorStop(0.82, rgba(mixRgb(A, [255, 255, 255], 0.2), 0.9));
    v.addColorStop(0.9, rgba(A, 0.45));
    v.addColorStop(1, rgba(A, 0));
    g.fillStyle = v;
    g.fillRect(0, 0, w, h);
    // Soft sides, roughly Gaussian, so neighbouring rays melt into one curtain.
    g.globalCompositeOperation = 'destination-in';
    const hz = g.createLinearGradient(0, 0, w, 0);
    hz.addColorStop(0, 'rgba(0,0,0,0)');
    hz.addColorStop(0.22, 'rgba(0,0,0,0.3)');
    hz.addColorStop(0.5, 'rgba(0,0,0,1)');
    hz.addColorStop(0.78, 'rgba(0,0,0,0.3)');
    hz.addColorStop(1, 'rgba(0,0,0,0)');
    g.fillStyle = hz;
    g.fillRect(0, 0, w, h);
    return c;
  }

  /* ================================================================ mount */

  function mount(el, opts) {
    opts = opts || {};
    const cfg = opts.variant === 'strip' ? STRIP : HERO;
    const reduced = !!opts.reducedMotion;
    const finePointer = typeof matchMedia === 'function' && matchMedia('(pointer: fine)').matches;

    const canvas = document.createElement('canvas');
    canvas.className = 'hs-forest-canvas';
    canvas.setAttribute('aria-hidden', 'true');
    el.appendChild(canvas);
    const ctx = canvas.getContext('2d');
    const noop = { setTheme() {}, setVisible() {}, setProgress() {}, destroy() { canvas.remove(); } };
    if (!ctx) return noop;

    const stats = { frameMs: 0, buildMs: 0, flakes: 0, motes: 0, stars: 0 };

    let W = 0;
    let H = 0;
    let dpr = 1;
    let geom = null;
    let sets = [null, null];
    let shared = null;
    let tmpCanvas = null;
    let tmpCtx = null;
    const tips = []; // branch tips of the trunk being painted, x,y pairs, reused

    let mix = opts.theme === 'day' ? 1 : 0;
    let mixFrom = mix;
    let mixTo = mix;
    let mixStart = 0;
    let fading = false;

    let visible = false;
    let destroyed = false;
    let raf = 0;
    let last = 0;
    let time = reduced ? STATIC_TIME : 0;
    let ptrX = 0;
    let ptrY = 0;
    let ptrTX = 0;
    let ptrTY = 0;
    let fogX = 0;
    let idleHandle = 0;
    let idleQueue = [];
    let resizeTimer = 0;

    const ox = new Float32Array(5);
    const oy = new Float32Array(5);
    const fx = mulberry32(0x5eed); // respawn randomness for particles

    /* ---------------- Particles (allocated once) ---------------- */

    const nSnow = cfg.snow[0] + cfg.snow[1] + cfg.snow[2];
    const snow = new Float32Array(nSnow * 6); // x, y, group, size, speed, phase
    const snowStart = [0, cfg.snow[0], cfg.snow[0] + cfg.snow[1]];
    const snowEnd = [cfg.snow[0], cfg.snow[0] + cfg.snow[1], nSnow];
    const nMotes = cfg.motes[0] + cfg.motes[1];
    const motes = new Float32Array(nMotes * 6);
    const moteStart = [0, cfg.motes[0]];
    const moteEnd = [cfg.motes[0], nMotes];
    const stars = new Float32Array(cfg.stars * 6); // xf, yf, size, alpha, freq, phase
    const WIND_MUL = [0.5, 0.8, 1.2];
    const SWAY = [3, 6, 11];
    const SNOW_ALPHA = [0.55, 0.78, 0.55];
    stats.flakes = nSnow;
    stats.motes = nMotes;
    stats.stars = cfg.stars;

    function seedParticles() {
      const r = mulberry32(cfg.seed ^ 0xf1a4e);
      const sizeK = Math.sqrt(Math.max(0.3, H / 900));
      for (let gi = 0; gi < 3; gi++) {
        for (let i = snowStart[gi]; i < snowEnd[gi]; i++) {
          const o = i * 6;
          snow[o] = r() * W;
          snow[o + 1] = r() * H;
          snow[o + 2] = gi;
          snow[o + 3] = gi === 0 ? 0.8 + 0.9 * r() : gi === 1 ? 1.7 + 1.3 * r() : 4 + 4.5 * r();
          snow[o + 4] = (gi === 0 ? 11 + 9 * r() : gi === 1 ? 22 + 16 * r() : 44 + 26 * r()) * sizeK;
          snow[o + 5] = r() * TAU;
        }
      }
      for (let gi = 0; gi < 2; gi++) {
        for (let i = moteStart[gi]; i < moteEnd[gi]; i++) {
          const o = i * 6;
          motes[o] = r() * W;
          motes[o + 1] = (0.15 + 0.85 * r()) * H;
          motes[o + 2] = gi;
          motes[o + 3] = gi === 0 ? 1.4 + 1.6 * r() : 3 + 2.6 * r();
          motes[o + 4] = (gi === 0 ? 4 + 4 * r() : 7 + 6 * r()) * sizeK;
          motes[o + 5] = r() * TAU;
        }
      }
      for (let i = 0; i < cfg.stars; i++) {
        const o = i * 6;
        stars[o] = r();
        stars[o + 1] = Math.pow(r(), 1.25) * 0.98;
        stars[o + 2] = 0.6 + 1.1 * Math.pow(r(), 3);
        stars[o + 3] = 0.29 + 0.78 * sq(r());
        stars[o + 4] = 0.35 + 1.2 * r();
        stars[o + 5] = r() * TAU;
      }
    }

    /* ---------------- Geometry: where every tree stands ---------------- */

    function buildGeometry() {
      const S = cfg.sizeRef(W, H);
      const hy = cfg.horizon * H;
      const mX = Math.ceil(W * 0.045 + 18);
      const mTop = Math.ceil(H * (cfg.scroll ? 0.13 : 0.03) + 10);
      const mBot = Math.ceil(H * 0.03 + 10);
      const unit = cfg.unit * H;

      const layers = cfg.layers.map((lc, k) => {
        const r = mulberry32(cfg.seed + k * 7919);
        const trunks = [];
        for (let i = 0; i < lc.n; i++) {
          // A fixed number of draws per trunk, so the grove never depends on anything but the seed.
          const j = r(), rb = r(), rh = r(), rw = r(), ra = r(), rf = r(), rp = r(), rl = r(), rt = r(), rr = r();
          const seed = (r() * 4294967296) >>> 0;
          const xf = lc.anchors
            ? lc.anchors[i % lc.anchors.length] + (j - 0.5) * 0.025
            : mapAllowed(lc.allow, (i + 0.5 + (j - 0.5) * 0.92) / lc.n);
          const baseY = lerp(lc.base[0], lc.base[1], rb) * H;
          const height = lerp(lc.h[0], lc.h[1], rh) * H;
          trunks.push({
            xf, x: xf * W, baseY, height, topY: baseY - height,
            width: lerp(lc.w[0], lc.w[1], rw) * S,
            amp: height * (0.003 + 0.011 * ra),
            freq: 0.9 + 0.8 * rf,
            ph: rp * TAU,
            lean: (rl - 0.5) * 0.035,
            taper: 0.42 + 0.18 * rt,
            baseRough: rr,
            seed,
            visTop: 0,
          });
        }
        trunks.sort((a, b) => a.baseY - b.baseY);
        let maxBase = -Infinity, sumBase = 0, minBase = Infinity;
        for (const t of trunks) {
          maxBase = Math.max(maxBase, t.baseY);
          minBase = Math.min(minBase, t.baseY);
          sumBase += t.baseY;
        }
        // Every layer spans the whole frame plus its parallax margins, at any aspect ratio. Cropping the far
        // layers to their trees saved little memory and left seams where a crop line met the sky or a crown.
        const y0 = -mTop;
        const y1 = H + mBot;
        for (const t of trunks) t.visTop = Math.max(t.topY, y0 - 2);
        const ds = lc.ds;
        return {
          cfg: lc, k, trunks,
          x0: -mX, y0, w: W + 2 * mX, h: Math.max(4, y1 - y0),
          sc: dpr * lc.res,
          baseAvg: sumBase / trunks.length, baseMin: minBase, baseMax: maxBase,
          twigGap: Math.max(2.5, unit * ds),
          minLen: Math.max(3, unit * 0.6 * ds),
          leafR: Math.max(0.8, unit * 0.42 * ds),
        };
      });

      // The house stands a little behind the nearest feet of its layer, so every trunk of the layer is in
      // front of it; its size follows the trunks' size reference, so a phone gets a house to match its trees.
      const hc = cfg.house;
      const house = hc ? {
        layer: hc.layer,
        x: (hc.x + hc.narrow * smoothstep(1.4, 0.6, W / H)) * W,
        baseY: lerp(cfg.layers[hc.layer].base[0], cfg.layers[hc.layer].base[1], 0.12) * H,
        m: hc.m * S,
      } : null;

      geom = {
        S, hy, mX, mTop, mBot, layers, house,
        lightX: cfg.light[0] * W, lightY: cfg.light[1] * H,
        sunX: cfg.sun[0] * W, sunY: hy - cfg.sun[1] * H, sunR: cfg.sun[2] * H,
        sky: { x0: -mX, y0: -mTop, w: W + 2 * mX, h: H + mBot + mTop, sc: dpr * 0.5 },
        ground: { x0: -mX, y0: hy - 6, w: W + 2 * mX, h: H + mBot - hy + 6, sc: dpr * 0.6 },
        fogW: W, fogH: H * (cfg.scroll ? 0.34 : 0.5), fogY: cfg.scroll ? H * 0.54 : H * 0.55,
      };
    }

    /* ---------------- Trunk geometry along its height ---------------- */

    function trunkCenter(tr, s) {
      return tr.x + tr.amp * (Math.sin(s * Math.PI * tr.freq + tr.ph) - Math.sin(tr.ph)) + tr.lean * s * tr.height;
    }

    function trunkHalfWidth(tr, s, above) {
      const taper = 1 - tr.taper * clamp01(s);
      // Birches flare a little where they meet the ground.
      const flare = 1 + 0.26 * Math.exp(-Math.max(0, above) / (tr.width * 0.45));
      const wobble = 1 + 0.05 * (noise1(above / (tr.width * 0.9), tr.seed & 0xffff) - 0.5);
      return tr.width * 0.5 * taper * flare * wobble;
    }

    function scratch(w, h) {
      if (!tmpCanvas) {
        tmpCanvas = makeCanvas(Math.max(64, w), Math.max(64, h));
        tmpCtx = tmpCanvas.getContext('2d');
      } else if (w > tmpCanvas.width || h > tmpCanvas.height) {
        tmpCanvas.width = Math.max(tmpCanvas.width, Math.ceil(w));
        tmpCanvas.height = Math.max(tmpCanvas.height, Math.ceil(h));
      }
      return tmpCtx;
    }

    /* ---------------- Bark ----------------
       Painted straight and untapered into a scratch canvas, where marks are simply horizontal and streaks
       vertical, then copied onto the layer in thin rows, each row narrowed and shifted to follow the taper and
       the S-curve. That is far cheaper than shading a curved outline and reads exactly the same. */

    function paintBark(t, w, h, tr, P, L, rim, theme) {
      const r = mulberry32(tr.seed);
      const detail = L.cfg.detail;
      const unit = L.sc;
      const hair = Math.max(0.5, 0.6 * unit);
      t.setTransform(1, 0, 0, 1, 0, 0);
      t.globalCompositeOperation = 'source-over';
      t.globalAlpha = 1;
      t.fillStyle = P.birch;
      t.fillRect(0, 0, w, h);

      // Long soft streaks: the paper of birch bark is never one flat white.
      const nStreak = Math.min(48, Math.round(w * 0.45) + 2);
      for (let i = 0; i < nStreak; i++) {
        const x = r() * w, y0 = r() * h, len = h * (0.08 + 0.5 * r());
        const lw = Math.max(hair, w * (0.01 + 0.035 * r()));
        const dark = r() < 0.62;
        t.globalAlpha = 0.04 + 0.1 * r();
        t.fillStyle = dark ? P.streakDark : P.streakLight;
        t.fillRect(x, y0, lw, len);
      }

      // Peel lines: thin horizontal edges where the paper lifts, a light lip over a faint shadow.
      const nPeel = detail >= 1 ? Math.round(h / Math.max(6, w * 0.5)) : 0;
      for (let i = 0; i < nPeel; i++) {
        const y = r() * h, x0 = r() * w * 0.7, len = w * (0.12 + 0.55 * r());
        const curl = r() < 0.12;
        t.globalAlpha = 0.5;
        t.fillStyle = P.streakLight;
        t.fillRect(x0, y, len, hair);
        t.globalAlpha = 0.18;
        t.fillStyle = P.peelDark;
        t.fillRect(x0, y + hair, len * 0.9, hair);
        if (curl && detail >= 3) {
          t.globalAlpha = 0.5;
          t.fillStyle = P.peelTan;
          t.beginPath();
          t.ellipse(x0 + len * 0.5, y + hair * 2.5, len * 0.32, Math.max(hair, w * 0.014), 0, 0, TAU);
          t.fill();
        }
      }

      // The dark, fissured foot of an old birch, with grey ridges and a few white plates left in it.
      const baseH = Math.min(h * 0.6, tr.width * (0.55 + 1.3 * tr.baseRough) * unit);
      if (baseH > 1) {
        const step = Math.max(1, w / 36);
        const ns = tr.seed & 0xffff;
        t.fillStyle = P.bark2;
        t.globalAlpha = 0.92;
        for (let x = 0; x < w; x += step) {
          const n = noise1(x / (w * 0.13), ns);
          const hh = baseH * (0.35 + 0.65 * n) * (0.8 + 0.4 * r());
          t.fillRect(x, h - hh, step + 0.7, hh);
        }
        const foot = t.createLinearGradient(0, h - baseH * 0.6, 0, h);
        foot.addColorStop(0, rgba(P.barkRgb, 0));
        foot.addColorStop(1, rgba(P.barkRgb, 0.85));
        t.globalAlpha = 1;
        t.fillStyle = foot;
        t.fillRect(0, h - baseH * 0.6, w, baseH * 0.6);
        t.fillStyle = P.ridge;
        const nr = Math.round(w / 2.5);
        for (let i = 0; i < nr; i++) {
          const x = r() * w, top = h - baseH * (0.2 + 0.7 * r());
          t.globalAlpha = 0.22 + 0.3 * r();
          t.fillRect(x, top, Math.max(hair, w * 0.012), (h - top) * (0.5 + 0.5 * r()));
        }
        t.fillStyle = P.birch;
        const ni = 2 + Math.floor(r() * 5);
        for (let i = 0; i < ni; i++) {
          const x = r() * w, y = h - baseH * (0.55 + 0.4 * r()), rx = w * (0.04 + 0.12 * r());
          t.globalAlpha = 0.8;
          t.beginPath();
          t.ellipse(x, y, rx, Math.max(hair, baseH * 0.03), 0, 0, TAU);
          t.fill();
        }
        t.fillStyle = P.bark;
        const nc = 3 + Math.floor(r() * 5);
        for (let i = 0; i < nc; i++) {
          const x = r() * w, len = baseH * (0.15 + 0.45 * r()), y = h - baseH * (0.5 + 0.4 * r()) - len;
          t.globalAlpha = 0.7;
          t.fillRect(x, y, Math.max(hair, w * 0.01), len);
        }
      }

      // A few larger black patches with torn edges.
      t.fillStyle = P.bark;
      const nPatch = detail >= 1 ? Math.floor(r() * 2.4 + (h / w) * 0.05) : 0;
      for (let i = 0; i < nPatch; i++) {
        const cy = Math.min(h * (0.08 + 0.8 * r()), h - baseH - w * 0.2);
        const cx = w * (0.15 + 0.7 * r()), pw = w * (0.2 + 0.5 * r());
        const ph = Math.max(hair * 2, w * (0.03 + 0.08 * r()));
        t.globalAlpha = 0.85 + 0.1 * r();
        t.beginPath();
        for (let j = 0; j <= 6; j++) {
          const x = cx - pw / 2 + (pw * j) / 6;
          const y = cy - ph * 0.5 * Math.sin((Math.PI * j) / 6) * (0.6 + 0.8 * r());
          if (j === 0) t.moveTo(x, y); else t.lineTo(x, y);
        }
        for (let j = 6; j >= 0; j--) {
          const x = cx - pw / 2 + (pw * j) / 6;
          t.lineTo(x, cy + ph * 0.5 * Math.sin((Math.PI * j) / 6) * (0.5 + 0.8 * r()));
        }
        t.closePath();
        t.fill();
      }

      // Lenticels: short horizontal dark dashes, sparse, more of them towards the foot. Mostly white, not a zebra.
      const aspect = h / w;
      const nLent = Math.min(200, Math.round(aspect * (detail === 0 ? 0.6 : 3 + 3 * r())));
      for (let i = 0; i < nLent; i++) {
        const y = h * Math.pow(r(), 0.75);
        const xc = r();
        const edge = Math.sqrt(Math.max(0, 1 - sq(xc * 2 - 1)));
        let len = w * (0.04 + 0.3 * sq(r())) * (0.35 + 0.65 * edge);
        let thick = Math.max(hair, w * (0.008 + 0.025 * r()));
        if (r() < 0.07) { len *= 2.4; thick *= 1.25; }
        t.globalAlpha = 0.5 + 0.45 * r();
        const rot = (r() - 0.5) * 0.08;
        t.beginPath();
        t.ellipse(xc * w, y, len * 0.5, thick * 0.5, rot, 0, TAU);
        t.fill();
        if (r() < 0.22) {
          const y2 = y + thick * (2 + 2 * r());
          const x2 = xc * w + (r() - 0.5) * len * 0.5;
          t.beginPath();
          t.ellipse(x2, y2, len * 0.35, thick * 0.4, rot, 0, TAU);
          t.fill();
        }
      }

      // Eyes: dark diamonds where branches once were, with the drooping "moustache" beneath.
      if (detail >= 1 || w >= 5) {
        const nEye = 1 + Math.floor(r() * 3);
        t.lineCap = 'round';
        for (let i = 0; i < nEye; i++) {
          const a = w * (0.13 + 0.15 * r()), b = a * (0.4 + 0.25 * r());
          const cx = w * (0.25 + 0.5 * r()), cy = h * (0.06 + 0.62 * r());
          const wing = 0.7 + 0.25 * r();
          if (cy > h - baseH - w * 0.4) continue;
          t.globalAlpha = 0.92;
          t.fillStyle = P.bark;
          t.beginPath();
          t.moveTo(cx - a, cy);
          t.quadraticCurveTo(cx - a * 0.3, cy - b * 0.25, cx, cy - b);
          t.quadraticCurveTo(cx + a * 0.3, cy - b * 0.25, cx + a, cy);
          t.quadraticCurveTo(cx + a * 0.3, cy + b * 0.25, cx, cy + b * 0.8);
          t.quadraticCurveTo(cx - a * 0.3, cy + b * 0.25, cx - a, cy);
          t.fill();
          t.strokeStyle = P.bark;
          t.globalAlpha = 0.72 * wing;
          t.lineWidth = Math.max(hair, b * 0.35);
          t.beginPath();
          t.moveTo(cx - a * 0.7, cy - b * 0.1);
          t.quadraticCurveTo(cx - a * 1.5, cy + b * 0.2, cx - a * 1.9, cy + b * 1.6);
          t.moveTo(cx + a * 0.7, cy - b * 0.1);
          t.quadraticCurveTo(cx + a * 1.5, cy + b * 0.2, cx + a * 1.9, cy + b * 1.6);
          t.stroke();
          t.globalAlpha = 0.5;
          t.fillStyle = P.ridge;
          t.beginPath();
          t.ellipse(cx, cy + b * 0.05, a * 0.22, b * 0.22, 0, 0, TAU);
          t.fill();
        }
      }

      // Roundness: shade across the cylinder, over the marks too.
      t.globalAlpha = 1;
      const sg = t.createLinearGradient(0, 0, w, 0);
      for (const st of P.shadeStops) sg.addColorStop(st[0], st[1]);
      t.fillStyle = sg;
      t.fillRect(0, 0, w, h);

      // Light thrown up from the snow (or the grass) onto the foot.
      const bh = Math.min(h, tr.width * 1.6 * unit);
      const bg = t.createLinearGradient(0, h - bh, 0, h);
      bg.addColorStop(0, rgba(P.bounceRgb, 0));
      bg.addColorStop(1, rgba(P.bounceRgb, P.bounce[1]));
      t.fillStyle = bg;
      t.fillRect(0, h - bh, w, bh);

      // The warm rim: the cabin window at night, the low sun by day. Painted in horizontal bands so it can
      // fade with height (the window is low; the sun is not).
      if (rim > 0.02) {
        const rg = t.createLinearGradient(w * 0.45, 0, w, 0);
        rg.addColorStop(0, rgba(P.rimRgb, 0));
        rg.addColorStop(0.5, rgba(P.rimRgb, 0.2));
        rg.addColorStop(0.86, rgba(P.rimRgb, 0.82));
        rg.addColorStop(1, rgba(P.rimRgb, 0.35));
        t.fillStyle = rg;
        const nb = 18;
        for (let c = 0; c < nb; c++) {
          const y0 = Math.round((h * c) / nb), y1 = Math.round((h * (c + 1)) / nb);
          const yCss = tr.visTop + (y0 + y1) * 0.5 / unit;
          const prof = theme === 0
            ? 0.22 + 0.78 * smoothstep(geom.lightY - H * 0.9, geom.lightY, yCss)
            : 0.8 + 0.2 * smoothstep(0, H, yCss);
          t.globalAlpha = clamp01(rim * prof);
          t.fillRect(w * 0.45, y0, w * 0.55, y1 - y0);
        }
        t.globalAlpha = 1;
      }
    }

    function blitTrunk(g, tw, th, tr, sc) {
      const step = 2;
      for (let yt = 0; yt < th; yt += step) {
        const sh = Math.min(step + 1, th - yt);
        if (sh <= 0) break;
        const yCss = tr.visTop + yt / sc;
        const above = tr.baseY - yCss;
        const s = above / tr.height;
        const hw = trunkHalfWidth(tr, s, above);
        const cx = trunkCenter(tr, clamp01(s));
        g.drawImage(tmpCanvas, 0, yt, tw, sh, cx - hw, yCss, hw * 2, sh / sc);
      }
    }

    /* ---------------- Branches ----------------
       Silver birch: limbs climb, then everything finer hangs. Each branch is one quadratic stroke, and the
       weeping shoots of a branch go into a single path, so a whole crown is a few hundred cheap strokes. */

    function grow(g, r, x, y, ang, len, w, depth, maxDepth, P, L) {
      const a2 = ang + (r() - 0.5) * 0.4;
      const ex = x + Math.cos(a2) * len, ey = y + Math.sin(a2) * len;
      const bend = (r() - 0.5) * 0.35 * len;
      const mx = (x + ex) * 0.5 - Math.sin(a2) * bend, my = (y + ey) * 0.5 + Math.cos(a2) * bend;
      const minW = 0.45 / L.sc;
      g.globalAlpha = 1;
      g.strokeStyle = depth === 0 ? P.limb : P.twig;
      g.lineWidth = w;
      g.beginPath();
      g.moveTo(x, y);
      g.quadraticCurveTo(mx, my, ex, ey);
      g.stroke();
      if (P.limbSnow && depth <= 1 && L.cfg.detail >= 3 && w > 1.2) {
        // A line of snow resting on the upper side of the bigger limbs.
        const lift = w * 0.45;
        g.strokeStyle = P.limbSnow;
        g.lineWidth = w * 0.35;
        g.globalAlpha = 0.5;
        g.beginPath();
        g.moveTo(x, y - lift);
        g.quadraticCurveTo(mx, my - lift, ex, ey - lift);
        g.stroke();
        g.globalAlpha = 1;
      }
      if (depth >= 1 && L.cfg.detail >= 1) {
        const n = Math.min(7, Math.floor(len / L.twigGap));
        if (n > 0) {
          g.strokeStyle = P.twig;
          g.lineWidth = Math.max(minW, w * 0.3);
          g.beginPath();
          for (let j = 0; j < n; j++) {
            const tt = (j + 0.5 + (r() - 0.5) * 0.6) / n;
            const u = 1 - tt;
            const px = u * u * x + 2 * u * tt * mx + tt * tt * ex;
            const py = u * u * y + 2 * u * tt * my + tt * tt * ey;
            const lt = len * (0.18 + 0.3 * r());
            const dir = r() < 0.5 ? -1 : 1;
            g.moveTo(px, py);
            g.quadraticCurveTo(px + dir * lt * 0.25, py + lt * 0.35, px + dir * lt * 0.12, py + lt);
            tips.push(px + dir * lt * 0.12, py + lt);
          }
          g.stroke();
        }
      }
      if (depth < maxDepth && len > L.minLen) {
        const n = 2 + (r() < 0.3 ? 1 : 0);
        for (let j = 0; j < n; j++) {
          let ca = a2 + (j - (n - 1) / 2) * (0.5 + 0.3 * r()) + (r() - 0.5) * 0.25;
          if (depth < 1) {
            ca = lerp(ca, -HALF_PI, 0.2);
          } else {
            // Droop towards straight down on whichever side the branch is already leaning.
            const down = ca > -HALF_PI ? HALF_PI : -3 * HALF_PI;
            ca = lerp(ca, down, 0.12 * depth);
          }
          grow(g, r, ex, ey, ca, len * (0.6 + 0.15 * r()), Math.max(minW, w * 0.6), depth + 1, maxDepth, P, L);
        }
      } else {
        tips.push(ex, ey);
      }
    }

    function drawBranches(g, tr, P, L) {
      const r = mulberry32((tr.seed ^ 0x9e3779b9) >>> 0);
      const lc = L.cfg;
      const minW = 0.45 / L.sc;
      tips.length = 0;
      g.lineCap = 'round';
      const nSide = 2 + Math.floor(r() * 4);
      for (let i = 0; i < nSide; i++) {
        const s = lc.minS + (0.97 - lc.minS) * r();
        const flip = r() < 0.2 ? -1 : 1;
        const side = (i % 2 === 0 ? 1 : -1) * flip;
        const spread = 0.45 + 0.5 * r();
        const len = tr.height * (0.1 + 0.14 * r());
        const y = tr.baseY - s * tr.height;
        if (y + len < L.y0) continue;
        const hw = trunkHalfWidth(tr, s, s * tr.height);
        const x = trunkCenter(tr, s) + side * hw * 0.6;
        grow(g, r, x, y, -HALF_PI + side * spread, len, Math.max(minW, hw * 0.5), 0, lc.maxDepth, P, L);
      }
      if (tr.topY > L.y0 + 4) {
        // The crown of a tree whose top we can see: the leader and two limbs.
        const hwTop = trunkHalfWidth(tr, 1, tr.height);
        const x = trunkCenter(tr, 1);
        grow(g, r, x, tr.topY + hwTop, -HALF_PI + tr.lean * 4, tr.height * 0.16, Math.max(minW, hwTop * 1.3), 0, lc.maxDepth, P, L);
        for (let i = 0; i < 2; i++) {
          const a = -HALF_PI + (i === 0 ? -1 : 1) * (0.35 + 0.3 * r());
          grow(g, r, x, tr.topY + tr.height * 0.06, a, tr.height * 0.13, Math.max(minW, hwTop), 0, lc.maxDepth, P, L);
        }
      }
    }

    // Day only: leaves as soft dabs hung on the twig tips, and a mass of crown where a trunk leaves the frame.
    function drawCanopy(g, tr, P, L) {
      const r = mulberry32((tr.seed ^ 0x51ed27) >>> 0);
      const lc = L.cfg;
      const R = L.leafR;
      const cols = P.canopy;
      for (let i = 0; i < tips.length; i += 2) {
        if (r() > lc.leafKeep) continue;
        const tx = tips[i], ty = tips[i + 1];
        for (let j = 0; j < lc.leafPer; j++) {
          const dx = (r() - 0.5) * R * 3, dy = (r() - 0.3) * R * 2.6;
          const rx = R * (0.45 + 0.7 * r()), ry = rx * (0.5 + 0.3 * r()), rot = r() * Math.PI;
          const idx = Math.min(4, Math.floor(r() * 3.2 + (dx > 0 ? 1.2 : 0)));
          g.globalAlpha = 0.55 + 0.4 * r();
          g.fillStyle = cols[idx];
          g.beginPath();
          g.ellipse(tx + dx, ty + dy, rx, ry, rot, 0, TAU);
          g.fill();
        }
      }
      if (tr.topY < L.y0 + 4 && lc.detail >= 2) {
        const n = 14 + lc.detail * 6;
        const cx = trunkCenter(tr, clamp01((tr.baseY - L.y0) / tr.height));
        const spread = tr.height * 0.16;
        for (let i = 0; i < n; i++) {
          const ccx = cx + (r() - 0.5) * 2 * spread;
          const ccy = L.y0 + Math.pow(r(), 1.6) * (H * 0.2 - L.y0);
          const m = 3 + Math.floor(r() * 5);
          for (let j = 0; j < m; j++) {
            const dx = (r() - 0.5) * R * 6, dy = (r() - 0.5) * R * 4;
            const rx = R * (0.6 + 0.9 * r()), ry = rx * (0.5 + 0.3 * r()), rot = r() * Math.PI;
            const idx = Math.min(4, Math.floor(r() * 3 + (dx > 0 ? 1.4 : 0.2)));
            g.globalAlpha = 0.5 + 0.4 * r();
            g.fillStyle = cols[idx];
            g.beginPath();
            g.ellipse(ccx + dx, ccy + dy, rx, ry, rot, 0, TAU);
            g.fill();
          }
        }
      }
      g.globalAlpha = 1;
    }

    function drawShadow(g, tr, P, theme) {
      const w = tr.width;
      const x = trunkCenter(tr, 0);
      if (theme === 0) {
        // A blue pool of shadow in the snow, and a longer one thrown away from the window for the near trees.
        g.save();
        g.translate(x - w * 0.4, tr.baseY + w * 0.08);
        g.scale(1, 0.2);
        const rg = g.createRadialGradient(0, 0, 0, 0, 0, w * 2.4);
        rg.addColorStop(0, rgba(P.shadowRgb, P.shadowA));
        rg.addColorStop(1, rgba(P.shadowRgb, 0));
        g.fillStyle = rg;
        g.fillRect(-w * 2.4, -w * 2.4, w * 4.8, w * 4.8);
        g.restore();
        const cast = tr.rimN;
        if (cast > 0.25) {
          g.save();
          g.translate(x - w * 2.6, tr.baseY + w * 0.02);
          g.scale(1, 0.12);
          const cg = g.createRadialGradient(0, 0, 0, 0, 0, w * 3.4);
          cg.addColorStop(0, rgba(P.shadowRgb, 0.4 * cast));
          cg.addColorStop(1, rgba(P.shadowRgb, 0));
          g.fillStyle = cg;
          g.fillRect(-w * 3.4, -w * 3.4, w * 6.8, w * 6.8);
          g.restore();
        }
      } else {
        // Long warm shadows: the sun is low behind the trees, so they run towards us and to the left.
        const Ls = Math.min(tr.height, H) * 0.42;
        const ex = x - Ls * 0.965, ey = tr.baseY + Ls * 0.26;
        const lg = g.createLinearGradient(x, tr.baseY, ex, ey);
        lg.addColorStop(0, rgba(P.shadowRgb, P.shadowA));
        lg.addColorStop(1, rgba(P.shadowRgb, 0));
        g.fillStyle = lg;
        g.beginPath();
        g.moveTo(x + w * 0.3, tr.baseY - w * 0.16);
        g.lineTo(x + w * 0.3, tr.baseY + w * 0.16);
        g.lineTo(ex, ey + w * 0.1);
        g.lineTo(ex, ey - w * 0.06);
        g.closePath();
        g.fill();
      }
    }

    function drawMound(g, tr, P, L, theme) {
      const r = mulberry32((tr.seed ^ 0x2545f491) >>> 0);
      const w = tr.width;
      const x = trunkCenter(tr, 0);
      const rx = w * (0.95 + 0.5 * r()), ry = Math.max(1, w * 0.22);
      const cy = tr.baseY + w * 0.08;
      const mg = g.createLinearGradient(0, cy - ry, 0, cy + ry);
      mg.addColorStop(0, P.moundTop);
      mg.addColorStop(1, P.moundBottom);
      g.globalAlpha = 0.96;
      g.fillStyle = mg;
      g.beginPath();
      g.ellipse(x, cy, rx, ry, 0, 0, TAU);
      g.fill();
      if (theme === 0) {
        if (tr.rimN > 0.15) {
          g.globalAlpha = 0.3 * tr.rimN;
          g.fillStyle = P.rim;
          g.beginPath();
          g.ellipse(x + rx * 0.35, cy - ry * 0.2, rx * 0.6, ry * 0.7, 0, 0, TAU);
          g.fill();
        }
      } else if (L.cfg.detail >= 2) {
        // Grass standing up around the foot.
        const n = 6 + L.cfg.detail * 4;
        g.lineCap = 'round';
        g.lineWidth = Math.max(0.5 / L.sc, w * 0.03);
        for (let i = 0; i < n; i++) {
          const bx = x + (r() - 0.5) * rx * 2;
          const bh = w * (0.15 + 0.35 * r());
          g.globalAlpha = 0.6 + 0.3 * r();
          g.strokeStyle = r() < 0.5 ? P.trough : P.crest;
          g.beginPath();
          g.moveTo(bx, cy);
          g.quadraticCurveTo(bx + (r() - 0.5) * bh * 0.5, cy - bh * 0.6, bx + (r() - 0.5) * bh * 0.7, cy - bh);
          g.stroke();
        }
      }
      g.globalAlpha = 1;
    }

    function rimFor(tr, L, theme) {
      return theme === 0
        ? L.cfg.rimN * Math.exp(-sq((geom.lightX - tr.x) / (0.42 * W)))
        : L.cfg.rimD * (0.35 + 0.65 * Math.exp(-sq((geom.sunX - tr.x) / (0.35 * W))));
    }

    /* ---------------- The house ----------------
       The owner's home, standing in the second depth of the grove: a white Norwegian house of vertical boards
       and battens under a steep roof of red pantiles, the upper floor inside that roof so the eave of the main
       block sits low over its front windows, and in the middle of the long side a cross gable turned to us
       with two windows side by side up in it, a window and a glazed double door below, a few steps down to a
       flagstone terrace with a table and two chairs. Every window has one cross, as the owner's have, and the
       house is symmetric about the gable, as the owner says it is. It is laid out in metres from a photo
       of the house (the same layout the seasons scene paints) and projected a little from the front left (what
       lies farther back moves up and to the left), painted into its layer before that layer's trunks, so they
       stand in front of it, and hazed by the layer's fog as they are. By night the lit panes are kept out of
       that haze and given their glow afterwards, so the light reads as light and not as a paler patch of wall. */

    const KA = 0.38; // screen metres leftwards per metre of depth
    const KV = 0.16; // screen metres upwards per metre of depth

    function paintHouse(g, P, theme, L, lit) {
      const h = geom.house;
      const C = P.house;
      const m = h.m;
      h.outline = null;
      if (m < 3) return; // the footer strip on a phone: a blur that would not read as a house
      const night = theme === 0;
      const fine = m >= 9; // battens, muntins and tile columns only where they are more than a pixel apart
      const hair = Math.max(0.5 / L.sc, m * 0.04);
      const X = (x, a) => h.x + (x - KA * a) * m;
      const Y = (y, a) => h.baseY - (y + KV * a) * m;
      const path = (pts) => {
        g.beginPath();
        for (let i = 0; i < pts.length; i++) {
          const p = pts[i];
          if (i === 0) g.moveTo(X(p[0], p[2]), Y(p[1], p[2])); else g.lineTo(X(p[0], p[2]), Y(p[1], p[2]));
        }
        g.closePath();
      };
      const line = (x0, y0, a0, x1, y1, a1) => {
        g.beginPath();
        g.moveTo(X(x0, a0), Y(y0, a0));
        g.lineTo(X(x1, a1), Y(y1, a1));
        g.stroke();
      };
      const battens = (x0, x1, a, y0, y1) => {
        if (!fine) return;
        g.strokeStyle = C.board;
        g.lineWidth = hair;
        g.globalAlpha = 0.3;
        for (let x = x0 + 0.3; x < x1 - 0.05; x += 0.3) line(x, y0, a, x, y1, a);
        g.globalAlpha = 1;
      };
      const r = mulberry32(cfg.seed ^ 0x40c5e);
      // The silhouette, for the fog pass: round the main block, over the chimney, along the ridge and down the
      // right verge to the ground, then out to the foot of the cross gable, which stands nearer. The gable's
      // verges lie inside the main block's outline, so they are left out: a polygon that folded back over
      // itself would cut a hole with the even-odd clip.
      h.outline = [[-9.2, 0, -0.2], [-9.2, 0, 9.45], [-9.4, 3.4, 9.45], [-9.4, 8.3, 4.5], [-5.42, 8.3, 4.5],
        [-5.42, 10.05, 4.9], [-4.38, 10.05, 4.0], [-4.38, 8.3, 4.5], [9.4, 8.3, 4.5], [9.4, 3.4, -0.45],
        [9.2, 0, -0.2], [3.2, 0, -3.2], [-3.2, 0, -3.2]].map((p) => [X(p[0], p[2]), Y(p[1], p[2])]);
      g.save();
      g.globalAlpha = 1;
      g.lineCap = 'butt';
      g.lineJoin = 'miter';

      // The ground: a mown lawn by day, a shade lighter than the meadow, and the flagstones of the terrace,
      // which the snow covers by night.
      if (C.lawn) {
        g.fillStyle = C.lawn;
        g.globalAlpha = 0.7;
        g.beginPath();
        g.ellipse(X(0, -3), Y(0, -3), 16 * m, 1.8 * m, 0, 0, TAU);
        g.fill();
        g.globalAlpha = 1;
      }
      g.fillStyle = C.stone;
      path([[-8, 0, 0], [8.8, 0, 0], [8.8, 0, -6.5], [-8, 0, -6.5]]);
      g.fill();
      if (fine && !night) {
        g.strokeStyle = C.stoneLine;
        g.lineWidth = hair;
        g.globalAlpha = 0.45;
        for (let x = -7.4; x < 8.8; x += 0.6) line(x, 0, 0, x, 0, -6.5);
        for (let a = -0.6; a > -6.5; a -= 0.6) line(-8, 0, a, 8.8, 0, a);
        g.globalAlpha = 1;
      }

      // By day the house throws its shadow as the trunks throw theirs: down towards us and to the left.
      if (!night) {
        const Ls = 9.6 * m * 0.42;
        const sx = -0.965 * Ls, sy = 0.26 * Ls;
        const base = [[-9, 0, 0], [-3, 0, 0], [-3, 0, -3], [3, 0, -3], [3, 0, 0], [9, 0, 0]];
        const lg = g.createLinearGradient(X(-3, 0), Y(0, 0), X(-3, 0) + sx, Y(0, 0) + sy);
        lg.addColorStop(0, rgba(P.shadowRgb, P.shadowA * 0.9));
        lg.addColorStop(1, rgba(P.shadowRgb, 0));
        g.fillStyle = lg;
        g.beginPath();
        for (let i = 0; i < base.length; i++) {
          const p = base[i];
          if (i === 0) g.moveTo(X(p[0], p[2]), Y(p[1], p[2])); else g.lineTo(X(p[0], p[2]), Y(p[1], p[2]));
        }
        for (let i = base.length - 1; i >= 0; i--) g.lineTo(X(base[i][0], base[i][2]) + sx, Y(base[i][1], base[i][2]) + sy);
        g.closePath();
        g.fill();
      }

      // A window: white frame and sill, glass cut into panes by muntins, one cross unless told otherwise. On a
      // wall facing us it lies at a depth a between x0 and x1; on the end wall (end set) it lies along the depth
      // instead, between the depths x0 and x1 at the wall's x given as a, and the projection foreshortens and
      // shears it as it does the wall, so every piece of it is drawn as a quad in metres and not as a rectangle
      // on the screen. By night the glass is the lamp-lit room behind it, with a warm spill on the boards
      // around, and its screen box is noted for the fog pass to spare and the glow to come.
      const casement = (x0, y0, x1, y1, a, cols, rows, dim, end) => {
        const at = end
          ? (u, v) => [a, y0 + (y1 - y0) * v, x0 + (x1 - x0) * u]
          : (u, v) => [x0 + (x1 - x0) * u, y0 + (y1 - y0) * v, a];
        const w = x1 - x0, ht = y1 - y0;
        const quad = (u0, v0, u1, v1) => path([at(u0, v0), at(u1, v0), at(u1, v1), at(u0, v1)]);
        const cs = [at(0, 0), at(1, 0), at(1, 1), at(0, 1)].map((p) => [X(p[0], p[2]), Y(p[1], p[2])]);
        const gx = Math.min(cs[0][0], cs[1][0], cs[2][0], cs[3][0]), gy = Math.min(cs[0][1], cs[1][1], cs[2][1], cs[3][1]);
        const gw = Math.max(cs[0][0], cs[1][0], cs[2][0], cs[3][0]) - gx, gh = Math.max(cs[0][1], cs[1][1], cs[2][1], cs[3][1]) - gy;
        if (night) {
          const cx = gx + gw * 0.5, cy = gy + gh * 0.5, rad = Math.max(gw, gh) * 1.3;
          const sg = g.createRadialGradient(cx, cy, 0, cx, cy, rad);
          sg.addColorStop(0, rgba(C.glowRgb, dim ? 0.12 : 0.26));
          sg.addColorStop(1, rgba(C.glowRgb, 0));
          g.fillStyle = sg;
          g.fillRect(cx - rad, cy - rad, rad * 2, rad * 2);
        }
        const f = 0.1;
        g.fillStyle = C.trim;
        quad(-f / w, -f / ht, 1 + f / w, 1 + f / ht);
        g.fill();
        const pane = night ? (dim ? C.paneDim : C.pane) : C.glass;
        const pg = g.createLinearGradient(0, gy, 0, gy + gh);
        pg.addColorStop(0, pane[0]);
        pg.addColorStop(1, pane[1]);
        g.fillStyle = pg;
        quad(0, 0, 1, 1);
        g.fill();
        if (fine) {
          g.strokeStyle = night ? C.muntin : C.trim;
          g.lineWidth = Math.max(hair, 0.05 * m);
          g.globalAlpha = night ? 0.65 : 0.9;
          for (let i = 1; i < cols; i++) line(...at(i / cols, 0), ...at(i / cols, 1));
          for (let j = 1; j < rows; j++) line(...at(0, j / rows), ...at(1, j / rows));
          g.globalAlpha = 1;
        }
        g.fillStyle = night ? C.snow : C.trim;
        quad(-0.18 / w, -(f + Math.max(hair / m, 0.09)) / ht, 1 + 0.18 / w, -f / ht);
        g.fill();
        if (night) lit.push([gx, gy, gw, gh, dim ? 0.45 : 1]);
      };

      // The main block, long and low, 18 m from gable to gable with the entrance in the middle of its front, as
      // the owner says: its left end wall in shade, with a window up in the gable and one towards the back end
      // (the right end wall is hidden by the projection), its front white with one window each side of the
      // cross gable.
      g.fillStyle = C.wallShade;
      path([[-9, 0, 0], [-9, 0, 9], [-9, 3.4, 9], [-9, 8.3, 4.5], [-9, 3.4, 0]]);
      g.fill();
      casement(4.0, 4.6, 5.0, 5.9, -9, 2, 2, true, true);
      casement(5.6, 1.0, 6.8, 2.4, -9, 2, 2, false, true);
      // The low white railing of the small deck along the foot of that wall.
      if (fine) {
        g.strokeStyle = C.trim;
        g.lineWidth = hair;
        g.globalAlpha = 0.8;
        line(-9.6, 0.95, 0.4, -9.6, 0.95, 8.6);
        for (let a = 0.4; a <= 8.6; a += 1.025) line(-9.6, 0, a, -9.6, 0.95, a);
        g.globalAlpha = 1;
      }
      const wg = g.createLinearGradient(X(-9, 0), 0, X(9, 0), 0);
      wg.addColorStop(0, C.wall);
      wg.addColorStop(1, C.wallWarm);
      g.fillStyle = wg;
      path([[-9, 0, 0], [9, 0, 0], [9, 3.4, 0], [-9, 3.4, 0]]);
      g.fill();
      battens(-9, 9, 0, 0, 3.4);
      casement(-6.6, 1.0, -5.5, 2.4, 0, 2, 2, false);
      casement(5.5, 1.0, 6.6, 2.4, 0, 2, 2, false);

      // A roof slope: the pantiles, their courses as lines across the slope, the columns of tiles up it, and
      // by night the snow that lies on it, stopping short of the eaves where a course of red still shows. The
      // quad runs along the eaves first and back along the ridge.
      const slope = (q, lightK) => {
        const b0 = [X(q[0][0], q[0][2]), Y(q[0][1], q[0][2])], b1 = [X(q[1][0], q[1][2]), Y(q[1][1], q[1][2])];
        const t1 = [X(q[2][0], q[2][2]), Y(q[2][1], q[2][2])], t0 = [X(q[3][0], q[3][2]), Y(q[3][1], q[3][2])];
        const px = (A, B, t) => A[0] + (B[0] - A[0]) * t, py = (A, B, t) => A[1] + (B[1] - A[1]) * t;
        const outline = () => {
          g.beginPath();
          g.moveTo(b0[0], b0[1]);
          g.lineTo(b1[0], b1[1]);
          g.lineTo(t1[0], t1[1]);
          g.lineTo(t0[0], t0[1]);
          g.closePath();
        };
        outline();
        if (C.roofLit) {
          const xl = Math.min(b0[0], t0[0]), xr = Math.max(b1[0], t1[0]);
          const rg = g.createLinearGradient(xl, 0, xr, 0);
          rg.addColorStop(0, C.roof);
          rg.addColorStop(1, rgba(mixRgb(hexRgb(C.roof), hexRgb(C.roofLit), lightK), 1));
          g.fillStyle = rg;
        } else {
          g.fillStyle = C.roof;
        }
        g.fill();
        const n = fine ? 12 : 5;
        g.strokeStyle = C.roofLine;
        g.lineWidth = hair;
        g.globalAlpha = 0.4;
        g.beginPath();
        for (let i = 1; i < n; i++) {
          const t = i / n;
          g.moveTo(px(b0, t0, t), py(b0, t0, t));
          g.lineTo(px(b1, t1, t), py(b1, t1, t));
        }
        g.stroke();
        if (fine) {
          g.globalAlpha = 0.14;
          g.beginPath();
          const len = Math.hypot(b1[0] - b0[0], b1[1] - b0[1]);
          const nc = Math.floor(len / (0.3 * m));
          for (let i = 1; i < nc; i++) {
            const u = i / nc;
            g.moveTo(px(b0, b1, u), py(b0, b1, u));
            g.lineTo(px(t0, t1, u), py(t0, t1, u));
          }
          g.stroke();
        }
        g.globalAlpha = 1;
        if (night) {
          // Snow from the ridge down to a ragged edge a course or two above the eaves.
          g.beginPath();
          const nb = 9;
          for (let i = 0; i <= nb; i++) {
            const u = i / nb;
            const t = 0.1 + 0.07 * r();
            const x = px(b0, b1, u) + (px(t0, t1, u) - px(b0, b1, u)) * t;
            const y = py(b0, b1, u) + (py(t0, t1, u) - py(b0, b1, u)) * t;
            if (i === 0) g.moveTo(x, y); else g.lineTo(x, y);
          }
          g.lineTo(t1[0], t1[1]);
          g.lineTo(t0[0], t0[1]);
          g.closePath();
          const sg = g.createLinearGradient(0, Math.min(t0[1], t1[1]), 0, Math.max(b0[1], b1[1]));
          sg.addColorStop(0, C.snow);
          sg.addColorStop(1, C.snowShade);
          g.fillStyle = sg;
          g.globalAlpha = 0.96;
          g.fill();
          g.globalAlpha = 1;
        }
      };
      // The main roof rises from an eave at 3.4 m, low over the front window, to the ridge at 8.3 m, so the
      // upper floor is inside it, as in the photo.
      slope([[-9.4, 3.4, -0.45], [9.4, 3.4, -0.45], [9.4, 8.3, 4.5], [-9.4, 8.3, 4.5]], 1);
      // The fascia along the eaves, the bargeboards of the left gable, an inverted V seen from the side, and
      // the front bargeboard of the right gable, whose back one lies behind the roof.
      g.strokeStyle = C.trim;
      g.lineWidth = Math.max(hair, 0.2 * m);
      line(-9.4, 3.4, -0.45, 9.4, 3.4, -0.45);
      g.lineWidth = Math.max(hair, 0.24 * m);
      line(-9.4, 3.35, -0.45, -9.4, 8.4, 4.5);
      line(-9.4, 8.4, 4.5, -9.4, 3.35, 9.45);
      line(9.4, 3.35, -0.45, 9.4, 8.4, 4.5);

      // The chimney, red-rendered, straddling the ridge with a thin cap (snow by night). Its foot follows the
      // roof: the front slope on its front face, both slopes on the side we see.
      g.fillStyle = C.chimneyShade;
      path([[-5.3, 7.9, 4.1], [-5.3, 9.9, 4.1], [-5.3, 9.9, 4.9], [-5.3, 7.9, 4.9], [-5.3, 8.3, 4.5]]);
      g.fill();
      g.fillStyle = C.chimney;
      path([[-5.3, 7.9, 4.1], [-4.5, 7.9, 4.1], [-4.5, 9.9, 4.1], [-5.3, 9.9, 4.1]]);
      g.fill();
      g.fillStyle = night ? C.snow : C.trim;
      path([[-5.42, 9.9, 4.0], [-4.38, 9.9, 4.0], [-4.38, 10.05, 4.0], [-5.42, 10.05, 4.0]]);
      g.fill();

      // The cross gable in the middle of the front, a full-height wall of 5.2 m with its own roof: its left wall
      // in shade, standing up out of the main roof that dies into it, its left slope a narrow red face running
      // back to the main ridge,
      // then the gable itself with two windows side by side up in it, a window left of centre and the glazed
      // double door right of it below, and white bargeboards along the verges.
      g.fillStyle = C.wallShade;
      path([[-3, 0, -3], [-3, 0, 0], [-3, 5.2, 0], [-3, 5.2, -3]]);
      g.fill();
      slope([[-3.45, 5.2, -3.4], [-3.45, 5.2, 1.36], [0, 8.3, 4.5], [0, 8.3, -3.4]], 0.35);
      const fg = g.createLinearGradient(X(-3, -3), 0, X(3, -3), 0);
      fg.addColorStop(0, C.wall);
      fg.addColorStop(1, C.wallWarm);
      g.fillStyle = fg;
      path([[-3, 0, -3], [3, 0, -3], [3, 5.2, -3], [0, 8.3, -3], [-3, 5.2, -3]]);
      g.fill();
      battens(-3, 3, -3, 0, 5.2);
      if (fine) {
        g.strokeStyle = C.board;
        g.lineWidth = hair;
        g.globalAlpha = 0.3;
        for (let x = -2.7; x < 2.9; x += 0.3) line(x, 5.2, -3, x, 8.3 - 1.033 * Math.abs(x), -3);
        g.globalAlpha = 1;
      }
      casement(-1.45, 5.4, -0.45, 6.6, -3, 2, 2, true);
      casement(0.45, 5.4, 1.45, 6.6, -3, 2, 2, true);
      casement(-2.3, 1.0, -1.2, 2.4, -3, 2, 2, false);
      g.fillStyle = C.trim;
      path([[0.1, 0.45, -3], [1.9, 0.45, -3], [1.9, 2.5, -3], [0.1, 2.5, -3]]);
      g.fill();
      casement(0.22, 0.6, 0.95, 2.35, -3, 1, 2, false);
      casement(1.05, 0.6, 1.78, 2.35, -3, 1, 2, false);
      g.strokeStyle = C.trim;
      g.lineWidth = Math.max(hair, 0.26 * m);
      line(-3.55, 5.1, -3.45, 0, 8.45, -3.45);
      line(0, 8.45, -3.45, 3.55, 5.1, -3.45);
      g.strokeStyle = C.roofLine;
      g.lineWidth = hair;
      g.globalAlpha = 0.35;
      line(-3.55, 4.95, -3.45, 0, 8.3, -3.45);
      line(0, 8.3, -3.45, 3.55, 4.95, -3.45);
      g.globalAlpha = 1;

      // The landing before the door and two steps down to the terrace, and the lamp on the wall between the
      // window and the door.
      g.fillStyle = night ? C.snow : C.stoneLight;
      path([[-0.5, 0.45, -3], [2.5, 0.45, -3], [2.5, 0.45, -4.1], [-0.5, 0.45, -4.1]]);
      g.fill();
      g.fillStyle = C.stoneLine;
      path([[-0.5, 0.45, -4.1], [2.5, 0.45, -4.1], [2.5, 0.22, -4.1], [-0.5, 0.22, -4.1]]);
      g.fill();
      g.fillStyle = night ? C.snow : C.stoneLight;
      path([[-0.5, 0.22, -4.1], [2.5, 0.22, -4.1], [2.5, 0.22, -4.8], [-0.5, 0.22, -4.8]]);
      g.fill();
      g.fillStyle = C.stoneLine;
      path([[-0.5, 0.22, -4.8], [2.5, 0.22, -4.8], [2.5, 0, -4.8], [-0.5, 0, -4.8]]);
      g.fill();
      if (night) {
        g.fillStyle = C.lamp;
        g.beginPath();
        g.arc(X(-0.5, -3), Y(2.2, -3), Math.max(1 / L.sc, 0.11 * m), 0, TAU);
        g.fill();
        lit.push([X(-0.5, -3) - 0.11 * m, Y(2.2, -3) - 0.11 * m, 0.22 * m, 0.22 * m, 0.5]);
      } else {
        g.fillStyle = C.furniture;
        g.fillRect(X(-0.57, -3), Y(2.3, -3), 0.14 * m, 0.22 * m);
      }

      // The table and its two chairs on the terrace, capped with snow by night.
      const seat = (x, a) => {
        g.fillStyle = C.furniture;
        g.beginPath();
        g.ellipse(X(x, a), Y(0.45, a), 0.3 * m, 0.11 * m, 0, 0, TAU);
        g.fill();
        g.fillRect(X(x - 0.27, a), Y(1.0, a), 0.54 * m, 0.5 * m);
        g.fillRect(X(x - 0.22, a), Y(0.45, a), 0.06 * m, 0.45 * m);
        g.fillRect(X(x + 0.16, a), Y(0.45, a), 0.06 * m, 0.45 * m);
        if (night) {
          g.fillStyle = C.snow;
          g.fillRect(X(x - 0.27, a), Y(1.06, a), 0.54 * m, 0.08 * m);
        }
      };
      seat(-6.9, -4.6);
      seat(-4.7, -4.6);
      g.fillStyle = C.furniture;
      g.fillRect(X(-5.83, -4.6), Y(0.7, -4.6), 0.06 * m, 0.7 * m);
      g.beginPath();
      g.ellipse(X(-5.8, -4.6), Y(0.72, -4.6), 0.5 * m, 0.17 * m, 0, 0, TAU);
      g.fill();
      if (night) {
        g.fillStyle = C.snow;
        g.beginPath();
        g.ellipse(X(-5.8, -4.6), Y(0.8, -4.6), 0.46 * m, 0.14 * m, 0, 0, TAU);
        g.fill();
        // Snow banked along the foot of the walls.
        g.beginPath();
        const foot = [[-9, 0.3, 0], [-3, 0.3, 0], [-3, 0.3, -3], [3, 0.3, -3], [3, 0.3, 0], [9, 0.3, 0]];
        for (let i = 0; i < foot.length; i++) {
          const p = foot[i];
          if (i === 0) g.moveTo(X(p[0], p[2]), Y(p[1], p[2])); else g.lineTo(X(p[0], p[2]), Y(p[1], p[2]));
        }
        g.lineTo(X(9.2, -0.2), Y(0, -0.2));
        g.lineTo(X(3.4, -0.2), Y(0, -0.2));
        g.lineTo(X(3.2, -3.2), Y(0, -3.2));
        g.lineTo(X(-9.2, -0.2), Y(0, -0.2));
        g.closePath();
        g.fillStyle = C.snow;
        g.globalAlpha = 0.9;
        g.fill();
        g.globalAlpha = 1;
      }
      g.restore();
    }

    // Night, after the fog: the glow of each lit pane, the light lying on the snow before the ground-floor
    // windows and the door, and a thread of smoke leaning away from the chimney.
    function paintHouseLight(g, P, L, lit) {
      const h = geom.house;
      const C = P.house;
      const m = h.m;
      const X = (x, a) => h.x + (x - KA * a) * m;
      const Y = (y, a) => h.baseY - (y + KV * a) * m;
      const glow = C.glowRgb;
      g.save();
      g.globalCompositeOperation = 'lighter';
      for (const w of lit) {
        const cx = w[0] + w[2] * 0.5, cy = w[1] + w[3] * 0.5, rad = Math.max(w[2], w[3]) * 1.8;
        const rg = g.createRadialGradient(cx, cy, 0, cx, cy, rad);
        rg.addColorStop(0, rgba(glow, 0.3 * w[4]));
        rg.addColorStop(0.35, rgba(glow, 0.1 * w[4]));
        rg.addColorStop(1, rgba(glow, 0));
        g.fillStyle = rg;
        g.fillRect(cx - rad, cy - rad, rad * 2, rad * 2);
      }
      // Before the two front windows, the gable's ground-floor window, the door and, fainter, the window at
      // the back of the end wall.
      const pools = [[-6.05, -1.9, 2.3, 0.7, 0.3], [6.05, -1.9, 2.3, 0.7, 0.3], [-1.75, -4.9, 2.0, 0.65, 0.3],
        [1.0, -5.8, 3.0, 1.0, 0.34], [-10.6, 6.2, 1.6, 0.5, 0.18]];
      for (const p of pools) {
        const rad = p[2] * m;
        g.save();
        g.translate(X(p[0], p[1]), Y(0, p[1]));
        g.scale(1, p[3] / p[2]);
        const rg = g.createRadialGradient(0, 0, 0, 0, 0, rad);
        rg.addColorStop(0, rgba(glow, p[4]));
        rg.addColorStop(0.45, rgba(glow, p[4] * 0.4));
        rg.addColorStop(1, rgba(glow, 0));
        g.fillStyle = rg;
        g.fillRect(-rad, -rad, rad * 2, rad * 2);
        g.restore();
      }
      g.globalCompositeOperation = 'source-over';
      if (m >= 6) {
        const smoke = hexRgb(C.smoke);
        const sx = X(-4.9, 4.5), sy = Y(10.05, 4.5);
        g.lineCap = 'round';
        let px = sx, py = sy;
        const n = 14;
        for (let i = 1; i <= n; i++) {
          const t = i / n;
          const x = sx + (1.8 * t * t + 0.28 * Math.sin(i * 1.25) * t) * m;
          const y = sy - 0.5 * i * m;
          g.strokeStyle = rgba(smoke, 0.32 * (1 - t) * Math.min(1, 0.4 + 0.3 * i));
          g.lineWidth = (0.12 + 0.55 * t) * m;
          g.beginPath();
          g.moveTo(px, py);
          g.lineTo(x, y);
          g.stroke();
          px = x;
          py = y;
        }
      }
      g.restore();
    }

    /* ---------------- Pre-rendered canvases ---------------- */

    function renderLayer(k, theme) {
      const P = PALETTES[theme];
      const L = geom.layers[k];
      const c = makeCanvas(L.w * L.sc, L.h * L.sc);
      const g = c.getContext('2d');
      if (!g) return c;
      g.setTransform(L.sc, 0, 0, L.sc, -L.x0 * L.sc, -L.y0 * L.sc);

      // Mist pooled at this depth, veiling everything farther away.
      if (L.cfg.mist > 0) {
        const top = L.baseMin - H * 0.12, bot = L.baseMax + H * 0.06;
        const mg = g.createLinearGradient(0, top, 0, bot);
        mg.addColorStop(0, rgba(P.mistRgb, 0));
        mg.addColorStop(clamp01((L.baseAvg - top) / (bot - top)), rgba(P.mistRgb, L.cfg.mist));
        mg.addColorStop(1, rgba(P.mistRgb, 0));
        g.fillStyle = mg;
        g.fillRect(L.x0, top, L.w, bot - top);
      }

      const lit = []; // the house's lamp-lit panes, in CSS pixels, for the fog pass and the glow
      if (geom.house && geom.house.layer === k) paintHouse(g, P, theme, L, lit);

      for (const tr of L.trunks) tr.rimN = rimFor(tr, L, 0);
      for (const tr of L.trunks) drawShadow(g, tr, P, theme);

      for (const tr of L.trunks) {
        const sc = L.sc;
        const tw = Math.max(2, Math.ceil(tr.width * 1.0 * sc));
        const th = Math.max(2, Math.ceil((tr.baseY + tr.width * 0.15 - tr.visTop) * sc));
        const t = scratch(tw, th);
        if (!t) continue;
        paintBark(t, tw, th, tr, P, L, rimFor(tr, L, theme), theme);
        blitTrunk(g, tw, th, tr, sc);
        drawBranches(g, tr, P, L);
        if (P.canopy) drawCanopy(g, tr, P, L);
        drawMound(g, tr, P, L, theme);
      }

      // Atmosphere: blend the whole layer towards the fog colour, thicker near the ground.
      if (L.cfg.fog > 0) {
        const fg = g.createLinearGradient(0, L.y0, 0, L.baseAvg);
        fg.addColorStop(0, rgba(P.fogRgb, L.cfg.fog));
        fg.addColorStop(1, rgba(P.fogLowRgb, Math.min(0.92, L.cfg.fog + 0.14)));
        g.globalCompositeOperation = 'source-atop';
        g.fillStyle = fg;
        const house = geom.house && geom.house.layer === k && geom.house.outline ? geom.house : null;
        if (house && theme === 1) {
          // By day the house keeps more of its colour than its depth strictly allows, so that it is the white
          // house with the red roof and not a pastel ghost of one. The trunks crossing it are so near the
          // fog's own colour that the lighter haze hardly tells on them.
          g.save();
          g.beginPath();
          g.rect(L.x0, L.y0, L.w, L.h);
          for (let i = 0; i < house.outline.length; i++) {
            const p = house.outline[i];
            if (i === 0) g.moveTo(p[0], p[1]); else g.lineTo(p[0], p[1]);
          }
          g.closePath();
          g.clip('evenodd');
          g.fillRect(L.x0, L.y0, L.w, L.h);
          g.restore();
          g.save();
          g.beginPath();
          for (let i = 0; i < house.outline.length; i++) {
            const p = house.outline[i];
            if (i === 0) g.moveTo(p[0], p[1]); else g.lineTo(p[0], p[1]);
          }
          g.closePath();
          g.clip();
          g.globalAlpha = 0.55;
          g.fillRect(L.x0, L.y0, L.w, L.h);
          g.globalAlpha = 1;
          g.restore();
        } else if (lit.length) {
          // Mist dims a lamp far less than it dims what the lamp shines on: the lit panes keep their light,
          // and so does the sliver of any trunk crossing one, which that lamp lights.
          g.save();
          g.beginPath();
          g.rect(L.x0, L.y0, L.w, L.h);
          for (const w of lit) g.rect(w[0], w[1], w[2], w[3]);
          g.clip('evenodd');
          g.fillRect(L.x0, L.y0, L.w, L.h);
          g.restore();
        } else {
          g.fillRect(L.x0, L.y0, L.w, L.h);
        }
        g.globalCompositeOperation = 'source-over';
      }
      if (lit.length) paintHouseLight(g, P, L, lit);
      return c;
    }

    function renderSky(theme) {
      const P = PALETTES[theme];
      const R = geom.sky;
      const c = makeCanvas(R.w * R.sc, R.h * R.sc);
      const g = c.getContext('2d');
      if (!g) return c;
      g.setTransform(R.sc, 0, 0, R.sc, -R.x0 * R.sc, -R.y0 * R.sc);
      const hy = geom.hy;
      const sg = g.createLinearGradient(0, 0, 0, hy);
      for (const st of P.skyStops) sg.addColorStop(st[0], st[1]);
      g.fillStyle = sg;
      g.fillRect(R.x0, R.y0, R.w, R.h);
      // A wide, faint brightening along the horizon.
      g.save();
      g.translate(W * 0.6, hy);
      g.scale(1, 0.28);
      const hg = g.createRadialGradient(0, 0, 0, 0, 0, W * 0.75);
      const hc = hexRgb(P.horizonGlow[0]);
      hg.addColorStop(0, rgba(hc, P.horizonGlow[1]));
      hg.addColorStop(1, rgba(hc, 0));
      g.fillStyle = hg;
      g.fillRect(-W * 0.75, -W * 0.75, W * 1.5, W * 1.5);
      g.restore();
      if (P.sun) {
        const sx = geom.sunX, sy = geom.sunY, sr = geom.sunR;
        const haze = hexRgb(P.sun.haze), halo = hexRgb(P.sun.halo), core = hexRgb(P.sun.core);
        const hz = g.createRadialGradient(sx, sy, 0, sx, sy, H * 0.95);
        hz.addColorStop(0, rgba(haze, 0.55));
        hz.addColorStop(0.35, rgba(haze, 0.2));
        hz.addColorStop(1, rgba(haze, 0));
        g.fillStyle = hz;
        g.fillRect(R.x0, R.y0, R.w, R.h);
        const ha = g.createRadialGradient(sx, sy, sr * 0.8, sx, sy, sr * 3.2);
        ha.addColorStop(0, rgba(halo, 0.85));
        ha.addColorStop(1, rgba(halo, 0));
        g.fillStyle = ha;
        g.fillRect(sx - sr * 3.2, sy - sr * 3.2, sr * 6.4, sr * 6.4);
        const cg = g.createRadialGradient(sx, sy, 0, sx, sy, sr);
        cg.addColorStop(0, rgba(core, 1));
        cg.addColorStop(0.85, rgba(core, 1));
        cg.addColorStop(1, rgba(halo, 0.9));
        g.fillStyle = cg;
        g.beginPath();
        g.arc(sx, sy, sr, 0, TAU);
        g.fill();
      }
      return c;
    }

    function wave(g, x0, x1, yb, amp, f1, f2, ph1, ph2) {
      const step = 14;
      for (let x = x0; x <= x1 + step; x += step) {
        const y = yb + amp * Math.sin(x * f1 + ph1) + amp * 0.5 * Math.sin(x * f2 + ph2);
        if (x === x0) g.moveTo(x, y); else g.lineTo(x, y);
      }
    }

    function renderGround(theme) {
      const P = PALETTES[theme];
      const R = geom.ground;
      const c = makeCanvas(R.w * R.sc, R.h * R.sc);
      const g = c.getContext('2d');
      if (!g) return c;
      g.setTransform(R.sc, 0, 0, R.sc, -R.x0 * R.sc, -R.y0 * R.sc);
      const hy = geom.hy;
      const depth = H - hy;
      const x0 = R.x0, x1 = R.x0 + R.w, yEnd = R.y0 + R.h;
      const gg = g.createLinearGradient(0, hy, 0, H);
      for (const st of P.ground) gg.addColorStop(st[0], st[1]);
      g.fillStyle = gg;
      g.fillRect(x0, R.y0, R.w, R.h);

      // Soft drifts (or low swells of meadow): a lit crest over a shaded lee, farther ones flatter.
      const r = mulberry32((cfg.seed ^ 0x6a09e667) >>> 0);
      const crest = hexRgb(P.crest), trough = hexRgb(P.trough);
      const nb = 9;
      for (let i = 0; i < nb; i++) {
        const t0 = (i + 0.5) / nb;
        const yb = hy + depth * Math.pow(t0, 1.35);
        const amp = depth * 0.012 * (1 + 2.5 * t0);
        const f1 = ((2 + 3 * r()) / W) * TAU, f2 = ((5 + 6 * r()) / W) * TAU;
        const p1 = r() * TAU, p2 = r() * TAU;
        const band = depth * 0.06 * (0.5 + t0);
        g.beginPath();
        wave(g, x0, x1, yb - amp * 0.8, amp, f1, f2, p1, p2);
        g.lineTo(x1, yb + band);
        g.lineTo(x0, yb + band);
        g.closePath();
        const tg = g.createLinearGradient(0, yb - amp * 2 - band * 0.5, 0, yb);
        tg.addColorStop(0, rgba(trough, 0));
        tg.addColorStop(1, rgba(trough, 0.12 + 0.1 * t0));
        g.fillStyle = tg;
        g.fill();
        g.beginPath();
        wave(g, x0, x1, yb, amp, f1, f2, p1, p2);
        g.lineTo(x1, yEnd);
        g.lineTo(x0, yEnd);
        g.closePath();
        const cg = g.createLinearGradient(0, yb - amp, 0, yb + band);
        cg.addColorStop(0, rgba(crest, 0.16 + 0.12 * t0));
        cg.addColorStop(1, rgba(crest, 0));
        g.fillStyle = cg;
        g.fill();
      }

      // Glints in the snow, or grass and a few small flowers.
      const fleck = P.fleck;
      const nf = cfg.scroll ? 420 : 260;
      for (let i = 0; i < nf; i++) {
        const x = x0 + r() * R.w;
        const d = Math.pow(r(), 0.7);
        const y = hy + depth * d;
        const s = (0.4 + 1.1 * d) * (0.6 + 0.8 * r());
        const a = r();
        if (theme === 0) {
          g.globalAlpha = 0.12 + 0.4 * a * a;
          g.fillStyle = fleck;
          g.fillRect(x, y, s, s);
        } else {
          g.globalAlpha = 0.25 + 0.4 * a;
          g.fillStyle = a < 0.45 ? P.trough : a < 0.9 ? P.crest : fleck;
          g.fillRect(x, y - s * 2, Math.max(0.6, s * 0.5), s * 2.2);
        }
      }
      g.globalAlpha = 1;

      // The warm light lying on the ground near its source.
      const tc = hexRgb(P.groundTint[0]);
      const lx = theme === 0 ? geom.lightX : geom.sunX;
      const ly = theme === 0 ? geom.lightY : hy + depth * 0.1;
      const lr = theme === 0 ? W * 0.6 : W * 0.5;
      const lg = g.createRadialGradient(lx, ly, 0, lx, ly, lr);
      lg.addColorStop(0, rgba(tc, P.groundTint[1]));
      lg.addColorStop(0.5, rgba(tc, P.groundTint[1] * 0.35));
      lg.addColorStop(1, rgba(tc, 0));
      g.fillStyle = lg;
      g.fillRect(x0, R.y0, R.w, R.h);
      return c;
    }

    // Washes laid over the whole picture: calm for the title, low mist, and the sun's bloom by day.
    function renderOverlay(theme) {
      const P = PALETTES[theme];
      const sc = dpr * 0.35;
      const c = makeCanvas(W * sc, H * sc);
      const g = c.getContext('2d');
      if (!g) return c;
      g.setTransform(sc, 0, 0, sc, 0, 0);
      const hy = geom.hy;
      const mist = P.mistRgb;
      const lg = g.createLinearGradient(0, hy - H * 0.06, 0, H);
      lg.addColorStop(0, rgba(mist, 0));
      lg.addColorStop(0.35, rgba(mist, theme === 0 ? 0.1 : 0.16));
      lg.addColorStop(1, rgba(mist, 0.04));
      g.fillStyle = lg;
      g.fillRect(0, hy - H * 0.06, W, H - hy + H * 0.06);
      if (cfg.calm) {
        const wc = hexRgb(P.wash[0]);
        g.save();
        g.translate(W * 0.2, H * 0.96);
        g.scale(1.45, 1);
        const rr = Math.max(W, H) * 0.5;
        const wg = g.createRadialGradient(0, 0, 0, 0, 0, rr);
        wg.addColorStop(0, rgba(wc, P.wash[1]));
        wg.addColorStop(0.55, rgba(wc, P.wash[1] * 0.55));
        wg.addColorStop(1, rgba(wc, 0));
        g.fillStyle = wg;
        g.fillRect(-rr, -rr, rr * 2, rr * 2);
        g.restore();
      }
      if (P.bloom) {
        const bc = hexRgb(P.bloom[0]);
        const br = H * (cfg.scroll ? 0.34 : 0.6);
        const bg = g.createRadialGradient(geom.sunX, geom.sunY, 0, geom.sunX, geom.sunY, br);
        bg.addColorStop(0, rgba(bc, P.bloom[1]));
        bg.addColorStop(1, rgba(bc, 0));
        g.fillStyle = bg;
        g.fillRect(0, 0, W, H);
      }
      return c;
    }

    // A horizontally tileable band of soft fog blobs that drifts with the wind.
    function renderFog(theme) {
      const P = PALETTES[theme];
      const sc = dpr * 0.35;
      const fw = geom.fogW, fh = geom.fogH;
      const c = makeCanvas(fw * sc, fh * sc);
      const g = c.getContext('2d');
      if (!g) return c;
      g.setTransform(sc, 0, 0, sc, 0, 0);
      const r = mulberry32((cfg.seed ^ 0x3c6ef372) >>> 0);
      const col = hexRgb(P.fogTex);
      for (let i = 0; i < 34; i++) {
        const x = r() * fw, y = fh * (0.35 + 0.4 * r());
        const rx = fw * (0.05 + 0.1 * r()), ky = 0.28 + 0.12 * r();
        const a = (0.05 + 0.08 * r()) * P.fogTexA;
        for (let k = -1; k <= 1; k++) {
          g.save();
          g.translate(x + k * fw, y);
          g.scale(1, ky);
          const rg = g.createRadialGradient(0, 0, 0, 0, 0, rx);
          rg.addColorStop(0, rgba(col, a));
          rg.addColorStop(1, rgba(col, 0));
          g.fillStyle = rg;
          g.fillRect(-rx, -rx, rx * 2, rx * 2);
          g.restore();
        }
      }
      return c;
    }

    function renderShared() {
      const sc = dpr * 0.3;
      const ember = makeCanvas(W * sc, H * sc);
      const g = ember.getContext('2d');
      if (g) {
        g.setTransform(sc, 0, 0, sc, 0, 0);
        const ec = hexRgb('#e6a45c');
        const rr = W * (cfg.scroll ? 0.7 : 0.55);
        const eg = g.createRadialGradient(geom.lightX, geom.lightY, 0, geom.lightX, geom.lightY, rr);
        eg.addColorStop(0, rgba(ec, 0.22));
        eg.addColorStop(0.4, rgba(ec, 0.08));
        eg.addColorStop(1, rgba(ec, 0));
        g.fillStyle = eg;
        g.fillRect(0, 0, W, H);
      }
      if (!shared) {
        shared = {
          flake: [makeDotSprite(16, [236, 242, 255], 0.45), makeDotSprite(24, [236, 242, 255], 0.35), makeDotSprite(48, [236, 242, 255], 0.08)],
          mote: [makeDotSprite(24, [255, 236, 190], 0.18), makeDotSprite(40, [255, 240, 205], 0.12)],
          aurora: cfg.aurora ? CURTAINS.map((cu) => makeAuroraSprite(cu.a, cu.b)) : [],
          glow: cfg.aurora ? makeDotSprite(64, hexRgb('#5fe3b9'), 0.01) : null,
        };
      }
      shared.ember = ember;
    }

    /* ---------------- Building, lazily and in idle time ---------------- */

    function emptySet() {
      return { sky: null, ground: null, overlay: null, fog: null, layers: [null, null, null, null, null] };
    }

    const PARTS = ['sky', 'ground', 'overlay', 'fog', 0, 1, 2, 3, 4];

    function buildPart(theme, part) {
      const set = sets[theme] || (sets[theme] = emptySet());
      if (typeof part === 'number') {
        if (!set.layers[part]) set.layers[part] = renderLayer(part, theme);
      } else if (!set[part]) {
        set[part] = part === 'sky' ? renderSky(theme)
          : part === 'ground' ? renderGround(theme)
          : part === 'overlay' ? renderOverlay(theme)
          : renderFog(theme);
      }
    }

    function ensureSet(theme) {
      const t0 = performance.now();
      for (const p of PARTS) buildPart(theme, p);
      stats.buildMs = Math.round(performance.now() - t0);
    }

    function setComplete(theme) {
      const s = sets[theme];
      if (!s || !s.sky || !s.ground || !s.overlay || !s.fog) return false;
      for (const l of s.layers) if (!l) return false;
      return true;
    }

    // Phones and small-memory devices keep only the theme on screen: the other one is painted when asked for.
    function lowMemory() {
      const narrow = typeof innerWidth === 'number' && innerWidth < 900;
      const dm = typeof navigator !== 'undefined' ? navigator.deviceMemory : undefined;
      return narrow || (typeof dm === 'number' && dm < 4);
    }

    function releaseSet(theme) {
      const s = sets[theme];
      if (!s) return;
      for (const key of ['sky', 'ground', 'overlay', 'fog']) if (s[key]) s[key].width = 0;
      for (const l of s.layers) if (l) l.width = 0;
      sets[theme] = null;
    }

    // Once a fade has finished on a low-memory device, let the hidden theme's canvases go.
    function afterFade() {
      if (!lowMemory()) return;
      idleQueue = idleQueue.filter((job) => job[0] === mixTo);
      releaseSet(1 - mixTo);
    }

    function cancelIdle() {
      if (!idleHandle) return;
      if (typeof cancelIdleCallback === 'function') cancelIdleCallback(idleHandle);
      else clearTimeout(idleHandle);
      idleHandle = 0;
    }

    function scheduleIdle() {
      if (idleHandle || !idleQueue.length || destroyed) return;
      const run = () => {
        idleHandle = 0;
        if (destroyed || !geom) return;
        const job = idleQueue.shift();
        if (job) buildPart(job[0], job[1]);
        scheduleIdle();
      };
      idleHandle = typeof requestIdleCallback === 'function'
        ? requestIdleCallback(run, { timeout: 2500 })
        : setTimeout(run, 120);
    }

    function rebuild() {
      const rect = el.getBoundingClientRect();
      const w = Math.round(rect.width), h = Math.round(rect.height);
      if (w < 2 || h < 2) return false;
      const ratio = (typeof devicePixelRatio === 'number' && devicePixelRatio) || 1;
      const nd = Math.min(cfg.dprCap, ratio);
      if (geom && w === W && h === H && nd === dpr) return true;
      const oldW = W, oldH = H;
      W = w; H = h; dpr = nd;
      canvas.width = Math.round(W * dpr);
      canvas.height = Math.round(H * dpr);
      ctx.imageSmoothingEnabled = true;
      if ('imageSmoothingQuality' in ctx) ctx.imageSmoothingQuality = 'high';

      cancelIdle();
      idleQueue = [];
      buildGeometry();
      renderShared();
      if (!oldW) {
        seedParticles();
      } else {
        // Keep the particles where they were, in proportion.
        const kx = W / oldW, ky = H / oldH;
        for (let i = 0; i < nSnow; i++) { snow[i * 6] *= kx; snow[i * 6 + 1] *= ky; }
        for (let i = 0; i < nMotes; i++) { motes[i * 6] *= kx; motes[i * 6 + 1] *= ky; }
      }
      sets = [null, null];
      const t0 = performance.now();
      const cur = mixTo > 0.5 ? 1 : 0;
      ensureSet(cur);
      if (fading || (mix > 0 && mix < 1)) ensureSet(1 - cur);
      stats.buildMs = Math.round(performance.now() - t0);
      if (!lowMemory()) for (const p of PARTS) if (!setComplete(1 - cur)) idleQueue.push([1 - cur, p]);
      scheduleIdle();
      return true;
    }

    /* ---------------- The frame ---------------- */

    function windAt(t) {
      return 14 * Math.sin(t * 0.043) + 8 * Math.sin(t * 0.017 + 2) + 5 * Math.sin(t * 0.11 + 1);
    }

    function blit(cn, cd, R, dx, dy, opaque) {
      const m = mix;
      if (m < 0.999 && cn) {
        ctx.globalAlpha = opaque ? 1 : 1 - m * m * m * m;
        ctx.drawImage(cn, R.x0 + dx, R.y0 + dy, R.w, R.h);
      }
      if (m > 0.001 && cd) {
        ctx.globalAlpha = m;
        ctx.drawImage(cd, R.x0 + dx, R.y0 + dy, R.w, R.h);
      }
      ctx.globalAlpha = 1;
    }

    function drawLayer(k) {
      const L = geom.layers[k];
      const sn = sets[0], sd = sets[1];
      blit(sn && sn.layers[k], sd && sd.layers[k], L, ox[k], oy[k], false);
    }

    function drawSnow(gi, alpha) {
      if (alpha <= 0.003) return;
      const sprite = shared.flake[gi];
      const dx = ox[gi === 0 ? 1 : gi === 1 ? 3 : 4];
      const dy = oy[gi === 0 ? 1 : gi === 1 ? 3 : 4];
      ctx.globalAlpha = alpha * SNOW_ALPHA[gi];
      for (let i = snowStart[gi]; i < snowEnd[gi]; i++) {
        const o = i * 6;
        const s = snow[o + 3];
        ctx.drawImage(sprite, snow[o] + dx - s * 0.5, snow[o + 1] + dy - s * 0.5, s, s);
      }
      ctx.globalAlpha = 1;
    }

    function drawMotes(gi, alpha) {
      if (alpha <= 0.003) return;
      const sprite = shared.mote[gi];
      const dx = ox[gi === 0 ? 1 : 3];
      const dy = oy[gi === 0 ? 1 : 3];
      for (let i = moteStart[gi]; i < moteEnd[gi]; i++) {
        const o = i * 6;
        const s = motes[o + 3];
        // A slow glint, as each seed turns in the sun.
        const tw = 0.35 + 0.65 * (0.5 + 0.5 * Math.sin(time * 1.1 + motes[o + 5] * 3));
        ctx.globalAlpha = alpha * tw * (gi === 0 ? 0.6 : 0.75);
        ctx.drawImage(sprite, motes[o] + dx - s * 0.5, motes[o + 1] + dy - s * 0.5, s, s);
      }
      ctx.globalAlpha = 1;
    }

    function drawStars(alpha, dx, dy) {
      if (alpha <= 0.003) return;
      const hy = geom.hy;
      ctx.fillStyle = '#e2e8ff';
      for (let i = 0; i < cfg.stars; i++) {
        const o = i * 6;
        const a = stars[o + 3] * (0.62 + 0.38 * Math.sin(time * stars[o + 4] + stars[o + 5])) * alpha;
        if (a < 0.02) continue;
        const s = stars[o + 2];
        ctx.globalAlpha = a;
        ctx.fillRect(stars[o] * W + dx, stars[o + 1] * hy + dy, s, s);
      }
      ctx.globalAlpha = 1;
    }

    function drawAurora(alpha, dx, dy) {
      if (!cfg.aurora || alpha <= 0.003) return;
      ctx.globalCompositeOperation = 'lighter';
      const N = AURORA_SAMPLES;
      const span = 1.3 * W;
      const sw = (span / N) * 3;
      const t = time;
      const ampK = Math.sqrt(Math.max(1, W / H / 1.6));
      for (let c = 0; c < CURTAINS.length; c++) {
        const cu = CURTAINS[c];
        const sprite = shared.aurora[c];
        const breathe = 0.72 + 0.28 * Math.sin(t * 0.051 + cu.ph);
        const x0 = cu.x0 + 0.07 * Math.sin(t * 0.027 + cu.ph);
        const x1 = cu.x1 + 0.07 * Math.sin(t * 0.033 + cu.ph * 1.3);
        // A broad glow under the curtain.
        ctx.globalAlpha = alpha * 0.1 * breathe;
        const gx = (x0 + x1) * 0.5 * W + dx, gy = (cu.y - cu.h * 0.25) * H + dy;
        ctx.drawImage(shared.glow, gx - W * 0.35, gy - H * 0.2, W * 0.7, H * 0.4);
        for (let i = 0; i < N; i++) {
          const xf = i / (N - 1);
          const u = -0.15 + 1.3 * xf;
          const env = smoothstep(x0, x0 + 0.2, u) * (1 - smoothstep(x1 - 0.2, x1, u));
          if (env <= 0.01) continue;
          const fold = W * 0.03 * Math.sin(u * 7.1 + t * cu.w1 + cu.ph);
          const x = u * W + fold + dx;
          const y = H * (cu.y + cu.amp * ampK * (0.6 * Math.sin(u * cu.k1 + t * cu.w2 + cu.ph) + 0.4 * Math.sin(u * cu.k2 - t * cu.w3 + cu.ph * 1.7))) + dy;
          const hgt = H * cu.h * (0.65 + 0.35 * Math.sin(u * cu.k3 + t * cu.w1 * 0.7 + cu.ph * 2.3));
          const pulse = 0.45 + 0.55 * (0.5 + 0.5 * Math.sin(u * cu.k3 * 1.9 - t * cu.w2 * 1.3 + cu.ph));
          ctx.globalAlpha = alpha * cu.I * env * pulse * pulse * breathe;
          ctx.drawImage(sprite, x - sw * 0.5, y - hgt, sw, hgt * 1.1);
        }
      }
      ctx.globalCompositeOperation = 'source-over';
      ctx.globalAlpha = 1;
    }

    function drawFogBand(tex, alpha, y, h, shift, dx) {
      if (!tex || alpha <= 0.003) return;
      const fw = geom.fogW;
      let start = -(shift % fw) + dx;
      if (start > 0) start -= fw;
      ctx.globalAlpha = alpha;
      for (let x = start - fw; x < W; x += fw) {
        if (x + fw < 0) continue;
        ctx.drawImage(tex, x, y, fw, h);
      }
      ctx.globalAlpha = 1;
    }

    function step(dt) {
      time += dt;
      const wind = windAt(time);
      fogX += (6 + wind * 0.25) * dt;
      const k = 1 - Math.exp(-dt * 2.2);
      ptrX += (ptrTX - ptrX) * k;
      ptrY += (ptrTY - ptrY) * k;
      if (mix < 0.999) {
        for (let i = 0; i < nSnow; i++) {
          const o = i * 6;
          const gi = snow[o + 2];
          snow[o + 1] += snow[o + 4] * dt;
          snow[o] += (wind * WIND_MUL[gi] + Math.sin(time * 0.7 + snow[o + 5]) * SWAY[gi]) * dt;
          if (snow[o + 1] > H + 12) { snow[o + 1] = -12; snow[o] = fx() * W; }
          if (snow[o] < -24) snow[o] += W + 48; else if (snow[o] > W + 24) snow[o] -= W + 48;
        }
      }
      if (mix > 0.001) {
        for (let i = 0; i < nMotes; i++) {
          const o = i * 6;
          const sp = motes[o + 4];
          const ph = motes[o + 5];
          motes[o] += (wind * 0.3 + Math.cos(time * 0.21 + ph * 1.3) * sp) * dt;
          motes[o + 1] += (-sp * 0.25 + Math.sin(time * 0.3 + ph) * sp * 0.6) * dt;
          if (motes[o + 1] < -10) { motes[o + 1] = H + 10; motes[o] = fx() * W; }
          if (motes[o] < -20) motes[o] += W + 40; else if (motes[o] > W + 20) motes[o] -= W + 40;
        }
      }
    }

    function draw() {
      if (!geom || !sets[0] && !sets[1]) return;
      const m = mix;
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      ctx.globalCompositeOperation = 'source-over';
      ctx.globalAlpha = 1;

      // A very slow drift of the camera, pointer parallax by depth, and (in the hero) a little scroll depth.
      const t = time;
      const camX = 5 * Math.sin(t * 0.037) + 3 * Math.sin(t * 0.013 + 1.3);
      const camY = 2.2 * Math.sin(t * 0.029 + 0.4);
      const sy = cfg.scroll ? Math.min(Math.max(window.scrollY || 0, 0), H) : 0;
      const lim = geom.mX - 2;
      for (let k = 0; k < 5; k++) {
        const lc = cfg.layers[k];
        let x = camX * lc.dk - ptrX * lc.par * W;
        if (x > lim) x = lim; else if (x < -lim) x = -lim;
        ox[k] = x;
        oy[k] = camY * lc.dk - ptrY * lc.par * H * 0.4 + sy * lc.sp;
      }
      const skyX = camX * 0.2 - ptrX * 0.004 * W;
      const skyY = sy * 0.12;
      const sn = sets[0], sd = sets[1];
      const nightA = 1 - m;

      ctx.fillStyle = '#0b0f16';
      if (m > 0.5) ctx.fillStyle = '#f4efe6';
      ctx.fillRect(0, 0, W, H);
      blit(sn && sn.sky, sd && sd.sky, geom.sky, skyX, skyY, true);
      drawStars(nightA, skyX, skyY);
      drawAurora(nightA, skyX, skyY);
      blit(sn && sn.ground, sd && sd.ground, geom.ground, ox[2], oy[2] * 0.6, true);

      drawLayer(0);
      drawLayer(1);
      drawSnow(0, nightA);
      drawMotes(0, m);
      drawLayer(2);

      // Drifting fog between the middle and the near trees.
      const fogY = geom.fogY + oy[2];
      if (sn) drawFogBand(sn.fog, nightA, fogY, geom.fogH, fogX, ox[2]);
      if (sd) drawFogBand(sd.fog, m, fogY, geom.fogH, fogX, ox[2]);

      drawLayer(3);
      drawSnow(1, nightA);
      drawMotes(1, m);
      drawLayer(4);
      drawSnow(2, nightA);

      // Washes, then the window light breathing very slightly, as lamplight does.
      if (sn && sn.overlay && nightA > 0.003) { ctx.globalAlpha = nightA; ctx.drawImage(sn.overlay, 0, 0, W, H); }
      if (sd && sd.overlay && m > 0.003) { ctx.globalAlpha = m; ctx.drawImage(sd.overlay, 0, 0, W, H); }
      if (nightA > 0.003) {
        const fl = 0.93 + 0.04 * Math.sin(t * 1.7) + 0.03 * Math.sin(t * 4.3 + 1.1) * Math.sin(t * 0.7);
        ctx.globalCompositeOperation = 'lighter';
        ctx.globalAlpha = nightA * fl;
        ctx.drawImage(shared.ember, 0, 0, W, H);
        ctx.globalCompositeOperation = 'source-over';
      }
      ctx.globalAlpha = 1;

      // A faint second fog in front of everything, low down and a little faster.
      const frontY = H - geom.fogH * 0.75 + oy[4];
      if (sn) drawFogBand(sn.fog, nightA * 0.45, frontY, geom.fogH, fogX * 1.6, ox[4]);
      if (sd) drawFogBand(sd.fog, m * 0.45, frontY, geom.fogH, fogX * 1.6, ox[4]);
    }

    function frame(now) {
      raf = 0;
      if (!wantLoop()) return;
      raf = requestAnimationFrame(frame);
      const dt = Math.min(0.05, Math.max(0, (now - last) / 1000));
      last = now;
      if (fading) {
        const p = clamp01((now - mixStart) / FADE_MS);
        const e = p * p * (3 - 2 * p);
        mix = mixFrom + (mixTo - mixFrom) * e;
        if (p >= 1) { mix = mixTo; fading = false; afterFade(); }
      }
      const t0 = performance.now();
      if (!reduced) step(dt);
      draw();
      stats.frameMs = stats.frameMs * 0.9 + (performance.now() - t0) * 0.1;
    }

    function wantLoop() {
      return !destroyed && visible && !document.hidden && !!geom && (!reduced || fading);
    }

    function kick() {
      if (raf || !wantLoop()) return;
      last = performance.now();
      raf = requestAnimationFrame(frame);
    }

    /* ---------------- Wiring ---------------- */

    function onResize() {
      if (!geom) {
        if (rebuild()) draw();
        kick();
        return;
      }
      clearTimeout(resizeTimer);
      resizeTimer = setTimeout(() => {
        if (destroyed) return;
        if (rebuild()) draw();
      }, 160);
    }

    let ro = null;
    if (typeof ResizeObserver === 'function') {
      ro = new ResizeObserver(onResize);
      ro.observe(el);
    } else {
      addEventListener('resize', onResize);
    }
    if (rebuild()) draw();

    // Pointer parallax. The hero's scene sits behind the title, so listen on its parent, where events bubble.
    const host = el.parentElement || el;
    function onMove(e) {
      if (e.pointerType && e.pointerType !== 'mouse' && e.pointerType !== 'pen') return;
      const r = el.getBoundingClientRect();
      if (r.width < 1 || r.height < 1) return;
      ptrTX = Math.max(-1, Math.min(1, ((e.clientX - r.left) / r.width) * 2 - 1));
      ptrTY = Math.max(-1, Math.min(1, ((e.clientY - r.top) / r.height) * 2 - 1));
    }
    function onLeave() { ptrTX = 0; ptrTY = 0; }
    const usePointer = finePointer && !reduced;
    if (usePointer) {
      host.addEventListener('pointermove', onMove, { passive: true });
      host.addEventListener('pointerleave', onLeave, { passive: true });
    }

    // main.js pauses every scene when the tab is hidden but has nothing that resumes them, so resume here
    // if the scene is still on screen when the tab comes back.
    function onVisibility() {
      if (document.hidden) return;
      const r = el.getBoundingClientRect();
      const vh = innerHeight || 0;
      if (r.bottom > -vh * 0.15 && r.top < vh * 1.15 && r.width > 0) {
        visible = true;
        kick();
      }
    }
    document.addEventListener('visibilitychange', onVisibility);

    return {
      stats,
      setTheme(theme) {
        const target = theme === 'day' ? 1 : 0;
        if (target === mixTo && !fading) return;
        if (geom) ensureSet(target);
        mixFrom = mix;
        mixTo = target;
        mixStart = performance.now();
        fading = true;
        if (!geom) { mix = target; fading = false; return; }
        if (!visible || document.hidden) {
          // Nobody is looking: no need to fade.
          mix = target;
          fading = false;
          afterFade();
          draw();
          return;
        }
        kick();
      },
      setVisible(v) {
        visible = !!v;
        if (visible) kick();
        else if (raf) { cancelAnimationFrame(raf); raf = 0; }
      },
      setProgress() {},
      destroy() {
        destroyed = true;
        if (raf) cancelAnimationFrame(raf);
        raf = 0;
        cancelIdle();
        clearTimeout(resizeTimer);
        if (ro) ro.disconnect(); else removeEventListener('resize', onResize);
        if (usePointer) {
          host.removeEventListener('pointermove', onMove);
          host.removeEventListener('pointerleave', onLeave);
        }
        document.removeEventListener('visibilitychange', onVisibility);
        // Let the browser reclaim the big offscreen canvases straight away.
        releaseSet(0);
        releaseSet(1);
        if (tmpCanvas) tmpCanvas.width = 0;
        canvas.width = 0;
        canvas.remove();
      },
    };
  }

  window.HoltScenes = window.HoltScenes || {};
  window.HoltScenes.forest = { mount };
})();
