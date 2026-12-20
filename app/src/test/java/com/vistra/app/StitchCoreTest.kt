package com.vistra.app

import com.vistra.app.pano.Frame
import com.vistra.app.pano.StitchCore
import com.vistra.app.pano.StitchOptions
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.*

/** Synthetic 360 world rendered from known orientations; the stitcher gets noisy orientations and exposures. */
class StitchCoreTest {
    private fun hash(x: Int, y: Int, z: Int, s: Int): Float {
        var n = x * 374761393 + y * 668265263 + z * 1274126177 + s * 362437
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return (n and 0xFFFF) / 65535f
    }
    private fun noise(x: Float, y: Float, z: Float, s: Int): Float {
        val x0 = floor(x).toInt(); val y0 = floor(y).toInt(); val z0 = floor(z).toInt()
        val fx = x - x0; val fy = y - y0; val fz = z - z0
        fun sm(t: Float) = t * t * (3 - 2 * t)
        val ax = sm(fx); val ay = sm(fy); val az = sm(fz)
        var r = 0f
        for (i in 0..1) for (j in 0..1) for (k in 0..1) {
            r += hash(x0 + i, y0 + j, z0 + k, s) * (if (i == 0) 1 - ax else ax) * (if (j == 0) 1 - ay else ay) * (if (k == 0) 1 - az else az)
        }
        return r
    }
    private fun world(wx: Float, wy: Float, wz: Float): Int {
        fun ch(s: Int): Int {
            val v = 0.5f * noise(wx * 10, wy * 10, wz * 10, s) + 0.3f * noise(wx * 25, wy * 25, wz * 25, s) + 0.2f * noise(wx * 60, wy * 60, wz * 60, s)
            return (40 + 175 * v).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(1) shl 16) or (ch(2) shl 8) or ch(3)
    }
    private fun rotation(yaw: Double, pitch: Double): FloatArray {
        val f = floatArrayOf((sin(yaw) * cos(pitch)).toFloat(), (cos(yaw) * cos(pitch)).toFloat(), sin(pitch).toFloat())
        val r = floatArrayOf(cos(yaw).toFloat(), -sin(yaw).toFloat(), 0f)
        val u = floatArrayOf(r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0])
        return floatArrayOf(r[0], u[0], -f[0], r[1], u[1], -f[1], r[2], u[2], -f[2])
    }
    private fun small(a: Double, b: Double, c: Double): FloatArray {
        fun mul(p: FloatArray, q: FloatArray): FloatArray { val o = FloatArray(9); for (i in 0..2) for (j in 0..2) o[i * 3 + j] = p[i * 3] * q[j] + p[i * 3 + 1] * q[3 + j] + p[i * 3 + 2] * q[6 + j]; return o }
        val ry = floatArrayOf(cos(a).toFloat(), 0f, sin(a).toFloat(), 0f, 1f, 0f, -sin(a).toFloat(), 0f, cos(a).toFloat())
        val rx = floatArrayOf(1f, 0f, 0f, 0f, cos(b).toFloat(), -sin(b).toFloat(), 0f, sin(b).toFloat(), cos(b).toFloat())
        val rz = floatArrayOf(cos(c).toFloat(), -sin(c).toFloat(), 0f, sin(c).toFloat(), cos(c).toFloat(), 0f, 0f, 0f, 1f)
        return mul(mul(ry, rx), rz)
    }
    private fun mulR(p: FloatArray, q: FloatArray): FloatArray { val o = FloatArray(9); for (i in 0..2) for (j in 0..2) o[i * 3 + j] = p[i * 3] * q[j] + p[i * 3 + 1] * q[3 + j] + p[i * 3 + 2] * q[6 + j]; return o }

    private fun render(r: FloatArray, w: Int, h: Int, hf: Double, vf: Double, gain: Float): IntArray {
        val tx = tan(Math.toRadians(hf / 2)).toFloat(); val ty = tan(Math.toRadians(vf / 2)).toFloat()
        val px = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val dx = ((x + 0.5f) / w * 2 - 1) * tx; val dy = (1 - (y + 0.5f) / h * 2) * ty
            var wx = r[0] * dx + r[1] * dy - r[2]; var wy = r[3] * dx + r[4] * dy - r[5]; var wz = r[6] * dx + r[7] * dy - r[8]
            val n = sqrt(wx * wx + wy * wy + wz * wz); wx /= n; wy /= n; wz /= n
            val c = world(wx, wy, wz)
            val rr = (((c shr 16) and 255) * gain).toInt().coerceIn(0, 255); val gg = (((c shr 8) and 255) * gain).toInt().coerceIn(0, 255); val bb = ((c and 255) * gain).toInt().coerceIn(0, 255)
            px[y * w + x] = (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
        }
        return px
    }

    private fun mae(res: IntArray, w: Int, h: Int, yaw0: Double): Double {
        var s = 0.0; var n = 0
        for (y in 0 until h) {
            val el = (0.5 - (y + 0.5) / h) * PI
            for (x in 0 until w) {
                val c = res[y * w + x]
                if (c == 0xFF000000.toInt()) continue
                val az = ((x + 0.5) / w - 0.5) * 2 * PI + yaw0
                val gt = world((sin(az) * cos(el)).toFloat(), (cos(az) * cos(el)).toFloat(), sin(el).toFloat())
                for (sh in intArrayOf(16, 8, 0)) s += abs(((c shr sh) and 255) - ((gt shr sh) and 255))
                n += 3
            }
        }
        return s / n
    }

    private fun horizonCovered(px: IntArray, w: Int, h: Int): Boolean {
        val y = h / 2
        for (x in 0 until w) if (px[y * w + x] == 0xFF000000.toInt()) return false
        return true
    }

    @Test
    fun alignmentGainAndBlendingBeatRawSensorStitch() {
        val hf = 62.0; val vf = 80.0; val w = 240; val h = 320
        val errs = listOf(doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(1.4, -0.9, 0.8), doubleArrayOf(-1.2, 1.0, -0.7), doubleArrayOf(0.9, 0.6, 1.1), doubleArrayOf(-1.5, -0.8, 0.5), doubleArrayOf(1.1, 1.2, -0.9))
        val gains = floatArrayOf(1f, 0.88f, 1.12f, 0.94f, 1.06f, 0.9f, 1.08f, 0.97f, 1.03f)
        val n = 9 // 40 degree spacing with a 62 degree field of view = ~35% overlap, like the app's automatic shot count
        val frames = ArrayList<Frame>()
        for (i in 0 until n) {
            val truth = rotation(Math.toRadians(i * 360.0 / n), 0.0)
            val e = errs[i % errs.size]
            val noisy = mulR(truth, small(Math.toRadians(e[0]), Math.toRadians(e[1]), Math.toRadians(e[2])))
            frames.add(Frame(w, h, render(truth, w, h, hf, vf, gains[i]), noisy))
        }
        val ow = 720; val oh = 360
        val raw = StitchCore.stitch(frames, StitchOptions(hf.toFloat(), vf.toFloat(), 0f, ow, oh, align = false, gain = false, twoBand = false))
        val full = StitchCore.stitch(frames, StitchOptions(hf.toFloat(), vf.toFloat(), 0f, ow, oh))
        val eRaw = mae(raw.pixels, ow, oh, 0.0); val eFull = mae(full.pixels, ow, oh, 0.0)
        println("MAE raw=$eRaw full=$eFull coverage=${full.coverage}")
        println("corrections: " + full.corrections.joinToString { it.joinToString(",", "[", "]") { v -> "%.2f".format(v) } })
        println("gains: " + full.gains.joinToString { "%.2f".format(it) })
        assertTrue("coverage should be substantial", full.coverage > 0.4f)
        assertTrue("no horizontal gap: coverage of the horizon band", horizonCovered(full.pixels, ow, oh))
        assertTrue("full pipeline must beat raw ($eFull vs $eRaw)", eFull < eRaw * 0.8)
        assertTrue("absolute error small ($eFull)", eFull < 16.0)
        // gains should roughly invert the exposure factors (relative to each other)
        val rel = full.gains[2] / full.gains[1]
        assertTrue("gain ratio frame2/frame1 should be ~ (1/1.12)/(1/0.88) = 0.79, was $rel", rel < 0.92f)
    }
}
