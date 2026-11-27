/* Holt — Kaffe: a cup of black coffee steaming on a birch table by candlelight.

   Painted with canvas 2D. Everything that does not move (the room, the window, the table, the
   napkin, the beans, the candle and the cup) is painted once per theme into offscreen canvases
   when the scene mounts or resizes. Each frame only composes those layers and draws what is
   alive: a little snow in the window, the coffee's surface, the flame and the light it throws,
   and the steam, which is the point of the picture.

   The two themes are two finished paintings. A theme change crossfades between them while the
   live parts (flame, smoke, steam brightness) follow the same eased mix, so the candle goes out
   on the way to the midnight sun and lights again on the way back. */
(() => {
  'use strict';

  const TAU = Math.PI * 2;
  const STEAM_MAX = 120;   // pool size: the most wisps alive at once, while someone hovers
  const STEAM_REST = 66;   // wisps alive when the cup is left alone
  const FLAKES = 30;
  const RIPPLES = 4;
  const FADE_S = 1.2;      // theme crossfade, seconds
  const RIPPLE_LIFE = 2.8;
  const OFF = 4000;        // see blurFill

  /* ---------------- Small pure helpers ---------------- */

  function mulberry32(seed) {
    let a = seed >>> 0;
    return function () {
      a = (a + 0x6d2b79f5) >>> 0;
      let t = a;
      t = Math.imul(t ^ (t >>> 15), t | 1);
      t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
  }

  function clamp(v, a, b) { return v < a ? a : v > b ? b : v; }
  function lerp(a, b, t) { return a + (b - a) * t; }
  function smoothstep(a, b, x) {
    const t = clamp((x - a) / (b - a), 0, 1);
    return t * t * (3 - 2 * t);
  }

  function hexRgb(hex) {
    let h = hex.charAt(0) === '#' ? hex.slice(1) : hex;
    if (h.length === 3) h = h[0] + h[0] + h[1] + h[1] + h[2] + h[2];
    const n = parseInt(h, 16);
    return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
  }
  function rgba(hex, a) {
    const c = hexRgb(hex);
    return 'rgba(' + c[0] + ',' + c[1] + ',' + c[2] + ',' + a + ')';
  }
  function mixHex(h1, h2, t) {
    const a = hexRgb(h1), b = hexRgb(h2);
    let s = '#';
    for (let i = 0; i < 3; i++) {
      const v = Math.round(a[i] + (b[i] - a[i]) * t);
      s += (v < 16 ? '0' : '') + v.toString(16);
    }
    return s;
  }

  // The steam's flow field: the curl of a potential built from a few slow sines. Taking the curl
  // (the gradient turned through 90 degrees) makes the field divergence-free, so wisps swirl
  // around one another instead of bunching up or thinning out, which is how real steam moves.
  // x and y are in units of the scene height; the result lands in out[0], out[1], roughly -1..1.
  function curl(x, y, t, out) {
    const a1 = x * 5.1 + t * 0.31, b1 = y * 4.3 - t * 0.23;
    const a2 = (x * 0.7 + y * 1.3) * 7.7 + t * 0.47;
    const a3 = x * 11.3 - y * 3.1 - t * 0.61;
    const s1 = Math.sin(a1), c1 = Math.cos(a1), s2 = Math.sin(b1), c2 = Math.cos(b1);
    const c3 = Math.cos(a2), c4 = Math.cos(a3);
    // psi = sin(a1) cos(b1) + 0.6 sin(a2) + 0.25 sin(a3)
    const dpx = 5.1 * c1 * c2 + 3.234 * c3 + 2.825 * c4;
    const dpy = -4.3 * s1 * s2 + 6.006 * c3 - 0.775 * c4;
    out[0] = dpy / 9;
    out[1] = -dpx / 9;
  }

  /* ---------------- Palettes: one finished painting per theme ---------------- */

  const PAL = {
    night: {
      wallTop: '#05070b', wallMid: '#0b0e14', wallLow: '#18140f', daubWarm: '#2a1d12',
      seam: '#000000', seamLight: '#3a342c',
      frame: '#1d1915', frameHi: '#6a5238', sill: '#2e251c', sillHi: '#9a774f',
      skyTop: '#04070d', skyMid: '#0b1322', skyLow: '#16233a', aurora: '#5fe3b9', aurora2: '#6e8dff',
      sun: '#dfe6ff', sunHalo: '#16233a', rose: '#16233a',
      hillFar: '#0e1828', hill: '#08101a', ground: '#1b2738', trunk: '#8f9bb0', star: '#dfe6ff',
      tableBack: '#a69884', tableMid: '#8d806e', tableFront: '#5e5348', birchHi: '#cbbda5',
      grain: '#3b2a1c', grainLight: '#ddd1bb', knot: '#22160e', edge: '#dcc6a2',
      knit: '#dccdb2', knitShade: '#8c7e69', knitHi: '#f3ead8', knitEdge: '#6b5f4e',
      bean: '#2e1b10', beanHi: '#cba47e', beanCrease: '#100804',
      brassDark: '#20160c', brass: '#6e5130', brassHi: '#e0ad6a', brassRim: '#8f6c40', brassInner: '#4a3420',
      waxDark: '#5a4c3c', wax: '#d6c6a8', waxHi: '#f6e2bc', waxGlow: '#f2c58b', waxTop: '#f0dcb6', pool: '#f2c58b',
      glazeDeep: '#0a0807', glaze: '#1b1716', glazeMid: '#2a2320', glazeLit: '#6a4528', glazeHi: '#e6a45c',
      glazeBreak: '#5a3520', clay: '#54463b', handleHi: '#a56b3a',
      lip0: '#1f1814', lip1: '#3a2a20', lip2: '#86593a', lip3: '#2a201b',
      innerTop: '#2e231c', innerBot: '#070504',
      darkness: '#030508', ember: '#e6a45c', ember2: '#f2c58b',
    },
    day: {
      wallTop: '#3e3029', wallMid: '#5e4b3e', wallLow: '#7a6350', daubWarm: '#a07a58',
      seam: '#1e1610', seamLight: '#c9a988',
      frame: '#4a372a', frameHi: '#ffd9b0', sill: '#c8ab8a', sillHi: '#fff0dc',
      skyTop: '#efc1a2', skyMid: '#f7d8bc', skyLow: '#fff0dc', aurora: '#f5b98a', aurora2: '#f6d6a8',
      sun: '#fffaf0', sunHalo: '#f5b98a', rose: '#e9a5b5',
      hillFar: '#dcae94', hill: '#b98a72', ground: '#e8c4a4', trunk: '#fbf8f1', star: '#ffffff',
      tableBack: '#f6ead6', tableMid: '#e4d3b8', tableFront: '#c4b094', birchHi: '#fffaf0',
      grain: '#8a6a4a', grainLight: '#fffaf0', knot: '#4a3424', edge: '#fff4e2',
      knit: '#f3eadb', knitShade: '#bcab91', knitHi: '#fffaf2', knitEdge: '#a3927a',
      bean: '#3a2416', beanHi: '#f0d2ac', beanCrease: '#1a0f08',
      brassDark: '#4a3620', brass: '#9c7646', brassHi: '#ffe0b0', brassRim: '#c49a62', brassInner: '#7a5c38',
      waxDark: '#a8967a', wax: '#efe5d2', waxHi: '#fffaf0', waxGlow: '#ffffff', waxTop: '#f6efe2', pool: '#e6d9c2',
      glazeDeep: '#141110', glaze: '#221d1b', glazeMid: '#332b27', glazeLit: '#9a7a62', glazeHi: '#ffe2c4',
      glazeBreak: '#6a4630', clay: '#8c7562', handleHi: '#e8c4a0',
      lip0: '#3a2e27', lip1: '#5a473a', lip2: '#e0bf9c', lip3: '#4a3a30',
      innerTop: '#5a4636', innerBot: '#0b0807',
      darkness: '#1c120b', ember: '#c9792e', ember2: '#f6d6a8',
    },
  };

  /* ---------------- Layout: every position derives from the box ---------------- */

  function computeLayout(W, H) {
    const L = { W: W, H: H };
    // The cup is sized from the shorter side so it reads the same in the tall 4:5 box and the square one.
    const R = Math.min(W, H * 0.85) * 0.17;
    L.R = R;
    L.cx = W * 0.45;
    L.baseY = H * 0.845;
    L.Hc = R * 1.05;
    L.rimY = L.baseY - L.Hc;
    L.ry = R * 0.3;                       // rim ellipse: seen slightly from above
    L.lip = R * 0.075;
    L.inRx = R - L.lip;
    L.inRy = L.ry - L.lip * 0.32;
    L.inCy = L.rimY + L.lip * 0.12;
    L.sRx = L.inRx * 0.97;                // the coffee sits a little below the rim
    L.sRy = L.inRy * 0.94;
    L.sCy = L.rimY + L.ry * 0.3;
    L.Rb = R * 0.84;
    L.bRy = L.Rb * 0.33;
    L.tableY = H * 0.565;
    // The window: glass rectangle, frame, one mullion and one transom.
    L.x0 = W * 0.1; L.x1 = W * 0.58; L.y0 = H * 0.07; L.y1 = H * 0.47;
    L.fo = W * 0.024;
    L.fm = Math.max(1.5, W * 0.0075);
    L.xm = (L.x0 + L.x1) / 2;
    L.yT = L.y0 + (L.y1 - L.y0) * 0.36;
    L.panes = new Float32Array([
      L.x0, L.y0, L.xm - L.fm - L.x0, L.yT - L.fm - L.y0,
      L.xm + L.fm, L.y0, L.x1 - L.xm - L.fm, L.yT - L.fm - L.y0,
      L.x0, L.yT + L.fm, L.xm - L.fm - L.x0, L.y1 - L.yT - L.fm,
      L.xm + L.fm, L.yT + L.fm, L.x1 - L.xm - L.fm, L.y1 - L.yT - L.fm,
    ]);
    // The candle: a short pillar in a low brass dish, to the right and a little further back.
    L.hx = W * 0.81; L.hy = H * 0.765;
    L.dRx = R * 0.55; L.dRy = L.dRx * 0.3; L.dH = R * 0.12;
    L.cR = R * 0.27; L.cH = R * 0.75;
    L.cBot = L.hy - L.dH * 0.6;
    L.cTop = L.cBot - L.cH;
    L.wickX = L.hx + R * 0.012;
    L.wickY = L.cTop - R * 0.05;
    L.flameH = R * 0.48;
    // Bounding box of the cup layer (handle on the left).
    L.cupX = L.cx - R * 1.5;
    L.cupY = L.rimY - L.ry - R * 0.12;
    L.cupW = R * 2.75;
    L.cupH = L.Hc + L.ry + R * 0.55;
    return L;
  }

  /* ---------------- Painting helpers (pre-render only) ---------------- */

  function makeCanvas(w, h) {
    const c = document.createElement('canvas');
    c.width = Math.max(1, Math.ceil(w));
    c.height = Math.max(1, Math.ceil(h));
    return c;
  }

  // A soft, blurred fill that works everywhere (ctx.filter does not): the shape is drawn far off to
  // the left and only its shadow, shifted back into place, lands on the canvas.
  function blurFill(g, dpr, blur, color, path) {
    g.save();
    g.shadowColor = color;
    g.shadowBlur = blur * dpr;
    g.shadowOffsetX = OFF * dpr;
    g.translate(-OFF, 0);
    g.beginPath();
    path(g);
    g.fillStyle = '#000';
    g.fill();
    g.restore();
  }

  // Soft round brush marks: low-alpha radial blobs that keep large areas from looking flat.
  function daubs(g, rnd, x, y, w, h, n, rmin, rmax, colors, alpha, squash) {
    for (let i = 0; i < n; i++) {
      const px = x + rnd() * w, py = y + rnd() * h;
      const r = rmin + rnd() * (rmax - rmin);
      const col = colors[(rnd() * colors.length) | 0];
      const a = alpha * (0.4 + rnd() * 0.8);
      g.save();
      g.translate(px, py);
      g.scale(1, squash);
      const gr = g.createRadialGradient(0, 0, 0, 0, 0, r);
      gr.addColorStop(0, rgba(col, a));
      gr.addColorStop(1, rgba(col, 0));
      g.fillStyle = gr;
      g.beginPath();
      g.arc(0, 0, r, 0, TAU);
      g.fill();
      g.restore();
    }
  }

  function makeGrain(seed) {
    const c = makeCanvas(128, 128);
    const g = c.getContext('2d');
    if (!g) return null;
    const rnd = mulberry32(seed);
    const id = g.createImageData(128, 128);
    const d = id.data;
    for (let i = 0; i < 128 * 128; i++) {
      const v = 128 + ((rnd() - 0.5) * 110) | 0;
      d[i * 4] = v; d[i * 4 + 1] = v; d[i * 4 + 2] = v; d[i * 4 + 3] = 255;
    }
    g.putImageData(id, 0, 0);
    return c;
  }

  function panesPath(g, L, grow) {
    const p = L.panes;
    for (let i = 0; i < 16; i += 4) g.rect(p[i] - grow, p[i + 1] - grow, p[i + 2] + grow * 2, p[i + 3] + grow * 2);
  }

  /* The view through the window, painted small and scaled up: the upscale is the depth-of-field blur. */
  function paintGlass(g, w, h, P, day, rnd) {
    let gr = g.createLinearGradient(0, 0, 0, h);
    gr.addColorStop(0, P.skyTop);
    gr.addColorStop(0.55, P.skyMid);
    gr.addColorStop(1, P.skyLow);
    g.fillStyle = gr;
    g.fillRect(0, 0, w, h);

    if (!day) {
      for (let i = 0; i < 26; i++) {
        g.globalAlpha = 0.2 + rnd() * 0.5;
        g.fillStyle = P.star;
        g.fillRect(rnd() * w, rnd() * h * 0.7, 1, 1);
      }
      // A trace of aurora near the top: thin vertical curtains, brightest at their lower hem.
      g.globalCompositeOperation = 'lighter';
      const n = 48;
      for (let i = 0; i < n; i++) {
        const x = (i / n) * w * 1.2 - w * 0.1;
        const strength = Math.max(0, 0.5 + 0.5 * Math.sin(i * 0.23 + 1.1)) * (0.6 + rnd() * 0.4);
        const top = h * (0.0 + 0.05 * Math.sin(i * 0.31) + 0.02 * rnd());
        const len = h * (0.16 + 0.1 * rnd());
        const lg = g.createLinearGradient(0, top, 0, top + len);
        lg.addColorStop(0, rgba(P.aurora2, 0));
        lg.addColorStop(0.55, rgba(P.aurora, 0.05 * strength));
        lg.addColorStop(0.85, rgba(P.aurora, 0.2 * strength));
        lg.addColorStop(1, rgba(P.aurora, 0));
        g.globalAlpha = 1;
        g.fillStyle = lg;
        g.fillRect(x, top, (w / n) * 1.8, len);
      }
      g.globalCompositeOperation = 'source-over';
    } else {
      // The midnight sun, low on the horizon, and the apricot and rose haze around it.
      const sx = w * 0.68, sy = h * 0.8;
      const rg = g.createRadialGradient(sx, sy, 0, sx, sy, w * 0.95);
      rg.addColorStop(0, rgba(P.sun, 1));
      rg.addColorStop(0.08, rgba(P.sun, 0.95));
      rg.addColorStop(0.22, rgba(P.sunHalo, 0.55));
      rg.addColorStop(0.55, rgba(P.rose, 0.18));
      rg.addColorStop(1, rgba(P.rose, 0));
      g.fillStyle = rg;
      g.fillRect(0, 0, w, h);
    }
    g.globalAlpha = 1;

    // Far fjell, then a nearer ridge, then snow (or summer ground) along the bottom.
    g.fillStyle = P.hillFar;
    g.beginPath();
    g.moveTo(0, h);
    for (let i = 0; i <= 24; i++) {
      const x = (i / 24) * w;
      g.lineTo(x, h * (0.7 - 0.08 * Math.sin(i * 0.45 + 0.6) - 0.04 * Math.sin(i * 1.3)));
    }
    g.lineTo(w, h);
    g.fill();
    g.fillStyle = P.hill;
    g.beginPath();
    g.moveTo(0, h);
    for (let i = 0; i <= 24; i++) {
      const x = (i / 24) * w;
      g.lineTo(x, h * (0.83 - 0.04 * Math.sin(i * 0.7 + 2.0) - 0.02 * Math.sin(i * 2.1)));
    }
    g.lineTo(w, h);
    g.fill();
    g.globalAlpha = day ? 0.5 : 0.7;
    g.fillStyle = P.ground;
    g.fillRect(0, h * 0.93, w, h * 0.07);

    // A few birch trunks outside, out of focus.
    for (let i = 0; i < 5; i++) {
      const x = w * (0.06 + 0.88 * ((i + rnd() * 0.6) / 5));
      const tw = Math.max(1, w * (0.012 + rnd() * 0.01));
      g.globalAlpha = day ? 0.55 : 0.22 + rnd() * 0.12;
      g.fillStyle = P.trunk;
      g.fillRect(x, 0, tw, h * (0.9 + rnd() * 0.05));
      g.globalAlpha *= 0.8;
      g.fillStyle = day ? '#3a2e26' : '#05080c';
      for (let j = 0; j < 5; j++) g.fillRect(x, h * (0.1 + rnd() * 0.75), tw, Math.max(1, h * 0.012));
    }
    g.globalAlpha = 1;
  }

  /* The room: wall, window, table, napkin, beans and candle, all in one layer. */
  function paintRoom(g, L, P, day, dpr, grain) {
    const W = L.W, H = L.H, R = L.R, ty = L.tableY;
    const rnd = mulberry32(1907);
    g.setTransform(dpr, 0, 0, dpr, 0, 0);
    g.globalCompositeOperation = 'source-over';
    g.globalAlpha = 1;

    // Wall: vertical boards, painted.
    let gr = g.createLinearGradient(0, 0, 0, ty);
    gr.addColorStop(0, P.wallTop);
    gr.addColorStop(0.55, P.wallMid);
    gr.addColorStop(1, P.wallLow);
    g.fillStyle = gr;
    g.fillRect(0, 0, W, ty + 2);
    const boards = 6;
    const sw = Math.max(1, W * 0.003);
    for (let i = 1; i < boards; i++) {
      const x = (W * i) / boards + (rnd() - 0.5) * W * 0.02;
      g.globalAlpha = 0.45;
      g.fillStyle = P.seam;
      g.fillRect(x, 0, sw, ty);
      g.globalAlpha = day ? 0.25 : 0.4;
      g.fillStyle = P.seamLight;
      g.fillRect(x + sw, 0, Math.max(0.6, sw * 0.4), ty);
    }
    g.globalAlpha = 1;
    daubs(g, rnd, -W * 0.05, -H * 0.02, W * 1.1, ty, 110, W * 0.03, W * 0.14,
      [P.wallMid, P.wallLow, P.wallTop, P.daubWarm], day ? 0.12 : 0.08, 1.4);

    const gx = L.x0, gy = L.y0, gw = L.x1 - L.x0, gh = L.y1 - L.y0;
    if (day) {
      // Light spilling out of the window onto the wall around it.
      g.globalCompositeOperation = 'screen';
      const rg = g.createRadialGradient(gx + gw * 0.6, gy + gh * 0.75, 0, gx + gw * 0.6, gy + gh * 0.75, gw * 1.15);
      rg.addColorStop(0, rgba(P.sunHalo, 0.6));
      rg.addColorStop(0.5, rgba(P.sunHalo, 0.22));
      rg.addColorStop(1, rgba(P.sunHalo, 0));
      g.fillStyle = rg;
      g.fillRect(0, 0, W, ty);
      g.globalCompositeOperation = 'source-over';
    }

    // Window casing, mullion, transom and sill.
    g.fillStyle = P.frame;
    g.fillRect(gx - L.fo, gy - L.fo, gw + L.fo * 2, gh + L.fo * 2);
    g.fillStyle = P.sill;
    const sillH = H * 0.02;
    g.fillRect(gx - L.fo * 1.8, gy + gh + L.fo, gw + L.fo * 3.6, sillH);
    g.globalAlpha = day ? 0.8 : 0.35;
    g.fillStyle = P.sillHi;
    g.fillRect(gx - L.fo * 1.8, gy + gh + L.fo, gw + L.fo * 3.6, Math.max(1, sillH * 0.18));
    g.globalAlpha = 0.5;
    g.fillStyle = '#000';
    g.fillRect(gx - L.fo * 1.8, gy + gh + L.fo + sillH, gw + L.fo * 3.6, Math.max(1, sillH * 0.3));
    g.globalAlpha = 1;

    paintTable(g, L, P, day, rnd);

    if (day) {
      // The midnight sun comes in through the window behind and lies on the table towards us,
      // with the shadow of the window's cross in it.
      g.save();
      g.globalCompositeOperation = 'screen';
      const lg = g.createLinearGradient(0, ty, 0, H);
      lg.addColorStop(0, rgba(P.sun, 0.75));
      lg.addColorStop(0.35, rgba(P.sunHalo, 0.35));
      lg.addColorStop(1, rgba(P.sunHalo, 0));
      g.fillStyle = lg;
      g.beginPath();
      g.moveTo(gx - L.fo, ty);
      g.lineTo(gx + gw + L.fo, ty);
      g.lineTo(gx + gw + W * 0.24, H);
      g.lineTo(gx + W * 0.03, H);
      g.closePath();
      g.fill();
      g.restore();
      g.save();
      g.globalAlpha = 0.14;
      g.fillStyle = P.grain;
      g.beginPath();
      g.moveTo(L.xm - L.fm, ty);
      g.lineTo(L.xm + L.fm, ty);
      g.lineTo(L.xm + W * 0.15 + L.fm * 3, H);
      g.lineTo(L.xm + W * 0.15 - L.fm * 3, H);
      g.closePath();
      g.fill();
      g.globalAlpha = 0.08;
      g.fillRect(0, ty + (H - ty) * 0.62, W, (H - ty) * 0.05);
      g.restore();
      const rg = g.createRadialGradient(L.xm, ty, 0, L.xm, ty, W * 0.55);
      rg.addColorStop(0, rgba(P.sun, 0.55));
      rg.addColorStop(1, rgba(P.sun, 0));
      g.save();
      g.globalCompositeOperation = 'screen';
      g.translate(0, ty);
      g.scale(1, 0.35);
      g.translate(0, -ty);
      g.fillStyle = rg;
      g.fillRect(0, ty - W * 0.6, W, W * 1.2);
      g.restore();
    }

    paintNapkin(g, L, P, day, dpr);

    if (day) {
      // Shadows cast towards us by the light from behind.
      blurFill(g, dpr, R * 0.14, 'rgba(70,40,20,0.36)', (c) => {
        c.ellipse(L.cx + R * 0.2, L.baseY + R * 0.34, R * 0.95, R * 0.42, 0.18, 0, TAU);
      });
      blurFill(g, dpr, R * 0.12, 'rgba(70,40,20,0.3)', (c) => {
        c.ellipse(L.hx + R * 0.16, L.hy + R * 0.3, R * 0.6, R * 0.25, 0.2, 0, TAU);
      });
    }

    paintBean(g, L.W * 0.165, L.H * 0.885, R * 0.11, 0.5, P, day, dpr, R);
    paintBean(g, L.W * 0.232, L.H * 0.905, R * 0.1, -0.45, P, day, dpr, R);
    paintBean(g, L.W * 0.655, L.H * 0.93, R * 0.1, 1.25, P, day, dpr, R);

    paintCandle(g, L, P, day, dpr);

    // Light falloff: Rembrandt in the night (one pool of light, deep dark around it); in the day a
    // gentle darkening towards the front and the corners, since the light comes from behind.
    const D = Math.max(W, H);
    if (!day) {
      const lx = lerp(L.cx, L.hx, 0.55), ly = lerp(L.rimY, L.hy, 0.5);
      const rg = g.createRadialGradient(lx, ly, R * 0.5, lx, ly, D);
      rg.addColorStop(0, rgba(P.darkness, 0));
      rg.addColorStop(0.25, rgba(P.darkness, 0.3));
      rg.addColorStop(0.55, rgba(P.darkness, 0.64));
      rg.addColorStop(1, rgba(P.darkness, 0.92));
      g.fillStyle = rg;
      g.fillRect(0, 0, W, H);
      g.globalCompositeOperation = 'screen';
      const wg = g.createRadialGradient(L.wickX, L.wickY, 0, L.wickX, L.wickY, W * 0.6);
      wg.addColorStop(0, rgba(P.ember, 0.3));
      wg.addColorStop(0.4, rgba(P.ember, 0.1));
      wg.addColorStop(1, rgba(P.ember, 0));
      g.fillStyle = wg;
      g.fillRect(0, 0, W, H);
      // A cool breath of night light on the sill.
      const cg = g.createRadialGradient(L.xm, L.y1 + L.fo, 0, L.xm, L.y1 + L.fo, gw * 0.7);
      cg.addColorStop(0, rgba(P.aurora2, 0.07));
      cg.addColorStop(1, rgba(P.aurora2, 0));
      g.fillStyle = cg;
      g.fillRect(0, 0, W, H);
      g.globalCompositeOperation = 'source-over';
    } else {
      const fg = g.createLinearGradient(0, H * 0.78, 0, H);
      fg.addColorStop(0, rgba(P.darkness, 0));
      fg.addColorStop(1, rgba(P.darkness, 0.32));
      g.fillStyle = fg;
      g.fillRect(0, 0, W, H);
      const vg = g.createRadialGradient(W * 0.4, H * 0.42, D * 0.35, W * 0.4, H * 0.42, D * 0.85);
      vg.addColorStop(0, rgba(P.darkness, 0));
      vg.addColorStop(1, rgba(P.darkness, 0.5));
      g.fillStyle = vg;
      g.fillRect(0, 0, W, H);
    }

    // Halation: the window's brightness bleeding over its own frame.
    blurFill(g, dpr, W * (day ? 0.05 : 0.03), day ? rgba(P.sunHalo, 0.75) : rgba(P.skyLow, 0.5), (c) => {
      c.rect(gx, gy, gw, gh);
    });

    // The glass itself, painted small and scaled up so the view outside is out of focus.
    const scale = 6;
    const small = makeCanvas((gw * dpr) / scale, (gh * dpr) / scale);
    const sg = small.getContext('2d');
    if (sg) {
      paintGlass(sg, small.width, small.height, P, day, mulberry32(day ? 77 : 78));
      g.save();
      g.beginPath();
      panesPath(g, L, 0);
      g.clip();
      g.imageSmoothingEnabled = true;
      g.imageSmoothingQuality = 'high';
      g.drawImage(small, gx, gy, gw, gh);
      g.restore();
    }
    // Light catching the inner edges of the bars.
    g.save();
    g.globalAlpha = day ? 0.5 : 0.18;
    g.strokeStyle = P.frameHi;
    g.lineWidth = Math.max(0.8, W * 0.002);
    g.beginPath();
    panesPath(g, L, 0);
    g.stroke();
    g.restore();

    // Paper-like grain over everything.
    if (grain) {
      g.save();
      g.setTransform(1, 0, 0, 1, 0, 0);
      const pat = g.createPattern(grain, 'repeat');
      if (pat) {
        g.globalCompositeOperation = 'overlay';
        g.globalAlpha = day ? 0.09 : 0.07;
        g.fillStyle = pat;
        g.fillRect(0, 0, g.canvas.width, g.canvas.height);
      }
      g.restore();
    }
  }

  /* Pale birch, seen from slightly above: grain lines bunch together towards the back and bend
     round a couple of knots. */
  function paintTable(g, L, P, day, rnd) {
    const W = L.W, H = L.H, R = L.R, ty = L.tableY, th = H - ty;
    let gr = g.createLinearGradient(0, ty, 0, H);
    gr.addColorStop(0, P.tableBack);
    gr.addColorStop(0.5, P.tableMid);
    gr.addColorStop(1, P.tableFront);
    g.fillStyle = gr;
    g.fillRect(0, ty, W, th);
    daubs(g, rnd, -W * 0.05, ty, W * 1.1, th, 70, W * 0.05, W * 0.2,
      [P.tableBack, P.tableFront, P.birchHi, P.tableMid], 0.1, 0.3);

    const SQ = 0.38;
    const knots = [
      [W * 0.15, ty + th * 0.6, R * 0.17],
      [W * 0.71, ty + th * 0.2, R * 0.11],
    ];
    g.lineCap = 'round';
    const n = 72;
    for (let i = 0; i < n; i++) {
      const v = (i + rnd() * 0.8) / n;
      const y0 = ty + th * Math.pow(v, 1.3);
      const persp = 0.35 + 0.9 * v;
      const amp = R * 0.045 * persp;
      const f1 = (0.006 + rnd() * 0.01), f2 = (0.02 + rnd() * 0.02);
      const p1 = rnd() * TAU, p2 = rnd() * TAU;
      g.beginPath();
      for (let s = 0; s <= 64; s++) {
        const x = -8 + ((W + 16) * s) / 64;
        let y = y0 + amp * Math.sin(x * f1 + p1) + amp * 0.35 * Math.sin(x * f2 + p2);
        for (let k = 0; k < knots.length; k++) {
          const kn = knots[k];
          const dx = (x - kn[0]) / (kn[2] * 2.6);
          const dv = (y0 - kn[1]) / (kn[2] * SQ);
          const e = Math.exp(-dx * dx) * Math.exp(-Math.abs(dv) * 0.7);
          y += (dv >= 0 ? 1 : -1) * e * kn[2] * SQ * 1.6;
        }
        if (s === 0) g.moveTo(x, y); else g.lineTo(x, y);
      }
      const light = rnd() < 0.22;
      g.strokeStyle = light ? P.grainLight : P.grain;
      g.globalAlpha = light ? 0.12 + rnd() * 0.15 : 0.08 + rnd() * 0.2;
      g.lineWidth = (0.35 + rnd() * 1.1) * persp;
      g.stroke();
    }
    // The knots: birch knots are small dark eyes with the grain drawn tight around them.
    for (let k = 0; k < knots.length; k++) {
      const kn = knots[k];
      g.save();
      g.translate(kn[0], kn[1]);
      g.scale(1.7, SQ);
      for (let j = 0; j < 5; j++) {
        g.globalAlpha = 0.12 + j * 0.05;
        g.strokeStyle = P.grain;
        g.lineWidth = 1;
        g.beginPath();
        g.arc(0, 0, kn[2] * (1 - j * 0.16), 0, TAU);
        g.stroke();
      }
      const kg = g.createRadialGradient(0, 0, 0, 0, 0, kn[2] * 0.4);
      kg.addColorStop(0, rgba(P.knot, 0.9));
      kg.addColorStop(0.7, rgba(P.knot, 0.6));
      kg.addColorStop(1, rgba(P.knot, 0));
      g.globalAlpha = 1;
      g.fillStyle = kg;
      g.beginPath();
      g.arc(0, 0, kn[2] * 0.4, 0, TAU);
      g.fill();
      g.restore();
    }
    g.globalAlpha = 1;
    // Back edge of the table catching light, and the wall's contact shadow above it.
    const cs = g.createLinearGradient(0, ty - H * 0.04, 0, ty);
    cs.addColorStop(0, 'rgba(0,0,0,0)');
    cs.addColorStop(1, day ? 'rgba(30,18,10,0.35)' : 'rgba(0,0,0,0.5)');
    g.fillStyle = cs;
    g.fillRect(0, ty - H * 0.04, W, H * 0.04);
    g.globalAlpha = day ? 0.75 : 0.35;
    g.fillStyle = P.edge;
    g.fillRect(0, ty, W, Math.max(1, H * 0.003));
    g.globalAlpha = 1;
  }

  /* A folded wool napkin under the cup, with knitted stitches (columns of small Vs). */
  function paintNapkin(g, L, P, day, dpr) {
    const R = L.R;
    const nx = L.cx + R * 0.08, ny = L.baseY + R * 0.02;
    const hw = R * 1.3, hh = R * 1.15, rad = R * 0.18, SQ = 0.34, rot = -0.12;
    const plane = (c, ox, oy) => {
      c.translate(nx + ox, ny + oy);
      c.scale(1, SQ);
      c.rotate(rot);
    };
    const shape = (c) => {
      c.beginPath();
      c.moveTo(-hw + rad, -hh);
      c.arcTo(hw, -hh, hw, hh, rad);
      c.arcTo(hw, hh, -hw, hh, rad);
      c.arcTo(-hw, hh, -hw, -hh, rad);
      c.arcTo(-hw, -hh, hw, -hh, rad);
      c.closePath();
    };
    // Soft shadow under it.
    g.save();
    g.shadowColor = day ? 'rgba(60,35,20,0.35)' : 'rgba(0,0,0,0.6)';
    g.shadowBlur = R * 0.12 * dpr;
    g.shadowOffsetY = R * 0.03 * dpr;
    plane(g, 0, R * 0.05);
    shape(g);
    g.fillStyle = P.knitEdge;
    g.fill();
    g.restore();
    // Two layers of thickness: it is folded in half.
    g.save(); plane(g, 0, R * 0.05); shape(g); g.fillStyle = P.knitEdge; g.fill(); g.restore();
    g.save(); plane(g, 0, R * 0.025); shape(g); g.fillStyle = P.knitShade; g.fill(); g.restore();
    // Top face.
    g.save();
    plane(g, 0, 0);
    shape(g);
    const fg = g.createLinearGradient(-hw, -hh, hw, hh);
    fg.addColorStop(0, day ? P.knitHi : P.knitShade);
    fg.addColorStop(0.55, P.knit);
    fg.addColorStop(1, day ? P.knitShade : P.knitHi);
    g.fillStyle = fg;
    g.fill();
    g.clip();
    const sp = R * 0.085;
    g.lineCap = 'round';
    g.lineJoin = 'round';
    for (let pass = 0; pass < 2; pass++) {
      g.beginPath();
      const oy = pass === 0 ? 0 : -sp * 0.14;
      for (let y = -hh + sp * 0.5; y < hh; y += sp) {
        for (let x = -hw + sp * 0.4; x < hw; x += sp * 0.8) {
          g.moveTo(x - sp * 0.3, y - sp * 0.35 + oy);
          g.lineTo(x, y + sp * 0.35 + oy);
          g.lineTo(x + sp * 0.3, y - sp * 0.35 + oy);
        }
      }
      g.strokeStyle = pass === 0 ? P.knitShade : P.knitHi;
      g.globalAlpha = pass === 0 ? 0.55 : 0.4;
      g.lineWidth = sp * (pass === 0 ? 0.26 : 0.14);
      g.stroke();
    }
    // The fold: a soft crease and a ribbed border.
    g.globalAlpha = 0.25;
    g.strokeStyle = P.knitEdge;
    g.lineWidth = sp * 0.5;
    g.beginPath();
    g.moveTo(-hw, hh - sp * 1.2);
    g.lineTo(hw, hh - sp * 1.2);
    g.stroke();
    g.globalAlpha = 0.35;
    g.lineWidth = sp * 0.6;
    shape(g);
    g.stroke();
    g.restore();
    g.globalAlpha = 1;
  }

  function paintBean(g, x, y, s, ang, P, day, dpr, R) {
    blurFill(g, dpr, R * 0.04, day ? 'rgba(60,35,20,0.4)' : 'rgba(0,0,0,0.6)', (c) => {
      c.ellipse(x + s * (day ? 0.25 : -0.3), y + s * 0.35, s * 1.05, s * 0.55, ang * 0.5, 0, TAU);
    });
    g.save();
    g.translate(x, y);
    g.rotate(ang);
    g.scale(1, 0.72);
    const bg = g.createRadialGradient(s * 0.25, -s * 0.3, 0, 0, 0, s * 1.1);
    bg.addColorStop(0, mixHex(P.bean, P.beanHi, 0.35));
    bg.addColorStop(0.6, P.bean);
    bg.addColorStop(1, P.beanCrease);
    g.fillStyle = bg;
    g.beginPath();
    g.ellipse(0, 0, s, s * 0.68, 0, 0, TAU);
    g.fill();
    g.strokeStyle = P.beanCrease;
    g.lineWidth = s * 0.13;
    g.lineCap = 'round';
    g.beginPath();
    g.moveTo(-s * 0.78, 0);
    g.bezierCurveTo(-s * 0.3, -s * 0.22, s * 0.3, s * 0.22, s * 0.78, 0);
    g.stroke();
    g.globalAlpha = 0.45;
    g.fillStyle = P.beanHi;
    g.beginPath();
    g.ellipse(s * 0.3, -s * 0.36, s * 0.28, s * 0.1, -0.2, 0, TAU);
    g.fill();
    g.restore();
    g.globalAlpha = 1;
  }

  function paintCandle(g, L, P, day, dpr) {
    const R = L.R, hx = L.hx, hy = L.hy, dRx = L.dRx, dRy = L.dRy, dH = L.dH;
    const cR = L.cR, cBot = L.cBot, cTop = L.cTop;
    blurFill(g, dpr, R * 0.07, day ? 'rgba(60,35,20,0.4)' : 'rgba(0,0,0,0.65)', (c) => {
      c.ellipse(hx, hy + dRy * 0.2, dRx * 1.08, dRy * 1.15, 0, 0, TAU);
    });
    // Dish wall.
    g.beginPath();
    g.moveTo(hx - dRx, hy - dH);
    g.lineTo(hx - dRx * 0.9, hy);
    g.ellipse(hx, hy, dRx * 0.9, dRy * 0.9, 0, Math.PI, 0, true);
    g.lineTo(hx + dRx, hy - dH);
    g.ellipse(hx, hy - dH, dRx, dRy, 0, 0, Math.PI, false);
    g.closePath();
    let gr = g.createLinearGradient(hx - dRx, 0, hx + dRx, 0);
    if (day) {
      gr.addColorStop(0, P.brassHi); gr.addColorStop(0.15, P.brass); gr.addColorStop(0.7, P.brassDark); gr.addColorStop(1, P.brass);
    } else {
      gr.addColorStop(0, P.brassDark); gr.addColorStop(0.55, P.brass); gr.addColorStop(0.82, P.brassHi); gr.addColorStop(1, P.brassDark);
    }
    g.fillStyle = gr;
    g.fill();
    // Dish rim and the inside of the dish.
    g.beginPath();
    g.ellipse(hx, hy - dH, dRx, dRy, 0, 0, TAU);
    g.fillStyle = P.brassRim;
    g.fill();
    g.beginPath();
    g.ellipse(hx, hy - dH + dRy * 0.06, dRx * 0.88, dRy * 0.8, 0, 0, TAU);
    const ig = g.createRadialGradient(hx, hy - dH - dRy * 0.3, 0, hx, hy - dH, dRx);
    ig.addColorStop(0, day ? P.brassRim : P.brassHi);
    ig.addColorStop(0.5, P.brassInner);
    ig.addColorStop(1, P.brassDark);
    g.fillStyle = ig;
    g.fill();
    // The candle: a short ivory pillar, translucent near the top where the flame warms it.
    g.beginPath();
    g.moveTo(hx - cR, cTop);
    g.lineTo(hx - cR, cBot);
    g.ellipse(hx, cBot, cR, cR * 0.3, 0, Math.PI, 0, true);
    g.lineTo(hx + cR, cTop);
    g.ellipse(hx, cTop, cR, cR * 0.3, 0, 0, Math.PI, false);
    g.closePath();
    gr = g.createLinearGradient(hx - cR, 0, hx + cR, 0);
    if (day) {
      gr.addColorStop(0, P.waxHi); gr.addColorStop(0.12, P.wax); gr.addColorStop(0.75, P.waxDark); gr.addColorStop(1, P.wax);
    } else {
      gr.addColorStop(0, P.waxDark); gr.addColorStop(0.5, P.wax); gr.addColorStop(0.8, P.waxHi); gr.addColorStop(1, P.waxDark);
    }
    g.fillStyle = gr;
    g.fill();
    g.save();
    g.clip();
    const vg = g.createLinearGradient(0, cTop, 0, cBot);
    vg.addColorStop(0, rgba(P.waxGlow, day ? 0.25 : 0.6));
    vg.addColorStop(0.45, rgba(P.waxGlow, 0));
    vg.addColorStop(0.75, 'rgba(0,0,0,0)');
    vg.addColorStop(1, day ? 'rgba(40,25,15,0.25)' : 'rgba(0,0,0,0.45)');
    g.fillStyle = vg;
    g.fillRect(hx - cR, cTop - cR, cR * 2, cBot - cTop + cR * 2);
    // A drip or two down the front.
    g.globalAlpha = 0.6;
    g.fillStyle = P.waxHi;
    g.beginPath();
    g.ellipse(hx - cR * 0.35, cTop + cR * 0.55, cR * 0.08, cR * 0.4, 0, 0, TAU);
    g.ellipse(hx + cR * 0.3, cTop + cR * 0.4, cR * 0.06, cR * 0.25, 0, 0, TAU);
    g.fill();
    g.restore();
    g.globalAlpha = 1;
    g.beginPath();
    g.ellipse(hx, cTop, cR, cR * 0.3, 0, 0, TAU);
    g.fillStyle = P.waxTop;
    g.fill();
    g.beginPath();
    g.ellipse(hx, cTop + cR * 0.03, cR * 0.76, cR * 0.21, 0, 0, TAU);
    const pg = g.createRadialGradient(hx, cTop, 0, hx, cTop, cR * 0.8);
    pg.addColorStop(0, P.pool);
    pg.addColorStop(1, mixHex(P.pool, P.waxDark, 0.35));
    g.fillStyle = pg;
    g.fill();
    // The wick.
    g.strokeStyle = '#120d09';
    g.lineWidth = Math.max(1, R * 0.022);
    g.lineCap = 'round';
    g.beginPath();
    g.moveTo(hx, cTop + cR * 0.02);
    g.quadraticCurveTo(hx + R * 0.004, cTop - R * 0.035, L.wickX, cTop - R * 0.06);
    g.stroke();
  }

  function cupBodyPath(g, L) {
    const cx = L.cx, R = L.R, rimY = L.rimY, baseY = L.baseY, Rb = L.Rb, Hc = L.Hc;
    g.beginPath();
    g.moveTo(cx - R, rimY);
    g.bezierCurveTo(cx - R * 1.03, rimY + Hc * 0.5, cx - Rb * 1.05, baseY - Hc * 0.16, cx - Rb, baseY);
    g.ellipse(cx, baseY, Rb, L.bRy, 0, Math.PI, 0, true);
    g.bezierCurveTo(cx + Rb * 1.05, baseY - Hc * 0.16, cx + R * 1.03, rimY + Hc * 0.5, cx + R, rimY);
    g.ellipse(cx, rimY, R, L.ry, 0, 0, Math.PI, false);
    g.closePath();
  }

  /* The heavy cup: dark stoneware with a tenmoku-like brown break at the rim and a bare clay foot. */
  function paintCup(g, L, P, day, dpr) {
    const cx = L.cx, R = L.R, rimY = L.rimY, baseY = L.baseY, Hc = L.Hc, ry = L.ry;
    const rnd = mulberry32(31);
    blurFill(g, dpr, R * 0.06, day ? 'rgba(40,22,10,0.55)' : 'rgba(0,0,0,0.8)', (c) => {
      c.ellipse(cx, baseY + L.bRy * 0.15, L.Rb * 1.1, L.bRy * 1.2, 0, 0, TAU);
    });

    // Handle, on the left.
    const hxC = cx - R * 0.98, hyC = rimY + Hc * 0.45;
    g.lineCap = 'round';
    g.beginPath();
    g.ellipse(hxC, hyC, R * 0.3, Hc * 0.3, 0, 0, TAU);
    g.lineWidth = R * 0.14;
    g.strokeStyle = P.glazeDeep;
    g.stroke();
    g.lineWidth = R * 0.1;
    g.strokeStyle = P.glaze;
    g.stroke();
    g.globalAlpha = day ? 0.7 : 0.35;
    g.lineWidth = R * 0.035;
    g.strokeStyle = P.handleHi;
    g.beginPath();
    if (day) g.ellipse(hxC, hyC, R * 0.33, Hc * 0.33, 0, Math.PI * 0.75, Math.PI * 1.35);
    else g.ellipse(hxC, hyC - R * 0.02, R * 0.3, Hc * 0.3, 0, Math.PI * 1.2, Math.PI * 1.7);
    g.stroke();
    g.globalAlpha = 1;

    // Body.
    cupBodyPath(g, L);
    const gr = g.createLinearGradient(cx - R, 0, cx + R, 0);
    if (day) {
      gr.addColorStop(0, P.glazeLit);
      gr.addColorStop(0.06, P.glazeMid);
      gr.addColorStop(0.18, P.glaze);
      gr.addColorStop(0.7, P.glazeMid);
      gr.addColorStop(0.95, P.glazeDeep);
      gr.addColorStop(1, mixHex(P.glazeDeep, P.glazeLit, 0.4));
    } else {
      gr.addColorStop(0, P.glazeDeep);
      gr.addColorStop(0.35, P.glaze);
      gr.addColorStop(0.68, P.glazeMid);
      gr.addColorStop(0.86, P.glazeLit);
      gr.addColorStop(0.95, P.glazeMid);
      gr.addColorStop(1, P.glazeDeep);
    }
    g.fillStyle = gr;
    g.fill();
    g.save();
    cupBodyPath(g, L);
    g.clip();
    const bx = cx - R * 1.1, bw = R * 2.2, by = rimY - ry, bh = Hc + ry * 2;
    // Darker towards the foot.
    const vg = g.createLinearGradient(0, rimY, 0, baseY + L.bRy);
    vg.addColorStop(0, 'rgba(0,0,0,0)');
    vg.addColorStop(0.55, 'rgba(0,0,0,0.05)');
    vg.addColorStop(1, 'rgba(0,0,0,0.5)');
    g.fillStyle = vg;
    g.fillRect(bx, by, bw, bh + L.bRy);
    // The brown break of the glaze at the rim.
    for (let i = 0; i < 3; i++) {
      g.globalAlpha = 0.22 - i * 0.05;
      g.strokeStyle = P.glazeBreak;
      g.lineWidth = R * (0.06 + i * 0.06);
      g.beginPath();
      g.ellipse(cx, rimY + R * 0.03, R * 1.01, ry, 0, 0, Math.PI);
      g.stroke();
    }
    // A soft vertical specular band where the glaze reflects the light.
    g.save();
    g.translate(cx + R * (day ? -0.62 : 0.6), rimY + Hc * 0.42);
    g.scale(0.14, 1);
    const sg = g.createRadialGradient(0, 0, 0, 0, 0, Hc * 0.62);
    sg.addColorStop(0, rgba(P.glazeHi, day ? 0.35 : 0.3));
    sg.addColorStop(1, rgba(P.glazeHi, 0));
    g.globalAlpha = 1;
    g.fillStyle = sg;
    g.fillRect(-Hc, -Hc, Hc * 2, Hc * 2);
    g.restore();
    // Speckles in the glaze.
    for (let i = 0; i < 170; i++) {
      g.globalAlpha = 0.08 + rnd() * 0.14;
      g.fillStyle = rnd() < 0.5 ? P.glazeLit : '#000';
      const s = Math.max(0.6, R * 0.012 * (0.5 + rnd()));
      g.fillRect(bx + rnd() * bw, by + rnd() * bh, s, s);
    }
    // Bare clay at the foot.
    g.globalAlpha = 1;
    const fh = Hc * 0.085;
    g.beginPath();
    g.ellipse(cx, baseY - fh, L.Rb * 1.12, L.bRy, 0, 0, Math.PI, false);
    g.lineTo(cx - L.Rb * 1.12, baseY + L.bRy * 2);
    g.lineTo(cx + L.Rb * 1.12, baseY + L.bRy * 2);
    g.closePath();
    const cg = g.createLinearGradient(cx - L.Rb, 0, cx + L.Rb, 0);
    cg.addColorStop(0, mixHex(P.clay, '#000000', day ? 0.1 : 0.55));
    cg.addColorStop(day ? 0.3 : 0.75, P.clay);
    cg.addColorStop(1, mixHex(P.clay, '#000000', day ? 0.5 : 0.3));
    g.fillStyle = cg;
    g.fill();
    g.restore();

    // Rim, then the dark opening (the back inner wall shows above the coffee).
    g.beginPath();
    g.ellipse(cx, rimY, R, ry, 0, 0, TAU);
    let lg;
    if (day) {
      lg = g.createLinearGradient(0, rimY - ry, 0, rimY + ry);
      lg.addColorStop(0, P.lip2);
      lg.addColorStop(0.45, P.lip1);
      lg.addColorStop(1, P.lip3);
    } else {
      lg = g.createLinearGradient(cx - R, 0, cx + R, 0);
      lg.addColorStop(0, P.lip0);
      lg.addColorStop(0.6, P.lip1);
      lg.addColorStop(0.86, P.lip2);
      lg.addColorStop(1, P.lip3);
    }
    g.fillStyle = lg;
    g.fill();
    g.beginPath();
    g.ellipse(cx, L.inCy, L.inRx, L.inRy, 0, 0, TAU);
    const ing = g.createLinearGradient(0, L.inCy - L.inRy, 0, L.inCy + L.inRy * 0.3);
    ing.addColorStop(0, P.innerTop);
    ing.addColorStop(1, P.innerBot);
    g.fillStyle = ing;
    g.fill();
  }

  /* ---------------- Sprites ---------------- */

  function paintSteamSprite(c) {
    const g = c.getContext('2d');
    if (!g) return;
    const s = c.width, h = s / 2;
    const rg = g.createRadialGradient(h, h, 0, h, h, h);
    rg.addColorStop(0, 'rgba(255,250,242,1)');
    rg.addColorStop(0.35, 'rgba(250,244,234,0.55)');
    rg.addColorStop(0.7, 'rgba(245,238,228,0.15)');
    rg.addColorStop(1, 'rgba(245,238,228,0)');
    g.fillStyle = rg;
    g.fillRect(0, 0, s, s);
    // Warm on the side facing the candle (the right).
    g.globalCompositeOperation = 'source-atop';
    const wg = g.createRadialGradient(s * 0.78, h, 0, s * 0.78, h, s * 0.55);
    wg.addColorStop(0, 'rgba(242,190,125,0.85)');
    wg.addColorStop(1, 'rgba(242,190,125,0)');
    g.fillStyle = wg;
    g.fillRect(0, 0, s, s);
  }

  function paintDot(c, inner, mid) {
    const g = c.getContext('2d');
    if (!g) return;
    const s = c.width, h = s / 2;
    const rg = g.createRadialGradient(h, h, 0, h, h, h);
    rg.addColorStop(0, inner);
    rg.addColorStop(0.4, mid);
    rg.addColorStop(1, 'rgba(255,255,255,0)');
    g.fillStyle = rg;
    g.fillRect(0, 0, s, s);
  }

  // The flame body. Its anchor (the wick) sits at 85% of the sprite's height.
  function paintFlame(c, fw, fh, R, dpr) {
    const g = c.getContext('2d');
    if (!g) return;
    g.setTransform(dpr, 0, 0, dpr, 0, 0);
    const bx = fw / 2, by = fh * 0.85, h = R * 0.48, w = R * 0.085;
    const tear = (s) => {
      g.beginPath();
      g.moveTo(bx, by - h * s);
      g.bezierCurveTo(bx + w * 1.25 * s, by - h * 0.45 * s, bx + w * 1.1 * s, by + w * 0.25, bx, by + w * 0.3);
      g.bezierCurveTo(bx - w * 1.1 * s, by + w * 0.25, bx - w * 1.25 * s, by - h * 0.45 * s, bx, by - h * s);
    };
    g.save();
    g.shadowColor = 'rgba(242,150,60,0.9)';
    g.shadowBlur = R * 0.07 * dpr;
    tear(1.15);
    g.fillStyle = 'rgba(230,140,60,0.5)';
    g.fill();
    g.restore();
    const rg = g.createRadialGradient(bx, by - h * 0.22, 0, bx, by - h * 0.32, h * 0.78);
    rg.addColorStop(0, '#fffaf0');
    rg.addColorStop(0.25, '#fff0c8');
    rg.addColorStop(0.5, '#ffd08a');
    rg.addColorStop(0.8, 'rgba(242,150,70,0.85)');
    rg.addColorStop(1, 'rgba(200,100,40,0)');
    tear(1);
    g.fillStyle = rg;
    g.fill();
    const bg = g.createRadialGradient(bx, by, 0, bx, by, w * 1.4);
    bg.addColorStop(0, 'rgba(110,140,255,0.55)');
    bg.addColorStop(1, 'rgba(110,140,255,0)');
    g.fillStyle = bg;
    g.beginPath();
    g.ellipse(bx, by - w * 0.2, w * 0.95, w * 1.2, 0, 0, TAU);
    g.fill();
    g.fillStyle = 'rgba(70,35,12,0.3)';
    g.beginPath();
    g.ellipse(bx, by - w * 0.35, w * 0.25, w * 0.6, 0, 0, TAU);
    g.fill();
  }

  function paintHalo(c) {
    const g = c.getContext('2d');
    if (!g) return;
    const s = c.width, h = s / 2;
    const rg = g.createRadialGradient(h, h, 0, h, h, h);
    rg.addColorStop(0, 'rgba(255,214,150,0.6)');
    rg.addColorStop(0.12, 'rgba(242,197,139,0.36)');
    rg.addColorStop(0.4, 'rgba(230,164,92,0.12)');
    rg.addColorStop(1, 'rgba(230,164,92,0)');
    g.fillStyle = rg;
    g.fillRect(0, 0, s, s);
  }

  // The window as it reflects in the coffee: four soft bright panes.
  function paintWinRefl(c, dpr) {
    const g = c.getContext('2d');
    if (!g) return;
    const w = c.width / dpr, h = c.height / dpr;
    g.setTransform(dpr, 0, 0, dpr, 0, 0);
    g.shadowColor = 'rgba(255,241,222,1)';
    g.shadowBlur = h * 0.25 * dpr;
    g.fillStyle = 'rgba(255,241,222,0.9)';
    const px = w * 0.15, py = h * 0.22, pw = w * 0.7, ph = h * 0.56, bar = Math.max(1, w * 0.035);
    g.fillRect(px, py, pw / 2 - bar, ph * 0.4 - bar / 2);
    g.fillRect(px + pw / 2 + bar, py, pw / 2 - bar, ph * 0.4 - bar / 2);
    g.fillRect(px, py + ph * 0.4 + bar / 2, pw / 2 - bar, ph * 0.6 - bar / 2);
    g.fillRect(px + pw / 2 + bar, py + ph * 0.4 + bar / 2, pw / 2 - bar, ph * 0.6 - bar / 2);
  }

  // A thin, marbled skin of crema, painted once and turned slowly every frame.
  function paintCrema(c, P, seed) {
    const g = c.getContext('2d');
    if (!g) return;
    const D = c.width, h = D / 2;
    const rnd = mulberry32(seed);
    g.lineCap = 'round';
    for (let s = 0; s < 64; s++) {
      const a0 = rnd() * TAU, r0 = 0.08 + rnd() * 0.3, turns = 0.5 + rnd() * 1.1;
      const wob = rnd() * 6;
      g.beginPath();
      for (let i = 0; i <= 40; i++) {
        const t = i / 40;
        const r = (r0 + t * (0.92 - r0)) * h;
        const ang = a0 + t * turns * Math.PI + 0.22 * Math.sin(t * 7 + wob);
        const x = h + Math.cos(ang) * r, y = h + Math.sin(ang) * r;
        if (i === 0) g.moveTo(x, y); else g.lineTo(x, y);
      }
      g.strokeStyle = rnd() < 0.7 ? P.crema : '#8a5f3c';
      g.globalAlpha = 0.07 + rnd() * 0.22;
      g.lineWidth = D * (0.003 + rnd() * 0.012);
      g.stroke();
    }
    g.globalAlpha = 1;
    // Crema gathers against the wall of the cup.
    const rg = g.createRadialGradient(h, h, h * 0.72, h, h, h);
    rg.addColorStop(0, rgba(P.crema, 0));
    rg.addColorStop(0.75, rgba(P.crema, 0.28));
    rg.addColorStop(1, rgba(P.crema, 0.05));
    g.fillStyle = rg;
    g.fillRect(0, 0, D, D);
    g.globalCompositeOperation = 'destination-in';
    const mg = g.createRadialGradient(h, h, h * 0.9, h, h, h);
    mg.addColorStop(0, 'rgba(0,0,0,1)');
    mg.addColorStop(1, 'rgba(0,0,0,0)');
    g.fillStyle = mg;
    g.fillRect(0, 0, D, D);
  }

  /* ---------------- The scene ---------------- */

  window.HoltScenes = window.HoltScenes || {};
  window.HoltScenes.coffee = {
    mount(el, opts) {
      opts = opts || {};
      const reduced = !!opts.reducedMotion;
      const noop = { setTheme() {}, setVisible() {}, setProgress() {}, destroy() {} };

      const canvas = document.createElement('canvas');
      canvas.className = 'hs-coffee-canvas';
      canvas.setAttribute('aria-hidden', 'true');
      const ctx = canvas.getContext('2d');
      if (!ctx) return noop;
      el.classList.add('hs-coffee');
      el.appendChild(canvas);

      const crema = { crema: '#cba47e' };

      // Offscreen layers and sprites, (re)built in build().
      const room = [makeCanvas(1, 1), makeCanvas(1, 1)];
      const cup = [makeCanvas(1, 1), makeCanvas(1, 1)];
      const steamSprite = makeCanvas(96, 96);
      const flakeSprite = makeCanvas(32, 32);
      const moteSprite = makeCanvas(32, 32);
      const reflSprite = makeCanvas(32, 32);
      const haloSprite = makeCanvas(1, 1);
      const flameSprite = makeCanvas(1, 1);
      const shadowSprite = makeCanvas(1, 1);
      const winReflSprite = makeCanvas(1, 1);
      const cremaSprite = makeCanvas(1, 1);
      paintSteamSprite(steamSprite);
      paintDot(flakeSprite, 'rgba(235,242,255,0.95)', 'rgba(220,230,250,0.35)');
      paintDot(moteSprite, 'rgba(255,240,210,1)', 'rgba(255,220,170,0.4)');
      paintDot(reflSprite, 'rgba(255,238,205,1)', 'rgba(242,197,139,0.55)');
      const grain = makeGrain(4242);

      let W = 0, H = 0, dpr = 1, L = null, ready = false, built = false;
      let cupBX = 0, cupBY = 0, shW = 0, shH = 0, shOX = 0, shOY = 0, haloR = 0, fsw = 0, fsh = 0;
      let wrW = 0, wrH = 0;
      // Cached gradients (created per layout, reused every frame).
      let glowGrad = null, surfGrad = null, shadeGrad = null, ringGradN = null, ringGradD = null, smokeGrad = null;

      // Theme mix: k = 0 is the night, 1 the day.
      let k = opts.theme === 'day' ? 1 : 0, kT = k;
      let visible = false, running = false, raf = 0, last = 0, time = 0;

      // Pointer state, eased every frame.
      let px = 0, py = 0, presT = 0, pres = 0, hoverT = 0, hover = 0, lean = 0;

      // Candle state.
      let lit = 1 - smoothstep(0.05, 0.6, k), flick = 0.88, fl = 0.7, I = 0.88 * lit, sway = 0;
      let fN = 0, fTarget = 0, fTimer = 0, gust = 0;

      // Steam pool.
      const sx = new Float32Array(STEAM_MAX), sy = new Float32Array(STEAM_MAX);
      const svx = new Float32Array(STEAM_MAX), svy = new Float32Array(STEAM_MAX);
      const sage = new Float32Array(STEAM_MAX), slife = new Float32Array(STEAM_MAX);
      const ssz = new Float32Array(STEAM_MAX), salpha = new Float32Array(STEAM_MAX);
      const flow = new Float32Array(2);

      // Snow outside the window (and, by day, dust motes in the sunlight).
      const fx = new Float32Array(FLAKES), fy = new Float32Array(FLAKES), fs = new Float32Array(FLAKES);
      const fv = new Float32Array(FLAKES), fp = new Float32Array(FLAKES), fa = new Float32Array(FLAKES);

      // Ripples: start time (or -1), origin in the surface's unsquashed local space.
      const rt = new Float32Array(RIPPLES).fill(-1), rx = new Float32Array(RIPPLES), ryy = new Float32Array(RIPPLES);

      const prng = mulberry32(99);
      for (let i = 0; i < FLAKES; i++) {
        fx[i] = prng(); fy[i] = prng();
        const near = prng();
        fs[i] = 0.6 + near * near * 2.4;
        fv[i] = 0.025 + near * 0.07;
        fp[i] = prng() * TAU;
        fa[i] = 0.25 + prng() * 0.5;
      }

      function spawn(i) {
        const R = L.R;
        sx[i] = L.cx + (Math.random() + Math.random() - 1) * L.sRx * 0.75;
        sy[i] = L.sCy - Math.random() * L.sRy * 0.5;
        svx[i] = 0;
        svy[i] = -H * 0.03;
        sage[i] = 0;
        slife[i] = 4.6 + Math.random() * 2.4;
        ssz[i] = R * (0.3 + Math.random() * 0.25);
        salpha[i] = 0.06 + Math.random() * 0.06;
      }

      function initSteam() {
        for (let i = 0; i < STEAM_MAX; i++) {
          sage[i] = -Math.random() * 6;
          slife[i] = 5;
        }
        // Run the steam for a while so it is already rising when the scene first appears.
        for (let n = 0; n < 120; n++) { time += 1 / 20; stepSteam(1 / 20); }
      }

      function stepSteam(dt) {
        const active = Math.round(STEAM_REST + (STEAM_MAX - STEAM_REST) * hover);
        const spd = 1 + 0.5 * hover;
        const rise = H * 0.085;
        const sig2 = 2 * (W * 0.28) * (W * 0.28);
        const pull = pres * (0.25 + 0.45 * hover) * 0.45;
        const e = Math.min(1, dt * 2.5);
        for (let i = 0; i < STEAM_MAX; i++) {
          if (sage[i] < 0) {
            sage[i] += dt * spd;
            if (sage[i] >= 0) {
              if (i < active) spawn(i);
              else sage[i] = -0.2 - Math.random() * 0.6;
            }
            continue;
          }
          sage[i] += dt * spd;
          const a = sage[i] / slife[i];
          if (a >= 1) { sage[i] = -Math.random() * 0.8; continue; }
          curl(sx[i] / H, sy[i] / H, time, flow);
          const amp = H * 0.042 * (0.2 + a * 1.4);
          let tvx = flow[0] * amp;
          let tvy = -rise * (0.45 + 0.75 * smoothstep(0, 0.3, a)) * spd + flow[1] * amp * 0.6;
          if (pull > 0.001) {
            const dx = px - sx[i], dy = py - sy[i];
            const gg = pull * Math.exp(-(dx * dx + dy * dy) / sig2);
            tvx += dx * gg;
            tvy += dy * gg * 0.4;
          }
          svx[i] += (tvx - svx[i]) * e;
          svy[i] += (tvy - svy[i]) * e;
          sx[i] += svx[i] * dt;
          sy[i] += svy[i] * dt;
        }
      }

      function stepFlakes(dt, ke) {
        const dir = lerp(1, -0.22, ke);
        for (let i = 0; i < FLAKES; i++) {
          fy[i] += dt * fv[i] * dir;
          fx[i] += dt * 0.012 * Math.sin(time * 0.4 + fp[i]);
          if (fy[i] > 1.04) { fy[i] = -0.04; fx[i] = Math.random(); }
          else if (fy[i] < -0.04) { fy[i] = 1.04; fx[i] = Math.random(); }
          if (fx[i] > 1.03) fx[i] = -0.03; else if (fx[i] < -0.03) fx[i] = 1.03;
        }
      }

      // Candle flicker: a few slow sines, a smoothed random walk, and now and then a soft gust.
      // Nothing faster than about one and a half cycles a second, so it breathes rather than strobes.
      function stepFlicker(dt) {
        fTimer -= dt;
        if (fTimer <= 0) { fTarget = Math.random() * 2 - 1; fTimer = 0.25 + Math.random() * 0.7; }
        fN += (fTarget - fN) * (1 - Math.exp(-dt * 2.5));
        if (gust < 0.05 && Math.random() < dt * 0.05) gust = 1;
        gust *= Math.exp(-dt * 1.4);
        const t = time;
        const f = 0.86 + 0.05 * Math.sin(t * 1.31) + 0.035 * Math.sin(t * 2.73 + 1.3) + 0.02 * Math.sin(t * 6.1 + 0.4) +
          0.045 * fN - 0.1 * gust * (0.6 + 0.4 * Math.sin(t * 8.5));
        flick = clamp(f, 0.6, 1);
        fl = (flick - 0.6) / 0.4;
        sway = 0.035 * Math.sin(t * 1.07) + 0.025 * Math.sin(t * 2.39 + 0.7) + 0.02 * fN + gust * 0.08 * Math.sin(t * 5.2);
      }

      function update(dt) {
        time += dt;
        if (k !== kT) {
          const s = dt / FADE_S;
          k = kT > k ? Math.min(kT, k + s) : Math.max(kT, k - s);
        }
        const ke = smoothstep(0, 1, k);
        // The flame dies in the first half of the crossfade and comes back in the last half.
        lit = 1 - smoothstep(0.05, 0.6, ke);
        const e = 1 - Math.exp(-dt * 2.2);
        hover += (hoverT - hover) * e;
        pres += (presT - pres) * e;
        let lt = 0;
        if (presT > 0) {
          const dx = L.wickX - px, dy = L.wickY - py;
          const d = Math.sqrt(dx * dx + dy * dy);
          lt = clamp(dx / (W * 0.3), -1, 1) * 0.2 * Math.exp(-d / (W * 0.55));
        }
        lean += (lt - lean) * (1 - Math.exp(-dt * 2.5));
        stepFlicker(dt);
        I = flick * lit;
        stepSteam(dt);
        stepFlakes(dt, ke);
        for (let j = 0; j < RIPPLES; j++) if (rt[j] >= 0 && time - rt[j] > RIPPLE_LIFE) rt[j] = -1;
      }

      // Sum of the ripple wavefronts at a point on the surface (local, unsquashed coordinates).
      function wave(lx, ly) {
        let w = 0;
        const speed = L.sRx * 0.8, width = L.R * 0.22;
        for (let j = 0; j < RIPPLES; j++) {
          if (rt[j] < 0) continue;
          const age = time - rt[j];
          const dx = lx - rx[j], dy = ly - ryy[j];
          const u = (Math.sqrt(dx * dx + dy * dy) - age * speed) / width;
          if (u < -6 || u > 2) continue;
          const fade = Math.pow(1 - age / RIPPLE_LIFE, 1.5);
          w += Math.exp(-u * u * 0.25) * Math.sin(u * 2.6) * fade;
        }
        return w;
      }

      function drawSurface(ke, dk) {
        const R = L.R, q = L.sRy / L.sRx, cx = L.cx, cy = L.sCy, sr = L.sRx;
        ctx.save();
        ctx.beginPath();
        ctx.ellipse(cx, L.inCy, L.inRx, L.inRy, 0, 0, TAU);
        ctx.clip();
        // Local space: centred on the surface, unsquashed (a circle of radius sRx).
        ctx.setTransform(dpr, 0, 0, dpr * q, dpr * cx, dpr * cy);
        ctx.fillStyle = surfGrad;
        ctx.beginPath();
        ctx.arc(0, 0, sr, 0, TAU);
        ctx.fill();
        // Two layers of crema turning at different speeds, so the marbling slowly changes.
        const ca = dk * (0.36 + 0.3 * I) + ke * 0.75;
        let a = time * 0.045, c = Math.cos(a), s = Math.sin(a);
        ctx.globalAlpha = ca;
        ctx.setTransform(dpr * c, dpr * q * s, -dpr * s, dpr * q * c, dpr * cx, dpr * cy);
        ctx.drawImage(cremaSprite, -sr, -sr, sr * 2, sr * 2);
        a = 1.9 - time * 0.027; c = Math.cos(a); s = Math.sin(a);
        ctx.globalAlpha = ca * 0.55;
        ctx.setTransform(dpr * c, dpr * q * s, -dpr * s, dpr * q * c, dpr * cx, dpr * cy);
        ctx.drawImage(cremaSprite, -sr, -sr, sr * 2, sr * 2);
        ctx.setTransform(dpr, 0, 0, dpr * q, dpr * cx, dpr * cy);
        ctx.globalAlpha = 1;
        ctx.fillStyle = shadeGrad;
        ctx.beginPath();
        ctx.arc(0, 0, sr, 0, TAU);
        ctx.fill();

        // The highlight ring, bent by any ripples.
        const rr = sr * 0.9, disp = R * 0.05;
        ctx.beginPath();
        for (let i = 0; i <= 48; i++) {
          const th = (i / 48) * TAU;
          const ex = Math.cos(th) * rr, ey = Math.sin(th) * rr;
          const r2 = rr + wave(ex, ey) * disp;
          const x = Math.cos(th) * r2, y = Math.sin(th) * r2;
          if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
        }
        ctx.lineWidth = R * 0.035;
        if (dk > 0.01) {
          ctx.globalAlpha = dk * (0.1 + 0.35 * I);
          ctx.strokeStyle = ringGradN;
          ctx.stroke();
        }
        if (ke > 0.01) {
          ctx.globalAlpha = ke * 0.4;
          ctx.strokeStyle = ringGradD;
          ctx.stroke();
        }

        // Ripples: a few concentric rings, a bright crest with a dark trough just inside it.
        const light = dk * (0.35 + 0.65 * I) + ke;
        const speed = sr * 0.8;
        ctx.lineWidth = R * 0.02;
        for (let j = 0; j < RIPPLES; j++) {
          if (rt[j] < 0) continue;
          const age = time - rt[j];
          const fade = Math.pow(1 - age / RIPPLE_LIFE, 1.5);
          for (let n = 0; n < 3; n++) {
            const r = age * speed - n * R * 0.16;
            if (r < 1) continue;
            const f = fade * (1 - n * 0.28);
            ctx.globalAlpha = f * 0.5 * light;
            ctx.strokeStyle = '#f6dcb6';
            ctx.beginPath();
            ctx.arc(rx[j], ryy[j], r, 0, TAU);
            ctx.stroke();
            if (r > R * 0.04) {
              ctx.globalAlpha = f * 0.5;
              ctx.strokeStyle = '#000000';
              ctx.beginPath();
              ctx.arc(rx[j], ryy[j], r - R * 0.03, 0, TAU);
              ctx.stroke();
            }
          }
        }

        // Reflections, in screen space: the flame by night, the window by day.
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
        ctx.globalCompositeOperation = 'lighter';
        if (dk > 0.01 && lit > 0.01) {
          const lx = sr * 0.38, ly = -sr * 0.55;
          const w = wave(lx, ly);
          const rw = R * 0.08 * (0.85 + 0.3 * fl), rh = R * 0.13 * (0.8 + 0.4 * fl);
          ctx.globalAlpha = clamp(dk * lit * (0.45 + 0.45 * fl) * (1 - Math.abs(w) * 0.4), 0, 1);
          ctx.drawImage(reflSprite, cx + lx - rw / 2 - lean * R * 0.15, cy + ly * q - rh / 2 + w * R * 0.04, rw, rh);
        }
        if (ke > 0.01) {
          const lx = -sr * 0.3, ly = -sr * 0.58;
          const w = wave(lx, ly);
          ctx.globalAlpha = ke * 0.5;
          ctx.drawImage(winReflSprite, cx + lx - wrW / 2, cy + ly * q - wrH / 2 + w * R * 0.04, wrW, wrH);
        }
        ctx.globalCompositeOperation = 'source-over';
        ctx.globalAlpha = 1;
        ctx.restore();
      }

      function draw() {
        if (!ready) return;
        const R = L.R;
        const ke = smoothstep(0, 1, k), dk = 1 - ke;
        ctx.setTransform(1, 0, 0, 1, 0, 0);
        ctx.globalCompositeOperation = 'source-over';
        ctx.globalAlpha = 1;
        if (ke < 0.999) ctx.drawImage(room[0], 0, 0);
        if (ke > 0.001) { ctx.globalAlpha = ke; ctx.drawImage(room[1], 0, 0); }
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);

        // Snow passing the window, behind the glass and out of focus.
        if (dk > 0.01) {
          ctx.save();
          ctx.beginPath();
          panesPath(ctx, L, 0);
          ctx.clip();
          const gw = L.x1 - L.x0, gh = L.y1 - L.y0, sc = W / 520;
          for (let i = 0; i < FLAKES; i++) {
            const s = fs[i] * sc * 2.2;
            ctx.globalAlpha = fa[i] * dk;
            ctx.drawImage(flakeSprite, L.x0 + fx[i] * gw - s, L.y0 + fy[i] * gh - s, s * 2, s * 2);
          }
          ctx.restore();
        }

        // The cup's shadow, thrown left by the candle; it moves a little when the flame leans.
        if (dk > 0.01 && lit > 0.01) {
          ctx.globalAlpha = dk * lit * (0.35 + 0.35 * fl);
          ctx.drawImage(shadowSprite, L.cx - shOX - lean * R * 0.5, L.baseY - shOY, shW, shH);
        }

        // The cup.
        ctx.setTransform(1, 0, 0, 1, 0, 0);
        ctx.globalAlpha = 1;
        if (ke < 0.999) ctx.drawImage(cup[0], cupBX, cupBY);
        if (ke > 0.001) { ctx.globalAlpha = ke; ctx.drawImage(cup[1], cupBX, cupBY); }
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
        ctx.globalAlpha = 1;

        drawSurface(ke, dk);

        if (dk > 0.01 && lit > 0.01) {
          ctx.globalCompositeOperation = 'lighter';
          // Candlelight on the rim and a glint running down the glaze.
          ctx.globalAlpha = dk * lit * (0.22 + 0.45 * fl);
          ctx.strokeStyle = '#f2c58b';
          ctx.lineWidth = L.lip * 0.55;
          ctx.beginPath();
          ctx.ellipse(L.cx, L.rimY, R - L.lip * 0.5, L.ry - L.lip * 0.16, 0, -1.05, 0.55);
          ctx.stroke();
          ctx.globalAlpha = dk * lit * (0.06 + 0.12 * fl);
          ctx.drawImage(reflSprite, L.cx + R * 0.56, L.rimY + L.Hc * 0.1, R * 0.12, L.Hc * 0.7);
          // The flame's light over the whole room, breathing with the flicker.
          ctx.globalAlpha = dk * lit * (0.05 + 0.12 * fl);
          ctx.fillStyle = glowGrad;
          ctx.fillRect(0, 0, W, H);
          // Halo around the flame and the warm glow on the wax below it.
          const fcx = L.wickX + Math.sin(lean + sway) * L.flameH * 0.35, fcy = L.wickY - L.flameH * 0.35;
          ctx.globalAlpha = lit * (0.4 + 0.45 * fl);
          ctx.drawImage(haloSprite, fcx - haloR, fcy - haloR, haloR * 2, haloR * 2);
          ctx.globalAlpha = lit * (0.3 + 0.35 * fl);
          ctx.drawImage(haloSprite, L.hx - L.cR * 1.3, L.cTop - L.cR * 0.45, L.cR * 2.6, L.cR * 0.9);
          ctx.globalCompositeOperation = 'source-over';

          // The flame itself: rotated by its sway and the pointer's breath, stretched by the flicker.
          const rot = lean + sway;
          const sxs = (0.92 + 0.12 * (1 - fl)) * (0.35 + 0.65 * lit);
          const sys = (0.8 + 0.3 * fl) * Math.pow(lit, 0.6);
          const c = Math.cos(rot), s = Math.sin(rot);
          ctx.setTransform(dpr * c * sxs, dpr * s * sxs, -dpr * s * sys, dpr * c * sys, dpr * L.wickX, dpr * (L.wickY + R * 0.01));
          ctx.globalAlpha = Math.min(1, lit * 1.4);
          ctx.drawImage(flameSprite, -fsw / 2, -fsh * 0.85, fsw, fsh);
          ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
        }

        // By day the candle is out: a thin thread of smoke rises from the wick.
        if (ke > 0.01) {
          const sa = smoothstep(0.25, 0.9, ke);
          const top = H * 0.34;
          ctx.strokeStyle = smokeGrad;
          ctx.beginPath();
          for (let j = 0; j <= 30; j++) {
            const u = j / 30;
            const x = L.wickX + Math.sin(u * 9 - time * 1.3) * u * R * 0.16 +
              Math.sin(u * 17 - time * 2.1 + 1) * u * u * R * 0.12 + lean * u * R * 0.8;
            const y = L.wickY + R * 0.02 - u * top;
            if (j === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
          }
          ctx.globalAlpha = sa * 0.25;
          ctx.lineWidth = Math.max(2, R * 0.05);
          ctx.stroke();
          ctx.globalAlpha = sa * 0.6;
          ctx.lineWidth = Math.max(0.8, R * 0.012);
          ctx.stroke();
        }

        // Steam: soft sprites drawn additively, each turned along its motion and stretched with age.
        ctx.globalCompositeOperation = 'lighter';
        const gain = (dk * (0.8 + 0.35 * I) + ke * 1.15) * (1 + 0.35 * hover);
        for (let i = 0; i < STEAM_MAX; i++) {
          if (sage[i] < 0) continue;
          const a = sage[i] / slife[i];
          const al = salpha[i] * smoothstep(0, 0.12, a) * (1 - smoothstep(0.35, 1, a)) * gain;
          if (al < 0.003) continue;
          const w = ssz[i] * (0.55 + 1.5 * a), h = w * (1.5 + 1.3 * a);
          const vx = svx[i], vy = svy[i];
          const len = Math.sqrt(vx * vx + vy * vy) || 1;
          const c = -vy / len, s = vx / len;
          ctx.setTransform(dpr * c, dpr * s, -dpr * s, dpr * c, dpr * sx[i], dpr * sy[i]);
          ctx.globalAlpha = al > 1 ? 1 : al;
          ctx.drawImage(steamSprite, -w / 2, -h / 2, w, h);
        }
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);

        // Dust motes drifting in the midnight sun.
        if (ke > 0.01) {
          const ax = L.x0, bx = L.x1 + W * 0.12, ay = L.y0 + (L.y1 - L.y0) * 0.5, by = L.tableY + (H - L.tableY) * 0.15;
          const sc = W / 520;
          for (let i = 0; i < FLAKES; i++) {
            const s = fs[i] * sc * 0.9;
            ctx.globalAlpha = ke * 0.35 * fa[i] * (0.5 + 0.5 * Math.sin(time * 0.9 + fp[i] * 3));
            ctx.drawImage(moteSprite, lerp(ax, bx, fx[i]) - s, lerp(ay, by, fy[i]) - s, s * 2, s * 2);
          }
        }
        ctx.globalCompositeOperation = 'source-over';
        ctx.globalAlpha = 1;
      }

      function build() {
        dpr = Math.min(2, window.devicePixelRatio || 1);
        L = computeLayout(W, H);
        const R = L.R;
        const cw = Math.round(W * dpr), ch = Math.round(H * dpr);
        canvas.width = cw;
        canvas.height = ch;

        for (let t = 0; t < 2; t++) {
          const P = t === 0 ? PAL.night : PAL.day;
          room[t].width = cw;
          room[t].height = ch;
          const g = room[t].getContext('2d');
          if (g) paintRoom(g, L, P, t === 1, dpr, grain);
        }
        cupBX = Math.floor(L.cupX * dpr);
        cupBY = Math.floor(L.cupY * dpr);
        for (let t = 0; t < 2; t++) {
          const P = t === 0 ? PAL.night : PAL.day;
          cup[t].width = Math.ceil(L.cupW * dpr);
          cup[t].height = Math.ceil(L.cupH * dpr);
          const g = cup[t].getContext('2d');
          if (g) {
            g.setTransform(dpr, 0, 0, dpr, -cupBX, -cupBY);
            paintCup(g, L, P, t === 1, dpr);
          }
        }

        // The night shadow of the cup, cast left by the candle. Origin: the centre of the cup's base.
        shW = R * 3.4; shH = R * 1.35; shOX = R * 2.7; shOY = R * 0.6;
        shadowSprite.width = Math.ceil(shW * dpr);
        shadowSprite.height = Math.ceil(shH * dpr);
        let g = shadowSprite.getContext('2d');
        if (g) {
          g.setTransform(dpr, 0, 0, dpr, 0, 0);
          blurFill(g, dpr, R * 0.16, 'rgba(0,0,0,0.75)', (c) => {
            c.ellipse(shOX - R * 1.05, shOY + R * 0.12, R * 1.3, R * 0.3, -0.1, 0, TAU);
          });
          blurFill(g, dpr, R * 0.08, 'rgba(0,0,0,0.6)', (c) => {
            c.ellipse(shOX - R * 0.2, shOY + R * 0.03, L.Rb * 1.05, L.bRy * 1.1, 0, 0, TAU);
          });
        }

        haloR = R * 1.1;
        haloSprite.width = haloSprite.height = Math.max(16, Math.ceil(haloR * 2 * Math.min(dpr, 1.5)));
        paintHalo(haloSprite);

        fsw = R * 0.42; fsh = R * 0.85;
        flameSprite.width = Math.ceil(fsw * dpr);
        flameSprite.height = Math.ceil(fsh * dpr);
        paintFlame(flameSprite, fsw, fsh, R, dpr);

        wrW = R * 0.5; wrH = R * 0.15;
        winReflSprite.width = Math.ceil(wrW * dpr);
        winReflSprite.height = Math.ceil(wrH * dpr);
        paintWinRefl(winReflSprite, dpr);

        cremaSprite.width = cremaSprite.height = Math.max(16, Math.ceil(L.sRx * 2 * dpr));
        paintCrema(cremaSprite, crema, 7);

        // Gradients reused every frame.
        const fcx = L.wickX, fcy = L.wickY - L.flameH * 0.3;
        glowGrad = ctx.createRadialGradient(fcx, fcy, 0, fcx, fcy, Math.max(W, H) * 0.75);
        glowGrad.addColorStop(0, 'rgba(242,197,139,0.6)');
        glowGrad.addColorStop(0.22, 'rgba(230,164,92,0.25)');
        glowGrad.addColorStop(1, 'rgba(230,164,92,0)');
        const sr = L.sRx;
        surfGrad = ctx.createRadialGradient(-sr * 0.15, -sr * 0.3, 0, 0, 0, sr);
        surfGrad.addColorStop(0, '#120b07');
        surfGrad.addColorStop(0.7, '#0a0604');
        surfGrad.addColorStop(0.93, '#1a100a');
        surfGrad.addColorStop(1, '#2a1a10');
        shadeGrad = ctx.createLinearGradient(0, sr * 0.3, 0, sr);
        shadeGrad.addColorStop(0, 'rgba(0,0,0,0)');
        shadeGrad.addColorStop(1, 'rgba(0,0,0,0.55)');
        ringGradN = ctx.createLinearGradient(-sr, sr * 0.3, sr, -sr * 0.4);
        ringGradN.addColorStop(0, 'rgba(242,197,139,0.08)');
        ringGradN.addColorStop(0.6, 'rgba(242,197,139,0.4)');
        ringGradN.addColorStop(1, 'rgba(255,225,180,1)');
        ringGradD = ctx.createLinearGradient(0, sr, 0, -sr);
        ringGradD.addColorStop(0, 'rgba(255,241,222,0.1)');
        ringGradD.addColorStop(1, 'rgba(255,241,222,1)');
        smokeGrad = ctx.createLinearGradient(0, L.wickY, 0, L.wickY - H * 0.34);
        smokeGrad.addColorStop(0, 'rgba(225,215,205,0)');
        smokeGrad.addColorStop(0.05, 'rgba(225,215,205,0.8)');
        smokeGrad.addColorStop(0.45, 'rgba(225,215,205,0.35)');
        smokeGrad.addColorStop(1, 'rgba(225,215,205,0)');

        ready = true;
        built = true;
        initSteam();
        draw();
      }

      /* ---------------- Loop ---------------- */

      function frame(now) {
        raf = 0;
        if (!running) return;
        const t = now / 1000;
        let dt = last ? t - last : 1 / 60;
        last = t;
        if (dt > 0.05) dt = 0.05;
        if (dt < 0) dt = 0;
        update(dt);
        draw();
        raf = requestAnimationFrame(frame);
      }

      function syncLoop() {
        const should = visible && !document.hidden && !reduced && ready;
        if (should && !running) {
          running = true;
          last = 0;
          raf = requestAnimationFrame(frame);
        } else if (!should && running) {
          running = false;
          if (raf) cancelAnimationFrame(raf);
          raf = 0;
        }
      }

      // When the loop is not running, snap the theme and paint one still frame.
      function settleAndDraw() {
        k = kT;
        lit = 1 - smoothstep(0.05, 0.6, k);
        I = flick * lit;
        draw();
      }

      /* ---------------- Size ---------------- */

      let resizeTimer = 0;
      function measure() {
        const w = el.clientWidth, h = el.clientHeight;
        if (w < 2 || h < 2) {
          ready = false;
          syncLoop();
          return;
        }
        if (w === W && h === H && ready) return;
        W = w; H = h;
        if (!built) {
          build();
          syncLoop();
        } else {
          // Re-painting the layers takes a moment; wait until the resize settles.
          clearTimeout(resizeTimer);
          resizeTimer = setTimeout(() => {
            resizeTimer = 0;
            build();
            if (!running) settleAndDraw();
            syncLoop();
          }, 140);
        }
      }

      let ro = null;
      if ('ResizeObserver' in window) {
        ro = new ResizeObserver(measure);
        ro.observe(el);
      } else {
        window.addEventListener('resize', measure);
      }
      measure();

      /* ---------------- Pointer ---------------- */

      function localPoint(e) {
        // The reveal animation scales the box, so map through the rendered rect to layout pixels.
        const r = el.getBoundingClientRect();
        px = (e.clientX - r.left) * (W / (r.width || 1));
        py = (e.clientY - r.top) * (H / (r.height || 1));
      }

      function inCupArea(x, y) {
        return Math.abs(x - L.cx) < L.R * 1.5 && y > L.rimY - L.R * 2.8 && y < L.baseY + L.R * 0.4;
      }

      function onMove(e) {
        if (!ready || reduced || e.pointerType === 'touch') return;
        localPoint(e);
        presT = 1;
        hoverT = inCupArea(px, py) ? 1 : 0;
      }

      function onLeave() {
        presT = 0;
        hoverT = 0;
      }

      function onDown(e) {
        if (!ready || reduced) return;
        // A tap only makes a ripple; it must not move the point the steam and flame react to.
        const ox = px, oy = py;
        localPoint(e);
        let lx = px - L.cx, ly = (py - L.sCy) * (L.sRx / L.sRy);
        if (lx * lx + ly * ly > L.sRx * L.sRx) { lx = 0; ly = 0; }
        let slot = 0, oldest = Infinity;
        for (let j = 0; j < RIPPLES; j++) {
          if (rt[j] < 0) { slot = j; oldest = -Infinity; break; }
          if (rt[j] < oldest) { oldest = rt[j]; slot = j; }
        }
        rt[slot] = time;
        rx[slot] = lx;
        ryy[slot] = ly;
        if (e.pointerType === 'touch') { px = ox; py = oy; }
      }

      el.addEventListener('pointermove', onMove);
      el.addEventListener('pointerleave', onLeave);
      el.addEventListener('pointerdown', onDown);

      function onVisibility() { syncLoop(); }
      document.addEventListener('visibilitychange', onVisibility);

      return {
        setTheme(theme) {
          kT = theme === 'day' ? 1 : 0;
          if (!running) settleAndDraw();
        },
        setVisible(v) {
          visible = !!v;
          syncLoop();
        },
        setProgress() {},
        destroy() {
          visible = false;
          syncLoop();
          clearTimeout(resizeTimer);
          if (ro) ro.disconnect(); else window.removeEventListener('resize', measure);
          el.removeEventListener('pointermove', onMove);
          el.removeEventListener('pointerleave', onLeave);
          el.removeEventListener('pointerdown', onDown);
          document.removeEventListener('visibilitychange', onVisibility);
          if (canvas.parentNode) canvas.parentNode.removeChild(canvas);
          el.classList.remove('hs-coffee');
          ready = false;
        },
      };
    },
  };
})();
