package com.vistra.app.gesture

import kotlin.math.sqrt

enum class Gesture { NONE, OPEN_PALM, FIST, PINCH }

/** Classifies a MediaPipe hand (21 landmarks, x,y,z normalised) into a simple gesture. Pure maths, unit tested. */
object GestureClassifier {
    private fun d(lm: FloatArray, a: Int, b: Int, aspect: Float): Float {
        val dx = (lm[a * 3] - lm[b * 3]) * aspect
        val dy = lm[a * 3 + 1] - lm[b * 3 + 1]
        return sqrt(dx * dx + dy * dy)
    }

    fun classify(lm: FloatArray, aspect: Float = 1f): Gesture {
        if (lm.size < 63) return Gesture.NONE
        val size = d(lm, 0, 9, aspect)
        if (size < 1e-4f) return Gesture.NONE
        val tips = intArrayOf(8, 12, 16, 20)
        val pips = intArrayOf(6, 10, 14, 18)
        var ext = 0
        var folded = 0
        var othersExt = 0
        for (i in 0..3) {
            val ratio = d(lm, tips[i], 0, aspect) / d(lm, pips[i], 0, aspect).coerceAtLeast(1e-4f)
            if (ratio > 1.15f) { ext++; if (i > 0) othersExt++ } else if (ratio < 1.0f) folded++
        }
        val thumbIndex = d(lm, 4, 8, aspect)
        if (thumbIndex < 0.28f * size && othersExt >= 2) return Gesture.PINCH
        val thumbExt = d(lm, 4, 17, aspect) > d(lm, 3, 17, aspect) * 1.05f
        if (ext == 4 && thumbExt && thumbIndex > 0.5f * size) return Gesture.OPEN_PALM
        if (folded == 4) return Gesture.FIST
        return Gesture.NONE
    }
}

/** Fires a gesture once after it has been held long enough; must be released/changed before it can fire again. */
class GestureDebouncer(
    private val holdMs: Map<Gesture, Long> = mapOf(Gesture.OPEN_PALM to 700L, Gesture.FIST to 700L, Gesture.PINCH to 250L),
    private val cooldownMs: Long = 1200L,
    private val noneGraceMs: Long = 150L,
) {
    private var cur = Gesture.NONE
    private var since = 0L
    private var armed = false
    private var lastFire = -1_000_000L
    private var lastNonNone = -1_000_000L

    fun update(g: Gesture, now: Long): Gesture? {
        var gg = g
        if (g == Gesture.NONE) { if (cur != Gesture.NONE && now - lastNonNone < noneGraceMs) gg = cur } else lastNonNone = now
        if (gg != cur) { cur = gg; since = now; armed = true }
        if (cur != Gesture.NONE && armed && now - since >= (holdMs[cur] ?: 700L) && now - lastFire >= cooldownMs) {
            armed = false; lastFire = now
            return cur
        }
        return null
    }
}
