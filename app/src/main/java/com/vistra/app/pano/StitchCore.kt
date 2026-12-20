package com.vistra.app.pano

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** One photo: ARGB pixels plus the device->world rotation (row-major 3x3) measured when it was taken. */
class Frame(val w: Int, val h: Int, val px: IntArray, val r: FloatArray)

class StitchOptions(
    val hFovDeg: Float, val vFovDeg: Float, val yaw0: Float, val outW: Int, val outH: Int,
    val align: Boolean = true, val gain: Boolean = true, val twoBand: Boolean = true,
)

class StitchResult(
    val pixels: IntArray, val width: Int, val height: Int,
    val corrections: List<FloatArray>,   // per frame: yaw, pitch, roll correction in degrees
    val gains: FloatArray, val coverage: Float,
)

/**
 * Sensor-guided panorama stitcher (pure Kotlin, no Android dependency):
 *  1. start from the gyro orientation of every shot,
 *  2. refine each shot's orientation (small yaw/pitch/roll search maximising normalised cross-correlation with the
 *     already placed shots) to remove sensor / field-of-view error,
 *  3. solve one exposure gain per shot from the overlaps (Brown & Lowe style least squares),
 *  4. blend with a 2-band scheme: smooth low frequencies, but take detail from the best-centred shot (no ghosting).
 */
object StitchCore {
    private const val PI2 = 2.0 * PI

    private class Gray(val w: Int, val h: Int, val v: FloatArray) {
        fun at(fx: Float, fy: Float): Float {
            val x = fx.coerceIn(0f, (w - 1).toFloat()); val y = fy.coerceIn(0f, (h - 1).toFloat())
            val x0 = x.toInt(); val y0 = y.toInt(); val x1 = min(x0 + 1, w - 1); val y1 = min(y0 + 1, h - 1)
            val ax = x - x0; val ay = y - y0
            return (v[y0 * w + x0] * (1 - ax) + v[y0 * w + x1] * ax) * (1 - ay) + (v[y1 * w + x0] * (1 - ax) + v[y1 * w + x1] * ax) * ay
        }
    }

    private fun luma(c: Int) = 0.299f * ((c shr 16) and 255) + 0.587f * ((c shr 8) and 255) + 0.114f * (c and 255)

    private fun toGray(f: Frame, maxW: Int): Gray {
        val s = max(1, f.w / maxW); val gw = f.w / s; val gh = f.h / s
        val v = FloatArray(gw * gh)
        for (y in 0 until gh) for (x in 0 until gw) {
            var a = 0f
            for (j in 0 until s) for (i in 0 until s) a += luma(f.px[(y * s + j) * f.w + x * s + i])
            v[y * gw + x] = a / (s * s)
        }
        return Gray(gw, gh, v)
    }

    private fun mul3(a: FloatArray, b: FloatArray): FloatArray {
        val o = FloatArray(9)
        for (i in 0..2) for (j in 0..2) o[i * 3 + j] = a[i * 3] * b[j] + a[i * 3 + 1] * b[3 + j] + a[i * 3 + 2] * b[6 + j]
        return o
    }

    private fun corr(a: Double, b: Double, c: Double): FloatArray {
        val ca = cos(a).toFloat(); val sa = sin(a).toFloat(); val cb = cos(b).toFloat(); val sb = sin(b).toFloat()
        val cc = cos(c).toFloat(); val sc = sin(c).toFloat()
        val ry = floatArrayOf(ca, 0f, sa, 0f, 1f, 0f, -sa, 0f, ca)
        val rx = floatArrayOf(1f, 0f, 0f, 0f, cb, -sb, 0f, sb, cb)
        val rz = floatArrayOf(cc, -sc, 0f, sc, cc, 0f, 0f, 0f, 1f)
        return mul3(mul3(ry, rx), rz)
    }

    private class Ref(val w: Int, val h: Int) { val v = FloatArray(w * h); val wt = FloatArray(w * h) }

    /** Inverse-projects [g] (placed with matrix [m]) onto the reference canvas, keeping the best-centred pixel. */
    private fun splat(ref: Ref, g: Gray, m: FloatArray, tx: Float, ty: Float, yaw0: Double) {
        val sa = FloatArray(ref.w); val ca = FloatArray(ref.w)
        for (x in 0 until ref.w) { val az = ((x + 0.5) / ref.w - 0.5) * PI2 + yaw0; sa[x] = sin(az).toFloat(); ca[x] = cos(az).toFloat() }
        for (y in 0 until ref.h) {
            val el = (0.5 - (y + 0.5) / ref.h) * PI
            val se = sin(el).toFloat(); val ce = cos(el).toFloat()
            for (x in 0 until ref.w) {
                val wx = sa[x] * ce; val wy = ca[x] * ce
                val depth = -(m[2] * wx + m[5] * wy + m[8] * se)
                if (depth <= 0.05f) continue
                val nx = (m[0] * wx + m[3] * wy + m[6] * se) / depth / tx
                val ny = (m[1] * wx + m[4] * wy + m[7] * se) / depth / ty
                if (abs(nx) >= 1f || abs(ny) >= 1f) continue
                val wgt = (1 - nx * nx) * (1 - ny * ny)
                val idx = y * ref.w + x
                if (wgt > ref.wt[idx]) { ref.wt[idx] = wgt; ref.v[idx] = g.at((nx + 1) / 2 * (g.w - 1), (1 - ny) / 2 * (g.h - 1)) }
            }
        }
    }

    /** Normalised cross-correlation between shot [g] (orientation r*corr(a,b,c)) and the reference canvas. */
    private fun ncc(g: Gray, r: FloatArray, a: Double, b: Double, c: Double, ref: Ref, tx: Float, ty: Float, yaw0: Double, step: Int, out: DoubleArray) {
        val m = mul3(r, corr(a, b, c))
        var n = 0; var sa = 0.0; var sb = 0.0; var saa = 0.0; var sbb = 0.0; var sab = 0.0
        var py = step / 2
        while (py < g.h) {
            val ny = 1.0 - 2.0 * (py + 0.5) / g.h
            var px = step / 2
            while (px < g.w) {
                val nx = 2.0 * (px + 0.5) / g.w - 1.0
                val dx = nx * tx; val dy = ny * ty
                val wx = m[0] * dx + m[1] * dy - m[2]
                val wy = m[3] * dx + m[4] * dy - m[5]
                val wz = m[6] * dx + m[7] * dy - m[8]
                val az = atan2(wx.toDouble(), wy.toDouble()) - yaw0
                var u = az / PI2 + 0.5; u -= floor(u)
                val el = asin((wz / sqrt((wx * wx + wy * wy + wz * wz).toDouble())).coerceIn(-1.0, 1.0))
                val v = 0.5 - el / PI
                val xi = (u * ref.w).toInt().coerceIn(0, ref.w - 1); val yi = (v * ref.h).toInt().coerceIn(0, ref.h - 1)
                val idx = yi * ref.w + xi
                if (ref.wt[idx] > 0.02f) {
                    val av = g.v[py * g.w + px].toDouble(); val bv = ref.v[idx].toDouble()
                    n++; sa += av; sb += bv; saa += av * av; sbb += bv * bv; sab += av * bv
                }
                px += step
            }
            py += step
        }
        out[1] = n.toDouble()
        if (n < 300) { out[0] = -2.0; return }
        val cov = sab - sa * sb / n; val va = saa - sa * sa / n; val vb = sbb - sb * sb / n
        out[0] = if (va < 1e-6 || vb < 1e-6) -2.0 else cov / sqrt(va * vb)
    }

    private fun refine(g: Gray, r: FloatArray, ref: Ref, tx: Float, ty: Float, yaw0: Double): DoubleArray {
        val deg = PI / 180.0
        val o = DoubleArray(2)
        ncc(g, r, 0.0, 0.0, 0.0, ref, tx, ty, yaw0, 3, o)
        val base = o[0]
        if (base <= -1.5) return doubleArrayOf(0.0, 0.0, 0.0)
        var best = base; var ba = 0.0; var bb = 0.0; var bc = 0.0
        for (ai in -3..3) for (bi in -3..3) for (ci in -2..2) {
            if (ai == 0 && bi == 0 && ci == 0) continue
            ncc(g, r, ai * deg, bi * deg, ci * deg, ref, tx, ty, yaw0, 3, o)
            if (o[0] > best) { best = o[0]; ba = ai * deg; bb = bi * deg; bc = ci * deg }
        }
        val ca = ba; val cb = bb; val cc = bc
        for (ai in -3..3) for (bi in -3..3) for (ci in -1..1) {
            val a = ca + ai * 0.25 * deg; val b = cb + bi * 0.25 * deg; val c = cc + ci * 0.5 * deg
            ncc(g, r, a, b, c, ref, tx, ty, yaw0, 3, o)
            if (o[0] > best) { best = o[0]; ba = a; bb = b; bc = c }
        }
        return if (best > base + 0.01 && best > 0.25) doubleArrayOf(ba, bb, bc) else doubleArrayOf(0.0, 0.0, 0.0)
    }

    private fun computeGains(grays: List<Gray>, ms: List<FloatArray>, tx: Float, ty: Float, yaw0: Double): FloatArray {
        val k = grays.size
        if (k == 1) return floatArrayOf(1f)
        val cw = 768; val ch = 384
        val cnt = Array(k) { DoubleArray(k) }; val sum = Array(k) { DoubleArray(k) }; val ni = DoubleArray(k)
        val idx = IntArray(k); val vals = FloatArray(k)
        for (y in 0 until ch) {
            val el = (0.5 - (y + 0.5) / ch) * PI; val se = sin(el).toFloat(); val ce = cos(el).toFloat()
            for (x in 0 until cw) {
                val az = ((x + 0.5) / cw - 0.5) * PI2 + yaw0
                val wx = (sin(az) * ce).toFloat(); val wy = (cos(az) * ce).toFloat()
                var c = 0
                for (f in 0 until k) {
                    val m = ms[f]
                    val depth = -(m[2] * wx + m[5] * wy + m[8] * se)
                    if (depth <= 0.05f) continue
                    val nx = (m[0] * wx + m[3] * wy + m[6] * se) / depth / tx
                    val ny = (m[1] * wx + m[4] * wy + m[7] * se) / depth / ty
                    if (abs(nx) >= 0.95f || abs(ny) >= 0.95f) continue
                    idx[c] = f; vals[c] = grays[f].at((nx + 1) / 2 * (grays[f].w - 1), (1 - ny) / 2 * (grays[f].h - 1)); c++
                }
                for (a in 0 until c) { ni[idx[a]] += 1.0; for (b in 0 until c) if (a != b) { cnt[idx[a]][idx[b]] += 1.0; sum[idx[a]][idx[b]] += vals[a] } }
            }
        }
        val sn = 10.0; val sg = 0.1
        val a = Array(k) { DoubleArray(k) }; val rhs = DoubleArray(k)
        for (i in 0 until k) {
            a[i][i] += ni[i] / (sg * sg); rhs[i] = ni[i] / (sg * sg)
            for (j in 0 until k) {
                if (i == j || cnt[i][j] < 50) continue
                val iij = sum[i][j] / cnt[i][j]; val iji = sum[j][i] / cnt[j][i]
                a[i][i] += cnt[i][j] * iij * iij / (sn * sn)
                a[i][j] -= cnt[i][j] * iij * iji / (sn * sn)
            }
            if (a[i][i] == 0.0) { a[i][i] = 1.0; rhs[i] = 1.0 }
        }
        // Gaussian elimination with partial pivoting
        for (c in 0 until k) {
            var p = c
            for (r in c + 1 until k) if (abs(a[r][c]) > abs(a[p][c])) p = r
            val t = a[c]; a[c] = a[p]; a[p] = t; val tr = rhs[c]; rhs[c] = rhs[p]; rhs[p] = tr
            if (abs(a[c][c]) < 1e-12) continue
            for (r in c + 1 until k) {
                val f = a[r][c] / a[c][c]
                for (cc in c until k) a[r][cc] -= f * a[c][cc]
                rhs[r] -= f * rhs[c]
            }
        }
        val g = DoubleArray(k)
        for (r in k - 1 downTo 0) {
            var s = rhs[r]
            for (c in r + 1 until k) s -= a[r][c] * g[c]
            g[r] = if (abs(a[r][r]) < 1e-12) 1.0 else s / a[r][r]
        }
        return FloatArray(k) { g[it].toFloat().coerceIn(0.6f, 1.6f) }
    }

    private fun bil(px: IntArray, w: Int, h: Int, fx: Float, fy: Float, o: FloatArray, off: Int) {
        val x = fx.coerceIn(0f, (w - 1).toFloat()); val y = fy.coerceIn(0f, (h - 1).toFloat())
        val x0 = x.toInt(); val y0 = y.toInt(); val x1 = min(x0 + 1, w - 1); val y1 = min(y0 + 1, h - 1)
        val ax = x - x0; val ay = y - y0
        val c00 = px[y0 * w + x0]; val c10 = px[y0 * w + x1]; val c01 = px[y1 * w + x0]; val c11 = px[y1 * w + x1]
        var sh = 16
        for (ch in 0..2) {
            val a = (c00 shr sh) and 255; val b = (c10 shr sh) and 255; val c = (c01 shr sh) and 255; val d = (c11 shr sh) and 255
            o[off + ch] = (a * (1 - ax) + b * ax) * (1 - ay) + (c * (1 - ax) + d * ax) * ay
            sh -= 8
        }
    }

    private fun lowPass(f: Frame, s: Int): IntArray {
        val lw = max(1, f.w / s); val lh = max(1, f.h / s)
        val o = IntArray(lw * lh)
        for (y in 0 until lh) for (x in 0 until lw) {
            var r = 0; var g = 0; var b = 0; var n = 0
            for (j in 0 until s) for (i in 0 until s) {
                val xx = x * s + i; val yy = y * s + j
                if (xx < f.w && yy < f.h) { val c = f.px[yy * f.w + xx]; r += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255; n++ }
            }
            o[y * lw + x] = ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
        }
        return o
    }

    fun stitch(frames: List<Frame>, o: StitchOptions, progress: (Float) -> Unit = {}): StitchResult {
        val k = frames.size
        val tx = tan(Math.toRadians(o.hFovDeg / 2.0)).toFloat(); val ty = tan(Math.toRadians(o.vFovDeg / 2.0)).toFloat()
        val yaw0 = o.yaw0.toDouble()
        val corrDeg = MutableList(k) { floatArrayOf(0f, 0f, 0f) }
        val ms = frames.map { it.r.copyOf() }.toMutableList()
        val grays = frames.map { toGray(it, 320) }

        // 1) alignment refinement
        if (o.align && k > 1) {
            val ref = Ref(1024, 512)
            splat(ref, grays[0], ms[0], tx, ty, yaw0)
            for (i in 1 until k) {
                val c = refine(grays[i], frames[i].r, ref, tx, ty, yaw0)
                ms[i] = mul3(frames[i].r, corr(c[0], c[1], c[2]))
                corrDeg[i] = floatArrayOf(Math.toDegrees(c[0]).toFloat(), Math.toDegrees(c[1]).toFloat(), Math.toDegrees(c[2]).toFloat())
                splat(ref, grays[i], ms[i], tx, ty, yaw0)
                progress(0.25f * i / k)
            }
        }
        progress(0.25f)
        // 2) exposure gains
        val gains = if (o.gain) computeGains(grays, ms, tx, ty, yaw0) else FloatArray(k) { 1f }
        progress(0.3f)

        // 3) compose
        val lows = if (o.twoBand) frames.map { lowPass(it, 8) } else emptyList()
        val lw = frames.map { max(1, it.w / 8) }; val lh = frames.map { max(1, it.h / 8) }
        val out = IntArray(o.outW * o.outH)
        val sa = FloatArray(o.outW); val ca = FloatArray(o.outW)
        for (x in 0 until o.outW) { val az = ((x + 0.5) / o.outW - 0.5) * PI2 + yaw0; sa[x] = sin(az).toFloat(); ca[x] = cos(az).toFloat() }
        val sOrig = FloatArray(k * 3); val sLow = FloatArray(k * 3); val sW = FloatArray(k); val sG = FloatArray(k)
        var covered = 0L; var total = 0L
        for (y in 0 until o.outH) {
            val el = (0.5 - (y + 0.5) / o.outH) * PI
            val se = sin(el).toFloat(); val ce = cos(el).toFloat()
            val rowWeight = ce
            for (x in 0 until o.outW) {
                val wx = sa[x] * ce; val wy = ca[x] * ce
                var c = 0
                for (f in 0 until k) {
                    val m = ms[f]
                    val depth = -(m[2] * wx + m[5] * wy + m[8] * se)
                    if (depth <= 0.05f) continue
                    val nx = (m[0] * wx + m[3] * wy + m[6] * se) / depth / tx
                    val ny = (m[1] * wx + m[4] * wy + m[7] * se) / depth / ty
                    if (abs(nx) >= 1f || abs(ny) >= 1f) continue
                    val fr = frames[f]
                    val fx = (nx + 1) / 2 * (fr.w - 1); val fy = (1 - ny) / 2 * (fr.h - 1)
                    bil(fr.px, fr.w, fr.h, fx, fy, sOrig, c * 3)
                    if (o.twoBand) bil(lows[f], lw[f], lh[f], (fx + 0.5f) / 8f - 0.5f, (fy + 0.5f) / 8f - 0.5f, sLow, c * 3)
                    sW[c] = (1 - nx * nx) * (1 - ny * ny); sG[c] = gains[f]; c++
                }
                total++
                if (c == 0) { out[y * o.outW + x] = 0xFF000000.toInt(); continue }
                covered++
                var r: Float; var g: Float; var b: Float
                if (c == 1) {
                    r = sOrig[0] * sG[0]; g = sOrig[1] * sG[0]; b = sOrig[2] * sG[0]
                } else if (o.twoBand) {
                    var ws = 0f; var lr = 0f; var lg = 0f; var lb = 0f; var best = 0
                    for (i in 0 until c) {
                        ws += sW[i]; lr += sW[i] * sG[i] * sLow[i * 3]; lg += sW[i] * sG[i] * sLow[i * 3 + 1]; lb += sW[i] * sG[i] * sLow[i * 3 + 2]
                        if (sW[i] > sW[best]) best = i
                    }
                    val gb = sG[best]
                    r = lr / ws + gb * (sOrig[best * 3] - sLow[best * 3])
                    g = lg / ws + gb * (sOrig[best * 3 + 1] - sLow[best * 3 + 1])
                    b = lb / ws + gb * (sOrig[best * 3 + 2] - sLow[best * 3 + 2])
                } else {
                    var ws = 0f; r = 0f; g = 0f; b = 0f
                    for (i in 0 until c) { ws += sW[i]; r += sW[i] * sG[i] * sOrig[i * 3]; g += sW[i] * sG[i] * sOrig[i * 3 + 1]; b += sW[i] * sG[i] * sOrig[i * 3 + 2] }
                    r /= ws; g /= ws; b /= ws
                }
                out[y * o.outW + x] = (0xFF shl 24) or (r.toInt().coerceIn(0, 255) shl 16) or (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255)
            }
            if (y % 32 == 0) progress(0.3f + 0.7f * y / o.outH)
        }
        progress(1f)
        return StitchResult(out, o.outW, o.outH, corrDeg, gains, covered.toFloat() / total)
    }
}
