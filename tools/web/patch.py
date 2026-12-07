"""Turns a copy of the engine's JVM sources into ones Kotlin/Wasm compiles.

The core, the evaluation and the search are written for the JVM in a handful of places: the network's rows are
added up with the Vector API, its reader uses java.io and java.nio, a few fields are @Volatile, the value classes
carry @JvmInline, and the search asks System, Math and kotlin.concurrent.thread for the time, a multiplication and
a thread. This script takes those out of a copy of the sources, leaving the plain loops that were always beside the
vector ones and the stand-ins of core/Platform.kt and syzygy/Stub.kt. Nothing it does changes what the search does:
the browser build visits exactly the nodes the jar visits (bench depth 14 gave the same count in December 2026).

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
    (r"        /\*\*\n         \* How many of the sums one vector instruction handles(?:.*\n)*?        private val CEILING[^\n]*\n", "", 1),
    (r"fun read\(stream: InputStream\): Network \{\n(?:.*\n)*?            return Network\(shape, featureWeights, featureBiases, outputWeights, outputBiases\)\n        \}", lambda m: NEW_READ, 1),
    (r"        fun read\(file: File\): Network = file\.inputStream\(\)\.use \{ read\(it\) \}\n", "", 1),
    (r"fun requireVectorApi\(\) \{\n(?:.*\n)*?        \}\n", "fun requireVectorApi() {}\n", 1),
    (r"val EMBEDDED: Network by lazy \{\n(?:.*\n)*?        \}\n", 'val EMBEDDED: Network by lazy { error("no network is carried in the browser build") }\n', 1),
)

edit("eval/Accumulator.kt",
    (r"^import jdk\.[^\n]*\n", "", None),
    (r"        /\*\*\n         \* How many of the rows' numbers(?:.*\n)*?        val LANES: VectorSpecies<Short> = ShortVector\.SPECIES_PREFERRED\n\n", "", 1),
    (r"            val bound = LANES\.loopBound\(hidden\)\n", "", 5),
    (r"            while \(i < bound\) \{\n(?:.*\n)*?            \}\n\n", "", 5),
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
