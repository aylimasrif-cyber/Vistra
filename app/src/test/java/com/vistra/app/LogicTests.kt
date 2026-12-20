package com.vistra.app

import com.vistra.app.gesture.Gesture
import com.vistra.app.gesture.GestureClassifier
import com.vistra.app.gesture.GestureDebouncer
import com.vistra.app.video360.CoverageGrid
import com.vistra.app.video360.TrackData
import com.vistra.app.video360.TrackRecorder
import com.vistra.app.voice.VoiceAction
import com.vistra.app.voice.VoiceCommands
import com.vistra.app.vr.Warp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class GestureTest {
    private fun hand(pose: String): FloatArray {
        val lm = FloatArray(63)
        fun p(i: Int, x: Float, y: Float) { lm[i * 3] = x; lm[i * 3 + 1] = y }
        p(0, 0.5f, 0.9f)
        p(1, 0.45f, 0.85f); p(2, 0.39f, 0.78f); p(3, 0.34f, 0.72f); p(4, 0.29f, 0.66f)
        val xs = floatArrayOf(0.42f, 0.5f, 0.58f, 0.65f); val ys = floatArrayOf(0.64f, 0.62f, 0.64f, 0.67f)
        for (f in 0..3) {
            val base = 5 + f * 4
            val folded = pose == "fist" || (pose == "pinch" && f == 0)
            p(base, xs[f], ys[f])
            if (!folded) { p(base + 1, xs[f], ys[f] - 0.10f); p(base + 2, xs[f], ys[f] - 0.17f); p(base + 3, xs[f], ys[f] - 0.23f) }
            else { p(base + 1, xs[f], ys[f] - 0.07f); p(base + 2, xs[f], ys[f] + 0.0f); p(base + 3, xs[f], ys[f] + 0.06f) }
        }
        if (pose == "pinch") { p(8, 0.43f, 0.42f); p(4, 0.44f, 0.43f) }
        if (pose == "fist") p(4, 0.45f, 0.66f)
        return lm
    }

    @Test fun classifiesPoses() {
        assertEquals(Gesture.OPEN_PALM, GestureClassifier.classify(hand("palm")))
        assertEquals(Gesture.FIST, GestureClassifier.classify(hand("fist")))
        assertEquals(Gesture.PINCH, GestureClassifier.classify(hand("pinch")))
        assertEquals(Gesture.NONE, GestureClassifier.classify(FloatArray(10)))
    }

    @Test fun debounceFiresOnceAfterHold() {
        val d = GestureDebouncer()
        var fired = 0
        var t = 0L
        while (t <= 600) { if (d.update(Gesture.OPEN_PALM, t) != null) fired++; t += 50 }
        assertEquals("must not fire before hold time", 0, fired)
        while (t <= 1500) { if (d.update(Gesture.OPEN_PALM, t) == Gesture.OPEN_PALM) fired++; t += 50 }
        assertEquals("fires exactly once while held", 1, fired)
        while (t <= 1900) { d.update(Gesture.NONE, t); t += 50 }
        while (t <= 3500) { if (d.update(Gesture.OPEN_PALM, t) == Gesture.OPEN_PALM) fired++; t += 50 }
        assertEquals("fires again after release", 2, fired)
    }

    @Test fun flickerDoesNotResetHold() {
        val d = GestureDebouncer()
        var fired = 0
        var t = 0L
        while (t <= 1000) { val g = if (t == 300L) Gesture.NONE else Gesture.OPEN_PALM; if (d.update(g, t) != null) fired++; t += 50 }
        assertEquals(1, fired)
    }
}

class VoiceCommandsTest {
    @Test fun parsesCommands() {
        assertEquals(VoiceAction.Photo, VoiceCommands.parse("Take a photo"))
        assertEquals(VoiceAction.StartRec, VoiceCommands.parse("start recording"))
        assertEquals(VoiceAction.StopRec, VoiceCommands.parse("Stop recording"))
        assertEquals(VoiceAction.Torch(true), VoiceCommands.parse("flashlight on"))
        assertEquals(VoiceAction.Torch(false), VoiceCommands.parse("turn the flashlight off"))
        assertEquals(VoiceAction.ZoomIn, VoiceCommands.parse("zoom in"))
        assertEquals(VoiceAction.ZoomTo(2.5f), VoiceCommands.parse("zoom to 2.5"))
        assertEquals(VoiceAction.FocusLock, VoiceCommands.parse("lock focus"))
        assertEquals(VoiceAction.HudShow, VoiceCommands.parse("Show information"))
        assertEquals(VoiceAction.HudHide, VoiceCommands.parse("hide information"))
        assertEquals(VoiceAction.HudExpand, VoiceCommands.parse("expand information"))
        assertEquals(VoiceAction.HudCollapse, VoiceCommands.parse("collapse information"))
        assertEquals(VoiceAction.HudTop, VoiceCommands.parse("move information to the top"))
        assertEquals(VoiceAction.HudBottom, VoiceCommands.parse("move information to the bottom"))
        assertEquals(VoiceAction.AskTime, VoiceCommands.parse("What time is it?"))
        assertEquals(VoiceAction.AskWeather, VoiceCommands.parse("What's the weather?"))
        assertNull(VoiceCommands.parse("blah blah"))
    }
}

class TrackAndWarpTest {
    private fun ident() = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

    @Test fun trackRoundTripAndInterpolation() {
        val rec = TrackRecorder(64f, 40f)
        for (i in 0 until 10) {
            val a = i * 0.1
            rec.add(i * 100f, floatArrayOf(Math.cos(a).toFloat(), -Math.sin(a).toFloat(), 0f, Math.sin(a).toFloat(), Math.cos(a).toFloat(), 0f, 0f, 0f, 1f))
        }
        val bos = ByteArrayOutputStream(); rec.build().write(bos)
        val back = TrackData.read(ByteArrayInputStream(bos.toByteArray()))
        assertNotNull(back)
        assertEquals(10, back!!.size); assertEquals(64f, back.hFov, 1e-6f)
        val out = FloatArray(9)
        assertTrue(back.matrixAt(250f, out))
        val a = 0.25
        assertEquals(Math.cos(a), out[0].toDouble(), 0.01)
        assertEquals(Math.sin(a), out[3].toDouble(), 0.01)
        assertTrue(back.matrixAt(99999f, out)); assertEquals(Math.cos(0.9), out[0].toDouble(), 1e-4)
        assertNull(TrackData.read(ByteArrayInputStream(byteArrayOf(1, 2, 3))))
    }

    @Test fun coverageGrowsWhenLooking() {
        val g = CoverageGrid()
        // looking north (yaw 0): R columns = right, up, -forward
        val m = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)
        g.mark(m, Math.tan(Math.toRadians(32.0)).toFloat(), Math.tan(Math.toRadians(20.0)).toFloat())
        assertTrue(g.fraction() > 0.01f && g.fraction() < 0.2f)
        assertTrue("north-horizon cell seen", g.seen[9 * 36 + 18] || g.seen[8 * 36 + 18])
        assertTrue("south cell not seen", !g.seen[9 * 36 + 0])
    }

    @Test fun warpSignsAndTrueScale() {
        val o = FloatArray(2)
        Warp.shift(0.05f, 0f, 0.7f, 0.5f, 1f, 1f, 1f, 1f, o)
        assertTrue("head turned right -> image shifts left", o[0] < 0f && o[1] == 0f)
        Warp.shift(0f, 0.05f, 0.7f, 0.5f, 1f, 1f, 1f, 1f, o)
        assertTrue("head turned up -> image shifts down", o[1] < 0f)
        Warp.shift(0.05f, 0f, 0.7f, 0.5f, 1f, 1f, -1f, 1f, o)
        assertTrue("flip inverts", o[0] > 0f)
        assertEquals(1.0, Warp.trueScale(80f, 80f, 1.0f, 1.0f).toDouble(), 1e-4)
        assertTrue(Warp.trueScale(60f, 90f, 1.78f, 1.08f) < 1f)
    }
}
