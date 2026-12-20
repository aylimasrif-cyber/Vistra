package com.vistra.app.video360

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Per-frame camera orientation recorded together with a video ("sensor-mapped 360 video").
 * m = screen-aligned device->world rotation matrices (row-major 3x3) at times t (milliseconds from recording start).
 */
class TrackData(val hFov: Float, val vFov: Float, val t: FloatArray, val m: FloatArray) {
    val size: Int get() = t.size

    private fun indexAt(ms: Float): Int {
        var lo = 0
        var hi = t.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (t[mid] <= ms) lo = mid else hi = mid - 1
        }
        return lo
    }

    fun matrixAt(ms: Float, out: FloatArray): Boolean {
        if (t.isEmpty()) return false
        val i = indexAt(ms)
        if (i >= t.size - 1 || ms <= t[0]) { System.arraycopy(m, i * 9, out, 0, 9); return true }
        val a = ((ms - t[i]) / (t[i + 1] - t[i])).coerceIn(0f, 1f)
        for (k in 0 until 9) out[k] = m[i * 9 + k] * (1 - a) + m[(i + 1) * 9 + k] * a
        // re-orthonormalise rows (Gram-Schmidt) after linear blending
        norm(out, 0)
        val d = out[0] * out[3] + out[1] * out[4] + out[2] * out[5]
        for (k in 0..2) out[3 + k] -= d * out[k]
        norm(out, 3)
        out[6] = out[1] * out[5] - out[2] * out[4]; out[7] = out[2] * out[3] - out[0] * out[5]; out[8] = out[0] * out[4] - out[1] * out[3]
        return true
    }

    private fun norm(a: FloatArray, o: Int) {
        val l = Math.sqrt((a[o] * a[o] + a[o + 1] * a[o + 1] + a[o + 2] * a[o + 2]).toDouble()).toFloat().coerceAtLeast(1e-6f)
        a[o] /= l; a[o + 1] /= l; a[o + 2] /= l
    }

    fun write(os: OutputStream) {
        val o = DataOutputStream(os.buffered())
        o.writeInt(MAGIC); o.writeInt(1); o.writeFloat(hFov); o.writeFloat(vFov); o.writeInt(t.size)
        for (v in t) o.writeFloat(v)
        for (v in m) o.writeFloat(v)
        o.flush()
    }

    companion object {
        const val MAGIC = 0x56333630
        fun read(ins: InputStream): TrackData? = try {
            val i = DataInputStream(ins.buffered())
            if (i.readInt() != MAGIC || i.readInt() != 1) null else {
                val h = i.readFloat(); val v = i.readFloat(); val n = i.readInt()
                if (n < 0 || n > 5_000_000) null else {
                    val t = FloatArray(n) { i.readFloat() }
                    val m = FloatArray(n * 9) { i.readFloat() }
                    TrackData(h, v, t, m)
                }
            }
        } catch (e: Exception) { null }
    }
}

class TrackRecorder(private val hFov: Float, private val vFov: Float) {
    private var t = FloatArray(4096)
    private var m = FloatArray(4096 * 9)
    var count = 0
        private set

    fun add(ms: Float, mat: FloatArray) {
        if (count == t.size) { t = t.copyOf(count * 2); m = m.copyOf(count * 18) }
        t[count] = ms
        System.arraycopy(mat, 0, m, count * 9, 9)
        count++
    }

    fun build() = TrackData(hFov, vFov, t.copyOf(count), m.copyOf(count * 9))
}

/** Which directions of the sphere the camera has already looked at while recording. */
class CoverageGrid(val cols: Int = 36, val rows: Int = 18) {
    val seen = BooleanArray(cols * rows)

    fun mark(m: FloatArray, tanH: Float, tanV: Float) {
        for (r in 0 until rows) {
            val el = PI / 2 - (r + 0.5) / rows * PI
            val ce = cos(el).toFloat(); val se = sin(el).toFloat()
            for (c in 0 until cols) {
                val az = (c + 0.5) / cols * 2 * PI - PI
                val wx = (sin(az) * ce).toFloat(); val wy = (cos(az) * ce).toFloat()
                val dx = m[0] * wx + m[3] * wy + m[6] * se
                val dy = m[1] * wx + m[4] * wy + m[7] * se
                val depth = -(m[2] * wx + m[5] * wy + m[8] * se)
                if (depth > 0.05f && Math.abs(dx / depth) <= tanH && Math.abs(dy / depth) <= tanV) seen[r * cols + c] = true
            }
        }
    }

    /** Area-weighted fraction of the sphere covered (0..1). */
    fun fraction(): Float {
        var tot = 0.0; var got = 0.0
        for (r in 0 until rows) {
            val w = cos(PI / 2 - (r + 0.5) / rows * PI)
            for (c in 0 until cols) { tot += w; if (seen[r * cols + c]) got += w }
        }
        return (got / tot).toFloat()
    }
}
