/*
 * Stand-ins for the few things of the Java platform that Holt's core, evaluation and search lean on, so that the
 * same sources compile to WebAssembly. Measurement scaffolding, December 2026: not part of the engine's tree.
 */
@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package no.bjerkholt.frode.holt.core

@JsFun("() => performance.now()") external fun performanceNow(): Double

/** Takes the place of `java.lang.System` for the two things the search asks of it. */
object System {
    fun nanoTime(): Long = (performanceNow() * 1_000_000.0).toLong()

    /** No properties in a browser: every tunable keeps its default. */
    fun getProperty(name: String): String? = null
}

/** Takes the place of `java.lang.Math.unsignedMultiplyHigh`, which the transposition table indexes by. */
object Math {
    fun unsignedMultiplyHigh(a: Long, b: Long): Long {
        val a0 = a and 0xFFFFFFFFL
        val a1 = a ushr 32
        val b0 = b and 0xFFFFFFFFL
        val b1 = b ushr 32
        val p00 = a0 * b0
        val p01 = a0 * b1
        val p10 = a1 * b0
        val p11 = a1 * b1
        val mid = (p00 ushr 32) + (p01 and 0xFFFFFFFFL) + (p10 and 0xFFFFFFFFL)
        return p11 + (p01 ushr 32) + (p10 ushr 32) + (mid ushr 32)
    }
}

/** What `kotlin.concurrent.thread` hands back; never made, since a bench runs one thread. */
class Joinable {
    fun join() {}
}

fun thread(name: String, isDaemon: Boolean, block: () -> Unit): Joinable = error("no threads in the browser: $name")
