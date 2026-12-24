#!/bin/bash
# Builds Holt for the browser: the core, the evaluation and the search compiled to WebAssembly, laid in docs/play/
# beside the page that plays against it.
#
# The sources are copied, patched by patch.py for the few places that are written for the JVM, and compiled with
# the Kotlin compiler IntelliJ IDEA bundles, the only one on the author's machines with a Wasm back end; a Gradle
# module with the wasmJs target would do the same with the compiler Maven Central has. The K2 compiler wants two
# steps, the sources into a klib and the klib into the module, and Binaryen's wasm-opt then makes the module a
# third of the size and half again as fast (brew install binaryen). The network is not built in: the page fetches
# it from docs/play/ by itself, so a network for the web is a file there, not a rebuild. Kotlin/Wasm has no SIMD, so
# the network's sums are added up by holtsimd.wat, written by hand with WebAssembly's 128-bit vectors and assembled
# here with Binaryen's wasm-as (beside wasm-opt, or WASM_AS).
#
#   tools/web/build.sh [path to a kotlinc home] [path to wasm-opt]
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
KOTLINC_HOME="${1:-${KOTLINC_HOME:-$HOME/Applications/IntelliJ IDEA.app/Contents/plugins/Kotlin/kotlinc}}"
WASM_OPT="${2:-${WASM_OPT:-$(command -v wasm-opt || echo /opt/homebrew/bin/wasm-opt)}}"
WASM_AS="${WASM_AS:-$(dirname "$WASM_OPT")/wasm-as}"
OUT="$REPO/docs/play"
WORK="${TMPDIR:-/tmp}/holt-web-build"
STDLIB="$KOTLINC_HOME/lib/kotlin-stdlib-wasm-js.klib"
SRC="$REPO/src/main/kotlin/no/bjerkholt/frode/holt"

[ -f "$STDLIB" ] || { echo "no Wasm standard library at $STDLIB: give the kotlinc home or set KOTLINC_HOME"; exit 1; }
[ -x "$WASM_OPT" ] || { echo "no wasm-opt at $WASM_OPT"; exit 1; }
[ -x "$WASM_AS" ] || { echo "no wasm-as at $WASM_AS"; exit 1; }

export KOTLIN_COMPILER=org.jetbrains.kotlin.cli.js.KotlinWasmCompiler
export JAVA_OPTS="${JAVA_OPTS:--Xmx3g}"
[ -n "$JAVA_HOME" ] && export JAVACMD="$JAVA_HOME/bin/java"

rm -rf "$WORK"
mkdir -p "$WORK/src" "$WORK/klib" "$WORK/out"
cp -R "$SRC/core" "$SRC/eval" "$SRC/search" "$WORK/src/"
mkdir -p "$WORK/src/uci"
cp "$SRC/uci/UciMove.kt" "$WORK/src/uci/"
cp -R "$HERE/src/core" "$HERE/src/syzygy" "$HERE/src/web" "$WORK/src/"
cp "$HERE/src/eval/"*.kt "$WORK/src/eval/"
cp "$SRC/syzygy/Wdl.kt" "$WORK/src/syzygy/"

echo "== patching the copy for Kotlin/Wasm"
python3 -I "$HERE/patch.py" "$WORK/src"

echo "== compiling the sources to a klib"
bash "$KOTLINC_HOME/bin/kotlinc" \
  -Xwasm -Xwasm-target=wasm-js -Xir-produce-klib-file \
  -ir-output-dir "$WORK/klib" -ir-output-name holt \
  -libraries "$STDLIB" \
  $(find "$WORK/src" -name '*.kt') 2>&1 | grep -v '^WARNING\|^Picked up' || true
[ -f "$WORK/klib/holt.klib" ] || { echo "the klib was not written"; exit 1; }

echo "== compiling the klib to WebAssembly"
bash "$KOTLINC_HOME/bin/kotlinc" \
  -Xwasm -Xwasm-target=wasm-js -Xir-produce-js -Xir-dce \
  -Xinclude="$WORK/klib/holt.klib" \
  -ir-output-dir "$WORK/out" -ir-output-name holt \
  -libraries "$STDLIB" 2>&1 | grep -v '^WARNING\|^Picked up' || true
[ -f "$WORK/out/holt.wasm" ] || { echo "the module was not written"; exit 1; }

echo "== optimising with wasm-opt"
mkdir -p "$OUT"
"$WASM_OPT" --enable-gc --enable-reference-types --enable-exception-handling --enable-bulk-memory \
  --enable-nontrapping-float-to-int --enable-mutable-globals --enable-sign-ext --enable-multivalue --enable-simd \
  --enable-tail-call --closed-world --traps-never-happen --type-unfinalizing -O3 --type-ssa --gufa -O3 \
  --type-merging -O3 --type-finalizing "$WORK/out/holt.wasm" -o "$OUT/holt.wasm"
cp "$WORK/out/holt.mjs" "$WORK/out/holt.js-builtins.mjs" "$OUT/"

# The module imports the vector loops as the ES module 'holtsimd'. A page could name that with an import map, but a
# worker has none, so the import is pointed at the file beside it.
grep -q "from 'holtsimd';" "$WORK/out/holt.import-object.mjs" || { echo "the module does not import holtsimd"; exit 1; }
sed "s|from 'holtsimd';|from './holtsimd.mjs';|" "$WORK/out/holt.import-object.mjs" > "$OUT/holt.import-object.mjs"

echo "== assembling holtsimd.wat"
"$WASM_AS" --enable-simd --enable-bulk-memory "$HERE/holtsimd.wat" -o "$WORK/holtsimd.wasm"
"$WASM_OPT" --enable-simd --enable-bulk-memory -O3 "$WORK/holtsimd.wasm" -o "$OUT/holtsimd.wasm"

ls -la "$OUT"/holt.* "$OUT"/holtsimd.*
echo "built from $(git -C "$REPO" log --format=%h -1) into docs/play/"
