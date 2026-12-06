package local.underline.phoneai

import kotlin.math.abs

/**
 * 3.7 live mode with the camera on: has the picture changed a lot while the person is quiet? The newest preview frame is
 * shrunk to 16×16 brightness values and compared with the last one. Our own method and threshold, not an official one.
 */
object Scene {
    const val SIZE = 16
    /** Mean brightness difference (0–255) that counts as "the scene changed a lot". */
    const val CHANGED = 28
    const val QUIET_MS = 15_000L

    /** 16×16 brightness from ARGB pixels of a w×h picture. Pure, JVM-tested. */
    fun signature(px: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(SIZE * SIZE); val cnt = IntArray(SIZE * SIZE)
        for (y in 0 until h) for (x in 0 until w) {
            val c = px[y * w + x]
            val l = (299 * ((c shr 16) and 255) + 587 * ((c shr 8) and 255) + 114 * (c and 255)) / 1000
            val i = (y * SIZE / h) * SIZE + (x * SIZE / w)
            out[i] += l; cnt[i]++
        }
        for (i in out.indices) if (cnt[i] > 0) out[i] /= cnt[i]
        return out
    }

    fun changed(a: IntArray?, b: IntArray): Boolean {
        if (a == null || a.size != b.size) return false
        return a.indices.sumOf { abs(a[it] - b[it]) } / a.size >= CHANGED
    }
}
