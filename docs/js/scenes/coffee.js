/* Holt — Kaffe: a white cup of black coffee steaming on a birch table, by a soapstone wood stove
   with a Cavalier lying awake in its bed in front of the fire, looking at us.

   Painted with canvas 2D. Everything that does not move (the room, the window, a family
   photograph on the wall, the floor and its rag rug, the stove and its log store, the table, the
   chessboard beyond the cup with its game, the napkin, the cup, the bed and the dog) is painted once per theme
   into offscreen canvases when the scene mounts or resizes. Each
   frame only composes those layers and draws what is alive: a little snow in the window, the fire
   behind the stove's glass and the light it throws over the room, the dog's breathing, the
   coffee's surface, and the steam, which is the point of the picture.

   The two themes are two finished paintings. A theme change crossfades between them while the
   live parts (the fire, its light, the steam's brightness) follow the same eased mix, so the fire
   settles down to embers on the way to the midnight sun and wakes again on the way back. */
(() => {
  'use strict';

  const TAU = Math.PI * 2;
  const STEAM_MAX = 120;   // pool size: the most wisps alive at once, while someone hovers
  const STEAM_REST = 66;   // wisps alive when the cup is left alone
  const FLAKES = 30;
  const RIPPLES = 4;
  const TONGUES = 10;      // flames in the stove
  const FADE_S = 1.2;      // theme crossfade, seconds
  const RIPPLE_LIFE = 2.8;
  const BREATH_S = 4.2;    // one breath of the sleeping dog, seconds
  const OFF = 4000;        // see blurFill

  // How the floor is seen: a depth on the floor is foreshortened to DS of its length, a height to
  // DC (the camera looks down about 27 degrees). The bed is modelled in these terms, in units of its
  // own radius: its rim is a ring of radius RING, a tube TUBE thick whose centre is TUBE_H up.
  const DS = 0.46, DC = 0.89;
  const RING = 0.76, TUBE = 0.24, TUBE_H = 0.22;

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

  // The rag rug's stripes, a Nordic fillerye of old clothes: faded denim, rust, oatmeal, sage,
  // mustard, lingonberry, navy and cream. By night they are mixed down towards the dark.
  const RUG = ['#5b6b80', '#9a5238', '#c4b08c', '#78866a', '#c09748', '#8a4552', '#3c4658', '#e2d6bf'];

  const PAL = {
    night: {
      // Plaster the colour of warm taupe, seen by firelight: nearly dark at the top, warmer low down.
      wallTop: '#0f0d0c', wallMid: '#1d1917', wallLow: '#2b2421', daubWarm: '#2e2521',
      white: '#4a4440', whiteHi: '#8c8279', whiteLow: '#2a2624',
      frame: '#4e4844', frameHi: '#9a8f86', sill: '#56504a', sillHi: '#a89c90',
      skyTop: '#04070d', skyMid: '#0b1322', skyLow: '#16233a', aurora: '#5fe3b9', aurora2: '#6e8dff',
      sun: '#dfe6ff', sunHalo: '#16233a', rose: '#16233a',
      hillFar: '#0e1828', hill: '#08101a', ground: '#1b2738', trunk: '#8f9bb0', star: '#dfe6ff',
      tableBack: '#a69884', tableMid: '#8d806e', tableFront: '#5e5348', birchHi: '#cbbda5',
      grain: '#3b2a1c', grainLight: '#ddd1bb', knot: '#22160e', edge: '#dcc6a2',
      endGrain: '#6a5442', endHi: '#e9b27a', arris: '#ffd6a0', leg: '#4a3c30',
      board: '#24180f', boardAlt: '#1a110a', boardSeam: '#060302', boardHi: '#5e4128',
      skirt: '#3e3835', skirtHi: '#706660', rugMix: 0.48, fringe: '#d8c8aa',
      curtain: 'rgba(225,205,190,', curtainFold: 'rgba(40,30,26,', curtainLit: 'rgba(255,240,225,',
      knit: '#dccdb2', knitShade: '#8c7e69', knitHi: '#f3ead8', knitEdge: '#6b5f4e',
      // The chessboard by firelight: maple and walnut squares in a walnut border with its
      // coordinates, boxwood and ebonised pieces, each with its core, its lit side and its shaded
      // side, on green felt.
      bdLight: '#c4a97e', bdDark: '#1c1008', bdBorder: '#30201a', bdEdge: '#1c110a', bdHi: '#c9a070',
      bdCoord: '#b08f68', felt: '#0c1a10',
      pcW: '#b49a74', pcWHi: '#f3cf9c', pcWLo: '#4a3c2e', pcB: '#2c211a', pcBHi: '#a07a56', pcBLo: '#0a0604',
      // The photograph's frame, black wood, and its white mount, grey in the dark.
      phFrame: '#0b0908', phFrameHi: '#7a6a5a', phMount: '#7d746c',
      // White porcelain by firelight: warm where the fire reaches it, cold blue where only the
      // window does, and deep in between.
      cupCold: '#5d6d86', cupDark: '#1b1c21', cupMid: '#5d544c', cupLit: '#e6bd8c', cupHot: '#ffe3bd',
      lipLit: '#ffe9c8', lipShade: '#37322f', innerLit: '#efcb9c', innerShade: '#4d443d', innerDeep: '#17120f',
      foot: '#6a5b4b',
      // Soapstone by firelight: a readable mid grey, warm on the fire's side and cool on the
      // window's, never black. The door is matt grey iron.
      stoneDark: '#3e3f40', stone: '#6c6d6c', stoneHi: '#9c9b9a', vein: '#cdcac4', fleck: '#2c2d2f',
      stoneCold: '#8696b0', stoneWarm: '#a08a72',
      ironDark: '#2a2c2f', iron: '#4a4d51', ironHi: '#848990', ironWarm: '#b2703c',
      storeDark: '#0e0c0a', logBark: '#d2ccc0', logBarkDark: '#1a1714', logCut: '#bc9a6e', logCutDark: '#6a5038',
      logRing: '#4a3828',
      plush: ['#1b1b1c', '#55565a', '#e6c29c'],
      furW: ['#3a3029', '#b5a594', '#ffdcae'], furB: ['#030306', '#0f1016', '#2c323d'],
      furT: ['#220e05', '#6a2d11', '#e88d4a'], furEar: ['#030305', '#111216', '#6a4a34'],
      darkness: '#030508', ember: '#e6a45c', ember2: '#f2c58b',
    },
    day: {
      wallTop: '#b0a7a1', wallMid: '#a39a94', wallLow: '#968c85', daubWarm: '#b3a89e',
      white: '#f1ece6', whiteHi: '#ffffff', whiteLow: '#c9c1ba',
      frame: '#f2eee8', frameHi: '#ffffff', sill: '#f4f0ea', sillHi: '#ffffff',
      skyTop: '#efc1a2', skyMid: '#f7d8bc', skyLow: '#fff0dc', aurora: '#f5b98a', aurora2: '#f6d6a8',
      sun: '#fffaf0', sunHalo: '#f5b98a', rose: '#e9a5b5',
      hillFar: '#dcae94', hill: '#b98a72', ground: '#e8c4a4', trunk: '#fbf8f1', star: '#ffffff',
      tableBack: '#f6ead6', tableMid: '#e4d3b8', tableFront: '#c4b094', birchHi: '#fffaf0',
      grain: '#8a6a4a', grainLight: '#fffaf0', knot: '#4a3424', edge: '#fff4e2',
      endGrain: '#c2a984', endHi: '#e8d4b4', arris: '#fff6e8', leg: '#a88f70',
      board: '#6e5341', boardAlt: '#5f4535', boardSeam: '#2a1c14', boardHi: '#c2a080',
      skirt: '#ebe6e0', skirtHi: '#ffffff', rugMix: 0.04, fringe: '#f4ead8',
      curtain: 'rgba(255,251,246,', curtainFold: 'rgba(120,105,95,', curtainLit: 'rgba(255,245,230,',
      knit: '#f3eadb', knitShade: '#bcab91', knitHi: '#fffaf2', knitEdge: '#a3927a',
      bdLight: '#fbf1dc', bdDark: '#4e3018', bdBorder: '#7a5840', bdEdge: '#4e3826', bdHi: '#fff4dc',
      bdCoord: '#f4e2c2', felt: '#1e3a28',
      pcW: '#efdbb4', pcWHi: '#fffaf0', pcWLo: '#9a8262', pcB: '#2a1d15', pcBHi: '#8a6a4e', pcBLo: '#0e0906',
      phFrame: '#1f1a17', phFrameHi: '#8a7f76', phMount: '#f4f0ea',
      cupCold: '#d8cdbf', cupDark: '#a5978a', cupMid: '#e3d9cc', cupLit: '#fff9f0', cupHot: '#ffffff',
      lipLit: '#ffffff', lipShade: '#c2b5a5', innerLit: '#f7efe4', innerShade: '#c6b8a7', innerDeep: '#6a5c4e',
      foot: '#c7b49b',
      stoneDark: '#7a7c7c', stone: '#a9abaa', stoneHi: '#d6d7d4', vein: '#f4f2ed', fleck: '#55585a', stoneWarm: '#c8b8a4',
      stoneCold: '#efe6da',
      ironDark: '#4c4f53', iron: '#7c8084', ironHi: '#c0c4c8', ironWarm: '#d9a274',
      storeDark: '#1c1611', logBark: '#f1ede4', logBarkDark: '#2a2622', logCut: '#e8cd9c', logCutDark: '#b08f5c',
      logRing: '#9a7a4e',
      plush: ['#7c7672', '#c9c5c0', '#fdfaf5'],
      furW: ['#80776e', '#ece5db', '#fffbf4'], furB: ['#060609', '#15171c', '#4a525e'],
      furT: ['#3e1e0c', '#9a5024', '#eaa86e'], furEar: ['#060609', '#16181d', '#7a6a60'],
      darkness: '#1c120b', ember: '#c9792e', ember2: '#f6d6a8',
    },
  };

  /* ---------------- Layout: every position derives from the box ---------------- */

  function computeLayout(W, H) {
    const L = { W: W, H: H };
    // Sizes come from the shorter side, so the cup, the stove and the bed read the same in the tall
    // 4:5 box and the square one; positions come from the box itself.
    const S = Math.min(W, H * 0.85);
    L.S = S;
    const R = S * 0.15;
    L.R = R;
    // The cup stands right of the middle and near, so that the board beyond it shows at the left.
    L.cx = W * 0.4;
    L.baseY = H * 0.87;
    L.Hc = R * 0.98;
    L.rimY = L.baseY - L.Hc;
    L.ry = R * 0.3;                       // rim ellipse: seen slightly from above
    L.lip = R * 0.085;
    L.inRx = R - L.lip;
    L.inRy = L.ry - L.lip * 0.32;
    L.inCy = L.rimY + L.lip * 0.12;
    // The coffee sits well below the rim, so a crescent of the white inner wall shows above it.
    L.sRx = L.inRx * 0.93;
    L.sRy = L.inRy * 0.92;
    L.sCy = L.rimY + L.ry * 0.5;
    L.Rb = R * 0.72;
    L.bRy = L.Rb * 0.33;
    // The floor is seen in perspective: its boards, the rug's edges and the table's end all run
    // to one vanishing point high above the picture.
    L.vpX = W * 0.42; L.vpY = -H;
    L.tableY = H * 0.58;
    L.floorY = H * 0.64;
    L.tbx = W * 0.555;
    L.tfx = L.vpX + (L.tbx - L.vpX) * (H - L.vpY) / (L.tableY - L.vpY);
    L.slab = S * 0.034;                   // the table top's thickness, where it is nearest
    // The window, after the owner's house: a white frame a little taller than wide, one cross of
    // bars in it (a vertical and a horizontal, meeting at the middle) making four panes of a size,
    // a deep sill, and sheer curtains on a thin rod above it, tied back at both sides. The height
    // comes from the box; the width follows it, but never past the room the tall box gives it, so
    // the square box, which is short, gets a smaller window rather than a squat one.
    L.y0 = H * 0.075; L.y1 = H * 0.44;
    L.x0 = W * 0.07; L.x1 = L.x0 + Math.min(W * 0.42, (L.y1 - L.y0) * 0.93);
    L.fo = W * 0.022;
    L.fm = Math.max(1.5, W * 0.008);
    L.xm = (L.x0 + L.x1) / 2;
    L.ym = (L.y0 + L.y1) / 2;
    L.panes = new Float32Array([
      L.x0, L.y0, L.xm - L.fm - L.x0, L.ym - L.fm - L.y0,
      L.xm + L.fm, L.y0, L.x1 - L.xm - L.fm, L.ym - L.fm - L.y0,
      L.x0, L.ym + L.fm, L.xm - L.fm - L.x0, L.y1 - L.ym - L.fm,
      L.xm + L.fm, L.ym + L.fm, L.x1 - L.xm - L.fm, L.y1 - L.ym - L.fm,
    ]);
    L.rodY = L.y0 - L.fo * 2.4;                   // the curtain rod
    L.tieY = L.y0 + (L.y1 - L.y0) * 0.56;          // where each curtain is tied back
    L.curW = (L.x1 - L.x0) * 0.3 + L.fo * 2;       // a curtain's width at the rod
    // The stove: a soapstone cylinder against the wall at the right, its front turned a little
    // towards the table so the glass on its left flank shows. Across its front u runs from -1 at
    // the left edge to 1 at the right; heights are fractions of the stove from its top.
    L.stX = W * 0.8; L.stR = S * 0.135; L.stTop = H * 0.15; L.stBase = H * 0.67;
    const hs = L.stBase - L.stTop;
    L.ryTop = L.stR * 0.1; L.ryBase = L.stR * 0.24;
    L.slabT = hs * 0.05;
    L.doorTop = L.stTop + hs * 0.085; L.doorBot = L.stTop + hs * 0.665;
    L.glTop = L.stTop + hs * 0.16; L.glBot = L.stTop + hs * 0.53;
    L.storeTop = L.stTop + hs * 0.7; L.storeBot = L.stTop + hs * 0.955;
    L.du0 = -0.36; L.du1 = 0.87;          // the iron door panel
    L.gu0 = -0.24; L.gu1 = 0.78;          // its glass
    L.su0 = -0.92; L.su1 = -0.64;         // the narrow glass on the left flank
    // The fire's box behind the glass, in screen terms.
    L.fx0 = L.stX + L.stR * L.gu0; L.fx1 = L.stX + L.stR * L.gu1;
    L.fy0 = stoveY(L, 0.27, L.glTop); L.fy1 = stoveY(L, 0.27, L.glBot);
    L.gcx = (L.fx0 + L.fx1) / 2; L.gcy = (L.fy0 + L.fy1) / 2;
    // The dog's bed, on the rug in front of the stove; bu is its radius. Its layers share one box.
    L.bx = W * 0.81; L.by = H * 0.855; L.bu = S * 0.19;
    L.dogX = L.bx - L.bu * 1.15; L.dogY = L.by - L.bu * 0.95;
    L.dogW = L.bu * 2.3; L.dogH = L.bu * 1.6;
    // The chessboard on the table beyond the cup, running out of the picture's left edge. A
    // tournament board (squares of 5.5 cm against the cup's 4.5 cm radius) is wider than this
    // table is deep, so it is as wide as the table lets it be: its near edge just behind the
    // napkin, its far edge a little inside the table's. It is slid to the right as far as the
    // table allows, so that its a-file stays in the picture: its far right corner sits a little
    // inside the table's right edge at that depth (the edge runs from tbx at tableY towards the
    // vanishing point), and its right edge runs from there towards us, behind the cup, which
    // hides the board's near right corner. Then its thickness and its foreshortening per square
    // of depth (see bdK).
    L.bdY1 = L.baseY - R * 0.57; L.bdT = R * 0.12;
    const farY = L.tableY + H * 0.02;
    L.bdW = Math.min(R * 4.4, bdWidthFor(L, farY));
    const farRight = L.vpX + (L.tbx - L.vpX) * (farY - L.vpY) / (L.tableY - L.vpY) - S * 0.025;
    L.bdX1 = L.vpX + (farRight - L.vpX) * (L.bdY1 - L.vpY) / (farY - L.vpY);
    L.bdQ = (L.bdW / (L.bdY1 - L.vpY)) * BD_SQ / BD_T;
    // The family photograph on the wall, at eye height, midway between the tied-back curtain and
    // the stove, about a third of the stove's width wide and a little taller than wide.
    L.phW = L.stR * 0.68; L.phH = L.phW * 1.22; L.phY = H * 0.26;
    L.phX = (curtainEdges(L, 1, L.phY)[0] + L.stX - L.stR * 1.035) / 2;
    // Bounding box of the cup layer (handle on the right).
    L.cupX = L.cx - R * 1.2;
    L.cupY = L.rimY - L.ry - R * 0.12;
    L.cupW = R * 2.75;
    L.cupH = L.Hc + L.ry + R * 0.55;
    return L;
  }

  // A point on the stove's round front at level y (the height of the silhouette's sides there),
  // u across it: the cylinder is seen a little from above, so its level lines bow down in the
  // middle, the more so the nearer the floor.
  function stoveY(L, u, y) {
    const t = clamp((y - L.stTop) / (L.stBase - L.stTop), 0, 1);
    return y + lerp(L.ryTop, L.ryBase, t) * Math.sqrt(Math.max(0, 1 - u * u));
  }

  // A panel on the stove's front from u0 to u1 and from level ya to yb, corners rounded by r px.
  function cylPanel(g, L, u0, u1, ya, yb, r) {
    const X = (u) => L.stX + L.stR * u;
    const ru = r / L.stR, n = 18;
    if (g.beginPath) g.beginPath();   // a Path2D has none and starts empty
    for (let i = 0; i <= n; i++) {
      const u = lerp(u0 + ru, u1 - ru, i / n);
      if (i === 0) g.moveTo(X(u), stoveY(L, u, ya)); else g.lineTo(X(u), stoveY(L, u, ya));
    }
    g.quadraticCurveTo(X(u1), stoveY(L, u1, ya), X(u1), stoveY(L, u1, ya) + r);
    g.lineTo(X(u1), stoveY(L, u1, yb) - r);
    g.quadraticCurveTo(X(u1), stoveY(L, u1, yb), X(u1 - ru), stoveY(L, u1 - ru, yb));
    for (let i = n; i >= 0; i--) {
      const u = lerp(u0 + ru, u1 - ru, i / n);
      g.lineTo(X(u), stoveY(L, u, yb));
    }
    g.quadraticCurveTo(X(u0), stoveY(L, u0, yb), X(u0), stoveY(L, u0, yb) - r);
    g.lineTo(X(u0), stoveY(L, u0, ya) + r);
    g.quadraticCurveTo(X(u0), stoveY(L, u0, ya), X(u0 + ru), stoveY(L, u0 + ru, ya));
    g.closePath();
  }

  /* ---------------- Painting helpers (pre-render only) ---------------- */

  function makeCanvas(w, h) {
    const c = document.createElement('canvas');
    c.width = Math.max(1, Math.ceil(w));
    c.height = Math.max(1, Math.ceil(h));
    return c;
  }

  // A soft, blurred fill that works everywhere (ctx.filter does not): the shape is drawn far off to
  // the left and only its shadow, shifted back into place, lands on the canvas. The transform must
  // not turn or scale beyond the device ratio, since a shadow's offset ignores it.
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
    for (let i = 0; i < p.length; i += 4) g.rect(p[i] - grow, p[i + 1] - grow, p[i + 2] + grow * 2, p[i + 3] + grow * 2);
  }

  // A curtain's edges at height y, in the picture: sgn is -1 for the left one, 1 for the right.
  // It hangs full at the rod, is gathered in to the tie-back beside the frame, and falls loose
  // again below it, behind the table. Returns [outer, inner] x.
  function curtainEdges(L, sgn, y) {
    const edge = sgn < 0 ? L.x0 - L.fo * 3 : L.x1 + L.fo * 3;
    const pw = L.curW, bottom = L.tableY + 6;
    let o, w;
    if (y < L.tieY) {
      const t = smoothstep(L.rodY, L.tieY, y);
      o = pw * 0.22 * t * t;
      w = lerp(pw, pw * 0.32, Math.pow(t, 0.8));
    } else {
      const t = clamp((y - L.tieY) / (bottom - L.tieY), 0, 1);
      o = pw * (0.22 + 0.06 * t);
      w = lerp(pw * 0.32, pw * 0.5, Math.sqrt(t));
    }
    return [edge - sgn * o, edge - sgn * (o + w)];
  }
  // The view between the curtains, for what moves behind the glass.
  function viewPath(g, L) {
    const n = 14;
    for (let i = 0; i <= n; i++) {
      const y = lerp(L.y0 - 2, L.y1 + 2, i / n), x = curtainEdges(L, -1, y)[1];
      if (i === 0) g.moveTo(x, y); else g.lineTo(x, y);
    }
    for (let i = n; i >= 0; i--) {
      const y = lerp(L.y0 - 2, L.y1 + 2, i / n);
      g.lineTo(curtainEdges(L, 1, y)[1], y);
    }
    g.closePath();
  }

  /* ---------------- Fur and pile ---------------- */

  // Thousands of short strokes, gathered by colour so that they cost a few dozen strokes to draw.
  // Each is a gentle curve from (x0, y0) to (x1, y1), bowed sideways by bend.
  function addStrand(m, col, x0, y0, x1, y1, bend) {
    let a = m.get(col);
    if (!a) { a = []; m.set(col, a); }
    a.push(x0, y0, x1, y1, bend);
  }
  function flushStrands(g, m, width, alpha) {
    g.lineCap = 'round';
    g.lineWidth = width;
    g.globalAlpha = alpha;
    for (const [col, a] of m) {
      g.strokeStyle = col;
      g.beginPath();
      for (let i = 0; i < a.length; i += 5) {
        const x0 = a[i], y0 = a[i + 1], x1 = a[i + 2], y1 = a[i + 3], b = a[i + 4];
        g.moveTo(x0, y0);
        g.quadraticCurveTo((x0 + x1) / 2 - (y1 - y0) * b, (y0 + y1) / 2 + (x1 - x0) * b, x1, y1);
      }
      g.stroke();
    }
    m.clear();
    g.globalAlpha = 1;
  }

  function tri(hexes) { return [hexRgb(hexes[0]), hexRgb(hexes[1]), hexRgb(hexes[2])]; }

  // A colour along a three-step ramp: s = 0 deep shade, 1 the colour in plain light, 2 in full key
  // light. Channels are rounded to steps of 6, so that strands of nearly one colour share a batch.
  function ramp(t, s) {
    let a, b, f;
    if (s < 1) { a = t[0]; b = t[1]; f = s < 0 ? 0 : s; } else { a = t[1]; b = t[2]; f = s > 2 ? 1 : s - 1; }
    let out = 'rgb(';
    for (let i = 0; i < 3; i++) {
      const v = Math.min(255, Math.round((a[i] + (b[i] - a[i]) * f) / 6) * 6);
      out += v + (i < 2 ? ',' : ')');
    }
    return out;
  }

  // The light on the bed and the dog, which are lit by their normals (x right, y up, z towards us).
  // By night the key is the fire, behind them, up and a little right, so the pile's and the fur's
  // edges glow; by day it is the low sun through the window behind on the left, with much more
  // light all round.
  function furLight(day, amb) {
    const n = (x, y, z) => { const l = Math.hypot(x, y, z); return [x / l, y / l, z / l]; };
    return day
      ? { key: n(-0.6, 0.45, -0.65), kk: 0.7, amb: amb + 0.38, rim: 0.4, cool: 0 }
      : { key: n(0.22, 0.55, -0.8), kk: 1.25, amb: amb, rim: 0.85, cool: 0.4 };
  }
  // How much of the window's cool tint a surface takes: by night, what the fire does not reach.
  const COOL = [112, 136, 176];
  function furCool(Lt, nx, ny, nz) {
    return Lt.cool * (1 - clamp(nx * Lt.key[0] + ny * Lt.key[1] + nz * Lt.key[2] + 0.2, 0, 1));
  }
  function furS(Lt, nx, ny, nz) {
    const d = nx * Lt.key[0] + ny * Lt.key[1] + nz * Lt.key[2];
    const v = ny * DS + nz * DC;                  // how squarely the surface faces us
    const graze = 1 - clamp(v, 0, 1);
    return Lt.amb + Lt.kk * Math.max(0, d) + Lt.rim * graze * graze * Math.max(0, d + 0.25);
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

  /* The sheer curtains: white translucent cloth on a thin rod above the window, each panel tied
     back beside the frame so it falls in soft gathered folds and lets the view through. The cloth
     is a faint white over whatever is behind it, denser where it is gathered; its folds are
     strips of light and shade that converge on the tie-back; and the window's light comes through
     it, so over the glass it glows. By night it takes a little of the fire's warmth. */
  function paintCurtains(g, L, P, day, dpr) {
    const rnd = mulberry32(4411);
    const top = L.rodY, bottom = L.tableY + 6, gy = L.y0, gh = L.y1 - L.y0;
    const N = 24;
    const shape = (c, sgn, grow) => {
      for (let i = 0; i <= N; i++) {
        const y = lerp(top, bottom, i / N), e = curtainEdges(L, sgn, y);
        if (i === 0) c.moveTo(e[0] - sgn * grow, y); else c.lineTo(e[0] - sgn * grow, y);
      }
      for (let i = N; i >= 0; i--) {
        const y = lerp(top, bottom, i / N), e = curtainEdges(L, sgn, y);
        c.lineTo(e[1] + sgn * grow, y);
      }
      c.closePath();
    };
    for (const sgn of [-1, 1]) {
      // Its soft shadow on the wall, a little down and away from the window's light.
      g.save();
      g.translate(sgn * L.fo * 0.3, L.fo * 0.3);
      blurFill(g, dpr, L.fo * 0.8, day ? 'rgba(40,30,25,0.22)' : 'rgba(0,0,0,0.4)', (c) => shape(c, sgn, 0));
      g.restore();
      // The cloth: faint white, denser towards the tie-back where it is gathered, and lit through
      // where it hangs over the glass.
      g.save();
      g.beginPath();
      shape(g, sgn, 0);
      g.clip();
      g.fillStyle = P.curtain + (day ? 0.62 : 0.5) + ')';
      g.fillRect(0, top, L.W, bottom - top);
      let gr = g.createLinearGradient(0, top, 0, bottom);
      gr.addColorStop(0, P.curtain + '0.1)');
      gr.addColorStop((L.tieY - top) / (bottom - top), P.curtain + (day ? 0.35 : 0.3) + ')');
      gr.addColorStop(1, P.curtain + '0.05)');
      g.fillStyle = gr;
      g.fillRect(0, top, L.W, bottom - top);
      g.globalCompositeOperation = 'screen';
      g.beginPath();
      panesPath(g, L, 0);
      g.fillStyle = day ? rgba(P.sunHalo, 0.35) : rgba(P.skyLow, 0.35);
      g.fill();
      g.globalCompositeOperation = 'source-over';
      // The folds: strips between fold lines that run from the heading down through the tie,
      // each shaded on one side and lit on the other, so the cloth ripples. A fold's share of the
      // width varies a little down its length, as gathered cloth does.
      const F = 9, rows = 16, off = [];
      for (let k = 0; k <= F; k++) off.push((rnd() - 0.5) * 0.4);
      for (let k = 0; k < F; k++) {
        const f0 = k / F, f1 = (k + 1) / F;
        for (let j = 0; j < rows; j++) {
          const ya = lerp(top, bottom, j / rows), yb = lerp(top, bottom, (j + 1) / rows);
          const ea = curtainEdges(L, sgn, ya), eb = curtainEdges(L, sgn, yb);
          const wob = (y) => 0.5 * Math.sin(y / gh * 7 + k * 1.7);
          const xa0 = lerp(ea[0], ea[1], f0 + off[k] / F * wob(ya)), xa1 = lerp(ea[0], ea[1], f1 + off[k + 1] / F * wob(ya));
          const xb0 = lerp(eb[0], eb[1], f0 + off[k] / F * wob(yb)), xb1 = lerp(eb[0], eb[1], f1 + off[k + 1] / F * wob(yb));
          // Deeper shade where the cloth is gathered: the strips are narrow there.
          const depth = clamp(1 - Math.abs(xa1 - xa0) / (L.curW / F), 0.15, 0.9);
          const fg = g.createLinearGradient(xa0, 0, xa1, 0);
          const lit = sgn > 0 ? 1 : 0;
          fg.addColorStop(lit ? 0 : 1, P.curtainFold + (day ? 0.14 : 0.22) * depth + ')');
          fg.addColorStop(0.5, P.curtainFold + '0)');
          fg.addColorStop(lit ? 1 : 0, P.curtainLit + (day ? 0.3 : 0.14) * depth + ')');
          g.fillStyle = fg;
          g.beginPath();
          g.moveTo(xa0 - 0.5, ya - 0.5);
          g.lineTo(xa1 + 0.5, ya - 0.5);
          g.lineTo(xb1 + 0.5, yb + 0.5);
          g.lineTo(xb0 - 0.5, yb + 0.5);
          g.closePath();
          g.fill();
        }
      }
      // The fire's warmth on the side that faces it, by night.
      if (!day) {
        gr = g.createLinearGradient(L.x0, 0, L.W, 0);
        gr.addColorStop(0, 'rgba(255,170,100,0)');
        gr.addColorStop(1, 'rgba(255,170,100,0.18)');
        g.globalCompositeOperation = 'screen';
        g.fillStyle = gr;
        g.fillRect(0, top, L.W, bottom - top);
      }
      g.restore();
      // The tie-back: a band of the same cloth round the gathered panel, with its own shade.
      const e = curtainEdges(L, sgn, L.tieY), tw = Math.abs(e[1] - e[0]);
      const tx = Math.min(e[0], e[1]) - tw * 0.1, th = Math.max(2, L.fo * 0.45);
      blurFill(g, dpr, th * 0.4, day ? 'rgba(40,30,25,0.3)' : 'rgba(0,0,0,0.45)', (c) => c.rect(tx, L.tieY + th * 0.5, tw * 1.2, th));
      gr = g.createLinearGradient(0, L.tieY - th * 0.5, 0, L.tieY + th * 0.5);
      gr.addColorStop(0, P.whiteHi);
      gr.addColorStop(1, P.whiteLow);
      g.fillStyle = gr;
      g.beginPath();
      if (g.roundRect) g.roundRect(tx, L.tieY - th * 0.5, tw * 1.2, th, th * 0.5); else g.rect(tx, L.tieY - th * 0.5, tw * 1.2, th);
      g.fill();
    }
    // The rod: thin, dark metal with round finials, a glint along its top.
    const rx0 = L.x0 - L.fo * 4, rx1 = L.x1 + L.fo * 4, rh = Math.max(1.2, L.fo * 0.14);
    g.fillStyle = day ? '#3a3634' : '#1a1715';
    g.fillRect(rx0, top - rh * 0.5, rx1 - rx0, rh);
    g.beginPath();
    g.arc(rx0, top, rh * 1.6, 0, TAU);
    g.arc(rx1, top, rh * 1.6, 0, TAU);
    g.fill();
    g.globalAlpha = day ? 0.6 : 0.35;
    g.fillStyle = '#ffffff';
    g.fillRect(rx0, top - rh * 0.5, rx1 - rx0, Math.max(0.6, rh * 0.3));
    g.globalAlpha = 1;
  }

  /* The room: wall, window, photograph, floor and rug, stove, table, chessboard and napkin, all in
     one layer. */
  function paintRoom(g, L, P, day, dpr, grain) {
    const W = L.W, H = L.H, R = L.R, S = L.S, ty = L.tableY, fy = L.floorY;
    const rnd = mulberry32(1907);
    g.setTransform(dpr, 0, 0, dpr, 0, 0);
    g.globalCompositeOperation = 'source-over';
    g.globalAlpha = 1;

    // Wall: smooth painted plaster, warm grey-taupe as in the owner's room, down to the floor (the
    // table hides the lower part on the left). Plaster is even, so only a faint cloudiness.
    let gr = g.createLinearGradient(0, 0, 0, fy);
    gr.addColorStop(0, P.wallTop);
    gr.addColorStop(0.5, P.wallMid);
    gr.addColorStop(1, P.wallLow);
    g.fillStyle = gr;
    g.fillRect(0, 0, W, fy + 2);
    daubs(g, rnd, -W * 0.05, -H * 0.02, W * 1.1, fy, 90, W * 0.05, W * 0.18,
      [P.wallMid, P.wallLow, P.wallTop, P.daubWarm], day ? 0.07 : 0.05, 1.4);

    const gx = L.x0, gy = L.y0, gw = L.x1 - L.x0, gh = L.y1 - L.y0, fo = L.fo;
    if (day) {
      // Light spilling out of the window onto the wall around it.
      g.globalCompositeOperation = 'screen';
      const rg = g.createRadialGradient(gx + gw * 0.6, gy + gh * 0.75, 0, gx + gw * 0.6, gy + gh * 0.75, gw * 1.15);
      rg.addColorStop(0, rgba(P.sunHalo, 0.6));
      rg.addColorStop(0.5, rgba(P.sunHalo, 0.22));
      rg.addColorStop(1, rgba(P.sunHalo, 0));
      g.fillStyle = rg;
      g.fillRect(0, 0, W, fy);
      g.globalCompositeOperation = 'source-over';
    }

    // The crown moulding along the ceiling, white, lit on its face and shaded under its lip.
    const crH = H * 0.022;
    gr = g.createLinearGradient(0, 0, 0, crH);
    gr.addColorStop(0, P.whiteLow);
    gr.addColorStop(0.3, P.whiteHi);
    gr.addColorStop(0.75, P.white);
    gr.addColorStop(1, P.whiteLow);
    g.fillStyle = gr;
    g.fillRect(0, 0, W, crH);
    gr = g.createLinearGradient(0, crH, 0, crH + H * 0.02);
    gr.addColorStop(0, day ? 'rgba(40,30,25,0.3)' : 'rgba(0,0,0,0.5)');
    gr.addColorStop(1, 'rgba(0,0,0,0)');
    g.fillStyle = gr;
    g.fillRect(0, crH, W, H * 0.02);

    // The window's white casing: an outer frame, inside it the reveal, in shade, that the glass
    // sits back in, and the cross of bars between the four panes. The bars are as white as the
    // frame and catch the light along the same edges, the top and the left; their other two
    // sides fall into the reveal's shade, which gives them their thickness.
    g.fillStyle = P.frame;
    g.fillRect(gx - fo, gy - fo, gw + fo * 2, gh + fo * 2);
    g.fillStyle = P.whiteLow;
    g.fillRect(gx - fo * 0.4, gy - fo * 0.4, gw + fo * 0.8, gh + fo * 0.8);
    g.fillStyle = P.frame;
    g.fillRect(L.xm - L.fm, gy, L.fm * 2, gh);
    g.fillRect(gx, L.ym - L.fm, gw, L.fm * 2);
    g.fillStyle = P.whiteLow;
    g.fillRect(L.xm + L.fm * 0.6, gy, L.fm * 0.4, gh);
    g.fillRect(gx, L.ym + L.fm * 0.6, gw, L.fm * 0.4);
    g.globalAlpha = day ? 0.6 : 0.3;
    g.fillStyle = P.frameHi;
    g.fillRect(gx - fo, gy - fo, gw + fo * 2, Math.max(1, fo * 0.12));
    g.fillRect(gx - fo, gy - fo, Math.max(1, fo * 0.12), gh + fo * 2);
    g.fillRect(L.xm - L.fm, gy, Math.max(1, fo * 0.1), gh);
    g.fillRect(gx, L.ym - L.fm, gw, Math.max(1, fo * 0.1));
    g.globalAlpha = 1;
    // The sill: deep and white, its front edge catching the light, a shade beneath it.
    const sillH = H * 0.028;
    gr = g.createLinearGradient(0, gy + gh + fo, 0, gy + gh + fo + sillH);
    gr.addColorStop(0, P.sillHi);
    gr.addColorStop(0.35, P.sill);
    gr.addColorStop(0.7, P.sill);
    gr.addColorStop(1, P.whiteLow);
    g.fillStyle = gr;
    g.fillRect(gx - fo * 2, gy + gh + fo, gw + fo * 4, sillH);
    g.globalAlpha = day ? 0.9 : 0.5;
    g.fillStyle = P.sillHi;
    g.fillRect(gx - fo * 2, gy + gh + fo, gw + fo * 4, Math.max(1, sillH * 0.14));
    g.globalAlpha = 1;
    gr = g.createLinearGradient(0, gy + gh + fo + sillH, 0, gy + gh + fo + sillH + H * 0.03);
    gr.addColorStop(0, day ? 'rgba(40,30,25,0.45)' : 'rgba(0,0,0,0.6)');
    gr.addColorStop(1, 'rgba(0,0,0,0)');
    g.fillStyle = gr;
    g.fillRect(gx - fo * 2, gy + gh + fo + sillH, gw + fo * 4, H * 0.03);

    // The glass itself, painted small and scaled up so the view outside is out of focus. It goes
    // in now, before the room's light and dark, which must not touch it, and under the curtains.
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
      // The reveal's shadow on the glass along its top and left.
      g.globalAlpha = 0.5;
      g.strokeStyle = '#000';
      g.lineWidth = Math.max(1, fo * 0.15);
      g.beginPath();
      panesPath(g, L, 0);
      g.stroke();
      g.restore();
    }
    paintCurtains(g, L, P, day, dpr);
    paintPhoto(g, L, P, day, dpr);

    paintFloor(g, L, P, day, rnd, dpr);
    paintStove(g, L, P, day, dpr);
    paintTable(g, L, P, day, rnd, dpr);

    if (day) paintSunPatch(g, L, P, (c) => tablePath(c, L));

    g.save();
    tablePath(g, L);
    g.clip();
    paintNapkin(g, L, P, day, dpr);
    g.restore();
    // The board goes in before the cup's shadows, which fall across its near edge.
    paintBoard(g, L, P, day, dpr);

    // Shadows. By day they are cast towards us by the sun from behind; by night the bed's falls
    // towards us from the fire behind it (the cup's, cast left by the fire, is drawn live).
    const u = L.bu;
    if (day) {
      blurFill(g, dpr, R * 0.14, 'rgba(70,40,20,0.36)', (c) => {
        c.ellipse(L.cx + R * 0.2, L.baseY + R * 0.34, R * 0.95, R * 0.42, 0.18, 0, TAU);
      });
      blurFill(g, dpr, u * 0.16, 'rgba(50,30,18,0.4)', (c) => {
        c.ellipse(L.bx + u * 0.14, L.by + u * 0.16, u * 1.05, u * 0.5, 0.08, 0, TAU);
      });
    } else {
      blurFill(g, dpr, u * 0.18, 'rgba(0,0,0,0.6)', (c) => {
        c.ellipse(L.bx - u * 0.04, L.by + u * 0.2, u * 1.08, u * 0.52, 0, 0, TAU);
      });
    }
    // Shadows have a penumbra: under the wide soft one, a dark tight core where the bed sits.
    blurFill(g, dpr, u * 0.035, day ? 'rgba(40,25,15,0.45)' : 'rgba(0,0,0,0.6)', (c) => {
      c.ellipse(L.bx, L.by + u * 0.03, u * 0.98, u * 0.44, 0, 0, TAU);
    });

    // The fire's steady light over the room (it flickers on top of this, live), kept off the
    // stove itself, which the fire inside does not light. By night it is the main light: warm, from
    // the right and low; by day it is a faint warmth beside the sun.
    g.save();
    g.beginPath();
    g.rect(0, 0, W, H);
    stoveOutline(g, L);
    panesPath(g, L, 0);
    g.clip('evenodd');
    g.globalCompositeOperation = 'screen';
    gr = g.createRadialGradient(L.gcx, L.gcy, 0, L.gcx, L.gcy, Math.max(W, H) * 0.95);
    gr.addColorStop(0, rgba(P.ember, day ? 0.14 : 0.5));
    gr.addColorStop(0.3, rgba(P.ember, day ? 0.05 : 0.2));
    gr.addColorStop(1, rgba(P.ember, 0));
    g.fillStyle = gr;
    g.fillRect(0, 0, W, H);
    // The pool of light on the floor in front of the glass.
    g.translate(L.gcx, lerp(L.stBase, H, 0.42));
    g.scale(1, 0.42);
    gr = g.createRadialGradient(0, 0, 0, 0, 0, S * 0.62);
    gr.addColorStop(0, rgba(P.ember2, day ? 0.1 : 0.42));
    gr.addColorStop(0.5, rgba(P.ember, day ? 0.04 : 0.16));
    gr.addColorStop(1, rgba(P.ember, 0));
    g.fillStyle = gr;
    g.fillRect(-S, -S, S * 2, S * 2);
    g.restore();

    // Light falloff: Rembrandt in the night (one pool of light, deep dark around it); in the day a
    // gentle darkening towards the front and the corners, since the light comes from behind.
    const D = Math.max(W, H);
    if (!day) {
      const lx = lerp(L.cx, L.gcx, 0.62), ly = lerp(L.rimY, L.gcy, 0.3);
      const rg = g.createRadialGradient(lx, ly, R * 0.5, lx, ly, D);
      rg.addColorStop(0, rgba(P.darkness, 0));
      rg.addColorStop(0.25, rgba(P.darkness, 0.28));
      rg.addColorStop(0.55, rgba(P.darkness, 0.6));
      rg.addColorStop(1, rgba(P.darkness, 0.9));
      g.fillStyle = rg;
      // The dark falls off around the stove rather than on it (the stone keeps most of its grey)
      // and never on the glass, which is the brightest thing in the room after the fire.
      g.save();
      g.beginPath();
      g.rect(0, 0, W, H);
      stoveOutline(g, L);
      panesPath(g, L, 0);
      g.clip('evenodd');
      g.fillRect(0, 0, W, H);
      g.restore();
      g.save();
      g.beginPath();
      stoveOutline(g, L);
      g.clip();
      g.globalAlpha = 0.4;
      g.fillRect(0, 0, W, H);
      g.restore();
      // The window's cold light: a breath of it on the sill, and a faint blue fill over the whole
      // room that fades with distance from the window, so everything the fire does not reach, the
      // far table, the floor by the wall, the stove's left, shares one cool shade.
      g.globalCompositeOperation = 'screen';
      let cg = g.createRadialGradient(L.xm, L.y1 + L.fo, 0, L.xm, L.y1 + L.fo, gw * 0.7);
      cg.addColorStop(0, rgba(P.aurora2, 0.07));
      cg.addColorStop(1, rgba(P.aurora2, 0));
      g.fillStyle = cg;
      g.fillRect(0, 0, W, H);
      cg = g.createRadialGradient(L.xm, (L.y0 + L.y1) / 2, gw * 0.3, L.xm, (L.y0 + L.y1) / 2, W * 1.1);
      cg.addColorStop(0, 'rgba(100,130,185,0.12)');
      cg.addColorStop(0.5, 'rgba(100,130,185,0.05)');
      cg.addColorStop(1, 'rgba(100,130,185,0)');
      g.fillStyle = cg;
      g.fillRect(0, 0, W, H);
      g.globalCompositeOperation = 'source-over';
    } else {
      g.save();
      g.beginPath();
      g.rect(0, 0, W, H);
      panesPath(g, L, 0);
      g.clip('evenodd');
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
      g.restore();
    }

    // Halation: the window's brightness bleeding over its own frame and the curtains.
    g.save();
    g.beginPath();
    g.rect(0, 0, W, H);
    panesPath(g, L, 0);
    g.clip('evenodd');
    blurFill(g, dpr, W * (day ? 0.05 : 0.03), day ? rgba(P.sunHalo, 0.75) : rgba(P.skyLow, 0.5), (c) => {
      c.rect(gx, gy, gw, gh);
    });
    g.restore();

    // The fire behind the stove's glass, after the falloff, which must not dim it.
    paintFirebox(g, L, day);

    paintCamera(g, L, P, day, dpr);

    // Paper-like grain over everything.
    if (grain) {
      g.save();
      g.setTransform(1, 0, 0, 1, 0, 0);
      const pat = g.createPattern(grain, 'repeat');
      if (pat) {
        g.globalCompositeOperation = 'overlay';
        g.globalAlpha = day ? 0.07 : 0.055;
        g.fillStyle = pat;
        g.fillRect(0, 0, g.canvas.width, g.canvas.height);
      }
      g.restore();
    }
  }

  /* The camera: a slight depth of field, focused on the dog, the cup and the stove's door. The
     painted room is blurred (by shrinking it and growing it back) and laid over itself through a
     mask that is solid on the back wall and window, the stove's stone top, and faintly on the table
     edge nearest us. Then a gentle vignette. */
  function paintCamera(g, L, P, day, dpr) {
    const W = L.W, H = L.H, cw = g.canvas.width, ch = g.canvas.height;
    const a = makeCanvas(cw / 3, ch / 3), b = makeCanvas(cw / 6, ch / 6), blur = makeCanvas(cw, ch), mask = makeCanvas(cw, ch);
    const ag = a.getContext('2d'), bg = b.getContext('2d'), blg = blur.getContext('2d'), mg = mask.getContext('2d');
    if (!ag || !bg || !blg || !mg) return;
    for (const c of [ag, bg, blg]) { c.imageSmoothingEnabled = true; c.imageSmoothingQuality = 'high'; }
    ag.drawImage(g.canvas, 0, 0, a.width, a.height);
    bg.drawImage(a, 0, 0, b.width, b.height);
    ag.clearRect(0, 0, a.width, a.height);
    ag.drawImage(b, 0, 0, a.width, a.height);
    blg.drawImage(a, 0, 0, cw, ch);
    mg.setTransform(dpr, 0, 0, dpr, 0, 0);
    // The wall and window, fading out at the table's back edge and at the floor.
    let gr = mg.createLinearGradient(0, 0, 0, L.floorY);
    gr.addColorStop(0, 'rgba(255,255,255,0.85)');
    gr.addColorStop(L.tableY / L.floorY * 0.9, 'rgba(255,255,255,0.7)');
    gr.addColorStop(1, 'rgba(255,255,255,0)');
    mg.fillStyle = gr;
    mg.fillRect(0, 0, W, L.tableY);
    mg.fillRect(L.tbx, L.tableY, W - L.tbx, L.floorY - L.tableY);
    // The photograph hangs on the wall and is as far off, but at its size the wall's blur would
    // take its frame away with the figures, so it is left half as soft.
    mg.globalCompositeOperation = 'destination-out';
    mg.fillStyle = 'rgba(0,0,0,0.55)';
    mg.fillRect(L.phX - L.phW * 0.55, L.phY - L.phH * 0.55, L.phW * 1.1, L.phH * 1.1);
    mg.globalCompositeOperation = 'source-over';
    // The stove stays sharp below its top, which softens a little.
    mg.globalCompositeOperation = 'destination-out';
    const top = L.stTop + L.ryTop * 2 + L.slabT;
    mg.beginPath();
    mg.moveTo(L.stX - L.stR * 1.04, top);
    mg.lineTo(L.stX - L.stR * 1.04, L.stBase);
    mg.ellipse(L.stX, L.stBase, L.stR * 1.04, L.ryBase * 1.1, 0, Math.PI, 0, true);
    mg.lineTo(L.stX + L.stR * 1.04, top);
    mg.closePath();
    mg.fill();
    gr = mg.createLinearGradient(0, L.stTop - L.ryTop, 0, top);
    gr.addColorStop(0, 'rgba(0,0,0,0.6)');
    gr.addColorStop(1, 'rgba(0,0,0,1)');
    mg.fillStyle = gr;
    mg.fillRect(L.stX - L.stR * 1.06, L.stTop - L.ryTop, L.stR * 2.12, top - L.stTop + L.ryTop);
    mg.globalCompositeOperation = 'source-over';
    // A touch on the table's edge nearest us.
    gr = mg.createLinearGradient(0, H * 0.93, 0, H);
    gr.addColorStop(0, 'rgba(255,255,255,0)');
    gr.addColorStop(1, 'rgba(255,255,255,0.55)');
    mg.fillStyle = gr;
    mg.fillRect(0, H * 0.93, L.tfx, H * 0.07);
    blg.globalCompositeOperation = 'destination-in';
    blg.drawImage(mask, 0, 0);
    g.save();
    g.setTransform(1, 0, 0, 1, 0, 0);
    g.drawImage(blur, 0, 0);
    g.restore();
    // The vignette.
    const D = Math.max(W, H);
    gr = g.createRadialGradient(W * 0.5, H * 0.52, D * 0.45, W * 0.5, H * 0.52, D * 0.85);
    gr.addColorStop(0, 'rgba(0,0,0,0)');
    gr.addColorStop(1, day ? 'rgba(30,18,10,0.22)' : 'rgba(0,0,0,0.3)');
    g.fillStyle = gr;
    g.fillRect(0, 0, W, H);
  }

  /* Wide dark floorboards running away from us, and on them, in front of the stove, a rag rug
     woven in muted stripes, with a fringe at its far end. */
  function paintFloor(g, L, P, day, rnd, dpr) {
    const W = L.W, H = L.H, fy = L.floorY, vx = L.vpX, vy = L.vpY;
    // Where the line through the vanishing point and (xa, ya) is at height y.
    const run = (xa, ya, y) => vx + (xa - vx) * (y - vy) / (ya - vy);
    let gr = g.createLinearGradient(0, fy, 0, H);
    gr.addColorStop(0, mixHex(P.board, P.boardSeam, 0.45));
    gr.addColorStop(1, P.board);
    g.fillStyle = gr;
    g.fillRect(0, fy, W, H - fy);
    const edges = [];
    for (let x = L.tbx - W * 0.2; x < W * 1.12; x += W * (0.095 + rnd() * 0.025)) edges.push(x);
    g.lineCap = 'butt';
    for (let i = 0; i + 1 < edges.length; i++) {
      const a = edges[i], b = edges[i + 1];
      g.globalAlpha = 0.25 + rnd() * 0.35;
      g.fillStyle = rnd() < 0.5 ? P.boardAlt : mixHex(P.board, P.boardHi, 0.12);
      g.beginPath();
      g.moveTo(a, fy);
      g.lineTo(b, fy);
      g.lineTo(run(b, fy, H), H);
      g.lineTo(run(a, fy, H), H);
      g.closePath();
      g.fill();
      // Grain streaks along the board.
      for (let j = 0; j < 6; j++) {
        const x = lerp(a, b, 0.08 + rnd() * 0.84);
        g.globalAlpha = 0.05 + rnd() * 0.12;
        g.strokeStyle = rnd() < 0.6 ? P.boardSeam : P.boardHi;
        g.lineWidth = 0.5 + rnd() * 1.1;
        g.beginPath();
        g.moveTo(x, fy);
        g.lineTo(run(x, fy, H), H);
        g.stroke();
      }
      // Now and then a board ends and the next begins.
      if (rnd() < 0.6) {
        const y = lerp(fy, H, 0.15 + rnd() * 0.75);
        g.globalAlpha = 0.55;
        g.strokeStyle = P.boardSeam;
        g.lineWidth = 1;
        g.beginPath();
        g.moveTo(run(a, fy, y), y);
        g.lineTo(run(b, fy, y), y);
        g.stroke();
      }
      // The joint, and the light catching the board's edge beside it.
      g.globalAlpha = 0.8;
      g.strokeStyle = P.boardSeam;
      g.lineWidth = 1.3;
      g.beginPath();
      g.moveTo(a, fy);
      g.lineTo(run(a, fy, H), H);
      g.stroke();
      g.globalAlpha = day ? 0.25 : 0.15;
      g.strokeStyle = P.boardHi;
      g.lineWidth = 0.7;
      g.beginPath();
      g.moveTo(a + 1.2, fy);
      g.lineTo(run(a + 1.2, fy, H), H);
      g.stroke();
    }
    g.globalAlpha = 1;

    // The skirting board where the wall meets the floor.
    const kh = H * 0.016;
    g.fillStyle = P.skirt;
    g.fillRect(L.tbx, fy - kh, W - L.tbx, kh);
    g.globalAlpha = day ? 0.6 : 0.4;
    g.fillStyle = P.skirtHi;
    g.fillRect(L.tbx, fy - kh, W - L.tbx, Math.max(1, kh * 0.14));
    g.globalAlpha = 1;
    gr = g.createLinearGradient(0, fy, 0, fy + H * 0.02);
    gr.addColorStop(0, day ? 'rgba(30,18,10,0.35)' : 'rgba(0,0,0,0.55)');
    gr.addColorStop(1, 'rgba(0,0,0,0)');
    g.fillStyle = gr;
    g.fillRect(L.tbx, fy, W - L.tbx, H * 0.02);

    // The rug. Its far end lies a little in front of the stove; its near end is out of the picture.
    const yb = fy + (H - fy) * 0.24;
    const xl = L.tbx - L.S * 0.02, xr = W * 0.975;
    const Z = (H - vy) / (yb - vy);
    const yAt = (d) => vy + (yb - vy) * Z / (Z - (Z - 1) * d);   // even steps on the rug, in perspective
    const ex = (xa, y) => run(xa, yb, y);
    blurFill(g, dpr, L.S * 0.012, day ? 'rgba(40,25,15,0.4)' : 'rgba(0,0,0,0.6)', (c) => {
      c.moveTo(ex(xl, yb), yb + 1);
      c.lineTo(ex(xr, yb) + 2, yb + 1);
      c.lineTo(ex(xr, H) + 3, H + 2);
      c.lineTo(ex(xl, H), H + 2);
      c.closePath();
    });
    const cols = RUG.map((c) => mixHex(c, '#0d0907', P.rugMix));
    let d = 0, last = -1;
    while (d < 1) {
      const thin = rnd() < 0.22;
      const w = thin ? 0.012 + rnd() * 0.01 : 0.03 + rnd() * 0.08;
      let ci = (rnd() * cols.length) | 0;
      if (ci === last) ci = (ci + 1 + ((rnd() * (cols.length - 1)) | 0)) % cols.length;
      last = ci;
      const col = cols[ci];
      const ya = yAt(d), yz = Math.min(H + 2, yAt(Math.min(1.02, d + w)));
      g.fillStyle = col;
      g.beginPath();
      g.moveTo(ex(xl, ya), ya);
      g.lineTo(ex(xr, ya), ya);
      g.lineTo(ex(xr, yz), yz);
      g.lineTo(ex(xl, yz), yz);
      g.closePath();
      g.fill();
      // The weft: torn strips of cloth beaten in, each a short ridge, lighter or darker.
      const bh = yz - ya, n = Math.round((ex(xr, yz) - ex(xl, ya)) * bh / 18);
      const lw = clamp(bh * 0.3, 0.7, 2.4);
      for (let pass = 0; pass < 2; pass++) {
        g.strokeStyle = mixHex(col, pass === 0 ? '#000000' : '#ffffff', pass === 0 ? 0.22 : 0.16);
        g.globalAlpha = 0.5;
        g.lineWidth = lw;
        g.lineCap = 'round';
        g.beginPath();
        for (let i = 0; i < n / 2; i++) {
          const y = ya + lw * 0.5 + rnd() * Math.max(0, bh - lw);
          const xa = ex(xl, y), xb = ex(xr, y);
          const x = lerp(xa, xb, rnd());
          const len = (4 + rnd() * 12) * (0.6 + 0.8 * (y - yb) / (H - yb));
          g.moveTo(x, y);
          g.lineTo(Math.min(xb - 1, x + len), y + (rnd() - 0.5) * lw * 0.4);
        }
        g.stroke();
      }
      g.globalAlpha = 1;
      d += w;
    }
    // The weave: a rag rug is torn strips of cloth beaten in over a warp, so it is ridged across
    // its width, every ridge lit on its far side and shaded on its near one (the light is behind
    // the rug either way), and the warp threads show as fine lighter lines running away from us
    // where they cross the strips. Each ridge wanders a little, as beaten cloth does.
    g.save();
    g.beginPath();
    g.moveTo(ex(xl, yb), yb);
    g.lineTo(ex(xr, yb), yb);
    g.lineTo(ex(xr, H), H);
    g.lineTo(ex(xl, H), H);
    g.closePath();
    g.clip();
    g.lineCap = 'butt';
    const rows = 150;
    for (let pass = 0; pass < 2; pass++) {
      const rr = mulberry32(2211);
      g.strokeStyle = pass === 0 ? (day ? 'rgba(255,240,220,1)' : 'rgba(230,220,210,1)') : 'rgba(0,0,0,1)';
      g.beginPath();
      for (let i = 0; i < rows; i++) {
        const d0 = Math.pow(i / rows, 1.15), d1 = Math.pow((i + 1) / rows, 1.15);
        const ya = yAt(d0), bh = yAt(d1) - ya;
        const y = ya + bh * (pass === 0 ? 0.22 : 0.72);
        const xa = ex(xl, y), xb = ex(xr, y), segs = 14;
        for (let k = 0; k <= segs; k++) {
          const x = lerp(xa, xb, k / segs), wy = y + (rr() - 0.5) * bh * 0.35;
          if (k === 0) g.moveTo(x, wy); else g.lineTo(x, wy);
        }
      }
      g.lineWidth = 1;
      g.globalAlpha = pass === 0 ? (day ? 0.16 : 0.1) : (day ? 0.16 : 0.24);
      g.stroke();
    }
    // The ridges nearest us, where a ridge is several pixels tall, get their own wider stroke.
    for (let pass = 0; pass < 2; pass++) {
      const rr = mulberry32(2213);
      g.strokeStyle = pass === 0 ? (day ? 'rgba(255,240,220,1)' : 'rgba(230,220,210,1)') : 'rgba(0,0,0,1)';
      g.beginPath();
      for (let i = Math.round(rows * 0.55); i < rows; i++) {
        const d0 = Math.pow(i / rows, 1.15), d1 = Math.pow((i + 1) / rows, 1.15);
        const ya = yAt(d0), bh = yAt(d1) - ya;
        if (bh < 2.2) continue;
        const y = ya + bh * (pass === 0 ? 0.3 : 0.8);
        const xa = ex(xl, y), xb = ex(xr, y), segs = 14;
        for (let k = 0; k <= segs; k++) {
          const x = lerp(xa, xb, k / segs), wy = y + (rr() - 0.5) * bh * 0.3;
          if (k === 0) g.moveTo(x, wy); else g.lineTo(x, wy);
        }
      }
      g.lineWidth = 1.6;
      g.globalAlpha = pass === 0 ? (day ? 0.08 : 0.05) : (day ? 0.1 : 0.14);
      g.stroke();
    }
    // The warp.
    g.strokeStyle = day ? 'rgba(255,245,230,1)' : 'rgba(220,210,200,1)';
    g.lineWidth = 0.6;
    g.globalAlpha = day ? 0.1 : 0.07;
    g.beginPath();
    for (let x = ex(xl, H) + 2; x < ex(xr, H); x += 4.5 + rnd() * 1.5) {
      g.moveTo(x, H + 2);
      g.lineTo(run(x, H, yb), yb);
    }
    g.stroke();
    g.globalAlpha = 1;
    g.restore();
    // A darker binding along the rug's side, and its fringe of warp threads at the far end.
    g.strokeStyle = mixHex(cols[6], '#000000', 0.3);
    g.globalAlpha = 0.6;
    g.lineWidth = 1.6;
    g.beginPath();
    g.moveTo(ex(xr, yb), yb);
    g.lineTo(ex(xr, H), H);
    g.stroke();
    g.strokeStyle = mixHex(P.fringe, '#0d0907', P.rugMix * 0.9);
    g.globalAlpha = 0.6;
    g.lineWidth = 0.8;
    g.beginPath();
    const fx0 = ex(xl, yb), fx1 = ex(xr, yb);
    for (let x = fx0; x < fx1; x += 2 + rnd() * 1.2) {
      g.moveTo(x, yb + 0.5);
      g.lineTo(x + (rnd() - 0.5) * 2.5, yb - H * (0.005 + rnd() * 0.006));
    }
    g.stroke();
    g.globalAlpha = 1;
  }

  /* The stove, after the photograph: a soapstone cylinder with a stone top, a grey cast-iron door
     with one large glass, a narrow glass in its left flank, the log store under the door, and a
     closed stone top with no pipe showing (the flue leaves at the back). The fire behind the glass is
     painted later. */
  function paintStove(g, L, P, day, dpr) {
    const rnd = mulberry32(1771);
    const r = L.stR, top = L.stTop, base = L.stBase, hs = base - top, cx = L.stX;
    const X = (u) => cx + r * u;
    const Y = (u, y) => stoveY(L, u, y);
    const ryT = L.ryTop, slabRx = r * 1.035;

    // Shadows on the floor: by day cast towards us and to the right, by night only its contact.
    if (day) {
      blurFill(g, dpr, r * 0.4, 'rgba(50,30,18,0.32)', (c) => {
        c.ellipse(X(0.45), base + L.ryBase * 1.6, r * 1.3, L.ryBase * 1.7, 0.18, 0, TAU);
      });
    }
    blurFill(g, dpr, r * 0.12, day ? 'rgba(40,25,15,0.45)' : 'rgba(0,0,0,0.75)', (c) => {
      c.ellipse(cx, base + L.ryBase * 0.25, r * 1.08, L.ryBase * 1.25, 0, 0, TAU);
    });
    blurFill(g, dpr, r * 0.03, day ? 'rgba(30,20,12,0.5)' : 'rgba(0,0,0,0.7)', (c) => {
      c.ellipse(cx, base + L.ryBase * 0.08, r * 1.01, L.ryBase * 1.04, 0, 0, TAU);
    });

    // The body.
    const bodyPath = (c) => {
      c.beginPath();
      c.moveTo(X(-1), top + ryT);
      c.lineTo(X(-1), base);
      c.ellipse(cx, base, r, L.ryBase, 0, Math.PI, 0, true);
      c.lineTo(X(1), top + ryT);
      c.closePath();
    };
    bodyPath(g);
    let gr = g.createLinearGradient(X(-1), 0, X(1), 0);
    if (day) {
      gr.addColorStop(0, P.stoneHi);
      gr.addColorStop(0.2, mixHex(P.stone, P.stoneHi, 0.45));
      gr.addColorStop(0.55, P.stone);
      gr.addColorStop(0.88, P.stoneDark);
      gr.addColorStop(1, mixHex(P.stoneDark, P.stone, 0.4));
    } else {
      gr.addColorStop(0, P.stoneCold);
      gr.addColorStop(0.1, mixHex(P.stone, P.stoneCold, 0.35));
      gr.addColorStop(0.45, P.stone);
      gr.addColorStop(0.8, mixHex(P.stone, P.stoneWarm, 0.45));
      gr.addColorStop(1, P.stoneDark);
    }
    g.fillStyle = gr;
    g.fill();
    g.save();
    bodyPath(g);
    g.clip();
    stoneTexture(g, rnd, X(-1), top, 2 * r, hs + L.ryBase, P, (x) => (x - cx) / r);
    // Rounding: the stone darkens where the cylinder turns away.
    gr = g.createLinearGradient(X(-1), 0, X(1), 0);
    gr.addColorStop(0, 'rgba(0,0,0,0)');
    gr.addColorStop(0.25, 'rgba(0,0,0,0)');
    gr.addColorStop(0.75, 'rgba(0,0,0,0)');
    gr.addColorStop(1, day ? 'rgba(20,12,8,0.3)' : 'rgba(0,0,0,0.3)');
    g.fillStyle = gr;
    g.fillRect(X(-1), top, 2 * r, hs + L.ryBase * 2);
    // Satin: soapstone is oiled smooth, so it carries soft vertical sheens where the cylinder faces
    // the window and, by night, the fire's light in the room.
    for (const sh of [[-0.6, day ? '#ffffff' : P.stoneCold, day ? 0.22 : 0.18], [0.55, day ? P.stoneWarm : P.stoneWarm, day ? 0.08 : 0.2]]) {
      gr = g.createLinearGradient(X(sh[0] - 0.22), 0, X(sh[0] + 0.22), 0);
      gr.addColorStop(0, rgba(sh[1], 0));
      gr.addColorStop(0.5, rgba(sh[1], sh[2]));
      gr.addColorStop(1, rgba(sh[1], 0));
      g.fillStyle = gr;
      g.fillRect(X(sh[0] - 0.22), top, r * 0.44, hs + L.ryBase * 2);
    }
    gr = g.createLinearGradient(0, base - hs * 0.15, 0, base + L.ryBase);
    gr.addColorStop(0, 'rgba(0,0,0,0)');
    gr.addColorStop(1, day ? 'rgba(20,12,8,0.3)' : 'rgba(0,0,0,0.45)');
    g.fillStyle = gr;
    g.fillRect(X(-1), base - hs * 0.15, 2 * r, hs * 0.15 + L.ryBase * 2);
    // The joints between the stone blocks.
    const joint = (u0, u1, y) => {
      g.beginPath();
      for (let i = 0; i <= 12; i++) {
        const u = lerp(u0, u1, i / 12);
        if (i === 0) g.moveTo(X(u), Y(u, y)); else g.lineTo(X(u), Y(u, y));
      }
    };
    g.lineWidth = 1;
    g.globalAlpha = 0.7;
    g.strokeStyle = P.fleck;
    // Stacked blocks with narrow joints, as on the photographed stove.
    const levels = [0.3, 0.56, 0.82];
    for (const lv of levels) { joint(-1, L.du0, top + hs * lv); g.stroke(); joint(L.du1, 1, top + hs * (lv + 0.03)); g.stroke(); }
    g.globalAlpha = day ? 0.4 : 0.25;
    g.strokeStyle = P.stoneHi;
    g.translate(0, 1);
    for (const lv of levels) { joint(-1, L.du0, top + hs * lv); g.stroke(); joint(L.du1, 1, top + hs * (lv + 0.03)); g.stroke(); }
    g.restore();
    g.globalAlpha = 1;
    // The window's light along the stove's left edge.
    g.globalAlpha = day ? 0.55 : 0.35;
    g.strokeStyle = day ? P.stoneHi : P.stoneCold;
    g.lineWidth = Math.max(1, r * 0.025);
    g.beginPath();
    g.moveTo(X(-1) + 0.6, top + ryT + L.slabT);
    g.lineTo(X(-1) + 0.6, base);
    g.stroke();
    g.globalAlpha = 1;

    // The iron door panel, curving with the stove.
    cylPanel(g, L, L.du0, L.du1, L.doorTop, L.doorBot, r * 0.1);
    g.lineWidth = 2.2;
    g.strokeStyle = 'rgba(0,0,0,0.55)';
    g.stroke();
    gr = g.createLinearGradient(X(L.du0), 0, X(L.du1), 0);
    if (day) {
      gr.addColorStop(0, P.ironHi);
      gr.addColorStop(0.3, P.iron);
      gr.addColorStop(0.75, mixHex(P.iron, P.ironDark, 0.5));
      gr.addColorStop(1, P.ironDark);
    } else {
      gr.addColorStop(0, mixHex(P.ironDark, P.ironHi, 0.25));
      gr.addColorStop(0.45, P.iron);
      gr.addColorStop(0.9, P.ironDark);
      gr.addColorStop(1, P.ironDark);
    }
    g.fillStyle = gr;
    g.fill();
    g.save();
    g.clip();
    // Fine speckle of the stove paint, and the bevel of the panel's upper edge.
    for (let i = 0; i < 260; i++) {
      g.globalAlpha = 0.05 + rnd() * 0.08;
      g.fillStyle = rnd() < 0.5 ? P.ironHi : '#000';
      g.fillRect(X(lerp(L.du0, L.du1, rnd())), lerp(L.doorTop, L.doorBot + L.ryBase, rnd()), 1, 1);
    }
    g.restore();
    g.globalAlpha = day ? 0.6 : 0.3;
    g.strokeStyle = P.ironHi;
    g.lineWidth = 1;
    g.beginPath();
    for (let i = 0; i <= 16; i++) {
      const u = lerp(L.du0 + 0.1, L.du1 - 0.1, i / 16);
      if (i === 0) g.moveTo(X(u), Y(u, L.doorTop) + 1); else g.lineTo(X(u), Y(u, L.doorTop) + 1);
    }
    g.stroke();
    g.globalAlpha = 1;
    // The glass's frame and the glass (filled with fire later).
    cylPanel(g, L, L.gu0 - 0.04, L.gu1 + 0.04, L.glTop - hs * 0.012, L.glBot + hs * 0.012, r * 0.2);
    g.fillStyle = P.ironDark;
    g.fill();
    cylPanel(g, L, L.gu0, L.gu1, L.glTop, L.glBot, r * 0.17);
    g.fillStyle = '#120805';
    g.fill();
    // The air control under the glass, a slot with a small knob.
    const ly = L.doorBot - hs * 0.05;
    g.fillStyle = 'rgba(0,0,0,0.6)';
    g.beginPath();
    for (let i = 0; i <= 8; i++) {
      const u = lerp(0.05, 0.5, i / 8);
      if (i === 0) g.moveTo(X(u), Y(u, ly)); else g.lineTo(X(u), Y(u, ly));
    }
    for (let i = 8; i >= 0; i--) {
      const u = lerp(0.05, 0.5, i / 8);
      g.lineTo(X(u), Y(u, ly) + Math.max(1.2, hs * 0.008));
    }
    g.fill();
    g.fillStyle = P.ironHi;
    g.globalAlpha = day ? 0.9 : 0.5;
    g.beginPath();
    g.ellipse(X(0.22), Y(0.22, ly) + hs * 0.004, r * 0.05, hs * 0.007, 0, 0, TAU);
    g.fill();
    g.globalAlpha = 1;
    // A small steel handle at the door's right edge.
    const hy0 = lerp(L.glTop, L.glBot, 0.42), hy1 = lerp(L.glTop, L.glBot, 0.62), hxu = (L.gu1 + L.du1) / 2;
    gr = g.createLinearGradient(X(hxu) - r * 0.03, 0, X(hxu) + r * 0.03, 0);
    gr.addColorStop(0, '#5a5e64');
    gr.addColorStop(0.4, day ? '#f4f6f8' : '#d8d4d0');
    gr.addColorStop(1, '#4a4c50');
    g.fillStyle = gr;
    g.beginPath();
    g.moveTo(X(hxu) - r * 0.03, Y(hxu, hy0));
    g.lineTo(X(hxu) + r * 0.03, Y(hxu, hy0));
    g.lineTo(X(hxu) + r * 0.03, Y(hxu, hy1));
    g.lineTo(X(hxu) - r * 0.03, Y(hxu, hy1));
    g.closePath();
    g.fill();
    // The lip of the door, standing out a little over the log store.
    g.globalAlpha = day ? 0.7 : 0.35;
    g.strokeStyle = P.ironHi;
    g.lineWidth = 1.2;
    g.beginPath();
    for (let i = 0; i <= 16; i++) {
      const u = lerp(L.du0 + 0.06, L.du1 - 0.06, i / 16);
      if (i === 0) g.moveTo(X(u), Y(u, L.doorBot) - 0.5); else g.lineTo(X(u), Y(u, L.doorBot) - 0.5);
    }
    g.stroke();
    g.globalAlpha = 1;

    // The narrow glass in the left flank, in its iron frame.
    cylPanel(g, L, L.su0 - 0.035, L.su1 + 0.035, L.glTop - hs * 0.012, L.glBot + hs * 0.012, r * 0.06);
    g.fillStyle = day ? P.iron : P.ironDark;
    g.fill();
    cylPanel(g, L, L.su0, L.su1, L.glTop, L.glBot, r * 0.04);
    g.fillStyle = '#120805';
    g.fill();

    // The log store: an open recess under the door, stacked with split birch.
    cylPanel(g, L, L.du0 + 0.02, L.du1 - 0.02, L.storeTop, L.storeBot, r * 0.05);
    gr = g.createLinearGradient(0, L.storeTop, 0, L.storeBot + L.ryBase);
    gr.addColorStop(0, P.storeDark);
    gr.addColorStop(1, mixHex(P.storeDark, P.iron, 0.5));
    g.fillStyle = gr;
    g.fill();
    g.save();
    g.clip();
    paintLogs(g, L, P, day, rnd, X(L.du0 + 0.02), Y(0.2, L.storeTop), X(L.du1 - 0.02), Y(0.2, L.storeBot));
    gr = g.createLinearGradient(0, Y(0.2, L.storeTop), 0, Y(0.2, L.storeTop) + hs * 0.08);
    gr.addColorStop(0, 'rgba(0,0,0,0.75)');
    gr.addColorStop(1, 'rgba(0,0,0,0)');
    g.fillStyle = gr;
    g.fillRect(X(-1), L.storeTop - r, 2 * r, hs * 0.08 + r);
    g.restore();

    // The stone top: its front edge, then its upper face with the round iron plate.
    const ty0 = top + ryT;
    g.beginPath();
    g.ellipse(cx, ty0, slabRx, ryT, 0, 0, Math.PI);
    g.lineTo(cx - slabRx, ty0 + L.slabT);
    g.ellipse(cx, ty0 + L.slabT, slabRx, ryT * 1.2, 0, Math.PI, 0, true);
    g.closePath();
    gr = g.createLinearGradient(cx - slabRx, 0, cx + slabRx, 0);
    gr.addColorStop(0, day ? P.stoneHi : P.stoneCold);
    gr.addColorStop(0.08, day ? mixHex(P.stone, P.stoneHi, 0.5) : P.stoneDark);
    gr.addColorStop(0.5, P.stone);
    gr.addColorStop(1, P.stoneDark);
    g.fillStyle = gr;
    g.fill();
    g.save();
    g.clip();
    stoneTexture(g, rnd, cx - slabRx, top, slabRx * 2, L.slabT + ryT * 3, P, (x) => (x - cx) / slabRx);
    g.restore();
    g.beginPath();
    g.ellipse(cx, ty0, slabRx, ryT, 0, 0, TAU);
    gr = g.createLinearGradient(0, ty0 - ryT, 0, ty0 + ryT);
    gr.addColorStop(0, mixHex(P.stone, P.stoneHi, day ? 0.8 : 0.3));
    gr.addColorStop(1, mixHex(P.stone, P.stoneHi, day ? 0.4 : 0.1));
    g.fillStyle = gr;
    g.fill();
    // The round iron plate set into the top's centre, a little recessed, with a ring of stone round
    // it: seen from just above, an ellipse lying towards the back half of the top.
    const pcy = ty0 - ryT * 0.12, prx = r * 0.7, pry = ryT * 0.62;
    g.beginPath();
    g.ellipse(cx, pcy, prx, pry, 0, 0, TAU);
    gr = g.createLinearGradient(0, pcy - pry, 0, pcy + pry);
    gr.addColorStop(0, mixHex(P.iron, P.ironHi, day ? 0.25 : 0.1));
    gr.addColorStop(1, mixHex(P.iron, P.ironDark, 0.5));
    g.fillStyle = gr;
    g.fill();
    // The recess: its far wall catches the light, its near lip throws a thin shade onto the plate.
    g.lineWidth = Math.max(0.8, ryT * 0.12);
    g.globalAlpha = day ? 0.7 : 0.45;
    g.strokeStyle = P.stoneHi;
    g.beginPath();
    g.ellipse(cx, pcy, prx, pry, 0, Math.PI * 1.1, Math.PI * 1.9);
    g.stroke();
    g.globalAlpha = day ? 0.45 : 0.6;
    g.strokeStyle = P.ironDark;
    g.beginPath();
    g.ellipse(cx, pcy + pry * 0.12, prx * 0.98, pry * 0.9, 0, Math.PI * 0.1, Math.PI * 0.9);
    g.stroke();
    g.globalAlpha = 1;
    g.globalAlpha = day ? 0.8 : 0.4;
    g.strokeStyle = day ? P.stoneHi : P.vein;
    g.lineWidth = 1;
    g.beginPath();
    g.ellipse(cx, ty0, slabRx - 0.5, ryT - 0.5, 0, Math.PI * 0.05, Math.PI * 0.95);
    g.stroke();
    g.globalAlpha = 1;

    // No flue shows: it leaves at the back, hidden by the stove. The top is a closed disc of stone
    // with a shallow iron plate set into it, and a soft light along its front edge.
    g.globalAlpha = day ? 0.5 : 0.3;
    g.strokeStyle = day ? '#ffffff' : P.stoneHi;
    g.lineWidth = Math.max(1, L.slabT * 0.25);
    g.beginPath();
    g.ellipse(cx, ty0 + L.slabT * 0.15, slabRx - 1, ryT, 0, Math.PI * 0.15, Math.PI * 0.85);
    g.stroke();
    g.globalAlpha = 1;
  }

  // The stove's outline as a sub-path (for keeping the fire's light and the room's dark off it).
  function stoveOutline(g, L) {
    const r = L.stR, cx = L.stX;
    const sb = L.stTop + L.ryTop * 2.2 + L.slabT;   // the bottom of the stone top, which overhangs
    g.moveTo(cx - r * 1.035, L.stTop);
    g.lineTo(cx - r * 1.035, sb);
    g.lineTo(cx - r, sb);
    g.lineTo(cx - r, L.stBase);
    g.ellipse(cx, L.stBase, r, L.ryBase, 0, Math.PI, 0, true);
    g.lineTo(cx + r, sb);
    g.lineTo(cx + r * 1.035, sb);
    g.lineTo(cx + r * 1.035, L.stTop);
    g.closePath();
  }

  // Soapstone: a grey ground full of fine light and dark flecks, clouded, with soft pale veins.
  // ux maps an x to its place across the curve (-1..1), so flecks narrow where the stone turns away.
  function stoneTexture(g, rnd, x, y, w, h, P, ux) {
    daubs(g, rnd, x, y, w, h, Math.round(w * h / 900), w * 0.05, w * 0.22,
      [P.stoneHi, P.stoneDark, P.vein, P.fleck], 0.1, 1.4);
    const n = Math.round(w * h * 0.35);
    for (let i = 0; i < n; i++) {
      const px = x + rnd() * w, py = y + rnd() * h;
      const u = clamp(ux(px), -1, 1);
      const nar = Math.sqrt(1 - u * u) * 0.8 + 0.2;
      const light = rnd() < 0.45;
      g.globalAlpha = (light ? 0.08 : 0.1) + rnd() * 0.2;
      g.fillStyle = light ? P.vein : P.fleck;
      g.fillRect(px, py, (0.35 + rnd() * 0.8) * nar, 0.35 + rnd() * 0.7);
    }
    // Small mica glints.
    g.fillStyle = '#ffffff';
    for (let i = 0; i < w * h * 0.004; i++) {
      g.globalAlpha = 0.35 + rnd() * 0.5;
      g.fillRect(x + rnd() * w, y + rnd() * h, 0.6, 0.6);
    }
    g.lineCap = 'round';
    for (let v = 0; v < Math.max(4, Math.round(w * h / 1600)); v++) {
      let px = x + rnd() * w, py = y + rnd() * h;
      let a = (rnd() - 0.5) * 2.2 + Math.PI / 2;
      g.globalAlpha = 0.1 + rnd() * 0.2;
      g.strokeStyle = P.vein;
      g.lineWidth = 0.5 + rnd() * 1.1;
      g.beginPath();
      g.moveTo(px, py);
      const steps = 6 + ((rnd() * 14) | 0);
      for (let s = 0; s < steps; s++) {
        a += (rnd() - 0.5) * 0.9;
        const st = 2 + rnd() * 4;
        px += Math.cos(a) * st * (Math.sqrt(Math.max(0, 1 - Math.pow(clamp(ux(px), -1, 1), 2))) * 0.8 + 0.2);
        py += Math.sin(a) * st;
        g.lineTo(px, py);
      }
      g.stroke();
    }
    g.globalAlpha = 1;
  }

  /* Split birch in the log store, stacked with the cut ends towards us: pale cut faces with their
     rings, white bark with dark lenticels on the round side, and here and there a curl of bark
     lifting from the edge. */
  function paintLogs(g, L, P, day, rnd, x0, y0, x1, y1) {
    const w = x1 - x0, h = y1 - y0;
    const rows = [
      { y: 0.84, xs: [0.1, 0.33, 0.57, 0.8, 1.0], r: 0.19 },
      { y: 0.53, xs: [0.0, 0.22, 0.46, 0.7, 0.93], r: 0.18 },
      { y: 0.22, xs: [0.12, 0.36, 0.6, 0.84], r: 0.17 },
    ];
    for (const row of rows) {
      for (const fxp of row.xs) {
        const lx = x0 + w * (fxp + (rnd() - 0.5) * 0.06), lyp = y0 + h * (row.y + (rnd() - 0.5) * 0.06);
        const rr = h * row.r * (0.85 + rnd() * 0.35);
        // A split log is a slice of a round one: its pith at one corner, bark on the far arc.
        const span = rnd() < 0.3 ? Math.PI * (0.9 + rnd() * 0.2) : Math.PI * (0.4 + rnd() * 0.35);
        const rot = rnd() * TAU;
        const R2 = rr * (span > 2 ? 1.0 : 1.35);
        // The slice's centroid sits at (lx, lyp); the pith is off towards one side.
        const cdist = (2 * R2 * Math.sin(span / 2)) / (3 * span / 2);
        const pxp = lx - Math.cos(rot) * cdist, pyp = lyp - Math.sin(rot) * cdist * 0.9;
        const a0 = rot - span / 2, a1 = rot + span / 2;
        const slice = (ox, oy) => {
          g.beginPath();
          g.moveTo(pxp + ox, pyp + oy);
          g.arc(pxp + ox, pyp + oy, R2, a0, a1);
          g.closePath();
        };
        // The log's length going back into the store, in shadow.
        const bx = -rr * 0.25, by = -rr * 0.55;
        for (let k = 8; k >= 1; k--) {
          slice(bx * k / 8, by * k / 8);
          g.fillStyle = mixHex(P.logCutDark, P.storeDark, 0.25 + k * 0.06);
          g.fill();
          g.lineWidth = R2 * 0.18;
          g.strokeStyle = mixHex(P.logBark, P.storeDark, 0.2 + k * 0.06);
          g.beginPath();
          g.arc(pxp + bx * k / 8, pyp + by * k / 8, R2 * 0.95, a0 + 0.05, a1 - 0.05);
          g.stroke();
        }
        // The cut face.
        slice(0, 0);
        const cg = g.createRadialGradient(pxp, pyp, 0, pxp, pyp, R2);
        cg.addColorStop(0, mixHex(P.logCut, P.logRing, 0.2));
        cg.addColorStop(0.35, P.logCut);
        cg.addColorStop(1, mixHex(P.logCut, P.logCutDark, 0.5));
        g.fillStyle = cg;
        g.fill();
        g.save();
        g.clip();
        g.strokeStyle = P.logRing;
        g.lineWidth = 0.6;
        for (let k = 1; k < 6; k++) {
          g.globalAlpha = 0.12 + rnd() * 0.15;
          g.beginPath();
          g.arc(pxp, pyp, R2 * (k / 6 + (rnd() - 0.5) * 0.05), a0, a1);
          g.stroke();
        }
        // A check, the crack that opens from the pith as the wood dries.
        g.globalAlpha = 0.45;
        g.lineWidth = 0.8;
        const ca = lerp(a0, a1, 0.3 + rnd() * 0.4);
        g.beginPath();
        g.moveTo(pxp, pyp);
        g.lineTo(pxp + Math.cos(ca) * R2 * 0.6, pyp + Math.sin(ca) * R2 * 0.6);
        g.stroke();
        g.restore();
        g.globalAlpha = 1;
        // Bark round the outside, with its lenticels.
        g.lineWidth = Math.max(1.2, R2 * 0.16);
        g.strokeStyle = P.logBark;
        g.beginPath();
        g.arc(pxp, pyp, R2 * 0.94, a0 + 0.02, a1 - 0.02);
        g.stroke();
        g.strokeStyle = P.logBarkDark;
        g.lineWidth = 0.8;
        g.globalAlpha = 0.8;
        g.beginPath();
        for (let k = 0; k < 5; k++) {
          const a = lerp(a0 + 0.1, a1 - 0.1, rnd());
          const cr = R2 * 0.94;
          g.moveTo(pxp + Math.cos(a) * cr - bx * 0.2, pyp + Math.sin(a) * cr - by * 0.05);
          g.lineTo(pxp + Math.cos(a) * cr + bx * 0.5, pyp + Math.sin(a) * cr + by * 0.5);
        }
        g.stroke();
        g.globalAlpha = 1;
        // A curl of bark lifting at one end of the arc.
        if (rnd() < 0.55) {
          const a = rnd() < 0.5 ? a0 : a1, cr = R2 * 1.02;
          const ex = pxp + Math.cos(a) * cr, ey = pyp + Math.sin(a) * cr;
          g.strokeStyle = mixHex(P.logBark, '#ffffff', 0.3);
          g.lineWidth = Math.max(0.8, R2 * 0.08);
          g.beginPath();
          g.moveTo(ex, ey);
          g.quadraticCurveTo(ex + Math.cos(a) * R2 * 0.35, ey + Math.sin(a) * R2 * 0.35 - R2 * 0.2,
            ex + Math.cos(a + 1.4) * R2 * 0.25, ey + Math.sin(a + 1.4) * R2 * 0.25 - R2 * 0.15);
          g.stroke();
        }
      }
    }
    if (!day) {
      // By night the logs sit in the shade of the door; only their edges catch the room.
      g.fillStyle = 'rgba(8,5,3,0.12)';
      g.fillRect(x0 - 2, y0 - 2, w + 4, h + 4);
    }
  }

  /* Behind the glass: the firebox lit by its fire, a burning birch log across it, embers under
     the log and the grate in front. The flames themselves are live. */
  function paintFirebox(g, L, day) {
    const rnd = mulberry32(611);
    const x0 = L.fx0, w = L.fx1 - L.fx0, y0 = L.fy0, h = L.fy1 - L.fy0, hs = L.stBase - L.stTop;
    g.save();
    cylPanel(g, L, L.gu0, L.gu1, L.glTop, L.glBot, L.stR * 0.17);
    g.clip();
    let gr = g.createRadialGradient(x0 + w * 0.5, y0 + h * 0.8, 0, x0 + w * 0.5, y0 + h * 0.7, h * 0.95);
    if (day) {
      gr.addColorStop(0, '#f4a250');
      gr.addColorStop(0.3, '#c45a1c');
      gr.addColorStop(0.65, '#5a1e08');
      gr.addColorStop(1, '#1a0904');
    } else {
      gr.addColorStop(0, '#ffd08a');
      gr.addColorStop(0.25, '#f08a36');
      gr.addColorStop(0.6, '#9a3a10');
      gr.addColorStop(1, '#2e0e05');
    }
    g.fillStyle = gr;
    g.fillRect(x0 - 2, y0 - hs * 0.05, w + 4, h + hs * 0.1);
    // The firebox's lining, in panels, and the baffle across its top.
    g.strokeStyle = 'rgba(40,12,4,0.35)';
    g.lineWidth = 1;
    g.beginPath();
    g.moveTo(x0 + w * 0.33, y0); g.lineTo(x0 + w * 0.33, y0 + h * 0.75);
    g.moveTo(x0 + w * 0.68, y0); g.lineTo(x0 + w * 0.68, y0 + h * 0.75);
    g.moveTo(x0, y0 + h * 0.42); g.lineTo(x0 + w, y0 + h * 0.36);
    g.stroke();
    gr = g.createLinearGradient(0, y0 - hs * 0.03, 0, y0 + h * 0.25);
    gr.addColorStop(0, 'rgba(10,4,2,0.95)');
    gr.addColorStop(0.5, 'rgba(30,10,4,0.6)');
    gr.addColorStop(1, 'rgba(30,10,4,0)');
    g.fillStyle = gr;
    g.fillRect(x0 - 2, y0 - hs * 0.05, w + 4, h * 0.3 + hs * 0.05);
    // The ember bed.
    gr = g.createLinearGradient(0, y0 + h * 0.8, 0, y0 + h);
    gr.addColorStop(0, 'rgba(255,140,50,0.9)');
    gr.addColorStop(0.5, 'rgba(200,70,20,0.95)');
    gr.addColorStop(1, 'rgba(90,25,8,1)');
    g.fillStyle = gr;
    g.fillRect(x0 - 2, y0 + h * 0.8, w + 4, h * 0.25);
    // Charcoal: the bed is broken into glowing cells by a net of dark cracks, brightest low in
    // the middle where the air comes up through the grate, with a few black clinkers lying on it.
    const cs = h * 0.035;
    for (let cy = y0 + h * 0.8; cy < y0 + h * 1.02; cy += cs * 0.85) {
      for (let cx = x0 - cs; cx < x0 + w + cs; cx += cs) {
        const px = cx + (rnd() - 0.5) * cs * 0.5, py = cy + (rnd() - 0.5) * cs * 0.4;
        const heat = clamp(1 - Math.abs((px - x0) / w - 0.5) * 1.6, 0, 1) * (0.6 + rnd() * 0.4) * clamp((py - y0) / h * 4 - 2.6, 0.3, 1);
        const cg = g.createRadialGradient(px, py, 0, px, py, cs * 0.7);
        cg.addColorStop(0, heat > 0.75 ? 'rgba(255,215,140,1)' : heat > 0.45 ? 'rgba(255,140,50,1)' : 'rgba(190,60,15,1)');
        cg.addColorStop(0.7, heat > 0.45 ? 'rgba(200,70,20,1)' : 'rgba(110,30,8,1)');
        cg.addColorStop(1, 'rgba(40,10,4,1)');
        g.globalAlpha = 0.85;
        g.fillStyle = cg;
        g.beginPath();
        g.ellipse(px, py, cs * (0.45 + rnd() * 0.25), cs * (0.3 + rnd() * 0.2), rnd() * 0.8 - 0.4, 0, TAU);
        g.fill();
      }
    }
    g.strokeStyle = 'rgba(25,7,2,0.8)';
    g.lineWidth = 0.7;
    g.globalAlpha = 1;
    g.beginPath();
    for (let i = 0; i < 70; i++) {
      const px = x0 + rnd() * w, py = y0 + h * (0.8 + rnd() * 0.2), a = rnd() * TAU, l = cs * (0.4 + rnd() * 0.6);
      g.moveTo(px, py);
      g.lineTo(px + Math.cos(a) * l, py + Math.sin(a) * l * 0.5);
    }
    g.stroke();
    for (let i = 0; i < 12; i++) {
      g.globalAlpha = 0.7 + rnd() * 0.3;
      g.fillStyle = rnd() < 0.5 ? '#1a0804' : '#2e0f06';
      g.beginPath();
      g.ellipse(x0 + rnd() * w, y0 + h * (0.84 + rnd() * 0.14), h * (0.02 + rnd() * 0.03), h * (0.012 + rnd() * 0.015),
        rnd() * 0.6 - 0.3, 0, TAU);
      g.fill();
    }
    g.globalAlpha = 1;
    // The log behind, and the birch log across the fire, charred into glowing cells.
    const log = (ax, ay, bx, by, rad, bark) => {
      const ang = Math.atan2(by - ay, bx - ax), len = Math.hypot(bx - ax, by - ay);
      g.save();
      g.translate(ax, ay);
      g.rotate(ang);
      const lg = g.createLinearGradient(0, -rad, 0, rad);
      lg.addColorStop(0, '#d0601c');
      lg.addColorStop(0.18, '#3a1608');
      lg.addColorStop(0.7, '#170905');
      lg.addColorStop(1, '#2a0e05');
      g.fillStyle = lg;
      g.beginPath();
      g.moveTo(0, -rad);
      g.lineTo(len, -rad);
      g.quadraticCurveTo(len + rad * 0.8, 0, len, rad);
      g.lineTo(0, rad);
      g.quadraticCurveTo(-rad * 0.8, 0, 0, -rad);
      g.fill();
      g.clip();
      g.strokeStyle = '#ff9038';
      g.lineWidth = 0.7;
      g.lineCap = 'round';
      for (let i = 0; i < len / 2.2; i++) {
        const x = rnd() * len, y = (rnd() - 0.65) * rad * 1.7;
        const a = (rnd() - 0.5) * 1.6 + (rnd() < 0.55 ? 0 : Math.PI / 2);
        const l = rad * (0.15 + rnd() * 0.4);
        g.globalAlpha = (0.2 + rnd() * 0.6) * (y < 0 ? 1 : 0.6);
        g.beginPath();
        g.moveTo(x, y);
        g.lineTo(x + Math.cos(a) * l, y + Math.sin(a) * l * 0.6);
        g.stroke();
      }
      if (bark) {
        // Birch bark not yet burnt, white with its dark lenticels, low on the near end.
        for (let i = 0; i < 3; i++) {
          const bx0 = len * (0.06 + rnd() * 0.3), bw = len * (0.04 + rnd() * 0.05);
          g.globalAlpha = 0.55;
          g.fillStyle = '#e0d2bf';
          g.beginPath();
          g.ellipse(bx0, rad * 0.55, bw, rad * 0.22, (rnd() - 0.5) * 0.3, 0, TAU);
          g.fill();
          g.fillStyle = '#1a120c';
          g.fillRect(bx0 - bw * 0.4, rad * 0.5, bw * 0.4, 0.7);
          g.fillRect(bx0 + bw * 0.1, rad * 0.62, bw * 0.35, 0.7);
        }
      }
      g.restore();
      g.globalAlpha = 1;
    };
    log(x0 + w * 0.2, y0 + h * 0.74, x0 + w * 1.05, y0 + h * 0.7, h * 0.06, false);
    log(x0 - w * 0.02, y0 + h * 0.86, x0 + w * 0.9, y0 + h * 0.64, h * 0.085, true);
    // The grate in front of the embers.
    g.strokeStyle = 'rgba(12,6,4,0.9)';
    g.lineWidth = Math.max(1, h * 0.018);
    g.beginPath();
    g.moveTo(x0, y0 + h * 0.93); g.quadraticCurveTo(x0 + w * 0.5, y0 + h * 0.97, x0 + w, y0 + h * 0.92);
    g.moveTo(x0, y0 + h * 0.985); g.quadraticCurveTo(x0 + w * 0.5, y0 + h * 1.02, x0 + w, y0 + h * 0.98);
    g.stroke();
    g.restore();

    // The narrow flank glass sees the fire from the side: a warm glow, brightest low down.
    g.save();
    cylPanel(g, L, L.su0, L.su1, L.glTop, L.glBot, L.stR * 0.04);
    g.clip();
    const sx0 = L.stX + L.stR * L.su0, sx1 = L.stX + L.stR * L.su1;
    gr = g.createLinearGradient(0, L.glTop, 0, L.glBot + L.ryBase);
    gr.addColorStop(0, '#2a0c04');
    gr.addColorStop(0.45, day ? '#7a2e0c' : '#a8441a');
    gr.addColorStop(0.85, day ? '#c8642a' : '#f0923e');
    gr.addColorStop(1, '#5a1e08');
    g.fillStyle = gr;
    g.fillRect(sx0 - 2, L.glTop - hs * 0.05, sx1 - sx0 + 4, L.glBot - L.glTop + hs * 0.1);
    g.fillStyle = 'rgba(20,6,2,0.45)';
    g.fillRect(lerp(sx0, sx1, 0.55), L.glTop - hs * 0.05, (sx1 - sx0) * 0.2, L.glBot - L.glTop + hs * 0.1);
    g.fillStyle = 'rgba(255,240,220,0.08)';
    g.fillRect(lerp(sx0, sx1, 0.15), L.glTop - hs * 0.05, (sx1 - sx0) * 0.15, L.glBot - L.glTop + hs * 0.1);
    g.restore();
  }

  /* What the door's glass gives back of the room, drawn live over the flames (the fire is painted
     under it, so the room sits on the glass as it does on a real stove): the glass darkening
     towards its frame, where soot gathers, two soft sheens down its curve, the window's light as a
     slant across its upper left, and the window itself, small and soft, mirrored in it. */
  function paintGlassRefl(g, L, P, day, dpr) {
    const x0 = L.fx0, w = L.fx1 - L.fx0, y0 = L.fy0, h = L.fy1 - L.fy0, hs = L.stBase - L.stTop;
    g.save();
    cylPanel(g, L, L.gu0, L.gu1, L.glTop, L.glBot, L.stR * 0.17);
    g.clip();
    let gr = g.createRadialGradient(x0 + w * 0.5, y0 + h * 0.6, h * 0.2, x0 + w * 0.5, y0 + h * 0.6, h * 0.75);
    gr.addColorStop(0, 'rgba(0,0,0,0)');
    gr.addColorStop(1, day ? 'rgba(20,8,3,0.55)' : 'rgba(20,8,3,0.4)');
    g.fillStyle = gr;
    g.fillRect(x0 - 2, y0 - hs * 0.05, w + 4, h + hs * 0.1);
    for (const f of [0.1, 0.86]) {
      gr = g.createLinearGradient(x0 + w * (f - 0.06), 0, x0 + w * (f + 0.06), 0);
      gr.addColorStop(0, 'rgba(255,255,255,0)');
      gr.addColorStop(0.5, day ? 'rgba(255,245,230,0.14)' : 'rgba(255,240,220,0.07)');
      gr.addColorStop(1, 'rgba(255,255,255,0)');
      g.fillStyle = gr;
      g.fillRect(x0 + w * (f - 0.06), y0 - hs * 0.05, w * 0.12, h + hs * 0.1);
    }
    g.save();
    g.translate(x0 + w * 0.3, y0 + h * 0.2);
    g.rotate(-0.5);
    gr = g.createLinearGradient(0, -h * 0.12, 0, h * 0.12);
    gr.addColorStop(0, 'rgba(200,215,240,0)');
    gr.addColorStop(0.5, day ? 'rgba(255,245,235,0.14)' : 'rgba(170,190,230,0.09)');
    gr.addColorStop(1, 'rgba(200,215,240,0)');
    g.fillStyle = gr;
    g.fillRect(-w, -h * 0.12, w * 2, h * 0.24);
    g.restore();
    const wx = x0 + w * 0.14, wy = y0 + h * 0.14, ww = w * 0.2, wh = h * 0.17, bar = Math.max(0.8, ww * 0.08);
    const pw = ww * 0.5 - bar, ph = wh * 0.5 - bar;
    blurFill(g, dpr, w * 0.03, day ? 'rgba(255,240,225,0.16)' : 'rgba(190,205,235,0.1)', (c) => {
      c.rect(wx, wy, pw, ph);
      c.rect(wx + pw + bar * 2, wy, pw, ph);
      c.rect(wx, wy + ph + bar * 2, pw, ph);
      c.rect(wx + pw + bar * 2, wy + ph + bar * 2, pw, ph);
    });
    g.restore();
  }

  // The table top's outline: it runs out of the picture on the left and towards us, and its right
  // end shows, receding towards the vanishing point.
  /* The midnight sun through the window, lying on a surface of the table towards us (clip draws
     the surface: the table top, or the board on it), with the shadow of the window's cross in it:
     the horizontal bar's lies across, the vertical bar's runs from the window's middle towards us,
     splaying as the patch does. */
  function paintSunPatch(g, L, P, clip) {
    const W = L.W, H = L.H, ty = L.tableY, gx = L.x0, gw = L.x1 - L.x0;
    g.save();
    clip(g);
    g.clip();
    g.globalCompositeOperation = 'screen';
    const lg = g.createLinearGradient(0, ty, 0, H);
    lg.addColorStop(0, rgba(P.sun, 0.75));
    lg.addColorStop(0.35, rgba(P.sunHalo, 0.35));
    lg.addColorStop(1, rgba(P.sunHalo, 0));
    g.fillStyle = lg;
    const sx0 = gx - L.fo, sw0 = gw + L.fo * 2, sx1 = gx + W * 0.03, sw1 = gw + W * 0.21;
    g.beginPath();
    g.moveTo(sx0, ty);
    g.lineTo(sx0 + sw0, ty);
    g.lineTo(sx1 + sw1, H);
    g.lineTo(sx1, H);
    g.closePath();
    g.fill();
    g.globalCompositeOperation = 'source-over';
    g.globalAlpha = 0.1;
    g.fillStyle = P.grain;
    g.fillRect(0, ty + (H - ty) * 0.5, W, (H - ty) * 0.05);
    const u0 = (L.xm - L.fm * 1.5 - sx0) / sw0, u1 = (L.xm + L.fm * 1.5 - sx0) / sw0;
    g.beginPath();
    g.moveTo(sx0 + sw0 * u0, ty);
    g.lineTo(sx0 + sw0 * u1, ty);
    g.lineTo(sx1 + sw1 * u1, H);
    g.lineTo(sx1 + sw1 * u0, H);
    g.closePath();
    g.fill();
    g.globalAlpha = 1;
    const rg = g.createRadialGradient(L.xm, ty, 0, L.xm, ty, W * 0.55);
    rg.addColorStop(0, rgba(P.sun, 0.55));
    rg.addColorStop(1, rgba(P.sun, 0));
    g.globalCompositeOperation = 'screen';
    g.translate(0, ty);
    g.scale(1, 0.35);
    g.translate(0, -ty);
    g.fillStyle = rg;
    g.fillRect(0, ty - W * 0.6, W, W * 1.2);
    g.restore();
  }

  // The window's cold light over the far left of the table by night; the caller has clipped to
  // the surface it lies on.
  function paintWinCold(g, L) {
    const W = L.W;
    g.save();
    g.globalCompositeOperation = 'screen';
    g.translate(L.xm, L.tableY);
    g.scale(1, 0.45);
    const gr = g.createRadialGradient(0, 0, 0, 0, 0, W * 0.5);
    gr.addColorStop(0, 'rgba(110,140,190,0.16)');
    gr.addColorStop(1, 'rgba(110,140,190,0)');
    g.fillStyle = gr;
    g.fillRect(-W, -W, W * 2, W * 2);
    g.restore();
  }

  /* The window's reflection in a surface of the table (clip draws it; null means the caller has
     clipped already): its four panes mirrored below the sill, smeared down towards us. Seen from
     above a reflection in the top is foreshortened, so the panes come out short, and the finish
     spreads them into a soft glow with a brighter heart. gain scales it: the board's lacquer gives
     less back than the oiled birch. */
  function paintTableRefl(g, L, P, day, dpr, clip, gain) {
    const W = L.W, ty = L.tableY;
    g.save();
    if (clip) {
      clip(g);
      g.clip();
    }
    g.globalCompositeOperation = 'screen';
    const fs = 0.28, pn = L.panes;
    for (const pass of [[W * 0.05, 1.9, (day ? 0.22 : 0.09) * gain], [W * 0.012, 1, (day ? 0.3 : 0.12) * gain]]) {
      blurFill(g, dpr, pass[0], day ? rgba(P.sunHalo, pass[2]) : 'rgba(170,190,230,' + pass[2] + ')', (c) => {
        for (let i = 0; i < pn.length; i += 4) {
          const top = ty + (L.y1 - pn[i + 1] - pn[i + 3]) * fs * pass[1], bot = ty + (L.y1 - pn[i + 1]) * fs * pass[1];
          c.rect(pn[i], top, pn[i + 2], bot - top);
        }
      });
    }
    g.restore();
  }

  function tablePath(g, L) {
    g.beginPath();
    g.moveTo(-2, L.tableY);
    g.lineTo(L.tbx, L.tableY);
    g.lineTo(L.tfx, L.H + 2);
    g.lineTo(-2, L.H + 2);
    g.closePath();
  }

  /* Pale birch, seen from slightly above: grain lines bunch together towards the back and bend
     round a couple of knots. Its right end is a thick slab: a leg under it at the wall, the end
     grain of the glued strips, and an edge that catches the fire. */
  function paintTable(g, L, P, day, rnd, dpr) {
    const W = L.W, H = L.H, R = L.R, ty = L.tableY, th = H - ty;
    const tbx = L.tbx, tfx = L.tfx, sl = L.slab;
    // The end face: the slab's thickness grows towards us, and we see it a little from the right.
    const eB = sl * 0.5, dB = sl * 0.62, eF = sl * 0.85, dF = sl * 1.05;
    const ax = tbx, ay = ty, bx = tfx + (tfx - tbx) * dF / th, by = H + dF;
    const cx2 = bx + eF, cy2 = by + dF, dx2 = tbx + eB, dy2 = ty + dB;

    // A leg at the back corner, against the wall, and its contact with the floor.
    const legW = L.S * 0.03, lx = tbx + eB * 0.2;
    blurFill(g, dpr, legW * 0.5, day ? 'rgba(40,25,15,0.4)' : 'rgba(0,0,0,0.6)', (c) => {
      c.ellipse(lx + legW * 0.6, L.floorY + H * 0.004, legW * 1.1, legW * 0.35, 0, 0, TAU);
    });
    let gr = g.createLinearGradient(lx, 0, lx + legW, 0);
    gr.addColorStop(0, day ? P.leg : mixHex(P.leg, '#000000', 0.3));
    gr.addColorStop(0.7, P.leg);
    gr.addColorStop(1, day ? mixHex(P.leg, '#000000', 0.25) : mixHex(P.leg, P.endHi, 0.3));
    g.fillStyle = gr;
    g.fillRect(lx, dy2 - 2, legW, L.floorY + H * 0.004 - dy2 + 2);
    // The floor in the slab's shade, beside its end: by day the sun's shadow of the top, by night
    // only the dark where the floor is tucked under it, which no light reaches.
    blurFill(g, dpr, sl * 0.35, day ? 'rgba(40,25,15,0.4)' : 'rgba(0,0,0,0.55)', (c) => {
      c.moveTo(dx2, Math.max(dy2, L.floorY));
      c.lineTo(cx2, cy2);
      c.lineTo(cx2 + sl * 0.5, cy2);
      c.lineTo(dx2 + sl * 0.3, Math.max(dy2, L.floorY));
      c.closePath();
    });
    blurFill(g, dpr, sl * 1.2, day ? 'rgba(40,25,15,0.35)' : 'rgba(0,0,0,0.4)', (c) => {
      c.moveTo(dx2, Math.max(dy2, L.floorY));
      c.lineTo(cx2, cy2);
      c.lineTo(cx2 + sl * (day ? 2.6 : 1.2), cy2);
      c.lineTo(dx2 + sl * (day ? 1.4 : 0.6), Math.max(dy2, L.floorY));
      c.closePath();
    });

    // The top.
    g.save();
    tablePath(g, L);
    g.clip();
    gr = g.createLinearGradient(0, ty, 0, H);
    gr.addColorStop(0, P.tableBack);
    gr.addColorStop(0.5, P.tableMid);
    gr.addColorStop(1, P.tableFront);
    g.fillStyle = gr;
    g.fillRect(0, ty, W, th);
    daubs(g, rnd, -W * 0.05, ty, tfx * 1.1, th, 60, W * 0.05, W * 0.2,
      [P.tableBack, P.tableFront, P.birchHi, P.tableMid], 0.1, 0.3);

    const SQ = 0.38;
    const knots = [
      [W * 0.12, ty + th * 0.62, R * 0.17],
      [W * 0.47, ty + th * 0.16, R * 0.11],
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
      for (let s = 0; s <= 48; s++) {
        const x = -8 + ((tfx + 16) * s) / 48;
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
    if (!day) {
      // By night the fire lights the table from the right: warm towards its end, dim to the left.
      gr = g.createLinearGradient(0, 0, tfx, 0);
      gr.addColorStop(0, 'rgba(8,6,6,0.45)');
      gr.addColorStop(0.45, 'rgba(8,6,6,0.12)');
      gr.addColorStop(0.75, 'rgba(230,150,80,0.08)');
      gr.addColorStop(1, 'rgba(240,160,90,0.3)');
      g.fillStyle = gr;
      g.fillRect(0, ty, W, th);
      // And the window's cold light lies over its far left, the one cool thing against the fire.
      paintWinCold(g, L);
    }
    paintTableRefl(g, L, P, day, dpr, null, 1);
    g.restore();
    // Back edge of the table catching light, and the wall's contact shadow above it.
    const cs = g.createLinearGradient(0, ty - H * 0.04, 0, ty);
    cs.addColorStop(0, 'rgba(0,0,0,0)');
    cs.addColorStop(1, day ? 'rgba(30,18,10,0.35)' : 'rgba(0,0,0,0.5)');
    g.fillStyle = cs;
    g.fillRect(0, ty - H * 0.04, tbx, H * 0.04);
    g.globalAlpha = day ? 0.75 : 0.35;
    g.fillStyle = P.edge;
    g.fillRect(0, ty, tbx, Math.max(1, H * 0.003));
    g.globalAlpha = 1;

    // The end face, the end grain of the glued birch strips.
    const endPath = (c) => {
      c.beginPath();
      c.moveTo(ax, ay);
      c.lineTo(bx, by);
      c.lineTo(cx2, cy2);
      c.lineTo(dx2, dy2);
      c.closePath();
    };
    endPath(g);
    gr = g.createLinearGradient(tbx, ty, tfx + eF, H);
    if (day) {
      gr.addColorStop(0, mixHex(P.endGrain, P.endHi, 0.2));
      gr.addColorStop(1, mixHex(P.endGrain, '#3a2a1c', 0.25));
    } else {
      // The fire is up to the right and behind: the face is brightest at its back, where it is
      // nearest the stove, and falls off towards us as the light grazes it.
      gr.addColorStop(0, P.endHi);
      gr.addColorStop(0.35, mixHex(P.endHi, P.endGrain, 0.2));
      gr.addColorStop(1, mixHex(P.endHi, P.endGrain, 0.75));
    }
    g.fillStyle = gr;
    g.fill();
    g.save();
    endPath(g);
    g.clip();
    g.lineWidth = 0.7;
    let t = 0;
    while (t < 1) {
      // Each strip shows a few growth rings as arcs across the thickness.
      const t1 = Math.min(1, t + 0.035 + 0.05 * t + rnd() * 0.02);
      const pa = [lerp(ax, bx, t), lerp(ay, by, t)], pb = [lerp(dx2, cx2, t), lerp(dy2, cy2, t)];
      g.globalAlpha = 0.3;
      g.strokeStyle = P.grain;
      g.beginPath();
      g.moveTo(pa[0], pa[1]);
      g.lineTo(pb[0], pb[1]);
      g.stroke();
      const pc = [lerp(ax, bx, t1), lerp(ay, by, t1)], pd = [lerp(dx2, cx2, t1), lerp(dy2, cy2, t1)];
      g.globalAlpha = 0.14;
      for (let k = 1; k < 3; k++) {
        const f = k / 3;
        const ux = lerp(pa[0], pc[0], f), uy = lerp(pa[1], pc[1], f);
        const vx = lerp(pb[0], pd[0], f), vy = lerp(pb[1], pd[1], f);
        g.beginPath();
        g.moveTo(ux, uy);
        g.quadraticCurveTo((ux + vx) / 2 + (pc[0] - pa[0]) * 0.3, (uy + vy) / 2 + (pc[1] - pa[1]) * 0.3, vx, vy);
        g.stroke();
      }
      t = t1;
    }
    g.restore();
    g.globalAlpha = 1;
    // The arris between top and end, catching the light; the slab's dark underside below the end.
    g.globalAlpha = 0.45;
    g.strokeStyle = '#000';
    g.lineWidth = 1;
    g.beginPath();
    g.moveTo(dx2, dy2);
    g.lineTo(cx2, cy2);
    g.stroke();
    g.globalAlpha = day ? 0.85 : 0.75;
    g.strokeStyle = P.arris;
    g.lineWidth = Math.max(1, sl * 0.07);
    g.beginPath();
    g.moveTo(ax, ay + 0.5);
    g.lineTo(bx, by + 0.5);
    g.stroke();
    g.globalAlpha = 1;
  }

  /* A folded wool napkin under the cup, with knitted stitches (columns of small Vs). */
  function paintNapkin(g, L, P, day, dpr) {
    const R = L.R;
    // It sits under the cup, a touch to the right towards the handle; narrow enough that, with the
    // cup at W * 0.4, its right end stays on the table, and the table's outline clips it besides, so
    // that no corner of it ever reaches the floor and the dog's bed.
    const nx = L.cx + R * 0.12, ny = L.baseY + R * 0.02;
    const hw = R * 1.0, hh = R * 1.1, rad = R * 0.18, SQ = 0.34, rot = -0.12;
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

  /* The chessboard on the table, and the position on it. It is a tournament board, wider than
     the picture, and it lies beyond the cup: we sit at the table on White's side with the coffee
     in front of us and the game further on, rank 1 the near edge and rank 8 the far one, the
     a-file at the left and the h-file at the right. The cup hides the board's near right corner,
     the picture's left edge cuts its near left one, and its far edge lies just inside the
     table's. Across it u runs from 0 at the left outer edge to BD_T at the right, into it v from 0
     at the near outer edge to BD_T at the far one, both in squares; the border takes BD_B squares
     on every side. BD_SQ is how flat it lies: a square's depth to its width where the board is
     nearest, the floor's own DS, steeper than the cup's rim, which stands nearer the eye. */
  const BD_B = 0.42, BD_T = 8 + 2 * BD_B, BD_SQ = 0.46;

  // Kasparov-Topalov, Wijk aan Zee 1999, after 24.Rxd4!!, Black to move.
  const BD_FEN = 'b2r3r/k4p1p/p2q1np1/NppP4/3R1Q2/P4PPB/1PP4P/1K2R3';

  // Staunton proportions: heights in squares (a 9.5 cm king on 5.5 cm squares), and the half-widths
  // of each turned piece's profile, in squares, up its body in fractions of its height: a base
  // on its felt, a stem with its collars, and the head that names it. The knight is not turned,
  // but it faces along the board, towards the enemy camp, so we see its head from the front or
  // the back, which is near enough symmetrical for a profile too: a neck rising to the cheeks,
  // the face, and the brow, with the ears drawn on top.
  const PIECE_H = { p: 0.9, r: 1.0, n: 1.15, b: 1.3, q: 1.55, k: 1.73 };
  const PROFILE = {
    p: [[0, 0.26], [0.1, 0.26], [0.14, 0.2], [0.2, 0.15], [0.4, 0.11], [0.5, 0.1], [0.55, 0.17], [0.6, 0.17],
      [0.64, 0.1], [0.7, 0.13], [0.8, 0.17], [0.9, 0.15], [0.97, 0.07], [1, 0]],
    r: [[0, 0.3], [0.1, 0.3], [0.15, 0.23], [0.25, 0.2], [0.6, 0.18], [0.68, 0.18], [0.72, 0.26], [0.78, 0.26],
      [0.8, 0.25], [1, 0.25], [1, 0]],
    b: [[0, 0.32], [0.1, 0.32], [0.15, 0.24], [0.25, 0.17], [0.5, 0.13], [0.55, 0.2], [0.6, 0.2], [0.64, 0.12],
      [0.7, 0.16], [0.8, 0.17], [0.9, 0.12], [0.95, 0.05], [1, 0]],
    q: [[0, 0.35], [0.1, 0.35], [0.15, 0.26], [0.27, 0.18], [0.55, 0.13], [0.6, 0.21], [0.65, 0.21], [0.69, 0.13],
      [0.78, 0.15], [0.86, 0.2], [0.9, 0.21], [0.93, 0.15], [0.95, 0.06], [1, 0]],
    k: [[0, 0.37], [0.1, 0.37], [0.15, 0.28], [0.27, 0.19], [0.55, 0.14], [0.6, 0.23], [0.65, 0.23], [0.69, 0.14],
      [0.76, 0.16], [0.82, 0.2], [0.87, 0.2], [0.89, 0.1], [0.9, 0.04], [1, 0]],
  };
  PROFILE.n = [[0, 0.33], [0.1, 0.33], [0.15, 0.22], [0.25, 0.16], [0.45, 0.14], [0.55, 0.17], [0.63, 0.21],
    [0.72, 0.19], [0.8, 0.16], [0.86, 0.17], [0.9, 0.14], [0.9, 0]];
  // Where each turned piece's collars are, up its height, for the rings the lathe leaves.
  const COLLARS = { p: [0.14, 0.57], r: [0.15, 0.7], b: [0.15, 0.57], q: [0.15, 0.62], k: [0.15, 0.62], n: [0.15] };

  // The board's foreshortening at depth v: its lines run to the room's vanishing point, so a
  // length at v is this fraction of the same length at the near edge, and the ranks come
  // closer together towards the far side as 1/depth.
  function bdK(L, v) { return 1 / (1 + v * L.bdQ); }

  // The picture's point of the board's (u, v).
  function bdPoint(L, u, v, out) {
    const k = bdK(L, v);
    out[0] = L.vpX + (L.bdX1 - L.bdW * (BD_T - u) / BD_T - L.vpX) * k;
    out[1] = L.vpY + (L.bdY1 - L.vpY) * k;
    return out;
  }

  // The width of the board at its near edge that puts its far edge at farY, from the perspective
  // in bdK: the board must lie on the table, so it can be no wider than the table is deep.
  function bdWidthFor(L, farY) {
    const d = L.bdY1 - L.vpY;
    return (d / (farY - L.vpY) - 1) * d / BD_SQ;
  }

  /* A wooden tournament board on the table beyond the cup, its left part out of the picture and
     its near right corner behind the cup: walnut and maple squares with a faint grain, a plain
     walnut border carrying the coordinates in a small serif, a slab whose near face shows, and on
     it the position after Kasparov's 24.Rxd4!!, the rook just landed on d4 with the queen on f4
     beside it, Black's queen on d6 and knight on f6, the king on a7 and the knight on a5 down the
     left edge, White's king on b1 nearest us, Black's rooks along the far edge. The board is
     lit as the table is: by night the fire warms its right and the right side of every piece and
     throws their shadows left; by day the sun from the window lies on it as on the table and
     lights the pieces' left, and their shadows come towards us. */
  function paintBoard(g, L, P, day, dpr) {
    const T = BD_T, b = BD_B, R = L.R, W = L.W;
    const nl = bdPoint(L, 0, 0, [0, 0]), nr = bdPoint(L, T, 0, [0, 0]);
    const fr = bdPoint(L, T, T, [0, 0]), fl = bdPoint(L, 0, T, [0, 0]);
    const t = L.bdT, tf = t * bdK(L, T);   // the slab's thickness, near and far
    const quad = (c, a, b2, d, e) => {
      c.moveTo(a[0], a[1]);
      c.lineTo(b2[0], b2[1]);
      c.lineTo(d[0], d[1]);
      c.lineTo(e[0], e[1]);
      c.closePath();
    };
    const top = (c) => { c.beginPath(); quad(c, nl, nr, fr, fl); };
    // Its shadow on the table, thin since it lies flat: towards us and to the right by day,
    // towards us and to the left by night.
    const dx = day ? R * 0.06 : -R * 0.1, dy = day ? R * 0.08 : R * 0.05;
    blurFill(g, dpr, R * 0.08, day ? 'rgba(60,35,20,0.4)' : 'rgba(0,0,0,0.55)', (c) => {
      c.moveTo(nl[0] + dx, nl[1] + t + dy);
      c.lineTo(nr[0] + dx, nr[1] + t + dy);
      c.lineTo(fr[0] + dx, fr[1] + tf + dy * 0.5);
      c.lineTo(fl[0] + dx, fl[1] + tf + dy * 0.5);
      c.closePath();
    });
    // The near face, in shade either way, and the right end when it faces us, which is when the
    // board's right edge lies left of the vanishing point; the fire lights that end by night.
    g.beginPath();
    quad(g, nl, nr, [nr[0], nr[1] + t], [nl[0], nl[1] + t]);
    g.fillStyle = day ? P.bdEdge : mixHex(P.bdEdge, '#000000', 0.3);
    g.fill();
    if (L.bdX1 < L.vpX) {
      g.beginPath();
      quad(g, nr, fr, [fr[0], fr[1] + tf], [nr[0], nr[1] + t]);
      g.fillStyle = day ? mixHex(P.bdEdge, '#000000', 0.2) : mixHex(P.bdEdge, P.ember, 0.45);
      g.fill();
    }
    // The top: the border, then the squares, a1 dark, each with a few strokes of grain running
    // across the board, as the maple and walnut strips are glued up.
    top(g);
    let gr = g.createLinearGradient(0, nl[1], 0, fl[1]);
    gr.addColorStop(0, P.bdBorder);
    gr.addColorStop(1, day ? mixHex(P.bdBorder, P.bdHi, 0.2) : mixHex(P.bdBorder, '#000000', 0.2));
    g.fillStyle = gr;
    g.fill();
    const rnd = mulberry32(2403);
    const p = [0, 0], q = [0, 0], r = [0, 0], s = [0, 0];
    g.lineCap = 'round';
    for (let fi = 0; fi < 8; fi++) {
      for (let rk = 0; rk < 8; rk++) {
        const u0 = b + fi, v0 = b + rk, light = ((fi + rk) & 1) === 1;
        bdPoint(L, u0, v0, p);
        bdPoint(L, u0 + 1, v0, q);
        bdPoint(L, u0 + 1, v0 + 1, r);
        bdPoint(L, u0, v0 + 1, s);
        g.beginPath();
        quad(g, p, q, r, s);
        g.fillStyle = light ? P.bdLight : P.bdDark;
        g.fill();
        g.strokeStyle = light ? P.bdDark : P.bdLight;
        for (let n = 0; n < 3; n++) {
          const f = 0.1 + rnd() * 0.8, f2 = clamp(f + (rnd() - 0.5) * 0.12, 0.05, 0.95);
          g.globalAlpha = 0.05 + rnd() * 0.07;
          g.lineWidth = 0.5 + rnd() * 0.8;
          g.beginPath();
          g.moveTo(lerp(p[0], s[0], f) + 1, lerp(p[1], s[1], f));
          g.lineTo(lerp(q[0], r[0], f2) - 1, lerp(q[1], r[1], f2));
          g.stroke();
        }
      }
    }
    g.globalAlpha = 1;
    // The groove where the squares meet the border.
    g.beginPath();
    quad(g, bdPoint(L, b, b, p), bdPoint(L, T - b, b, q), bdPoint(L, T - b, T - b, r), bdPoint(L, b, T - b, s));
    g.strokeStyle = 'rgba(0,0,0,0.4)';
    g.lineWidth = Math.max(0.7, t * 0.08);
    g.stroke();
    paintCoordinates(g, L, P);
    // The light over the top, as the table has it: by night its darkening towards the left, the
    // window's cold breath over the far left and the fire's warmth from the right; by day the sun
    // through the window, with the cross's shadow in it. Then the window's reflection, fainter
    // in the board's lacquer than in the oiled birch. Lastly the light on the near arris.
    g.save();
    top(g);
    g.clip();
    if (!day) {
      gr = g.createLinearGradient(0, 0, L.tfx, 0);
      gr.addColorStop(0, 'rgba(8,6,6,0.4)');
      gr.addColorStop(0.45, 'rgba(8,6,6,0.1)');
      gr.addColorStop(1, 'rgba(240,160,90,0.2)');
      g.fillStyle = gr;
      g.fillRect(0, fl[1] - 2, W, nl[1] - fl[1] + 4);
      paintWinCold(g, L);
    }
    g.restore();
    if (day) paintSunPatch(g, L, P, top);
    paintTableRefl(g, L, P, day, dpr, top, 0.6);
    g.globalAlpha = day ? 0.7 : 0.45;
    g.strokeStyle = day ? P.bdHi : P.ember2;
    g.lineWidth = Math.max(1, t * 0.1);
    g.beginPath();
    g.moveTo(nl[0], nl[1] + 0.5);
    g.lineTo(nr[0], nr[1] + 0.5);
    g.stroke();
    g.globalAlpha = 1;

    // The pieces, far rank first so the near ones stand in front. File f sits at u = b + f, a
    // being the leftmost, rank r at v = b + r - 1, rank 1 being the nearest: the FEN's first rank
    // is the eighth.
    const ranks = BD_FEN.split('/');
    const c = [0, 0];
    for (let r8 = 0; r8 < 8; r8++) {
      const v = b + 7 - r8 + 0.5, s8 = (L.bdW / T) * bdK(L, v);
      let f = 0;
      for (const ch of ranks[r8]) {
        if (ch >= '1' && ch <= '8') { f += ch.charCodeAt(0) - 48; continue; }
        bdPoint(L, b + f + 0.5, v, c);
        paintPiece(g, ch, c[0], c[1], s8, P, day);
        f++;
      }
    }
  }

  /* The coordinates on the border, as a tournament board has them: the file letters a-h along
     the near edge and the far one, the rank numbers 1-8 up the sides, each edge's marks printed
     upright for the player sitting at it, so White's, ours, read upright and Black's stand on
     their heads. Each is laid flat in the board's plane, foreshortened as the board is there. */
  function paintCoordinates(g, L, P) {
    const T = BD_T, b = BD_B, sq = L.bdW / T;
    const pt = [0, 0];
    g.save();
    g.fillStyle = P.bdCoord;
    g.textAlign = 'center';
    g.textBaseline = 'middle';
    g.font = Math.max(6, sq * 0.3).toFixed(1) + 'px Georgia, "Times New Roman", serif';
    g.globalAlpha = 0.85;
    const mark = (text, u, v, turn) => {
      bdPoint(L, u, v, pt);
      const k = bdK(L, v);
      g.save();
      g.translate(pt[0], pt[1]);
      g.scale(k, k * k * BD_SQ);
      g.rotate(turn);
      g.fillText(text, 0, 0);
      g.restore();
    };
    for (let i = 0; i < 8; i++) {
      const n = String(i + 1), l = String.fromCharCode(97 + i);
      mark(l, b + i + 0.5, b * 0.5, 0);                // the near edge, White's letters
      mark(l, b + i + 0.5, T - b * 0.5, Math.PI);      // the far edge, Black's
      mark(n, b * 0.5, b + i + 0.5, 0);                // the left side, White's numbers
      mark(n, T - b * 0.5, b + i + 0.5, Math.PI);      // the right side, Black's
    }
    g.restore();
  }

  // A turned piece's half-width at height t, from its profile.
  function profileAt(pr, t) {
    for (let i = 1; i < pr.length; i++) {
      if (pr[i][0] >= t) {
        const a = pr[i - 1], c = pr[i];
        return c[0] === a[0] ? c[1] : lerp(a[1], c[1], (t - a[0]) / (c[0] - a[0]));
      }
    }
    return 0;
  }

  /* One chess piece, wooden Staunton, light boxwood for White and dark stained for Black, standing
     with the centre of its base at (x, y) on a square s wide at that depth. The body is its turned
     profile mirrored (the knight its own outline), shaded across as a cylinder: a highlight down
     the lit side, the core shadow towards the other, a little light back off the table at the far
     edge; the collars the lathe left show as rings, the base sits on its felt, its rim and the
     top of the head catch the light, and a cast shadow lies across the squares, long and leftward
     from the fire by night, short and towards us from the window by day. Then what names it:
     the king's cross, the queen's crown and ball, the rook's crenellations, the bishop's slit
     mitre and ball, the knight's ears and, facing the enemy camp, its mane seen from behind for
     White or its eyes and muzzle for Black. */
  function paintPiece(g, ch, x, y, s, P, day) {
    const white = ch === ch.toUpperCase(), k = ch.toLowerCase();
    const h = s * PIECE_H[k], SQ = BD_SQ;
    const col = white ? P.pcW : P.pcB, hi = white ? P.pcWHi : P.pcBHi, lo = white ? P.pcWLo : P.pcBLo;
    const bw = PROFILE[k][0][1] * s;
    // Its cast shadow.
    g.save();
    g.translate(x, y);
    let gr;
    if (day) {
      const len = h * 0.7 * SQ;
      g.translate(bw * 0.4, len * 0.5);
      gr = g.createRadialGradient(0, -len * 0.4, 0, 0, 0, len * 0.75 + bw);
      gr.addColorStop(0, 'rgba(50,30,18,0.5)');
      gr.addColorStop(0.5, 'rgba(50,30,18,0.25)');
      gr.addColorStop(1, 'rgba(50,30,18,0)');
      g.scale(bw * 1.1 / (len * 0.75 + bw), 1);
    } else {
      const len = h * 1.1;
      g.rotate(0.12);
      g.translate(-len * 0.5, 0);
      gr = g.createRadialGradient(len * 0.4, 0, 0, 0, 0, len * 0.6 + bw);
      gr.addColorStop(0, 'rgba(0,0,0,0.6)');
      gr.addColorStop(0.5, 'rgba(0,0,0,0.3)');
      gr.addColorStop(1, 'rgba(0,0,0,0)');
      g.scale(1, bw * 0.55 / (len * 0.6 + bw));
    }
    g.fillStyle = gr;
    g.beginPath();
    g.arc(0, 0, h * 2, 0, TAU);
    g.fill();
    g.restore();
    // The felt under the base, showing as a dark rim beneath it.
    g.fillStyle = P.felt;
    g.beginPath();
    g.ellipse(x, y + Math.max(0.6, s * 0.02), bw * 1.03, bw * 1.03 * SQ, 0, 0, TAU);
    g.fill();
    // The body: the profile mirrored; the knight gets its two ears on top.
    g.beginPath();
    const pr = PROFILE[k];
    for (let i = 0; i < pr.length; i++) {
      const px = x - pr[i][1] * s, py = y - pr[i][0] * h;
      if (i === 0) g.moveTo(px, py); else g.lineTo(px, py);
    }
    for (let i = pr.length - 1; i >= 0; i--) g.lineTo(x + pr[i][1] * s, y - pr[i][0] * h);
    g.closePath();
    gr = g.createLinearGradient(x - bw, 0, x + bw, 0);
    const stops = [[0, mixHex(lo, col, 0.35)], [0.3, mixHex(col, lo, 0.7)], [0.55, col], [0.75, hi], [0.9, mixHex(col, hi, 0.5)], [1, col]];
    for (const st of stops) gr.addColorStop(day ? 1 - st[0] : st[0], st[1]);
    g.fillStyle = gr;
    g.fill();
    if (k === 'n') {
      g.beginPath();
      for (const e of [-1, 1]) {
        g.moveTo(x + e * s * 0.03, y - h * 0.88);
        g.lineTo(x + e * s * 0.1, y - h);
        g.lineTo(x + e * s * 0.17, y - h * 0.86);
        g.closePath();
      }
      g.fill();
    }
    // The rings at the collars and the base's rim, where the turned wood rounds over.
    g.strokeStyle = lo;
    g.globalAlpha = 0.3;
    g.lineWidth = Math.max(0.6, s * 0.025);
    for (const tc of COLLARS[k]) {
      const w = profileAt(PROFILE[k], tc) * s;
      g.beginPath();
      g.ellipse(x, y - tc * h, w, w * SQ, 0, 0, Math.PI);
      g.stroke();
    }
    g.globalAlpha = 1;
    g.fillStyle = mixHex(col, hi, 0.5);
    g.beginPath();
    g.ellipse(x, y - h * 0.1, bw, bw * SQ, 0, 0, TAU);
    g.fill();
    g.fillStyle = col;
    g.beginPath();
    g.ellipse(x, y - h * 0.1, bw * 0.8, bw * 0.8 * SQ, 0, 0, TAU);
    g.fill();
    // What names it.
    const lw = Math.max(0.8, s * 0.05);
    g.lineCap = 'round';
    g.lineJoin = 'round';
    if (k === 'k') {
      g.strokeStyle = day ? col : mixHex(col, hi, 0.4);
      g.lineWidth = lw * 1.3;
      g.beginPath();
      g.moveTo(x, y - h * 0.88);
      g.lineTo(x, y - h * 1.03);
      g.moveTo(x - s * 0.08, y - h * 0.97);
      g.lineTo(x + s * 0.08, y - h * 0.97);
      g.stroke();
    } else if (k === 'q') {
      // The crown's points, notched into the rim, and the ball above.
      g.fillStyle = lo;
      for (let i = -2; i <= 2; i++) {
        const px = x + i * s * 0.085;
        g.beginPath();
        g.moveTo(px - s * 0.035, y - h * 0.9);
        g.lineTo(px + s * 0.035, y - h * 0.9);
        g.lineTo(px, y - h * 0.86);
        g.closePath();
        g.fill();
      }
      g.fillStyle = mixHex(col, hi, 0.5);
      g.beginPath();
      g.arc(x, y - h * 0.98, s * 0.05, 0, TAU);
      g.fill();
    } else if (k === 'r') {
      // The crown: its lit top, and three crenellations cut into it.
      g.fillStyle = mixHex(col, hi, 0.45);
      g.beginPath();
      g.ellipse(x, y - h, s * 0.25, s * 0.25 * SQ, 0, 0, TAU);
      g.fill();
      g.fillStyle = lo;
      for (const px of [-0.19, -0.04, 0.11]) g.fillRect(x + px * s, y - h - 1, s * 0.08, h * 0.1 + 1);
    } else if (k === 'b') {
      g.strokeStyle = lo;
      g.lineWidth = lw;
      g.beginPath();
      g.moveTo(x + s * 0.02, y - h * 0.92);
      g.lineTo(x + s * 0.13, y - h * 0.74);
      g.stroke();
      g.fillStyle = mixHex(col, hi, 0.5);
      g.beginPath();
      g.arc(x, y - h * 0.98, s * 0.035, 0, TAU);
      g.fill();
    } else if (k === 'n') {
      // White's knights look away up the board, so we see the mane down the back of the neck;
      // Black's look at us, so we see the eyes, the muzzle and the nostrils.
      g.fillStyle = lo;
      g.strokeStyle = lo;
      g.lineWidth = lw;
      if (white) {
        g.globalAlpha = 0.6;
        g.beginPath();
        g.moveTo(x, y - h * 0.9);
        g.lineTo(x, y - h * 0.4);
        for (let i = 0; i < 4; i++) {
          const ty = y - h * (0.5 + i * 0.1);
          g.moveTo(x, ty);
          g.lineTo(x - s * 0.06, ty + h * 0.05);
        }
        g.stroke();
        g.globalAlpha = 1;
      } else {
        g.globalAlpha = 0.35;
        g.beginPath();
        g.ellipse(x, y - h * 0.6, s * 0.13, h * 0.06, 0, 0, TAU);
        g.fill();
        g.globalAlpha = 1;
        for (const e of [-1, 1]) {
          g.beginPath();
          g.arc(x + e * s * 0.09, y - h * 0.78, lw * 0.8, 0, TAU);
          g.fill();
          g.beginPath();
          g.arc(x + e * s * 0.05, y - h * 0.58, lw * 0.5, 0, TAU);
          g.fill();
        }
      }
    }
    // Light on the top of the head.
    if (k !== 'k' && k !== 'r') {
      g.globalAlpha = 0.5;
      g.fillStyle = hi;
      g.beginPath();
      g.ellipse(x + (day ? -1 : 1) * s * 0.02, y - h * (k === 'n' ? 0.86 : 0.95), s * 0.05, s * 0.03, 0, 0, TAU);
      g.fill();
      g.globalAlpha = 1;
    }
  }

  /* A framed family photograph on the wall between the window and the stove: a thin dark wooden
     frame with a white mount round a small print of five people standing close together on a
     summer's day, two grown-ups and three young ones, the youngest a little shorter than the
     rest. Across the room a photograph is only shapes and colours, hair, skin and clothes, and
     that is all it is painted as; nobody in particular. Its glass catches the stove's glow at its
     lower right by night and the window's light at its upper left by day, and it throws a soft
     shadow on the wall away from whichever lights it. By night the print is dim, lit from the
     stove's side. */
  function paintPhoto(g, L, P, day, dpr) {
    const w = L.phW, h = L.phH, x0 = L.phX - w / 2, y0 = L.phY - h / 2;
    const fw = Math.max(1.5, w * 0.055), mw = w * 0.1;   // the frame's width and the mount's
    blurFill(g, dpr, w * 0.1, day ? 'rgba(40,30,25,0.35)' : 'rgba(0,0,0,0.5)', (c) => {
      c.rect(x0 + (day ? w * 0.08 : -w * 0.07), y0 + (day ? h * 0.05 : -h * 0.02), w, h);
    });
    g.fillStyle = P.phFrame;
    g.fillRect(x0, y0, w, h);
    // The moulding's lit edges: the top and left by day, the right and bottom by the fire.
    const be = Math.max(0.7, fw * 0.3);
    g.globalAlpha = 0.7;
    g.fillStyle = P.phFrameHi;
    if (day) {
      g.fillRect(x0, y0, w, be);
      g.fillRect(x0, y0, be, h);
    } else {
      g.fillRect(x0 + w - be, y0, be, h);
      g.fillRect(x0, y0 + h - be, w, be);
    }
    g.globalAlpha = 1;
    g.fillStyle = P.phMount;
    g.fillRect(x0 + fw, y0 + fw, w - fw * 2, h - fw * 2);
    // The print, a little above the mount's centre, as mounts are cut. It is painted small and
    // scaled up, so that it is soft, as it would be seen from here.
    const px = x0 + fw + mw, py = y0 + fw + mw * 0.95, pw = w - (fw + mw) * 2, ph = h - (fw + mw) * 2;
    const small = makeCanvas(pw * dpr / 2, ph * dpr / 2);
    const sg = small.getContext('2d');
    if (sg) {
      paintPrint(sg, small.width, small.height, day);
      g.save();
      g.imageSmoothingEnabled = true;
      g.imageSmoothingQuality = 'high';
      g.drawImage(small, px, py, pw, ph);
      g.restore();
    }
    // The mount's cut edge, a thin shade round the print.
    g.strokeStyle = day ? 'rgba(60,45,35,0.4)' : 'rgba(0,0,0,0.5)';
    g.lineWidth = 1;
    g.strokeRect(px - 0.5, py - 0.5, pw + 1, ph + 1);
    // The glass.
    g.save();
    g.beginPath();
    g.rect(x0 + fw, y0 + fw, w - fw * 2, h - fw * 2);
    g.clip();
    g.globalCompositeOperation = 'screen';
    let gr;
    if (day) {
      gr = g.createLinearGradient(x0, y0, x0 + w * 0.8, y0 + h);
      gr.addColorStop(0, 'rgba(235,240,255,0.4)');
      gr.addColorStop(0.45, 'rgba(235,240,255,0.08)');
      gr.addColorStop(1, 'rgba(235,240,255,0)');
    } else {
      gr = g.createRadialGradient(x0 + w * 1.05, y0 + h * 0.95, 0, x0 + w * 1.05, y0 + h * 0.95, w * 1.1);
      gr.addColorStop(0, rgba(P.ember2, 0.45));
      gr.addColorStop(0.5, rgba(P.ember, 0.12));
      gr.addColorStop(1, rgba(P.ember, 0));
    }
    g.fillStyle = gr;
    g.fillRect(x0, y0, w, h);
    g.restore();
  }

  /* The print in the frame, w by h pixels: a pale sky over a far blue-green hill and a meadow,
     and five figures in a row, close, the grown-ups in the middle and the youngest in front. Each
     is legs, a coat, a head and hair, and nothing more; the colours are a photograph's, not the
     room's. By night it is dimmed, more at its left than its right, which is the stove's side. */
  function paintPrint(g, w, h, day) {
    let gr = g.createLinearGradient(0, 0, 0, h);
    gr.addColorStop(0, '#c6d6e6');
    gr.addColorStop(0.5, '#e4e9ea');
    gr.addColorStop(0.62, '#7f9c8a');
    gr.addColorStop(0.7, '#6f8f62');
    gr.addColorStop(1, '#8aa060');
    g.fillStyle = gr;
    g.fillRect(0, 0, w, h);
    g.fillStyle = '#6d8aa0';
    g.beginPath();
    g.ellipse(w * 0.3, h * 0.6, w * 0.6, h * 0.08, 0, 0, TAU);
    g.ellipse(w * 0.95, h * 0.58, w * 0.4, h * 0.1, 0, 0, TAU);
    g.fill();
    // [x of the centre, top of the head, width, coat, trousers, hair, long hair], as fractions.
    const F = [
      [0.31, 0.2, 0.2, '#35496c', '#3b3e47', '#5a4332', false],    // the father
      [0.69, 0.27, 0.18, '#9c4b3c', '#2b2b31', '#d6b67a', true],    // the mother
      [0.12, 0.31, 0.16, '#5d7c5a', '#2f3341', '#c9a267', true],    // the elder daughter
      [0.87, 0.21, 0.19, '#737b84', '#2d3039', '#3a2a1e', false],   // the son
      [0.5, 0.39, 0.15, '#c9a23f', '#425173', '#8a6a46', true],     // the youngest
    ];
    for (const f of F) {
      const cx = f[0] * w, top = f[1] * h, bw = f[2] * w, hr = w * 0.052;
      const neck = top + hr * 2.1, hip = neck + (h - neck) * 0.5;
      g.fillStyle = f[4];
      g.fillRect(cx - bw * 0.4, hip - 1, bw * 0.8, h - hip + 2);
      g.fillStyle = f[3];
      g.beginPath();
      g.moveTo(cx - bw * 0.5, neck + hr * 0.6);
      g.quadraticCurveTo(cx - bw * 0.5, neck - hr * 0.2, cx - bw * 0.2, neck - hr * 0.3);
      g.lineTo(cx + bw * 0.2, neck - hr * 0.3);
      g.quadraticCurveTo(cx + bw * 0.5, neck - hr * 0.2, cx + bw * 0.5, neck + hr * 0.6);
      g.lineTo(cx + bw * 0.46, hip + hr * 0.3);
      g.lineTo(cx - bw * 0.46, hip + hr * 0.3);
      g.closePath();
      g.fill();
      if (f[6]) {
        // Long hair, hanging to the shoulders behind the face.
        g.fillStyle = f[5];
        g.beginPath();
        g.ellipse(cx, top + hr * 1.6, hr * 1.25, hr * 1.7, 0, 0, TAU);
        g.fill();
      }
      g.fillStyle = '#e6c1a3';
      g.beginPath();
      g.ellipse(cx, top + hr, hr * 0.92, hr, 0, 0, TAU);
      g.fill();
      g.fillStyle = f[5];
      g.beginPath();
      g.ellipse(cx, top + hr * 0.78, hr * 0.98, hr * 0.78, 0, Math.PI, TAU);
      g.fill();
    }
    if (!day) {
      gr = g.createLinearGradient(0, 0, w, 0);
      gr.addColorStop(0, 'rgba(10,7,6,0.74)');
      gr.addColorStop(1, 'rgba(30,16,8,0.5)');
      g.fillStyle = gr;
      g.fillRect(0, 0, w, h);
    }
  }

  function cupBodyPath(g, L) {
    const cx = L.cx, R = L.R, rimY = L.rimY, baseY = L.baseY, Rb = L.Rb, Hc = L.Hc;
    g.beginPath();
    g.moveTo(cx - R, rimY);
    g.bezierCurveTo(cx - R * 1.02, rimY + Hc * 0.6, cx - Rb * 1.22, baseY - Hc * 0.06, cx - Rb, baseY);
    g.ellipse(cx, baseY, Rb, L.bRy, 0, Math.PI, 0, true);
    g.bezierCurveTo(cx + Rb * 1.22, baseY - Hc * 0.06, cx + R * 1.02, rimY + Hc * 0.6, cx + R, rimY);
    g.ellipse(cx, rimY, R, L.ry, 0, 0, Math.PI, false);
    g.closePath();
  }

  /* The cup: plain white porcelain with a round belly, a loop handle on the right and a thick,
     rounded lip. By night the fire, to the right, warms its right side and the window's cold light
     just touches its left edge; by day the light comes from behind on the left. */
  function paintCup(g, L, P, day, dpr) {
    const cx = L.cx, R = L.R, rimY = L.rimY, baseY = L.baseY, Hc = L.Hc, ry = L.ry;
    const rnd = mulberry32(31);
    blurFill(g, dpr, R * 0.06, day ? 'rgba(60,35,20,0.45)' : 'rgba(0,0,0,0.75)', (c) => {
      c.ellipse(cx, baseY + L.bRy * 0.15, L.Rb * 1.1, L.bRy * 1.2, 0, 0, TAU);
    });
    // The contact core: a thin dark line where the foot meets the napkin.
    blurFill(g, dpr, R * 0.015, day ? 'rgba(50,30,18,0.5)' : 'rgba(0,0,0,0.7)', (c) => {
      c.ellipse(cx, baseY + L.bRy * 0.08, L.Rb * 1.02, L.bRy * 1.02, 0, 0, TAU);
    });

    // Handle, on the right: a round loop, thickest at its outer curve.
    const hxC = cx + R * 0.96, hyC = rimY + Hc * 0.4, hrx = R * 0.3, hry = Hc * 0.31;
    g.lineCap = 'round';
    g.beginPath();
    g.ellipse(hxC, hyC, hrx, hry, -0.12, 0, TAU);
    let gr;
    if (day) {
      gr = g.createLinearGradient(0, hyC - hry, 0, hyC + hry);
      gr.addColorStop(0, P.cupLit);
      gr.addColorStop(0.45, P.cupMid);
      gr.addColorStop(1, mixHex(P.cupMid, P.cupDark, 0.6));
    } else {
      gr = g.createLinearGradient(hxC - hrx, 0, hxC + hrx, 0);
      gr.addColorStop(0, P.cupDark);
      gr.addColorStop(0.55, P.cupMid);
      gr.addColorStop(1, P.cupLit);
    }
    g.lineWidth = R * 0.13;
    g.strokeStyle = gr;
    g.stroke();
    g.globalAlpha = day ? 0.8 : 0.7;
    g.lineWidth = R * 0.035;
    g.strokeStyle = P.cupHot;
    g.beginPath();
    if (day) g.ellipse(hxC, hyC, hrx * 1.08, hry * 1.06, -0.12, Math.PI * 1.15, Math.PI * 1.7);
    else g.ellipse(hxC, hyC, hrx * 1.05, hry * 1.03, -0.12, -0.9, 0.7);
    g.stroke();
    g.globalAlpha = 1;

    // Body.
    cupBodyPath(g, L);
    gr = g.createLinearGradient(cx - R, 0, cx + R, 0);
    if (day) {
      gr.addColorStop(0, P.cupHot);
      gr.addColorStop(0.06, P.cupLit);
      gr.addColorStop(0.25, P.cupMid);
      gr.addColorStop(0.72, mixHex(P.cupMid, P.cupDark, 0.45));
      gr.addColorStop(0.94, P.cupDark);
      gr.addColorStop(1, mixHex(P.cupDark, P.cupMid, 0.5));
    } else {
      gr.addColorStop(0, P.cupCold);
      gr.addColorStop(0.05, mixHex(P.cupDark, P.cupCold, 0.3));
      gr.addColorStop(0.2, P.cupDark);
      gr.addColorStop(0.5, mixHex(P.cupDark, P.cupMid, 0.55));
      gr.addColorStop(0.72, P.cupMid);
      gr.addColorStop(0.88, P.cupLit);
      gr.addColorStop(0.95, P.cupHot);
      gr.addColorStop(1, P.cupLit);
    }
    g.fillStyle = gr;
    g.fill();
    g.save();
    cupBodyPath(g, L);
    g.clip();
    const bx = cx - R * 1.1, bw = R * 2.2, by = rimY - ry, bh = Hc + ry * 2;
    // Darker towards the foot, and the shade the lip throws just under itself.
    let vg = g.createLinearGradient(0, rimY, 0, baseY + L.bRy);
    vg.addColorStop(0, day ? 'rgba(60,40,25,0.12)' : 'rgba(0,0,0,0.15)');
    vg.addColorStop(0.15, 'rgba(0,0,0,0)');
    vg.addColorStop(0.6, 'rgba(0,0,0,0.04)');
    vg.addColorStop(1, day ? 'rgba(60,40,25,0.35)' : 'rgba(0,0,0,0.5)');
    g.fillStyle = vg;
    g.fillRect(bx, by, bw, bh + L.bRy);
    // The birch table's warm light thrown back up onto the lower belly.
    vg = g.createLinearGradient(0, baseY - Hc * 0.45, 0, baseY + L.bRy);
    vg.addColorStop(0, rgba(P.tableMid, 0));
    vg.addColorStop(1, rgba(P.tableMid, day ? 0.3 : 0.12));
    g.fillStyle = vg;
    g.fillRect(bx, by, bw, bh + L.bRy);
    // A soft vertical sheen where the glaze reflects the light, and a sharper one inside it.
    for (let pass = 0; pass < 2; pass++) {
      g.save();
      g.translate(cx + R * (day ? -0.64 : 0.66), rimY + Hc * 0.44);
      g.scale(pass === 0 ? 0.16 : 0.05, 1);
      const sg = g.createRadialGradient(0, 0, 0, 0, 0, Hc * (pass === 0 ? 0.6 : 0.42));
      sg.addColorStop(0, rgba(P.cupHot, pass === 0 ? (day ? 0.5 : 0.35) : (day ? 0.8 : 0.55)));
      sg.addColorStop(1, rgba(P.cupHot, 0));
      g.fillStyle = sg;
      g.fillRect(-Hc, -Hc, Hc * 2, Hc * 2);
      g.restore();
    }
    // A few specks, so it reads as glazed stoneware rather than plastic.
    for (let i = 0; i < 50; i++) {
      g.globalAlpha = 0.05 + rnd() * 0.08;
      g.fillStyle = rnd() < 0.5 ? P.foot : '#000';
      const s = Math.max(0.6, R * 0.01 * (0.5 + rnd()));
      g.fillRect(bx + rnd() * bw, by + rnd() * bh, s, s);
    }
    // Unglazed at the foot: a narrow band of bare clay.
    g.globalAlpha = 1;
    const fh = Hc * 0.06;
    g.beginPath();
    g.ellipse(cx, baseY - fh, L.Rb * 1.12, L.bRy, 0, 0, Math.PI, false);
    g.lineTo(cx - L.Rb * 1.12, baseY + L.bRy * 2);
    g.lineTo(cx + L.Rb * 1.12, baseY + L.bRy * 2);
    g.closePath();
    const cg = g.createLinearGradient(cx - L.Rb, 0, cx + L.Rb, 0);
    cg.addColorStop(0, mixHex(P.foot, '#000000', day ? 0.05 : 0.6));
    cg.addColorStop(day ? 0.3 : 0.75, P.foot);
    cg.addColorStop(1, mixHex(P.foot, '#000000', day ? 0.4 : 0.2));
    g.fillStyle = cg;
    g.fill();
    g.restore();

    // The lip: thick, rounded and white.
    g.beginPath();
    g.ellipse(cx, rimY, R, ry, 0, 0, TAU);
    let lg = g.createLinearGradient(cx - R, 0, cx + R, 0);
    if (day) {
      lg.addColorStop(0, P.lipLit);
      lg.addColorStop(0.5, P.cupLit);
      lg.addColorStop(1, P.lipShade);
    } else {
      lg.addColorStop(0, mixHex(P.lipShade, P.cupCold, 0.4));
      lg.addColorStop(0.45, P.lipShade);
      lg.addColorStop(0.8, P.cupLit);
      lg.addColorStop(1, P.lipLit);
    }
    g.fillStyle = lg;
    g.fill();
    // The inside: the far inner wall, white, which shows as a crescent above the coffee. By night
    // the left inner wall faces the fire and glows; by day the right one faces the window.
    g.beginPath();
    g.ellipse(cx, L.inCy, L.inRx, L.inRy, 0, 0, TAU);
    lg = g.createLinearGradient(cx - L.inRx, 0, cx + L.inRx, 0);
    if (day) {
      lg.addColorStop(0, P.innerShade);
      lg.addColorStop(0.55, mixHex(P.innerShade, P.innerLit, 0.6));
      lg.addColorStop(1, P.innerLit);
    } else {
      lg.addColorStop(0, P.innerLit);
      lg.addColorStop(0.4, mixHex(P.innerLit, P.innerShade, 0.45));
      lg.addColorStop(1, P.innerShade);
    }
    g.fillStyle = lg;
    g.fill();
    g.save();
    g.clip();
    // Deeper towards the coffee, and a soft line where it meets it.
    const ig = g.createLinearGradient(0, L.inCy - L.inRy, 0, L.sCy - L.sRy * 0.6);
    ig.addColorStop(0, rgba(P.innerDeep, 0));
    ig.addColorStop(1, rgba(P.innerDeep, 0.55));
    g.fillStyle = ig;
    g.fillRect(cx - R, L.inCy - L.inRy, R * 2, L.inRy * 2);
    g.restore();
    // The lip's highlight, running round its far edge.
    g.globalAlpha = day ? 0.9 : 0.55;
    g.strokeStyle = day ? P.cupHot : P.lipLit;
    g.lineWidth = L.lip * 0.35;
    g.beginPath();
    if (day) g.ellipse(cx, rimY - L.lip * 0.1, R - L.lip * 0.45, ry - L.lip * 0.2, 0, Math.PI * 1.05, Math.PI * 1.75);
    else g.ellipse(cx, rimY - L.lip * 0.1, R - L.lip * 0.45, ry - L.lip * 0.2, 0, Math.PI * 1.55, Math.PI * 2.05);
    g.stroke();
    // A crisp line of light along the front of the rim, and porcelain's faint warm translucency
    // where the light comes through the thin lip.
    g.globalAlpha = day ? 0.7 : 0.45;
    g.strokeStyle = day ? '#ffffff' : P.lipLit;
    g.lineWidth = Math.max(0.6, L.lip * 0.18);
    g.beginPath();
    g.ellipse(cx, rimY, R - L.lip * 0.1, ry - L.lip * 0.05, 0, Math.PI * 0.15, Math.PI * 0.85);
    g.stroke();
    g.save();
    g.globalCompositeOperation = 'screen';
    g.globalAlpha = 1;
    blurFill(g, dpr, L.lip * 0.8, day ? 'rgba(255,220,180,0.25)' : 'rgba(255,170,100,0.4)', (c) => {
      if (day) c.ellipse(cx - R * 0.6, rimY - ry * 0.4, R * 0.35, L.lip * 0.5, -0.3, 0, TAU);
      else c.ellipse(cx + R * 0.65, rimY + ry * 0.2, R * 0.3, L.lip * 0.55, 0.5, 0, TAU);
    });
    g.restore();
    g.globalAlpha = 1;
  }

  /* ---------------- The bed and the dog ---------------- */

  // The bed's rim as overlapping soft discs round the ring, far ones first: the tube's body, under
  // the pile that is drawn over it.
  function torusBase(g, u, t, Lt, th0, th1) {
    const list = [];
    for (let i = 0; i <= 90; i++) list.push(lerp(th0, th1, i / 90));
    list.sort((a, b) => Math.sin(a) - Math.sin(b));
    for (const th of list) {
      const c = Math.cos(th), s = Math.sin(th);
      const X = RING * c * u, Y = (RING * s * DS - TUBE_H * DC) * u;
      g.fillStyle = rampTint(t, furS(Lt, c * 0.45, 0.6, s * 0.65) * 0.8, COOL, furCool(Lt, c * 0.45, 0.6, s * 0.65));
      g.beginPath();
      g.ellipse(X, Y, TUBE * u * 1.05, TUBE * u, 0, 0, TAU);
      g.fill();
      g.fillStyle = ramp(t, furS(Lt, c * 0.15, 0.95, s * 0.2) * 0.85);
      g.beginPath();
      g.ellipse(X, Y - TUBE * u * 0.35, TUBE * u * 0.72, TUBE * u * 0.5, 0, 0, TAU);
      g.fill();
    }
  }

  // The long shaggy pile of the rim: thousands of strands standing out along the surface normal
  // and flopping over a little, drawn in bands from far to near.
  // The pile has depth: under the lit tips a denser layer of roots, shorter, thicker and in shade,
  // so there is dark between the strands and the surface is not one flat tone.
  function torusStrands(g, u, t, Lt, rnd, th0, th1, count) {
    const BINS = 6, bins = [], roots = [];
    for (let b = 0; b < BINS; b++) { bins.push(new Map()); roots.push(new Map()); }
    for (let i = 0; i < count; i++) {
      const th = lerp(th0, th1, rnd());
      const ph = (rnd() * 1.6 - 0.55) * Math.PI;
      const c = Math.cos(th), s = Math.sin(th), cp = Math.cos(ph), sp = Math.sin(ph);
      const nx = cp * c, ny = sp, nz = cp * s;
      if (ny * DS + nz * DC < 0.02) continue;      // facing away
      const rr = RING + TUBE * cp, hy = TUBE_H + TUBE * sp;
      const X = rr * c * u, Y = (rr * s * DS - hy * DC) * u;
      let dx = nx, dy = nz * DS - ny * DC;
      const dl = Math.hypot(dx, dy) || 1;
      dx /= dl; dy /= dl;
      const j = (rnd() - 0.5) * 1.4, cj = Math.cos(j), sj = Math.sin(j);
      const ddx = dx * cj - dy * sj, ddy = dx * sj + dy * cj + 0.3;
      const root = rnd() < 0.42;
      const len = u * (0.05 + rnd() * 0.07) * (0.5 + 0.5 * Math.min(1, dl)) * (root ? 0.7 : 1);
      const sv = furS(Lt, nx, ny, nz) + (rnd() - 0.5) * 0.45 - (root ? 0.5 : -0.05);
      const b = clamp(Math.floor((rr * s + 1.05) / 2.1 * BINS), 0, BINS - 1);
      addStrand(root ? roots[b] : bins[b], rampTint(t, sv, COOL, furCool(Lt, nx, ny, nz) * (root ? 1.3 : 1)),
        X - ddx * len * 0.3, Y - ddy * len * 0.3, X + ddx * len * 0.7, Y + ddy * len * 0.7, (rnd() - 0.5) * 0.6);
    }
    for (let b = 0; b < BINS; b++) {
      flushStrands(g, roots[b], Math.max(1, u * 0.024), 0.75);
      flushStrands(g, bins[b], Math.max(0.7, u * 0.014), 0.85);
    }
  }

  function paintBedBack(g, L, P, day, dpr) {
    const u = L.bu, rnd = mulberry32(512), t = tri(P.plush), Lt = furLight(day, 0.42);
    // The cushion inside the ring, in the rim's shade.
    const cy = -0.11 * u, rx = 0.6 * u, ry = 0.6 * DS * u;
    const gr = g.createRadialGradient(0, cy + ry * 0.4, 0, 0, cy, rx);
    gr.addColorStop(0, ramp(t, day ? 0.95 : 0.85));
    gr.addColorStop(1, ramp(t, day ? 0.55 : 0.3));
    g.fillStyle = gr;
    g.beginPath();
    g.ellipse(0, cy, rx, ry, 0, 0, TAU);
    g.fill();
    const m = new Map(), mr = new Map();
    const n = Math.round(u * u * 0.16);
    for (let i = 0; i < n; i++) {
      const a = rnd() * TAU, d = Math.sqrt(rnd());
      const x = Math.cos(a) * d * rx, y = cy + Math.sin(a) * d * ry;
      const dir = rnd() * TAU, root = rnd() < 0.4, len = u * (0.03 + rnd() * 0.04) * (root ? 0.7 : 1);
      const sv = furS(Lt, (rnd() - 0.5) * 0.6, 1, (rnd() - 0.5) * 0.6) * (0.55 + 0.35 * (y - cy + ry) / (2 * ry)) - (root ? 0.4 : 0);
      addStrand(root ? mr : m, ramp(t, sv), x, y, x + Math.cos(dir) * len, y + Math.sin(dir) * len * 0.5, (rnd() - 0.5) * 0.5);
    }
    flushStrands(g, mr, Math.max(1, u * 0.02), 0.7);
    flushStrands(g, m, Math.max(0.8, u * 0.013), 0.8);
    torusBase(g, u, t, Lt, Math.PI, TAU);
    torusStrands(g, u, t, Lt, rnd, Math.PI, TAU, Math.round(u * u * 0.5));
  }

  // The dog's body, shared by its painter and its rim light: domes in the bed's own units (x right,
  // y down the picture, origin at the bed's centre on the floor), each an ellipse on the picture
  // with a height towards us, joined smoothly. Together they are a dog curled in the bed, seen from
  // in front and above: the shoulders behind the head on the left, the back rising behind the head,
  // the hip and the folded hind leg on the right, where the tail lies along the front rim.
  // Where the head sits in the bed's units, its tilt, and its size against the bed's radius.
  const HEAD = { x: -0.04, y: -0.37, tilt: -0.05, s: 1.1 };
  const DOG = [
    [-0.34, -0.4, 0.27, 0.19, 0.2],
    [0.04, -0.53, 0.42, 0.27, 0.3],
    [0.4, -0.4, 0.23, 0.24, 0.27],
    [0.42, -0.22, 0.21, 0.12, 0.13],
  ];
  // The height of the body at a point, and in out its normal in the world's terms (x right, y up,
  // z towards us), from which the fur takes its light and the saddle its edge. Zero outside it.
  function dogBody(x, y, out) {
    let z = 0, gx = 0, gy = 0;
    for (const d of DOG) {
      const ex = (x - d[0]) / d[2], ey = (y - d[1]) / d[3];
      const q = 1 - ex * ex - ey * ey;
      if (q <= 0) continue;
      const s = Math.sqrt(q), h = d[4] * s, h3 = h * h * h;
      z += h3 * h;
      gx -= h3 * d[4] * ex / (d[2] * s);
      gy -= h3 * d[4] * ey / (d[3] * s);
    }
    if (z <= 0) return 0;
    const Z = Math.sqrt(Math.sqrt(z)), k = 1 / (Z * Z * Z);
    // The slope on the picture gives the normal in the camera's terms; the camera looks down at
    // the floor, so its up is the world's up tilted back by that angle.
    const cx = -gx * k, cy = gy * k, l = Math.hypot(cx, cy, 1);
    out[0] = cx / l;
    out[1] = (cy * DC + DS) / l;
    out[2] = (DC - cy * DS) / l;
    return Z;
  }
  // The ear's half-width along its length (head-local units): narrow at the root, broad below.
  function earWidth(t) { return 0.02 + 0.115 * Math.pow(Math.sin(Math.PI * clamp(0.1 + t * 0.9, 0, 1)), 0.8); }
  // The top of the body's outline at x, for the light along its back.
  function dogTop(x) {
    let top = 0;
    for (const d of DOG) {
      const ex = (x - d[0]) / d[2];
      if (ex * ex < 1) top = Math.min(top, d[1] - d[3] * Math.sqrt(1 - ex * ex));
    }
    return top;
  }
  // A ramp colour as numbers, for mixing before it is quantized.
  function rampN(t, s) {
    let a, b, f;
    if (s < 1) { a = t[0]; b = t[1]; f = s < 0 ? 0 : s; } else { a = t[1]; b = t[2]; f = s > 2 ? 1 : s - 1; }
    return [a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f];
  }

  /* The dog, a tri-colour Cavalier King Charles Spaniel, curled up in the bed: a rounded body
     under a white coat with the black saddle over its back, a feathered tail lying along the front
     rim on the right. The head, ears and paws are painted with the bed's front, over the body. */
  function paintDogBody(g, L, P, day, dpr) {
    const u = L.bu, rnd = mulberry32(2024), Lt = furLight(day, 0.6);
    if (!day) Lt.kk = 1.5;
    const tW = tri(P.furW), tB = tri(P.furB), tT = tri(P.furT);
    const n = [0, 0, 0];
    // Where the black lies: over the body wherever the coat faces up, with a wavy edge, so the
    // saddle follows the form down over the shoulder and the hip; white below it, on the flank,
    // the chest and the legs. Tan shows only at the root of the tail.
    const saddle = (x, y) => {
      const up = n[1] + 0.2 * Math.abs(n[0]);
      // The saddle lies along the back and comes down over the hip, where the dog's side shows.
      let thr = 0.6 - 0.22 * smoothstep(0.1, 0.4, x) + 0.1 * Math.sin(x * 4.2 + 2.3) + 0.05 * Math.sin(x * 11 - y * 7)
        + 0.03 * Math.sin(y * 23 + x * 4);
      // White runs down the outside of the shoulder and over the rump, and a white collar runs
      // round the neck behind the head, parting the black into a shoulder patch and the mantle
      // over the back and hip, so the black head stands off the body.
      thr += 0.5 * smoothstep(-0.3, -0.55, x) + 0.4 * smoothstep(0.45, 0.6, x);
      const a = (x - HEAD.x - 0.02) / 0.3, b = (y - HEAD.y + 0.02) / 0.44;
      thr += 0.6 * (1 - smoothstep(0.8, 1.1, Math.sqrt(a * a + b * b)));
      return clamp((up - thr) / 0.1 + 0.5, 0, 1);
    };
    const tanAt = (x, y) => { const a = (x - 0.46) / 0.07, b = (y + 0.3) / 0.05; return a * a + b * b < 1; };
    // How the coat lies: back from the neck along the spine, curving down towards the tail, and
    // down the flanks from the ridge of the back; on the left shoulder down and out.
    const lie = (x, y, out) => {
      const cy = n[1] * DC - n[2] * DS;             // the normal's upward part on the picture
      let tx = 1, ty = 0.5 * (x - 0.1);
      if (x < -0.15) { const w = clamp((-0.15 - x) / 0.3, 0, 1); tx = lerp(tx, -0.5, w); ty = lerp(ty, 0.9, w); }
      const dx = tx + 0.8 * n[0] * 0.5, dy = ty + 0.8 * Math.max(0, -cy);
      const l = Math.hypot(dx, dy) || 1;
      out[0] = dx / l; out[1] = dy / l;
    };

    // The shade the dog throws into the bed.
    blurFill(g, dpr, u * 0.08, day ? 'rgba(60,40,30,0.35)' : 'rgba(0,0,0,0.55)', (c) => {
      c.ellipse(0.06 * u, -0.24 * u, 0.66 * u, 0.26 * u, 0, 0, TAU);
    });

    // The form under the fur: the body shaded by its normals, in its colours, painted at a few
    // pixels a cell and drawn up smooth, so a rounded animal is there before a single hair is.
    const X0 = -0.68, X1 = 0.72, Y0 = -0.8, Y1 = -0.02, cell = 1.6;
    const cw = Math.ceil((X1 - X0) * u / cell), chh = Math.ceil((Y1 - Y0) * u / cell);
    const sm = makeCanvas(cw, chh), sg = sm.getContext('2d');
    if (sg) {
      for (let j = 0; j < chh; j++) {
        const y = Y0 + (j + 0.5) / chh * (Y1 - Y0);
        for (let i = 0; i < cw; i++) {
          const x = X0 + (i + 0.5) / cw * (X1 - X0);
          const z = dogBody(x, y, n);
          if (z <= 0) continue;
          const s = furS(Lt, n[0], n[1], n[2]), c = furCool(Lt, n[0], n[1], n[2]);
          const kb = saddle(x, y);
          const w = rampN(tW, s * 0.95), b = rampN(tB, 0.5 + 0.3 * (s - 0.9));
          const col = tanAt(x, y) ? rampN(tT, s) : [lerp(w[0], b[0], kb), lerp(w[1], b[1], kb), lerp(w[2], b[2], kb)];
          const cc = c * (kb > 0.5 ? 0.3 : 1) * Math.min(1, s * 0.6);
          sg.fillStyle = 'rgb(' + Math.round(lerp(col[0], COOL[0], cc)) + ',' + Math.round(lerp(col[1], COOL[1], cc)) + ',' + Math.round(lerp(col[2], COOL[2], cc)) + ')';
          sg.fillRect(i, j, 1, 1);
        }
      }
      g.save();
      g.imageSmoothingEnabled = true;
      g.imageSmoothingQuality = 'high';
      g.drawImage(sm, X0 * u, Y0 * u, (X1 - X0) * u, (Y1 - Y0) * u);
      g.restore();
    }

    // The coat: strands along the lie of the hair, lit by the form under them. The white is drawn
    // in two weights, loose and silky; the black is fine and close in tone, so the saddle reads as
    // one dense, glossy surface rather than as hairs.
    const mW = new Map(), mT = new Map(), mB = new Map(), dir = [0, 0];
    const total = Math.round(u * u * 1.1);
    for (let i = 0; i < total; i++) {
      const x = lerp(X0, X1, rnd()), y = lerp(Y0, Y1, rnd());
      const z = dogBody(x, y, n);
      if (z <= 0) continue;
      const s = furS(Lt, n[0], n[1], n[2]), c = furCool(Lt, n[0], n[1], n[2]);
      lie(x, y, dir);
      const kb = saddle(x, y);
      const black = rnd() < kb;
      const jit = (rnd() - 0.5) * (black ? 0.3 : 0.45);
      const cj = Math.cos(jit), sj = Math.sin(jit);
      const dx = dir[0] * cj - dir[1] * sj, dy = dir[0] * sj + dir[1] * cj;
      const X = x * u, Y = y * u;
      if (tanAt(x, y)) {
        const len = u * (0.03 + rnd() * 0.03);
        addStrand(mT, ramp(tT, s + (rnd() - 0.5) * 0.3), X, Y, X + dx * len, Y + dy * len, (rnd() - 0.5) * 0.4);
      } else if (black) {
        const sv = 0.5 + 0.3 * (s - 0.9) + (rnd() - 0.5) * 0.1;
        const len = u * (0.035 + rnd() * 0.04);
        addStrand(mB, rampTint(tB, sv, COOL, c * 0.3), X, Y, X + dx * len, Y + dy * len, (rnd() - 0.5) * 0.4);
      } else {
        const sv = s + (rnd() - 0.5) * 0.3;
        const len = u * (0.04 + rnd() * 0.05);
        addStrand(rnd() < 0.4 ? mW : mT, rampTint(tW, sv, COOL, c), X, Y, X + dx * len, Y + dy * len, (rnd() - 0.5) * 0.5);
      }
    }
    flushStrands(g, mW, Math.max(0.8, u * 0.013), 0.8);
    flushStrands(g, mT, Math.max(0.5, u * 0.007), 0.85);
    flushStrands(g, mB, Math.max(0.5, u * 0.0075), 0.7);
    // The saddle's sheen: the light lying along the ridge of the back, warm from the fire by night.
    g.save();
    g.lineCap = 'round';
    g.strokeStyle = '#000';
    g.shadowColor = day ? 'rgba(200,210,225,0.28)' : 'rgba(205,140,95,0.3)';
    g.shadowBlur = u * 0.05 * dpr;
    g.shadowOffsetX = OFF * dpr;
    g.lineWidth = u * 0.045;
    g.beginPath();
    for (let i = 0; i <= 16; i++) {
      const x = lerp(-0.18, 0.5, i / 16), y = dogTop(x) + 0.07 + 0.03 * Math.sin(i * 1.7);
      if (i === 0) g.moveTo(x * u - OFF, y * u); else g.lineTo(x * u - OFF, y * u);
    }
    g.stroke();
    g.restore();

    // The tail, a white feathered plume lying along the front rim from the hip, tan beneath its root.
    const bz = (t0, a, b, c, d) => {
      const s = 1 - t0;
      return s * s * s * a + 3 * s * s * t0 * b + 3 * s * t0 * t0 * c + t0 * t0 * t0 * d;
    };
    const P0 = [0.44, -0.34], P1 = [0.66, -0.3], P2 = [0.62, -0.13], P3 = [0.36, -0.15];
    // Its shade on the body and the cushion under it, so it lies on them rather than in them.
    blurFill(g, dpr, u * 0.03, day ? 'rgba(60,45,35,0.4)' : 'rgba(0,0,0,0.5)', (c) => {
      for (let i = 0; i <= 12; i++) {
        const tt = i / 12, w = 0.02 + 0.05 * Math.sin(Math.PI * tt);
        c.lineTo(bz(tt, P0[0], P1[0], P2[0], P3[0]) * u, (bz(tt, P0[1], P1[1], P2[1], P3[1]) - w * 0.3) * u);
      }
      for (let i = 12; i >= 0; i--) {
        const tt = i / 12, w = 0.02 + 0.05 * Math.sin(Math.PI * tt);
        c.lineTo(bz(tt, P0[0], P1[0], P2[0], P3[0]) * u, (bz(tt, P0[1], P1[1], P2[1], P3[1]) + w * 1.6 + 0.02) * u);
      }
      c.closePath();
    });
    blurFill(g, dpr, u * 0.015, ramp(tW, 0.9), (c) => {
      for (let i = 0; i <= 12; i++) {
        const tt = i / 12, w = 0.02 + 0.05 * Math.sin(Math.PI * tt);
        c.lineTo(bz(tt, P0[0], P1[0], P2[0], P3[0]) * u, (bz(tt, P0[1], P1[1], P2[1], P3[1]) - w) * u);
      }
      for (let i = 12; i >= 0; i--) {
        const tt = i / 12, w = 0.02 + 0.05 * Math.sin(Math.PI * tt);
        c.lineTo(bz(tt, P0[0], P1[0], P2[0], P3[0]) * u, (bz(tt, P0[1], P1[1], P2[1], P3[1]) + w) * u);
      }
      c.closePath();
    });
    const nt = Math.round(u * u * 0.16);
    for (let i = 0; i < nt; i++) {
      const tt = rnd();
      const x = bz(tt, P0[0], P1[0], P2[0], P3[0]), y = bz(tt, P0[1], P1[1], P2[1], P3[1]);
      const t2 = Math.min(1, tt + 0.01);
      let tx = bz(t2, P0[0], P1[0], P2[0], P3[0]) - x, tyy = bz(t2, P0[1], P1[1], P2[1], P3[1]) - y;
      const tl = Math.hypot(tx, tyy) || 1;
      tx /= tl; tyy /= tl;
      const side = rnd() * 2 - 1, wdt = 0.02 + 0.055 * Math.sin(Math.PI * tt);
      const qx = x - tyy * side * wdt, qy = y + tx * side * wdt;
      const col = side > 0.5 && tt < 0.3 ? tT : tW;
      const fa = Math.atan2(tyy, tx) + side * 0.9 + (rnd() - 0.5) * 0.4;
      const len = u * (0.05 + rnd() * 0.06);
      const sv = furS(Lt, side * 0.4, 0.6 - side * 0.5, 0.5) + (rnd() - 0.5) * 0.3 - (tt < 0.15 ? 0.25 : 0) - Math.max(0, side) * 0.3;
      addStrand(mW, ramp(col, sv), qx * u, qy * u, qx * u + Math.cos(fa) * len, qy * u + Math.sin(fa) * len,
        (rnd() - 0.5) * 0.7);
    }
    flushStrands(g, mW, Math.max(0.7, u * 0.012), 0.92);
  }

  function paintBedFront(g, L, P, day, dpr) {
    const u = L.bu, rnd = mulberry32(733), t = tri(P.plush), Lt = furLight(day, 0.42);
    torusBase(g, u, t, Lt, 0, Math.PI);
    torusStrands(g, u, t, Lt, rnd, 0, Math.PI, Math.round(u * u * 0.75));
  }

  // The head's own light, since it is the face of the picture: by night the fire's warm key from the
  // right and the window's cool fill from the left; by day the window's light from the left with a
  // little warmth from the fire. It gives a ramp position and how much of the cool tint to mix in.
  function headLight(day) {
    const n = (x, y, z) => { const l = Math.hypot(x, y, z); return [x / l, y / l, z / l]; };
    return day
      ? { key: n(-0.6, 0.5, 0.6), kk: 0.55, amb: 0.88, fill: n(0.7, 0.3, 0.5), kf: 0.2, cool: 0 }
      : { key: n(0.65, 0.35, 0.65), kk: 1.05, amb: 0.42, fill: n(-0.75, 0.3, 0.55), kf: 0.3, cool: 0.45 };
  }
  function headShade(Hl, nx, ny, nz) {
    const dk = Math.max(0, nx * Hl.key[0] + ny * Hl.key[1] + nz * Hl.key[2]);
    const df = Math.max(0, nx * Hl.fill[0] + ny * Hl.fill[1] + nz * Hl.fill[2]);
    return [Hl.amb + Hl.kk * dk + Hl.kf * df, Hl.cool * df * (1 - dk)];
  }
  // A ramp colour with a share c of a cool tint mixed in (quantized like ramp, to share batches).
  function rampTint(t, s, tint, c) {
    if (c < 0.02) return ramp(t, s);
    const m = /rgb\((\d+),(\d+),(\d+)\)/.exec(ramp(t, s));
    let out = 'rgb(';
    for (let i = 0; i < 3; i++) {
      const v = +m[i + 1];
      out += Math.min(255, Math.round((v + (tint[i] * Math.min(1, s * 0.6) - v) * c) / 6) * 6) + (i < 2 ? ',' : ')');
    }
    return out;
  }

  /* The dog's head, chest and front paws, after the owner's own dog: relaxed but awake, the head up
     and resting on the front rim, looking at us, the paws over the rim. A broad, gently domed skull;
     big round dark eyes set wide, each with a catchlight, in a black mask that runs up into the
     ears; an oval chestnut spot over each eye and tan on the cheeks; a wide white blaze from the
     crown down over a short muzzle to a big black nose; long black ears of wavy, feathered fur; a
     white chest of curls. Everything is fur: layers of short strokes along a direction field, from
     dark underfur to lit tips. */
  function paintDogHead(g, L, P, day, dpr) {
    // Head-local coordinates: units of the bed's radius scaled by the head's size (a Cavalier's
    // head is big for its body), turned a touch towards the table.
    const u = L.bu * HEAD.s, rnd = mulberry32(77), Hl = headLight(day);
    const tW = tri(P.furW), tB = tri(P.furB), tT = tri(P.furT), tE = tri(P.furEar);
    const cool = hexRgb(day ? '#d8dce4' : '#7088b0');
    const hx = HEAD.x * L.bu, hy = HEAD.y * L.bu, tilt = HEAD.tilt;
    const ct = Math.cos(tilt), st = Math.sin(tilt);
    const PX = (x, y) => hx + (x * ct - y * st) * u;
    const PY = (x, y) => hy + (x * st + y * ct) * u;
    const rot = tilt;
    const m = new Map();
    // Three layers for every patch of fur: dark underfur, the coat, and its lit tips.
    const layered = (samples, width, alpha) => {
      const LAY = [[0.55, 1.5, 0.75], [0.85, 1, 1], [1.12, 0.55, 0.85]];
      const LAYW = [[0.9, 1.4, 0.75], [0.97, 1, 1], [1.05, 0.55, 0.85]];   // white: smoother
      for (let pass = 0; pass < 3; pass++) {
        for (let i = 0; i < samples.length; i++) {
          const q = samples[i];
          if (pass === 2 && (i & 1)) continue;
          // Inside a white area the under-painting carries the form; strokes only break its edges.
          if (q.soft && pass !== 1) continue;
          const [sm, , lm] = (q.t === tW ? LAYW : LAY)[pass];
          const len = q.len * lm;
          const x2 = q.x + Math.cos(q.a) * len, y2 = q.y + Math.sin(q.a) * len;
          // Black fur takes only a little of the cool tint, or it turns grey-blue.
          const col = rampTint(q.t, q.s * sm + (rnd() - 0.5) * (q.t === tW ? 0.06 : 0.12), cool,
            q.t === tW ? q.c : q.c * 0.3);
          addStrand(m, col, PX(q.x, q.y), PY(q.x, q.y), PX(x2, y2), PY(x2, y2), q.b * (pass === 2 ? 1.3 : 1));
        }
        flushStrands(g, m, Math.max(0.5, width * LAY[pass][1]), alpha * (pass === 1 ? 1 : 0.8));
      }
    };

    // The chest: white curls under the chin, between the ears, down to the rim.
    let samples = [];
    blurFill(g, dpr, u * 0.02, ramp(tW, 0.8), (c) => c.ellipse(PX(0, 0.27), PY(0, 0.27), 0.21 * u, 0.12 * u, rot, 0, TAU));
    for (let i = 0; i < u * u * 0.08; i++) {
      const a = rnd() * TAU, d = Math.sqrt(rnd());
      const x = Math.cos(a) * d * 0.21, y = 0.27 + Math.sin(a) * d * 0.12;
      const [s, c] = headShade(Hl, x / 0.21 * 0.8, 0.2, 0.7);
      samples.push({ x, y, t: tW, s, c, a: Math.PI / 2 + (rnd() - 0.5) * 2.4, len: 0.03 + rnd() * 0.03, b: (rnd() < 0.5 ? -1 : 1) * (0.5 + rnd() * 0.5) });
    }
    layered(samples, u * 0.012, 0.9);

    // The front paws, over the rim.
    for (const pw of [[-0.15, 0.39], [0.13, 0.4]]) {
      blurFill(g, dpr, u * 0.012, ramp(tW, 0.85), (c) => c.ellipse(PX(pw[0], pw[1]), PY(pw[0], pw[1]), 0.075 * u, 0.055 * u, rot, 0, TAU));
      samples = [];
      for (let i = 0; i < u * u * 0.025; i++) {
        const a = rnd() * TAU, d = Math.sqrt(rnd());
        const x = pw[0] + Math.cos(a) * d * 0.075, y = pw[1] + Math.sin(a) * d * 0.055;
        const [s, c] = headShade(Hl, (x - pw[0]) * 8, 0.4 - (y - pw[1]) * 8, 0.7);
        samples.push({ x, y, t: tW, s, c, a: Math.PI / 2 + (x - pw[0]) * 5 + (rnd() - 0.5) * 0.5, len: 0.02 + rnd() * 0.02, b: (rnd() - 0.5) * 0.4 });
      }
      layered(samples, u * 0.01, 0.9);
      g.strokeStyle = 'rgba(40,30,25,0.45)';
      g.lineWidth = Math.max(0.5, u * 0.006);
      g.beginPath();
      for (const k of [-0.025, 0.0, 0.025]) {
        g.moveTo(PX(pw[0] + k, pw[1] + 0.02), PY(pw[0] + k, pw[1] + 0.02));
        g.lineTo(PX(pw[0] + k * 1.1, pw[1] + 0.052), PY(pw[0] + k * 1.1, pw[1] + 0.052));
      }
      g.stroke();
    }

    // The head: skull and muzzle, in their colours.
    const SKX = 0.25, SKY = 0.21, MZ = [0, 0.11, 0.13, 0.1];
    const blazeW = (y) => y < -0.07 ? lerp(0.075, 0.04, clamp((y + 0.22) / 0.15, 0, 1))
      : lerp(0.04, 0.13, clamp((y + 0.07) / 0.12, 0, 1));
    const patch = (x, y) => {
      const ax = Math.abs(x);
      let a = x / MZ[2], b = (y - MZ[1]) / MZ[3];
      if (a * a + b * b < 1) return tW;
      if (y > -0.24 && ax < blazeW(y)) return tW;
      a = (ax - 0.1) / 0.058; b = (y + 0.105 + (ax - 0.1) * 0.25) / 0.032;
      if (a * a + b * b < 1) return tT;
      a = (ax - 0.17) / 0.045; b = (y - 0.085) / 0.045;
      if (a * a + b * b < 1) return tT;
      return tB;
    };
    blurFill(g, dpr, u * 0.012, ramp(tB, 0.8), (c) => c.ellipse(PX(0, 0), PY(0, 0), SKX * u, SKY * u, rot, 0, TAU));
    blurFill(g, dpr, u * 0.008, ramp(tW, 1), (c) => {
      c.moveTo(PX(-0.075, -0.21), PY(-0.075, -0.21));
      c.lineTo(PX(0.075, -0.21), PY(0.075, -0.21));
      c.lineTo(PX(0.04, -0.07), PY(0.04, -0.07));
      c.lineTo(PX(0.13, 0.05), PY(0.13, 0.05));
      c.lineTo(PX(-0.13, 0.05), PY(-0.13, 0.05));
      c.lineTo(PX(-0.04, -0.07), PY(-0.04, -0.07));
      c.closePath();
    });
    blurFill(g, dpr, u * 0.008, ramp(tW, 1), (c) => c.ellipse(PX(0, MZ[1]), PY(0, MZ[1]), MZ[2] * u, MZ[3] * u, rot, 0, TAU));
    // Model the head as a rounded form under the paint: lit from the fire's side, cool and darker
    // on the other, the muzzle standing forward into the light.
    g.save();
    g.beginPath();
    g.ellipse(PX(0, 0), PY(0, 0), SKX * u * 1.02, SKY * u * 1.02, rot, 0, TAU);
    g.ellipse(PX(0, MZ[1]), PY(0, MZ[1]), MZ[2] * u, MZ[3] * u, rot, 0, TAU);
    g.clip();
    let hg = g.createLinearGradient(PX(-SKX, 0), 0, PX(SKX, 0), 0);
    if (day) {
      hg.addColorStop(0, 'rgba(255,250,240,0.12)');
      hg.addColorStop(0.6, 'rgba(0,0,0,0)');
      hg.addColorStop(1, 'rgba(60,40,30,0.18)');
    } else {
      hg.addColorStop(0, 'rgba(30,40,70,0.38)');
      hg.addColorStop(0.5, 'rgba(0,0,0,0.05)');
      hg.addColorStop(1, 'rgba(255,170,100,0.16)');
    }
    g.fillStyle = hg;
    g.fillRect(PX(-SKX, 0) - u * 0.05, PY(0, -SKY) - u * 0.05, SKX * 2 * u + u * 0.1, (SKY * 2 + 0.15) * u);
    hg = g.createRadialGradient(PX(0.02, MZ[1] - 0.03), PY(0.02, MZ[1] - 0.03), 0, PX(0, 0), PY(0, 0), SKX * u * 1.1);
    hg.addColorStop(0, 'rgba(255,240,220,0.08)');
    hg.addColorStop(0.7, 'rgba(0,0,0,0)');
    hg.addColorStop(1, 'rgba(0,0,0,0.3)');
    g.fillStyle = hg;
    g.fillRect(PX(-SKX, 0) - u * 0.05, PY(0, -SKY) - u * 0.05, SKX * 2 * u + u * 0.1, (SKY * 2 + 0.15) * u);
    g.restore();
    for (const sgn of [-1, 1]) {
      blurFill(g, dpr, u * 0.006, ramp(tT, 1), (c) => c.ellipse(PX(sgn * 0.1, -0.105), PY(sgn * 0.1, -0.105), 0.055 * u, 0.03 * u, rot - sgn * 0.25, 0, TAU));
      blurFill(g, dpr, u * 0.006, ramp(tT, 0.9), (c) => c.ellipse(PX(sgn * 0.17, 0.085), PY(sgn * 0.17, 0.085), 0.045 * u, 0.045 * u, 0, 0, TAU));
    }
    samples = [];
    for (let i = 0; i < u * u * 0.26; i++) {
      let x, y, nx, ny, nz, edge;
      if (rnd() < 0.78) {
        const a = rnd() * TAU, d = Math.sqrt(rnd());
        x = Math.cos(a) * d * SKX; y = Math.sin(a) * d * SKY;
        const h = Math.sqrt(Math.max(0, 1 - d * d));
        nx = Math.cos(a) * d; ny = -Math.sin(a) * d * 0.9; nz = h + 0.15;
        edge = d > 0.82;
      } else {
        const a = rnd() * TAU, d = Math.sqrt(rnd());
        x = Math.cos(a) * d * MZ[2]; y = MZ[1] + Math.sin(a) * d * MZ[3];
        nx = Math.cos(a) * d * 0.9; ny = -Math.sin(a) * d * 0.8; nz = Math.sqrt(Math.max(0, 1 - d * d)) + 0.4;
        edge = d > 0.8;
      }
      const nl = Math.hypot(nx, ny, nz);
      const [s, c] = headShade(Hl, nx / nl, ny / nl, nz / nl);
      // The coat runs back from the nose: up over the forehead, out and down over the cheeks.
      let a = Math.atan2(y - 0.08, x);
      if (Math.abs(x) > 0.14) a += Math.sign(x) * 0.5;
      const onMuzzle = (x / MZ[2]) ** 2 + ((y - MZ[1]) / MZ[3]) ** 2 < 1;
      const t = patch(x, y);
      // Where white meets a colour the strokes stay, so the markings have soft furry edges.
      const border = t === tW && (patch(x + 0.02, y) !== tW || patch(x - 0.02, y) !== tW || patch(x, y - 0.02) !== tW);
      const soft = t === tW && !edge && !border;
      if (soft && rnd() < 0.7) continue;
      samples.push({ x, y, t, s, c, soft, a: a + (rnd() - 0.5) * 0.35, len: onMuzzle ? 0.012 + rnd() * 0.01 : 0.02 + rnd() * 0.016, b: (rnd() - 0.5) * 0.3 });
    }
    layered(samples, u * 0.009, 0.95);

    // The ears: long, set high, hanging well below the chin, black and silky. Dense fur: a dark
    // under-painting that carries the ear's form, then many fine strokes close in tone along its
    // length, gently waved, and over them a few broad soft sheens where the waves catch the light,
    // warm on the fire's side. No single hair shows, and no band.
    for (const sgn of [-1, 1]) {
      const ax = sgn * 0.2, ay = -0.19, bx = sgn * 0.3, by = 0.36;
      const ang = Math.atan2(by - ay, bx - ax), ox = Math.cos(ang), oy = Math.sin(ang);
      const wd = earWidth;
      // The outline runs a little above the root, so the ear's top is a rounded puff off the side
      // of the skull, not a flat edge.
      const outline = (c, grow) => {
        for (let i = 0; i <= 14; i++) {
          const t = -0.1 + 1.1 * i / 14, w = wd(t) * grow, x = lerp(ax, bx, t) - oy * w, y = lerp(ay, by, t) + ox * w;
          if (i === 0) c.moveTo(PX(x, y), PY(x, y)); else c.lineTo(PX(x, y), PY(x, y));
        }
        for (let i = 14; i >= 0; i--) {
          const t = -0.1 + 1.1 * i / 14, w = wd(t) * grow, x = lerp(ax, bx, t) + oy * w, y = lerp(ay, by, t) - ox * w;
          c.lineTo(PX(x, y), PY(x, y));
        }
        c.closePath();
      };
      blurFill(g, dpr, u * 0.012, ramp(tE, 0.45), (c) => outline(c, 0.92));
      // Its form: light where it folds off the skull and along its outer, forward edge; deep in
      // the hollow against the cheek and towards its tip.
      g.save();
      g.beginPath();
      outline(g, 0.95);
      g.clip();
      const fx = sgn > 0 ? 1 : -1;
      let eg = g.createLinearGradient(PX(ax - fx * 0.08, ay), PY(ax - fx * 0.08, ay), PX(ax + fx * 0.14, ay), PY(ax + fx * 0.14, ay));
      const lit = (sgn > 0) !== day;   // the ear on the key light's side
      eg.addColorStop(0, ramp(tE, lit ? 0.4 : 0.3));
      eg.addColorStop(1, ramp(tE, lit ? 1.0 : 0.65));
      g.fillStyle = eg;
      g.fillRect(PX(ax, ay) - u * 0.2, PY(ax, ay) - u * 0.1, u * 0.4, u * 0.7);
      eg = g.createLinearGradient(PX(ax, ay), PY(ax, ay), PX(bx, by), PY(bx, by));
      eg.addColorStop(0, 'rgba(0,0,0,0)');
      eg.addColorStop(0.15, 'rgba(0,0,0,0)');
      eg.addColorStop(1, 'rgba(0,0,0,0.35)');
      g.fillStyle = eg;
      g.fillRect(PX(ax, ay) - u * 0.2, PY(ax, ay) - u * 0.1, u * 0.4, u * 0.7);
      g.restore();
      for (let pass = 0; pass < 3; pass++) {
        const ne = Math.round(u * u * 0.06);
        for (let i = 0; i < ne; i++) {
          const t = rnd() * 1.03 - 0.08, side = rnd() * 2 - 1;
          const x = lerp(ax, bx, t) - oy * side * wd(t), y = lerp(ay, by, t) + ox * side * wd(t);
          const wave = Math.sin(t * 9 + side * 1.4 + sgn);
          let [s, c] = headShade(Hl, sgn * 0.5 + side * 0.4 * sgn, 0.3 - t * 0.5, 0.7);
          s = s * (0.45 + pass * 0.05) + 0.06 * wave + (rnd() - 0.5) * 0.05;
          c *= 0.3;
          const col = side * sgn > 0.8 && t > 0.1 && t < 0.6 && rnd() < 0.08 ? rampTint(tT, s + 0.1, cool, c) : rampTint(tE, s, cool, c);
          // Towards the tip the ear's feathering hangs loose, in longer, wavier locks.
          const tip = smoothstep(0.6, 0.95, t);
          const len = 0.05 + rnd() * 0.04 + tip * 0.06, b = 0.18 * wave + tip * (rnd() - 0.5) * 0.6;
          const a1 = ang + 0.14 * wave + (rnd() - 0.5) * (0.14 + tip * 0.5);
          const x1 = x + Math.cos(a1) * len, y1 = y + Math.sin(a1) * len;
          addStrand(m, col, PX(x, y), PY(x, y), PX(x1, y1), PY(x1, y1), b);
        }
        flushStrands(g, m, Math.max(0.45, u * [0.011, 0.007, 0.0045][pass]), 0.55);
      }
      // The sheens: two soft crescents across the ear, where its waves turn to the light, and
      // none at the tip, which hangs in its own shade.
      g.save();
      g.lineCap = 'round';
      const sheen = day ? 'rgba(205,210,220,' : (sgn > 0 ? 'rgba(210,150,100,' : 'rgba(130,150,190,');
      for (let k = 0; k < 2; k++) {
        const t0 = 0.2 + k * 0.36;
        // Only the stroke's blurred shadow lands (as in blurFill), so the sheen has no edge.
        g.strokeStyle = '#000';
        g.shadowColor = sheen + ((sgn > 0) !== day ? 0.15 : 0.09) * (1 - k * 0.25) + ')';
        g.shadowBlur = u * 0.04 * dpr;
        g.shadowOffsetX = OFF * dpr;
        g.lineWidth = u * 0.045;
        g.beginPath();
        for (let j = 0; j <= 6; j++) {
          const side = -0.7 + j * 0.23, t = t0 - side * sgn * 0.1 + side * side * 0.08;
          const x = lerp(ax, bx, t) - oy * side * wd(t), y = lerp(ay, by, t) + ox * side * wd(t);
          if (j === 0) g.moveTo(PX(x, y) - OFF, PY(x, y)); else g.lineTo(PX(x, y) - OFF, PY(x, y));
        }
        g.stroke();
      }
      g.restore();
    }

    // The eyes: big, round and dark, set wide, each with the fire's catchlight and a cool one
    // from the window, in their ring of black.
    for (const sgn of [-1, 1]) {
      const ex = sgn * 0.1, ey = -0.03, r = 0.042;
      const X = PX(ex, ey), Y = PY(ex, ey), R = r * u;
      g.fillStyle = '#050405';
      g.beginPath();
      g.ellipse(X, Y, R * 1.22, R * 1.12, rot, 0, TAU);
      g.fill();
      let gr = g.createRadialGradient(X - R * 0.1, Y + R * 0.15, 0, X, Y, R);
      gr.addColorStop(0, day ? '#5a3420' : '#4a2814');
      gr.addColorStop(0.55, '#2a160c');
      gr.addColorStop(1, '#0c0605');
      g.fillStyle = gr;
      g.beginPath();
      g.arc(X, Y, R, 0, TAU);
      g.fill();
      g.fillStyle = '#030202';
      g.beginPath();
      g.arc(X, Y, R * 0.55, 0, TAU);
      g.fill();
      // The upper lid's shade over the eye, so it sits in the head and does not float on it.
      gr = g.createLinearGradient(0, Y - R, 0, Y);
      gr.addColorStop(0, 'rgba(0,0,0,0.55)');
      gr.addColorStop(1, 'rgba(0,0,0,0)');
      g.fillStyle = gr;
      g.beginPath();
      g.arc(X, Y, R, 0, TAU);
      g.fill();
      const main = day ? -1 : 1;
      g.fillStyle = day ? 'rgba(255,255,255,0.95)' : 'rgba(255,236,200,0.95)';
      g.beginPath();
      g.arc(X + main * R * 0.35, Y - R * 0.32, Math.max(0.7, R * 0.26), 0, TAU);
      g.fill();
      g.fillStyle = day ? 'rgba(255,230,200,0.6)' : 'rgba(170,200,255,0.55)';
      g.beginPath();
      g.arc(X - main * R * 0.42, Y - R * 0.28, Math.max(0.5, R * 0.12), 0, TAU);
      g.fill();
      // The wet line of the lower lid.
      g.strokeStyle = day ? 'rgba(255,240,225,0.35)' : 'rgba(255,200,150,0.3)';
      g.lineWidth = Math.max(0.4, R * 0.12);
      g.beginPath();
      g.arc(X, Y, R * 1.02, 0.35, Math.PI - 0.35);
      g.stroke();
    }

    // The nose: big and black, with its nostrils and a moist highlight; the mouth; whiskers.
    const NX = PX(0, 0.072), NY = PY(0, 0.072), nw = 0.06 * u, nh = 0.043 * u;
    let gr = g.createRadialGradient(NX + nw * 0.15, NY - nh * 0.5, 0, NX, NY, nw * 1.1);
    gr.addColorStop(0, day ? '#3a3634' : '#2e2420');
    gr.addColorStop(0.6, '#0d0a09');
    gr.addColorStop(1, '#050404');
    g.fillStyle = gr;
    g.beginPath();
    g.moveTo(NX - nw, NY - nh * 0.55);
    g.quadraticCurveTo(NX, NY - nh * 1.35, NX + nw, NY - nh * 0.55);
    g.quadraticCurveTo(NX + nw * 1.08, NY + nh * 0.55, NX + nw * 0.3, NY + nh * 0.95);
    g.quadraticCurveTo(NX, NY + nh * 1.25, NX - nw * 0.3, NY + nh * 0.95);
    g.quadraticCurveTo(NX - nw * 1.08, NY + nh * 0.55, NX - nw, NY - nh * 0.55);
    g.fill();
    g.fillStyle = '#000000';
    for (const sgn of [-1, 1]) {
      g.beginPath();
      g.ellipse(NX + sgn * nw * 0.45, NY + nh * 0.25, nw * 0.22, nh * 0.22, sgn * 0.5, 0, TAU);
      g.fill();
    }
    g.fillStyle = day ? 'rgba(255,255,255,0.7)' : 'rgba(255,225,185,0.65)';
    g.beginPath();
    g.ellipse(NX + (day ? -1 : 1) * nw * 0.25, NY - nh * 0.55, nw * 0.28, nh * 0.16, 0, 0, TAU);
    g.fill();
    g.strokeStyle = 'rgba(25,15,12,0.7)';
    g.lineWidth = Math.max(0.5, u * 0.005);
    g.beginPath();
    g.moveTo(PX(0, 0.118), PY(0, 0.118));
    g.lineTo(PX(0, 0.145), PY(0, 0.145));
    g.moveTo(PX(-0.055, 0.158), PY(-0.055, 0.158));
    g.quadraticCurveTo(PX(-0.02, 0.165), PY(-0.02, 0.165), PX(0, 0.145), PY(0, 0.145));
    g.quadraticCurveTo(PX(0.02, 0.165), PY(0.02, 0.165), PX(0.055, 0.158), PY(0.055, 0.158));
    g.stroke();
    g.strokeStyle = day ? 'rgba(255,255,255,0.3)' : 'rgba(255,230,200,0.22)';
    g.lineWidth = Math.max(0.3, u * 0.003);
    g.beginPath();
    for (const sgn of [-1, 1]) {
      for (let k = 0; k < 4; k++) {
        const sx = sgn * (0.07 + k * 0.006), sy = 0.1 + k * 0.012;
        g.moveTo(PX(sx, sy), PY(sx, sy));
        g.quadraticCurveTo(PX(sx + sgn * 0.05, sy + 0.006 + k * 0.006), PY(sx + sgn * 0.05, sy + 0.006 + k * 0.006),
          PX(sx + sgn * 0.09, sy + 0.025 + k * 0.015), PY(sx + sgn * 0.09, sy + 0.025 + k * 0.015));
      }
    }
    g.stroke();
  }

  /* The fire's rim light on the bed and the dog, painted once and drawn live, additively, so it
     breathes with the flicker: along the bed's rim facing the stove, the right side of the dog's
     head and ear, and the top of the dog's back. Each goes in its own layer, drawn just above what
     it lights: the bed's under the dog, the back's with the breathing body. Only the blurred glow
     of each stroke is kept (as in blurFill), so the light has no hard line in it. */
  function paintRim(g, L, dpr, which) {
    const u = L.bu;
    g.lineCap = 'round';
    g.lineJoin = 'round';
    const stroke = (pts, a, w) => {
      g.save();
      g.strokeStyle = '#000';
      g.shadowColor = 'rgba(255,160,85,' + a + ')';
      g.shadowBlur = u * 0.025 * dpr;
      g.shadowOffsetX = OFF * dpr;
      g.translate(-OFF, 0);
      g.lineWidth = u * w;
      g.beginPath();
      for (let i = 0; i < pts.length; i += 2) {
        if (i === 0) g.moveTo(pts[i] * u, pts[i + 1] * u); else g.lineTo(pts[i] * u, pts[i + 1] * u);
      }
      g.stroke();
      g.restore();
    };
    const arc = (cx, cy, rx, ry, a0, a1, tilt) => {
      const pts = [], ct = Math.cos(tilt || 0), st = Math.sin(tilt || 0);
      for (let i = 0; i <= 24; i++) {
        const a = lerp(a0, a1, i / 24), x = rx * Math.cos(a), y = ry * Math.sin(a);
        pts.push(cx + x * ct - y * st, cy + x * st + y * ct);
      }
      return pts;
    };
    if (which === 'body') {
      // Along the ridge of the back, strongest towards the hip, which is nearest the fire.
      const back = [];
      for (let i = 0; i <= 20; i++) { const x = lerp(-0.2, 0.58, i / 20); back.push(x, dogTop(x) + 0.03); }
      stroke(back, 0.55, 0.03);
      stroke(back.slice(20), 0.5, 0.035);
      return;
    }
    // The bed's back rim, brightest towards the right where it faces the stove most squarely.
    const rimTop = [];
    for (let i = 0; i <= 30; i++) {
      const th = lerp(Math.PI * 1.05, Math.PI * 1.98, i / 30);
      rimTop.push(RING * Math.cos(th), RING * Math.sin(th) * DS - (TUBE_H + TUBE * 0.95) * DC);
    }
    if (which === 'bed') {
      stroke(rimTop, 0.45, 0.06);
      stroke(rimTop.slice(30), 0.5, 0.05);
      return;
    }
    // The head's right side and the outer edge of the right ear (head-local, as in paintDogHead).
    const hx = HEAD.x, hy = HEAD.y, tilt = HEAD.tilt, ct = Math.cos(tilt) * HEAD.s, st = Math.sin(tilt) * HEAD.s;
    const H = (pts) => {
      const out = [];
      for (let i = 0; i < pts.length; i += 2) out.push(hx + pts[i] * ct - pts[i + 1] * st, hy + pts[i] * st + pts[i + 1] * ct);
      return out;
    };
    stroke(H(arc(0, 0, 0.25, 0.21, -1.45, -0.15)), 0.6, 0.025);
    const ax = 0.2, ay = -0.19, bx = 0.3, by = 0.36, ang = Math.atan2(by - ay, bx - ax);
    const ox = Math.cos(ang), oy = Math.sin(ang), ear = [];
    for (let i = 0; i <= 16; i++) {
      const t = i / 16 * 0.9, wd = earWidth(t);
      ear.push(lerp(ax, bx, t) + oy * wd * 0.85, lerp(ay, by, t) - ox * wd * 0.85);
    }
    stroke(H(ear), 0.55, 0.025);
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
    // Warm on the side facing the fire (the right).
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

  // One tongue of flame, its root at the bottom centre of the sprite (at 94% of its height). The
  // three variants lean differently, so neighbouring tongues do not look stamped.
  function paintTongue(c, w, h, dpr, v) {
    const g = c.getContext('2d');
    if (!g) return;
    g.setTransform(dpr, 0, 0, dpr, 0, 0);
    const by = h * 0.94, cx0 = w / 2;
    const rnd = mulberry32(400 + v * 17);
    // A turbulent outline: the tongue's half-width along its height, its spine bent by a few
    // sines of different scales, and its edges torn by more; some variants fork near the top.
    const p1 = rnd() * TAU, p2 = rnd() * TAU, p3 = rnd() * TAU;
    const lean = (rnd() - 0.5) * 0.3 * w;
    const spine = (t) => cx0 + lean * t * t + w * (0.07 * Math.sin(t * 5 + p1) + 0.03 * Math.sin(t * 13 + p2)) * t;
    const half = (t, side) => {
      const base = Math.pow(Math.sin(Math.PI * Math.min(1, (1 - t) * 0.92 + 0.08)), 0.75) * (1 - t * 0.55);
      const torn = 1 + 0.2 * Math.sin(t * 19 + p3 + side * 2) + 0.12 * Math.sin(t * 37 + side * 5 + p1) + 0.07 * Math.sin(t * 61 + side * 3 + p2) * t;
      return base * torn;
    };
    const fork = v % 2 === 1;
    const shape = (s, ww) => {
      g.beginPath();
      const n = 28;
      for (let i = 0; i <= n; i++) {
        const t = i / n;
        const x = spine(t * s) + half(t, 1) * ww * 0.5, y = by - h * 0.92 * s * t;
        if (i === 0) g.moveTo(x, y); else g.lineTo(x, y);
      }
      for (let i = n; i >= 0; i--) {
        const t = i / n;
        g.lineTo(spine(t * s) - half(t, -1) * ww * 0.5, by - h * 0.92 * s * t);
      }
      g.closePath();
      if (fork) {
        // A second, smaller tongue licking up from the side.
        const ox = (v % 4 === 1 ? -0.2 : 0.2) * w;
        for (let i = 0; i <= n; i++) {
          const t = i / n;
          const x = spine(t * s * 0.6) + ox * (0.3 + t) + half(t, 1) * ww * 0.25, y = by - h * 0.12 - h * 0.55 * s * t;
          if (i === 0) g.moveTo(x, y); else g.lineTo(x, y);
        }
        for (let i = n; i >= 0; i--) {
          const t = i / n;
          g.lineTo(spine(t * s * 0.6) + ox * (0.3 + t) - half(t, -1) * ww * 0.25, by - h * 0.12 - h * 0.55 * s * t);
        }
        g.closePath();
      }
    };
    // A flame is translucent gas, so it is built from the outside in: a wide dim skin of deep
    // red, torn at its edge and cooler there, a glowing orange body, a yellow core, and a near
    // white heart just above the root, where it is hottest. Each is a smaller version of the
    // outline, and the lower ones show through the upper.
    g.save();
    g.shadowColor = 'rgba(255,110,30,0.7)';
    g.shadowBlur = w * 0.22 * dpr;
    shape(1, w * 0.84);
    g.fillStyle = 'rgba(200,60,15,0.3)';
    g.fill();
    g.restore();
    shape(1, w * 0.84);
    g.strokeStyle = 'rgba(170,40,10,0.12)';
    g.lineWidth = Math.max(0.5, w * 0.012);
    g.stroke();
    let gr = g.createLinearGradient(0, by, 0, by - h * 0.9);
    gr.addColorStop(0, 'rgba(255,200,90,0.9)');
    gr.addColorStop(0.4, 'rgba(255,140,40,0.8)');
    gr.addColorStop(0.75, 'rgba(230,90,25,0.5)');
    gr.addColorStop(1, 'rgba(180,50,15,0)');
    shape(0.94, w * 0.7);
    g.fillStyle = gr;
    g.fill();
    gr = g.createLinearGradient(0, by, 0, by - h * 0.8);
    gr.addColorStop(0, '#fff2c4');
    gr.addColorStop(0.3, '#ffc85a');
    gr.addColorStop(0.65, 'rgba(255,130,35,0.7)');
    gr.addColorStop(1, 'rgba(220,70,20,0)');
    shape(0.8, w * 0.52);
    g.fillStyle = gr;
    g.fill();
    gr = g.createRadialGradient(cx0, by - h * 0.14, 0, cx0, by - h * 0.14, h * 0.34);
    gr.addColorStop(0, 'rgba(255,253,240,0.95)');
    gr.addColorStop(0.5, 'rgba(255,240,190,0.6)');
    gr.addColorStop(1, 'rgba(255,230,160,0)');
    shape(0.48, w * 0.4);
    g.fillStyle = gr;
    g.fill();
  }

  // The bright spots of the ember bed alone, on nothing, so they can pulse over the painted embers.
  function paintEmbers(c, w, h, dpr) {
    const g = c.getContext('2d');
    if (!g) return;
    g.setTransform(dpr, 0, 0, dpr, 0, 0);
    const rnd = mulberry32(919);
    for (let i = 0; i < 34; i++) {
      const x = rnd() * w, y = h * (0.2 + rnd() * 0.7), r = h * (0.08 + rnd() * 0.18);
      const rg = g.createRadialGradient(x, y, 0, x, y, r);
      rg.addColorStop(0, rnd() < 0.4 ? 'rgba(255,220,140,0.95)' : 'rgba(255,150,60,0.85)');
      rg.addColorStop(1, 'rgba(255,90,20,0)');
      g.fillStyle = rg;
      g.fillRect(x - r, y - r, r * 2, r * 2);
    }
  }

  function paintHalo(c) {
    const g = c.getContext('2d');
    if (!g) return;
    const s = c.width, h = s / 2;
    const rg = g.createRadialGradient(h, h, 0, h, h, h);
    rg.addColorStop(0, 'rgba(255,214,150,0.6)');
    rg.addColorStop(0.14, 'rgba(242,170,100,0.32)');
    rg.addColorStop(0.32, 'rgba(230,140,70,0.12)');
    rg.addColorStop(0.65, 'rgba(230,140,70,0.04)');
    rg.addColorStop(1, 'rgba(230,140,70,0)');
    g.fillStyle = rg;
    g.fillRect(0, 0, s, s);
  }

  // The window as it reflects in the coffee: four soft bright panes about a cross, squashed flat
  // by the surface seen from above. The bars are kept to whole pixels so the cross survives the
  // blur in a sprite only a few pixels tall.
  function paintWinRefl(c, dpr) {
    const g = c.getContext('2d');
    if (!g) return;
    const w = c.width / dpr, h = c.height / dpr;
    g.setTransform(dpr, 0, 0, dpr, 0, 0);
    g.shadowColor = 'rgba(255,241,222,1)';
    g.shadowBlur = h * 0.25 * dpr;
    g.fillStyle = 'rgba(255,241,222,0.9)';
    const px = w * 0.15, py = h * 0.22, pw = w * 0.7, ph = h * 0.56;
    const vb = Math.max(1, w * 0.03), hb = Math.max(1, h * 0.06);
    const cw = (pw - vb) / 2, ch = (ph - hb) / 2;
    g.fillRect(px, py, cw, ch);
    g.fillRect(px + cw + vb, py, cw, ch);
    g.fillRect(px, py + ch + hb, cw, ch);
    g.fillRect(px + cw + vb, py + ch + hb, cw, ch);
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
      g.strokeStyle = rnd() < 0.7 ? P.crema : '#5a3c24';
      g.globalAlpha = 0.07 + rnd() * 0.22;
      g.lineWidth = D * (0.003 + rnd() * 0.012);
      g.stroke();
    }
    g.globalAlpha = 1;
    // Crema gathers against the wall of the cup.
    const rg = g.createRadialGradient(h, h, h * 0.72, h, h, h);
    rg.addColorStop(0, rgba(P.crema, 0));
    rg.addColorStop(0.75, rgba(P.crema, 0.12));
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
      const bedBack = [makeCanvas(1, 1), makeCanvas(1, 1)];
      const dogBody = [makeCanvas(1, 1), makeCanvas(1, 1)];
      const bedFront = [makeCanvas(1, 1), makeCanvas(1, 1)];
      const glassRefl = [makeCanvas(1, 1), makeCanvas(1, 1)];
      const rimBed = makeCanvas(1, 1), rimBody = makeCanvas(1, 1), rimHead = makeCanvas(1, 1);
      const steamSprite = makeCanvas(96, 96);
      const flakeSprite = makeCanvas(32, 32);
      const moteSprite = makeCanvas(32, 32);
      const reflSprite = makeCanvas(32, 32);
      const haloSprite = makeCanvas(64, 64);
      const TV = 6;   // tongue variants
      const tongue = [];
      for (let v = 0; v < TV; v++) tongue.push(makeCanvas(1, 1));
      const emberSprite = makeCanvas(1, 1);
      const shadowSprite = makeCanvas(1, 1);
      const winReflSprite = makeCanvas(1, 1);
      const cremaSprite = makeCanvas(1, 1);
      paintSteamSprite(steamSprite);
      paintDot(flakeSprite, 'rgba(235,242,255,0.95)', 'rgba(220,230,250,0.35)');
      paintDot(moteSprite, 'rgba(255,240,210,1)', 'rgba(255,220,170,0.4)');
      paintDot(reflSprite, 'rgba(255,238,205,1)', 'rgba(242,197,139,0.55)');
      paintHalo(haloSprite);
      const grain = makeGrain(4242);

      let W = 0, H = 0, dpr = 1, L = null, ready = false, built = false;
      let cupBX = 0, cupBY = 0, dogBX = 0, dogBY = 0, shW = 0, shH = 0, shOX = 0, shOY = 0, grBX = 0, grBY = 0;
      let tgW = 0, tgH = 0, emW = 0, emH = 0, wrW = 0, wrH = 0;
      let glassPath = null, sidePath = null, betweenPath = null;
      // Cached gradients (created per layout, reused every frame).
      let glowGrad = null, poolGrad = null, boxGrad = null, sideGrad = null;
      let surfGrad = null, shadeGrad = null, fresnelGrad = null, ringGradN = null, ringGradD = null;

      // Theme mix: k = 0 is the night, 1 the day.
      let k = opts.theme === 'day' ? 1 : 0, kT = k;
      let visible = false, running = false, raf = 0, last = 0, time = 0;

      // Pointer state, eased every frame.
      let px = 0, py = 0, presT = 0, pres = 0, hoverT = 0, hover = 0;

      // Fire state: the flicker shared by the fire's light, and the dog's breath.
      let flick = 0.88, fl = 0.7, I = 0.88, sway = 0, breath = 0;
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

      // The tongues of flame: where along the log each stands, how tall it may grow, and the rates
      // and phases of the slow sines that move it (none faster than about two cycles a second).
      const tgPos = new Float32Array(TONGUES), tgSize = new Float32Array(TONGUES);
      const tgA = new Float32Array(TONGUES), tgB = new Float32Array(TONGUES), tgC = new Float32Array(TONGUES);
      const tgP = new Float32Array(TONGUES), tgQ = new Float32Array(TONGUES), tgR = new Float32Array(TONGUES);

      // Sparks: now and then one rises from the embers and dies before the top of the glass.
      const SPARKS = 6;
      const kx = new Float32Array(SPARKS), ky = new Float32Array(SPARKS), kvx = new Float32Array(SPARKS);
      const kvy = new Float32Array(SPARKS), kage = new Float32Array(SPARKS).fill(-1), klife = new Float32Array(SPARKS);

      const prng = mulberry32(99);
      for (let i = 0; i < FLAKES; i++) {
        fx[i] = prng(); fy[i] = prng();
        const near = prng();
        fs[i] = 0.6 + near * near * 2.4;
        fv[i] = 0.025 + near * 0.07;
        fp[i] = prng() * TAU;
        fa[i] = 0.25 + prng() * 0.5;
      }
      for (let i = 0; i < TONGUES; i++) {
        tgPos[i] = 0.08 + 0.86 * ((i + 0.2 + prng() * 0.6) / TONGUES);
        tgSize[i] = 0.55 + 0.45 * Math.sin(Math.PI * tgPos[i]) + prng() * 0.2;
        tgA[i] = 2.6 + prng() * 3.4;      // 0.4 to 1 Hz
        tgB[i] = 6.5 + prng() * 5;        // 1 to 1.8 Hz
        tgC[i] = 1.2 + prng() * 2.2;
        tgP[i] = prng() * TAU; tgQ[i] = prng() * TAU; tgR[i] = prng() * TAU;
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

      // The fire's flicker: a few slow sines, a smoothed random walk, and now and then a soft gust
      // of draught. Nothing faster than about one and a half cycles a second, so the light in the
      // room breathes rather than strobes.
      function stepFlicker(dt) {
        fTimer -= dt;
        if (fTimer <= 0) { fTarget = Math.random() * 2 - 1; fTimer = 0.25 + Math.random() * 0.7; }
        fN += (fTarget - fN) * (1 - Math.exp(-dt * 2.5));
        if (gust < 0.05 && Math.random() < dt * 0.05) gust = 1;
        gust *= Math.exp(-dt * 1.4);
        const t = time;
        const f = 0.86 + 0.05 * Math.sin(t * 1.31) + 0.035 * Math.sin(t * 2.73 + 1.3) + 0.02 * Math.sin(t * 6.1 + 0.4) +
          0.045 * fN + 0.08 * gust * (0.6 + 0.4 * Math.sin(t * 8.5));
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
        const e = 1 - Math.exp(-dt * 2.2);
        hover += (hoverT - hover) * e;
        pres += (presT - pres) * e;
        stepFlicker(dt);
        I = flick;
        // A sleeping breath: a slow rise, a slower fall, and a little rest at the bottom.
        const ph = (time / BREATH_S) % 1;
        breath = ph < 0.4 ? smoothstep(0, 0.4, ph) : 1 - smoothstep(0.4, 0.92, ph);
        stepSteam(dt);
        stepFlakes(dt, ke);
        const fw = L.fx1 - L.fx0, fh = L.fy1 - L.fy0;
        for (let j = 0; j < SPARKS; j++) {
          if (kage[j] < 0) {
            if (Math.random() < dt * 0.12 * (1 + gust * 4)) {
              kage[j] = 0; klife[j] = 0.7 + Math.random() * 0.9;
              kx[j] = L.fx0 + fw * (0.2 + Math.random() * 0.6); ky[j] = L.fy0 + fh * 0.75;
              kvx[j] = (Math.random() - 0.5) * fw * 0.3; kvy[j] = -fh * (0.45 + Math.random() * 0.4);
            }
            continue;
          }
          kage[j] += dt;
          if (kage[j] > klife[j]) { kage[j] = -1; continue; }
          kvx[j] += (Math.random() - 0.5) * fw * 2 * dt;
          kx[j] += kvx[j] * dt; ky[j] += kvy[j] * dt;
        }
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
        // The crema is only a faint film: black coffee against the white cup is the point.
        const ca = dk * (0.12 + 0.1 * I) + ke * 0.25;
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
        // Fresnel: a dark liquid turns mirror-like towards its edge, where we see it at a slant.
        ctx.globalAlpha = dk + ke * 1.3;
        ctx.fillStyle = fresnelGrad;
        ctx.fill();
        ctx.globalAlpha = 1;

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

        // Reflections, in screen space: the stove's glass by night, the window by day.
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
        ctx.globalCompositeOperation = 'lighter';
        if (dk > 0.01) {
          const lx = sr * 0.42, ly = -sr * 0.52;
          const w = wave(lx, ly);
          const rw = R * 0.16 * (0.9 + 0.2 * fl), rh = R * 0.07 * (0.85 + 0.3 * fl);
          ctx.globalAlpha = clamp(dk * (0.4 + 0.45 * fl) * (1 - Math.abs(w) * 0.4), 0, 1);
          ctx.drawImage(reflSprite, cx + lx - rw / 2, cy + ly * q - rh / 2 + w * R * 0.04, rw, rh);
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

      // The fire behind the glass: the firebox breathing with the flames, embers pulsing in three
      // slow patches, and the tongues of flame, each swelling and leaning on its own slow sines. By
      // day it burns low: smaller flames over brighter embers.
      function drawFire(ke) {
        const lvl = lerp(1, 0.42, ke);
        const fw = L.fx1 - L.fx0, fh = L.fy1 - L.fy0;
        ctx.save();
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
        ctx.clip(glassPath);
        ctx.globalCompositeOperation = 'lighter';
        ctx.globalAlpha = lerp(0.3 + 0.4 * fl, 0.15 + 0.2 * fl, ke);
        ctx.fillStyle = boxGrad;
        ctx.fillRect(L.fx0 - 4, L.fy0 - fh * 0.2, fw + 8, fh * 1.4);
        const ex = L.fx0, ey = L.fy0 + fh * 0.76, ew = fw / 3;
        for (let j = 0; j < 3; j++) {
          const p = 0.5 + 0.35 * Math.sin(time * (0.55 + 0.21 * j) + j * 2.1) + 0.15 * Math.sin(time * 1.4 + j * 4.2);
          ctx.globalAlpha = clamp((0.45 + 0.45 * ke) * (0.4 + 0.6 * p) * (0.85 + 0.15 * fl), 0, 1);
          ctx.drawImage(emberSprite, j * emberSprite.width / 3, 0, emberSprite.width / 3, emberSprite.height,
            ex + j * ew, ey, ew, emH);
        }
        const t = time;
        for (let i = 0; i < TONGUES; i++) {
          const n = 0.5 + 0.3 * Math.sin(t * tgA[i] + tgP[i]) + 0.17 * Math.sin(t * tgB[i] + tgQ[i]) + 0.1 * fN;
          const hgt = tgH * lvl * tgSize[i] * (0.45 + 0.65 * n) * (0.9 + 0.2 * fl);
          if (hgt < 1.5) continue;
          const wid = tgW * (0.75 + 0.35 * tgSize[i]) * (0.9 + 0.25 * (1 - n)) * (0.75 + 0.25 * lvl);
          const lean = 0.22 * Math.sin(t * tgC[i] + tgR[i]) + sway * 2.5;
          const pos = tgPos[i];
          // The tongue's root: on top of the log, which rises to the right across the box.
          const bx = L.fx0 + fw * pos, by = L.fy0 + fh * (0.82 - 0.22 * pos) - fh * 0.06;
          ctx.setTransform(dpr * wid / tgW, 0, dpr * lean, dpr * hgt / tgH, dpr * bx, dpr * by);
          // The tongue slowly melts from one torn shape into the next, as a flame re-forms.
          const al = clamp((0.6 + 0.4 * n) * (0.6 + 0.4 * lvl), 0, 1);
          const ph = t * 0.4 + tgP[i], i0 = ph | 0, f = ph - i0;
          ctx.globalAlpha = al * (1 - f);
          ctx.drawImage(tongue[(i + i0) % TV], -tgW / 2, -tgH * 0.94, tgW, tgH);
          ctx.globalAlpha = al * f;
          ctx.drawImage(tongue[(i + i0 + 1) % TV], -tgW / 2, -tgH * 0.94, tgW, tgH);
        }
        // Sparks.
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
        for (let j = 0; j < SPARKS; j++) {
          if (kage[j] < 0) continue;
          const a = kage[j] / klife[j], sz = L.stR * 0.035 * (1 - a * 0.5);
          ctx.globalAlpha = clamp((1 - a) * 1.2, 0, 1);
          ctx.drawImage(reflSprite, kx[j] - sz, ky[j] - sz, sz * 2, sz * 2);
        }
        ctx.restore();
        // The flank glass, glowing with the same fire.
        ctx.save();
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
        ctx.clip(sidePath);
        ctx.globalCompositeOperation = 'lighter';
        ctx.globalAlpha = lerp(0.25 + 0.35 * fl, 0.12 + 0.15 * fl, ke);
        ctx.fillStyle = sideGrad;
        ctx.fillRect(L.stX + L.stR * L.su0 - 2, L.glTop - 4, L.stR * (L.su1 - L.su0) + 4, L.glBot - L.glTop + L.ryBase + 8);
        ctx.restore();
      }

      // A rim-light layer, drawn only over the band (in units of the bed's radius) where it has light.
      function drawRim(cv, x0, y0, x1, y1) {
        const u = L.bu, ox = L.bx * dpr - dogBX, oy = L.by * dpr - dogBY;
        const sx = Math.max(0, Math.floor(ox + x0 * u * dpr)), sy = Math.max(0, Math.floor(oy + y0 * u * dpr));
        const sw = Math.min(cv.width - sx, Math.ceil((x1 - x0) * u * dpr)), sh = Math.min(cv.height - sy, Math.ceil((y1 - y0) * u * dpr));
        if (sw > 0 && sh > 0) ctx.drawImage(cv, sx, sy, sw, sh, dogBX + sx, dogBY + sy, sw, sh);
      }

      function drawLayer(pair, bx, by, ke) {
        if (ke < 0.999) { ctx.globalAlpha = 1; ctx.drawImage(pair[0], bx, by); }
        if (ke > 0.001) { ctx.globalAlpha = ke; ctx.drawImage(pair[1], bx, by); }
        ctx.globalAlpha = 1;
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
          ctx.clip(betweenPath);
          const gw = L.x1 - L.x0, gh = L.y1 - L.y0, sc = W / 520;
          for (let i = 0; i < FLAKES; i++) {
            const s = fs[i] * sc * 2.2;
            ctx.globalAlpha = fa[i] * dk;
            ctx.drawImage(flakeSprite, L.x0 + fx[i] * gw - s, L.y0 + fy[i] * gh - s, s * 2, s * 2);
          }
          ctx.restore();
        }

        drawFire(ke);
        // The room in the glass, over the flames.
        ctx.setTransform(1, 0, 0, 1, 0, 0);
        drawLayer(glassRefl, grBX, grBY, ke);
        // The glass's light spilling over the iron round it.
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
        ctx.globalCompositeOperation = 'lighter';
        // One sprite does both: its bright core is the glass's light on the iron, its long tail
        // the camera's bloom round the brightest thing in the picture.
        const hw = (L.fx1 - L.fx0) * 2.6, hh = (L.fy1 - L.fy0) * 1.9;
        ctx.globalAlpha = dk * (0.32 + 0.3 * fl) + ke * (0.1 + 0.08 * fl);
        ctx.drawImage(haloSprite, L.gcx - hw, L.gcy + (L.fy1 - L.fy0) * 0.08 - hh, hw * 2, hh * 2);
        // The fire's long, soft reflection in the table's satin oil, near its far right end.
        ctx.globalAlpha = dk * (0.08 + 0.14 * fl);
        ctx.drawImage(reflSprite, L.tbx - W * 0.1, L.tableY + (H - L.tableY) * 0.03, W * 0.05, (H - L.tableY) * 0.3);
        ctx.globalCompositeOperation = 'source-over';
        ctx.globalAlpha = 1;

        // The bed and the sleeping dog. The body is lifted by its breath about the bed's floor, so
        // the back rises and falls; the head on the rim stays where it is.
        ctx.setTransform(1, 0, 0, 1, 0, 0);
        drawLayer(bedBack, dogBX, dogBY, ke);
        const rimA = dk * (0.4 + 0.5 * fl);   // by day the sun drowns it
        if (rimA > 0.01) {
          ctx.globalCompositeOperation = 'lighter';
          ctx.globalAlpha = rimA;
          drawRim(rimBed, -1.1, -0.95, 1.1, -0.25);
          ctx.globalCompositeOperation = 'source-over';
        }
        const bs = 1 + 0.022 * breath, bsx = 1 + 0.008 * breath;
        const pvx = L.bx * dpr, pvy = (L.by - L.bu * 0.12) * dpr;
        ctx.setTransform(bsx, 0, 0, bs, pvx * (1 - bsx), pvy * (1 - bs));
        drawLayer(dogBody, dogBX, dogBY, ke);
        if (rimA > 0.01) {
          ctx.globalCompositeOperation = 'lighter';
          ctx.globalAlpha = rimA;
          drawRim(rimBody, -0.6, -0.85, 0.75, -0.3);
          ctx.globalCompositeOperation = 'source-over';
        }
        ctx.setTransform(1, 0, 0, 1, 0, 0);
        drawLayer(bedFront, dogBX, dogBY, ke);
        if (rimA > 0.01) {
          ctx.globalCompositeOperation = 'lighter';
          ctx.globalAlpha = rimA;
          drawRim(rimHead, -0.4, -0.65, 0.4, 0.1);
          ctx.globalCompositeOperation = 'source-over';
          ctx.globalAlpha = 1;
        }
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);

        // The cup's shadow, thrown left and a little towards us by the fire behind on the right.
        if (dk > 0.01) {
          ctx.globalAlpha = dk * (0.4 + 0.3 * fl);
          ctx.drawImage(shadowSprite, L.cx - shOX - sway * R * 0.4, L.baseY - shOY, shW, shH);
        }

        // The cup.
        ctx.setTransform(1, 0, 0, 1, 0, 0);
        drawLayer(cup, cupBX, cupBY, ke);
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);

        drawSurface(ke, dk);

        ctx.globalCompositeOperation = 'lighter';
        if (dk > 0.01) {
          // Firelight on the rim and a glint running down the glaze, on the side facing the stove.
          ctx.globalAlpha = dk * (0.22 + 0.45 * fl);
          ctx.strokeStyle = '#f2c58b';
          ctx.lineWidth = L.lip * 0.55;
          ctx.beginPath();
          ctx.ellipse(L.cx, L.rimY, R - L.lip * 0.5, L.ry - L.lip * 0.16, 0, -1.05, 0.55);
          ctx.stroke();
          ctx.globalAlpha = dk * (0.06 + 0.12 * fl);
          ctx.drawImage(reflSprite, L.cx + R * 0.62, L.rimY + L.Hc * 0.1, R * 0.12, L.Hc * 0.7);
        }
        // The fire's light over the whole room, and the pool of it on the floor, breathing with
        // the flicker. By day the sun drowns the first, and only the pool is worth its cost.
        if (dk > 0.01) {
          ctx.globalAlpha = dk * (0.05 + 0.13 * fl);
          ctx.fillStyle = glowGrad;
          ctx.fillRect(0, 0, W, H);
        }
        const pr = L.S * 0.62, pcy = lerp(L.stBase, H, 0.42);
        ctx.setTransform(dpr, 0, 0, dpr * 0.42, dpr * L.gcx, dpr * pcy);
        ctx.globalAlpha = dk * (0.08 + 0.16 * fl) + ke * (0.02 + 0.04 * fl);
        ctx.fillStyle = poolGrad;
        ctx.fillRect(-pr, -pr, pr * 2, pr * 2);
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);

        // Steam: soft sprites drawn additively, each turned along its motion and stretched with age.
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

      // Paints one per-theme sprite pair whose painters work in px about (ox, oy).
      function paintPair(pair, bx, by, w, h, ox, oy, painter) {
        for (let t = 0; t < 2; t++) {
          const P = t === 0 ? PAL.night : PAL.day;
          pair[t].width = Math.ceil(w * dpr);
          pair[t].height = Math.ceil(h * dpr);
          const g = pair[t].getContext('2d');
          if (g) {
            g.setTransform(dpr, 0, 0, dpr, ox * dpr - bx, oy * dpr - by);
            painter(g, L, P, t === 1, dpr);
          }
        }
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
        paintPair(cup, cupBX, cupBY, L.cupW, L.cupH, 0, 0, paintCup);
        grBX = Math.floor((L.fx0 - 4) * dpr);
        grBY = Math.floor((L.glTop - 4) * dpr);
        paintPair(glassRefl, grBX, grBY, L.fx1 - L.fx0 + 8, L.glBot + L.ryBase - L.glTop + 8, 0, 0, paintGlassRefl);
        dogBX = Math.floor(L.dogX * dpr);
        dogBY = Math.floor(L.dogY * dpr);
        paintPair(bedBack, dogBX, dogBY, L.dogW, L.dogH, L.bx, L.by, paintBedBack);
        paintPair(dogBody, dogBX, dogBY, L.dogW, L.dogH, L.bx, L.by, paintDogBody);
        for (const [cv, which] of [[rimBed, 'bed'], [rimBody, 'body'], [rimHead, 'head']]) {
          cv.width = Math.ceil(L.dogW * dpr);
          cv.height = Math.ceil(L.dogH * dpr);
          const rg = cv.getContext('2d');
          if (rg) {
            rg.setTransform(dpr, 0, 0, dpr, L.bx * dpr - dogBX, L.by * dpr - dogBY);
            paintRim(rg, L, dpr, which);
          }
        }
        paintPair(bedFront, dogBX, dogBY, L.dogW, L.dogH, L.bx, L.by, (g, LL, P, day, d) => {
          paintBedFront(g, LL, P, day, d);
          paintDogHead(g, LL, P, day, d);
        });

        // The night shadow of the cup, cast left by the fire. Origin: the centre of the cup's base.
        shW = R * 3.8; shH = R * 1.5; shOX = R * 3.1; shOY = R * 0.6;
        shadowSprite.width = Math.ceil(shW * dpr);
        shadowSprite.height = Math.ceil(shH * dpr);
        let g = shadowSprite.getContext('2d');
        if (g) {
          g.setTransform(dpr, 0, 0, dpr, 0, 0);
          blurFill(g, dpr, R * 0.2, 'rgba(0,0,0,0.7)', (c) => {
            c.ellipse(shOX - R * 1.25, shOY + R * 0.22, R * 1.5, R * 0.3, -0.12, 0, TAU);
          });
          blurFill(g, dpr, R * 0.08, 'rgba(0,0,0,0.6)', (c) => {
            c.ellipse(shOX - R * 0.2, shOY + R * 0.04, L.Rb * 1.1, L.bRy * 1.1, 0, 0, TAU);
          });
        }

        // The fire's sprites.
        const fw = L.fx1 - L.fx0, fh = L.fy1 - L.fy0;
        tgW = fw * 0.3; tgH = fh * 0.66;
        for (let v = 0; v < TV; v++) {
          tongue[v].width = Math.ceil(tgW * dpr);
          tongue[v].height = Math.ceil(tgH * dpr);
          paintTongue(tongue[v], tgW, tgH, dpr, v);
        }
        emW = fw; emH = fh * 0.24;
        emberSprite.width = Math.ceil(emW * dpr);
        emberSprite.height = Math.ceil(emH * dpr);
        paintEmbers(emberSprite, emW, emH, dpr);
        glassPath = new Path2D();
        cylPanel(glassPath, L, L.gu0, L.gu1, L.glTop, L.glBot, L.stR * 0.17);
        sidePath = new Path2D();
        cylPanel(sidePath, L, L.su0, L.su1, L.glTop, L.glBot, L.stR * 0.04);
        betweenPath = new Path2D();
        viewPath(betweenPath, L);

        wrW = R * 0.5; wrH = R * 0.15;
        winReflSprite.width = Math.ceil(wrW * dpr);
        winReflSprite.height = Math.ceil(wrH * dpr);
        paintWinRefl(winReflSprite, dpr);

        cremaSprite.width = cremaSprite.height = Math.max(16, Math.ceil(L.sRx * 2 * dpr));
        paintCrema(cremaSprite, crema, 7);

        // Gradients reused every frame.
        glowGrad = ctx.createRadialGradient(L.gcx, L.gcy, 0, L.gcx, L.gcy, Math.max(W, H) * 0.85);
        glowGrad.addColorStop(0, 'rgba(255,190,120,0.6)');
        glowGrad.addColorStop(0.22, 'rgba(240,150,80,0.25)');
        glowGrad.addColorStop(1, 'rgba(230,140,70,0)');
        poolGrad = ctx.createRadialGradient(0, 0, 0, 0, 0, L.S * 0.62);
        poolGrad.addColorStop(0, 'rgba(255,190,120,0.6)');
        poolGrad.addColorStop(0.5, 'rgba(240,150,80,0.2)');
        poolGrad.addColorStop(1, 'rgba(230,140,70,0)');
        boxGrad = ctx.createRadialGradient(L.gcx, L.fy0 + fh * 0.8, 0, L.gcx, L.fy0 + fh * 0.7, fh * 0.8);
        boxGrad.addColorStop(0, 'rgba(255,200,110,0.9)');
        boxGrad.addColorStop(0.45, 'rgba(255,120,40,0.4)');
        boxGrad.addColorStop(1, 'rgba(255,90,20,0)');
        sideGrad = ctx.createLinearGradient(0, L.glTop, 0, L.glBot);
        sideGrad.addColorStop(0, 'rgba(255,120,40,0)');
        sideGrad.addColorStop(1, 'rgba(255,170,80,0.7)');
        const sr = L.sRx;
        surfGrad = ctx.createRadialGradient(-sr * 0.15, -sr * 0.3, 0, 0, 0, sr);
        surfGrad.addColorStop(0, '#120b07');
        surfGrad.addColorStop(0.7, '#0a0604');
        surfGrad.addColorStop(0.9, '#1a0f08');
        surfGrad.addColorStop(0.97, '#3a2414');
        surfGrad.addColorStop(1, '#5a3a20');
        fresnelGrad = ctx.createRadialGradient(0, sr * 0.1, sr * 0.55, 0, 0, sr);
        fresnelGrad.addColorStop(0, 'rgba(255,235,210,0)');
        fresnelGrad.addColorStop(0.75, 'rgba(255,235,210,0.03)');
        fresnelGrad.addColorStop(1, 'rgba(255,235,210,0.12)');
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
        I = flick;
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

      // The cup and the air above it; the handle is on the right.
      function inCupArea(x, y) {
        return Math.abs(x - (L.cx + L.R * 0.15)) < L.R * 1.5 && y > L.rimY - L.R * 2.8 && y < L.baseY + L.R * 0.4;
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
        // A tap only makes a ripple; it must not move the point the steam reacts to.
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
