/* Holt — the vector loops of the network, tools/web/holtsimd.wat assembled, as the ES module holt.wasm imports them
   from. Its exports are handed on as they are, so the engine's calls into them go straight from one WebAssembly
   module to the other. Its memory holds the network file, which the worker copies in, and every running sum. */
const bytes = await (await fetch(new URL('./holtsimd.wasm', import.meta.url))).arrayBuffer();
const { instance } = await WebAssembly.instantiate(bytes, {});

export const {
  memory, alloc, setup, copy, copyBiases, addRow, subtractRow,
  addOneRemoveOne, addOneRemoveTwo, addTwoRemoveTwo, evaluate,
} = instance.exports;
