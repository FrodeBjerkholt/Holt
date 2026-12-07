/* Holt — the worker that runs the engine. The WebAssembly module searches synchronously, so it lives in a worker
   of its own and the page stays responsive; every finished depth comes back as a message while it thinks.
   Messages in: { cmd: 'init', net }, { cmd: 'new', fen }, { cmd: 'play', uci }, { cmd: 'undo' },
   { cmd: 'go', millis, depth }. Messages out: progress, ready, state, info, moved, error. */

let api = null;

self.holtReport = (line) => {
  try { postMessage({ type: 'info', info: JSON.parse(line) }); } catch (e) { /* a line that is not JSON is dropped */ }
};

async function fetchNetwork(url) {
  const res = await fetch(url);
  if (!res.ok) throw new Error('the network could not be fetched: ' + res.status + ' ' + url);
  const total = Number(res.headers.get('content-length')) || 0;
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
  postMessage({ type: 'progress', got, total: got });
  return new Int32Array(bytes.buffer);
}

async function init(net) {
  const words = await fetchNetwork(net);
  const mod = await import('./holt.mjs');
  self.holtNet = words;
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
  try {
    switch (m.cmd) {
      case 'init':
        init(m.net).catch((err) => postMessage({ type: 'error', message: String(err && err.message || err), fatal: true }));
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
