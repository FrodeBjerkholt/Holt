# Holt in the browser

`build.sh` compiles Holt's core, evaluation and search to WebAssembly for the website's play page, `docs/play.html`,
and lays the module in `docs/play/`. It wants a Kotlin compiler with the Wasm back end (the one IntelliJ IDEA bundles
is the default, or pass a kotlinc home as the first argument or `KOTLINC_HOME`) and Binaryen's `wasm-opt`
(`brew install binaryen`, or the second argument or `WASM_OPT`), and a `JAVA_HOME` for the compiler to run on:

```bash
JAVA_HOME=/path/to/jdk tools/web/build.sh
```

`patch.py` rewrites the copied sources where they are written for the JVM, and refuses to go on if anything of the
JVM is left; `src/` holds the browser's own few files: `core/Platform.kt`, `syzygy/Stub.kt` and `web/Web.kt`, the API
the page's worker calls. The network is not built in: the page fetches the file `docs/play.html` names in
`data-net`. How the page uses the module is in [docs/README.md](../../docs/README.md); what the build does, in
[doc/tools.md](../../doc/tools.md).
