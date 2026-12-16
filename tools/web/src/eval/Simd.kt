/*
 * This file is part of Holt, an UCI chess engine written in Kotlin.
 *
 * Copyright (c) 2026-2026. Frode Bjerkholt <frode.bjerkholt@gmail.com>.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

/*
 * The vector loops of tools/web/holtsimd.wat, which Kotlin/Wasm cannot write: it has no 128-bit vectors. They are
 * imported straight from that module, so a call goes from one WebAssembly module to the other with no JavaScript
 * between. A sum is an address in that module's memory, and a row is the index of its first number in the network's
 * feature weights, as the accumulator counts it.
 */
@file:OptIn(ExperimentalWasmInterop::class)

package no.bjerkholt.frode.holt.eval

import kotlin.wasm.ExperimentalWasmInterop
import kotlin.wasm.WasmImport

@WasmImport("holtsimd", "alloc") internal external fun simdAlloc(bytes: Int): Int

@WasmImport("holtsimd", "setup")
internal external fun simdSetup(hidden: Int, weights: Int, biases: Int, outputWeights: Int, outputBiases: Int)

@WasmImport("holtsimd", "copy") internal external fun simdCopy(to: Int, from: Int)

@WasmImport("holtsimd", "copyBiases") internal external fun simdCopyBiases(to: Int)

@WasmImport("holtsimd", "addRow") internal external fun simdAddRow(sums: Int, row: Int)

@WasmImport("holtsimd", "subtractRow") internal external fun simdSubtractRow(sums: Int, row: Int)

@WasmImport("holtsimd", "addOneRemoveOne")
internal external fun simdAddOneRemoveOne(sums: Int, from: Int, added: Int, removed: Int)

@WasmImport("holtsimd", "addOneRemoveTwo")
internal external fun simdAddOneRemoveTwo(sums: Int, from: Int, added: Int, removed: Int, removedToo: Int)

@WasmImport("holtsimd", "addTwoRemoveTwo")
internal external fun simdAddTwoRemoveTwo(sums: Int, from: Int, added: Int, addedToo: Int, removed: Int, removedToo: Int)

@WasmImport("holtsimd", "evaluate") internal external fun simdEvaluate(own: Int, other: Int, bucket: Int): Int
