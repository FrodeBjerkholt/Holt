"""Turns a copy of the engine's JVM sources into ones Kotlin/Wasm compiles.

The core, the evaluation and the search are written for the JVM in a handful of places: the network's rows are
added up with the Vector API, its reader uses java.io and java.nio, a few fields are @Volatile, the value classes
carry @JvmInline, and the search asks System, Math and kotlin.concurrent.thread for the time, a multiplication and
a thread. This script takes those out of a copy of the sources, puts the stand-ins of core/Platform.kt and
syzygy/Stub.kt in their place, and hands the network's sums to holtsimd.wat, whose vectors Kotlin/Wasm cannot write.
Nothing it does changes what the search does: the browser build visits exactly the nodes the jar visits (searches
to depths 13 and 16 gave the same counts on 16 December 2026).

Run by build.sh on a copy; never on the sources themselves."""
import re, sys, pathlib

root = pathlib.Path(sys.argv[1])

def edit(path, *subs):
    p = root / path
    text = p.read_text()
    for pattern, repl, count in subs:
        new, n = re.subn(pattern, repl, text, count=0 if count is None else count, flags=re.M)
        if n == 0:
            sys.exit(f"{path}: nothing matched {pattern[:60]!r}")
        if count is not None and n != count:
            sys.exit(f"{path}: {n} matches, wanted {count}, for {pattern[:60]!r}")
        text = new
    p.write_text(text)

def add_import(path, imp):
    p = root / path
    text = p.read_text()
    text = re.sub(r"^(package [^\n]+\n)", r"\1\nimport " + imp + "\n", text, count=1, flags=re.M)
    p.write_text(text)

NEW_READ = '''fun read(bytes: ByteArray): Network {
            val shorts = bytes.size / 2
            fun at(i: Int): Short = ((bytes[2 * i].toInt() and 0xFF) or (bytes[2 * i + 1].toInt() shl 8)).toShort()

            val second = shorts > HEADER_SHORTS && MAGIC.indices.all { at(it) == MAGIC[it] }
            val kingBuckets = if (second) at(3).toInt() else 1
            val hidden = if (second) at(4).toInt() else (shorts - 1) / (FEATURES + 3)
            val outputBuckets = if (second) at(5).toInt() else 1
            val phases = if (second) maxOf(at(6).toInt(), 1) else 1
            val notANetwork = { "not a (768 -> n)x2 -> 1 network, nor one of the second format: ${bytes.size} bytes" }

            require(hidden > 0 && bytes.size % ALIGNMENT == 0, notANetwork)

            val shape = Shape(hidden, kingBuckets, outputBuckets, phases)
            val used = (if (second) HEADER_SHORTS else 0) + shape.shortCount

            require(used <= shorts && (shorts - used) * 2 < ALIGNMENT, notANetwork)

            var p = if (second) HEADER_SHORTS else 0
            fun take(n: Int): ShortArray {
                val a = ShortArray(n)
                for (i in 0 ..< n) a[i] = at(p + i)
                p += n
                return a
            }

            val featureWeights = take(shape.featureWeightCount)
            val featureBiases = take(shape.hidden)
            val outputWeights = take(shape.outputWeightCount)
            val outputBiases = take(shape.outputBuckets)

            return Network(shape, featureWeights, featureBiases, outputWeights, outputBiases)
        }'''

edit("eval/Network.kt",
    (r"^import (java|jdk)\.[^\n]*\n", "", None),
    (r"private val narrow: Boolean =\n(?:.*\n)*?        \}\n", "private val narrow: Boolean = false\n", 1),
    (r"val sum = if \(narrow\) narrowSum\(own, other, offset\) else wideSum\(own, offset\) \+ wideSum\(other, offset \+ hidden\)",
     "val sum = wideSum(own, offset) + wideSum(other, offset + hidden)", 1),
    (r"    /\*\*\n     \* Both sides' squashed sums(?:.*\n)*?(?=    private fun wideSum)", "", 1),
    (r"    /\*\*\n     \* Writes the network as \[read\] reads it(?:.*\n)*?    \}\n\n(?=    companion object \{)", "", 1),
    (r"        /\*\* As many of the sums as one vector instruction(?:.*\n)*?        private const val SHORT_BITS = 16\n\n", "", 1),
    (r"fun read\(stream: InputStream\): Network \{\n(?:.*\n)*?            return Network\(shape, featureWeights, featureBiases, outputWeights, outputBiases\)\n        \}", lambda m: NEW_READ, 1),
    (r"        fun read\(file: File\): Network = file\.inputStream\(\)\.use \{ read\(it\) \}\n", "", 1),
    (r"fun requireVectorApi\(\) \{\n(?:.*\n)*?        \}\n", "fun requireVectorApi() {}\n", 1),
    (r"val EMBEDDED: Network by lazy \{\n(?:.*\n)*?        \}\n", 'val EMBEDDED: Network by lazy { error("no network is carried in the browser build") }\n', 1),
)

# The network's sums go to holtsimd.wat (tools/web), which adds them up with WebAssembly's 128-bit vectors where
# Kotlin/Wasm can only go a number at a time. The accumulator keeps its sums in that module's memory and holds their
# addresses where it held arrays; the row helpers keep their names and arguments and hand the work to the module.
# The sums wrap at sixteen bits there as they do here, so the search visits the same nodes.
SIMD_ROWS = """        fun addRow(sums: Int, weights: ShortArray, row: Int, hidden: Int) = simdAddRow(sums, row)

        fun subtractRow(sums: Int, weights: ShortArray, row: Int, hidden: Int) = simdSubtractRow(sums, row)

        fun addOneRemoveOne(sums: Int, from: Int, weights: ShortArray, added: Int, removed: Int, hidden: Int) =
            simdAddOneRemoveOne(sums, from, added, removed)

        fun addOneRemoveTwo(
            sums: Int,
            from: Int,
            weights: ShortArray,
            added: Int,
            removed: Int,
            removedToo: Int,
            hidden: Int,
        ) = simdAddOneRemoveTwo(sums, from, added, removed, removedToo)

        fun addTwoRemoveTwo(
            sums: Int,
            from: Int,
            weights: ShortArray,
            added: Int,
            addedToo: Int,
            removed: Int,
            removedToo: Int,
            hidden: Int,
        ) = simdAddTwoRemoveTwo(sums, from, added, addedToo, removed, removedToo)
    }
"""

SIMD_CACHED = """        var cached = cachedSums[view.index][key.packed]

        if (cached == 0) {
            cached = simdAlloc(network.shape.hidden * 2)
            simdCopyBiases(cached)
            cachedSums[view.index][key.packed] = cached
        }
"""

edit("eval/Accumulator.kt",
    (r"^import jdk\.[^\n]*\n", "", None),
    (r"        /\*\* As many of the rows' numbers[^\n]*\n        val LANES: VectorSpecies<Short> = ShortVector\.SPECIES_PREFERRED\n\n", "", 1),
    (r"Array\(if \(stacked\) PLIES_HELD else 1\) \{ ShortArray\(network\.shape\.hidden\) \}",
     "IntArray(if (stacked) PLIES_HELD else 1) { simdAlloc(network.shape.hidden * 2) }", 2),
    (r"(    val (?:white|black)): ShortArray\n", r"\1: Int\n", 2),
    (r"Array\(View\.COUNT\) \{ arrayOfNulls<ShortArray>\(keyCount\) \}", "Array(View.COUNT) { IntArray(keyCount) }", 1),
    (r"Array\(plies\) \{ if \(it < (whites|blacks)\.size\) \1\[it\] else ShortArray\(hidden\) \}",
     r"IntArray(plies) { if (it < \1.size) \1[it] else simdAlloc(hidden * 2) }", 2),
    (r"        /\*\*\n         \* A width that is not a whole number of vectors(?:.*\n)*?    \}\n(?=\n    /\*\* Builds both sums again)",
     lambda m: SIMD_ROWS, 1),
    (r"(private fun \w+\((?:board: Board, )?view: View, (?:key: ViewKey, )?sums: )ShortArray", r"\1Int", 3),
    (r"(private fun sumRows\(sums: )ShortArray", r"\1Int", 1),
    (r"(private fun sumsAt\(ply: Int, view: View\): )ShortArray", r"\1Int", 1),
    (r"from\.copyInto\(sums\)", "simdCopy(sums, from)", 1),
    (r"network\.featureBiases\.copyInto\(sums\)", "simdCopyBiases(sums)", 1),
    (r"        val cached =\n            cachedSums\[view\.index\]\[key\.packed\]\n                \?: network\.featureBiases\.copyOf\(\)[^\n]*\n",
     lambda m: SIMD_CACHED, 1),
    (r"cached\.copyInto\(sums\)", "simdCopy(sums, cached)", 1),
)

SIMD_EVALUATE = """    /**
     * Gives holtsimd.wat this network, whose file the page has copied into that module's memory as it is, at [base]:
     * [header] is the bytes before the rows. The module weighs a clamped sum times its weight in sixteen bits, which
     * is exact for weights up to 128 either way, and bullet writes none larger than 127.
     */
    fun attach(base: Int, header: Int) {
        require(hidden % 8 == 0) { "the browser's sums want a width that is a multiple of eight: $hidden" }
        require(outputWeights.all { it in -128..128 }) { "an output weight outside -128..128" }

        val weights = base + header
        val biases = weights + shape.featureWeightCount * 2
        val outputs = biases + hidden * 2

        simdSetup(hidden, weights, biases, outputs, outputs + shape.outputWeightCount * 2)
    }

    /** As the other evaluate, for sums kept in holtsimd.wat's memory, which [Accumulator] keeps there. */
    fun evaluate(own: Int, other: Int, bucket: Int): Int = simdEvaluate(own, other, bucket)

"""

edit("eval/Network.kt",
    (r"(?=    /\*\*\n     \* The score in centipawns for the side whose sums are \[own\])", lambda m: SIMD_EVALUATE, 1),
)

edit("core/FEN.kt", (r"String\((\w+)\)", r"\1.concatToString()", 4))

for f in ["search/Search.kt", "search/SearchClock.kt", "search/ParallelSearch.kt"]:
    q = root / f
    q.write_text(re.sub(r"@Volatile ", "", re.sub(r"^[ \t]*@Volatile[ \t]*\n", "", q.read_text(), flags=re.M)))

for p in root.rglob("*.kt"):
    t = p.read_text()
    if "@JvmInline" in t:
        p.write_text(re.sub(r"@JvmInline ", "", re.sub(r"^[ \t]*@JvmInline[ \t]*\n", "", t, flags=re.M)))

edit("search/ParallelSearch.kt", (r"^import kotlin\.concurrent\.thread\n", "import no.bjerkholt.frode.holt.core.thread\n", 1))

for f in ["search/Deadline.kt", "search/SearchClock.kt", "search/Tuning.kt"]:
    add_import(f, "no.bjerkholt.frode.holt.core.System")
add_import("search/TranspositionTable.kt", "no.bjerkholt.frode.holt.core.Math")

left = []
for p in root.rglob("*.kt"):
    t = re.sub(r"/\*.*?\*/", "", p.read_text(), flags=re.S)
    t = re.sub(r"//[^\n]*", "", t)
    for bad in ["jdk.incubator", "java.io", "java.nio", "ShortVector", "IntVector", "LANES", "@Volatile", "kotlin.concurrent", "@JvmInline"]:
        if bad in t:
            left.append(f"{p.relative_to(root)}: {bad}")
if left:
    sys.exit("JVM things left in the copy:\n" + "\n".join(left))
print("patched clean")
