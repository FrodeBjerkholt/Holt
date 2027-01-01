/* Holt — the worker that runs the engine. The WebAssembly module searches synchronously, so it lives in a worker
   of its own and the page stays responsive; every finished depth comes back as a message while it thinks.
   Messages in: { cmd: 'init', net, bytes }, { cmd: 'new', fen }, { cmd: 'play', uci }, { cmd: 'undo' },
   { cmd: 'go', millis, depth }, { cmd: 'analyse', token, lines, threat }, { cmd: 'stop' }.
   Messages out: progress, ready, state, info, moved, analysis, error.

   An analysis goes on until the page says otherwise, in slices: each slice is one call into the module, asked
   for one depth more than the last finished, and the next slice is scheduled behind the message queue, so that
   a move or a stop sent meanwhile is seen between two. The module keeps its table between the calls, so a slice
   passes the depths already done quickly and goes on from where the one before was cut off; a depth that does
   not fit one slice is finished over several. A slice is capped at a second and a half while the depths are
   cheap and at three times what the last depth took after that, up to four seconds, which is the longest a move
   waits to be seen; a depth that is not finished in three such slices is where the analysis stays. With threat
   the module gives the other side the move first, so the lines are what it threatens. */

let api = null;

const SLICE_LEAST = 1500;  // the cap on a slice while the depths come quickly
const SLICE_MOST = 4000;   // the cap on a slice deeper down, and so the longest wait before a move is seen
const TRIES = 3;           // how many slices a depth may fail to finish in before the analysis stays where it is
let analysing = null;      // { token, lines, threat, depth, cap, tries, deepest } while an analysis runs

function analyseSlice() {
  const a = analysing;
  if (!a) return;
  const found = JSON.parse(api.analyse(a.cap, a.depth, a.lines, a.threat));
  if (analysing !== a) return;
  if (found.error) {
    analysing = null;
    postMessage({ type: 'analysis', token: a.token, threat: a.threat, error: found.error });
    return;
  }
  if (found.reached > a.deepest) {
    a.deepest = found.reached;
    postMessage({ type: 'analysis', token: a.token, threat: a.threat, analysis: found.analysis });
  }
  if (found.reached >= a.depth) {
    a.depth += 1;
    a.tries = 0;
    a.cap = Math.min(SLICE_MOST, Math.max(SLICE_LEAST, found.analysis.time * 3));
  } else if (++a.tries >= TRIES) {
    analysing = null;
    postMessage({ type: 'analysis', token: a.token, threat: a.threat, done: true });
    return;
  }
  setTimeout(analyseSlice, 0);
}

self.holtReport = (line) => {
  try { postMessage({ type: 'info', info: JSON.parse(line) }); } catch (e) { /* a line that is not JSON is dropped */ }
};

// A server that compresses the file, as GitHub Pages does, gives the length of what it sends, while the bytes read
// here are counted unpacked. The total is then the size the page gives, or nought where it gives none.
async function fetchNetwork(url, size) {
  const res = await fetch(url);
  if (!res.ok) throw new Error('the network could not be fetched: ' + res.status + ' ' + url);
  const packed = res.headers.get('content-encoding');
  const total = (packed ? size : Number(res.headers.get('content-length'))) || 0;
  const reader = res.body.getReader();
  const chunks = [];
  let got = 0;
  let lastTold = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    chunks.push(value);
    got += value.byteLength;
    if (got - lastTold > 1 << 20) {
      lastTold = got;
      postMessage({ type: 'progress', got, total });
    }
  }
  if (got % 4 !== 0) throw new Error('the network file is not a whole number of words: ' + got + ' bytes');
  const bytes = new Uint8Array(got);
  let at = 0;
  for (const c of chunks) { bytes.set(c, at); at += c.byteLength; }
  postMessage({ type: 'progress', got, total: got, fetched: true });
  return new Int32Array(bytes.buffer);
}

async function init(net, size) {
  // The network's sums are added up by holtsimd.wat, out of a copy of the file in its own memory. It is loaded first:
  // a browser without WebAssembly's vectors fails here, before the network has been fetched for nothing.
  const simd = await import('./holtsimd.mjs');
  const words = await fetchNetwork(net, size);
  const base = simd.alloc(words.byteLength);
  new Uint8Array(simd.memory.buffer, base, words.byteLength).set(new Uint8Array(words.buffer));
  const mod = await import('./holt.mjs');
  self.holtNet = words;
  self.holtNetBase = base;
  const shape = mod.loadNetwork();
  self.holtNet = null;
  api = mod;
  postMessage({ type: 'ready', shape });
}

function answer(json, type, extra) {
  const data = JSON.parse(json);
  if (data.error) { postMessage({ type: 'error', message: data.error }); return null; }
  postMessage(Object.assign({ type }, extra || {}, { state: data }));
  return data;
}

onmessage = (e) => {
  const m = e.data || {};
  analysing = null; // whatever comes, the position or the wish has changed
  try {
    switch (m.cmd) {
      case 'analyse':
        analysing = { token: m.token, lines: Math.max(1, m.lines | 0), threat: !!m.threat, depth: 1, cap: SLICE_LEAST, tries: 0, deepest: 0 };
        setTimeout(analyseSlice, 0);
        break;
      case 'stop':
        break;
      case 'init':
        init(m.net, m.bytes).catch((err) => postMessage({ type: 'error', message: String(err && err.message || err), fatal: true }));
        break;
      case 'new':
        answer(api.newGame(m.fen || ''), 'state', { tag: m.tag });
        break;
      case 'play':
        answer(api.play(m.uci), 'state', { tag: m.tag });
        break;
      case 'undo':
        answer(api.undo(), 'state', { tag: m.tag });
        break;
      case 'go': {
        const found = JSON.parse(api.search(m.millis | 0, m.depth | 0));
        if (found.error) { postMessage({ type: 'error', message: found.error }); break; }
        const state = JSON.parse(api.play(found.bestmove));
        if (state.error) { postMessage({ type: 'error', message: state.error }); break; }
        postMessage({ type: 'moved', move: found, state });
        break;
      }
      default:
        postMessage({ type: 'error', message: 'unknown command ' + m.cmd });
    }
  } catch (err) {
    postMessage({ type: 'error', message: String(err && err.message || err) });
  }
};
