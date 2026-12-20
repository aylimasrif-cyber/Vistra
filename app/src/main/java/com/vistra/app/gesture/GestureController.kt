package com.vistra.app.gesture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.camera.core.ImageProxy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import com.vistra.app.Prefs
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

/**
 * Hand tracking with MediaPipe HandLandmarker on the camera's analysis stream.
 * Gestures: OPEN PALM held = show/hide interface, PINCH = select / photo, FIST held = recenter.
 * The model file (~8 MB) is bundled at build time when possible, otherwise downloaded once on first use.
 */
class GestureController(private val ctx: Context, private val prefs: Prefs) {
    var status by mutableStateOf("Hand gestures off")
        private set
    var modelReady by mutableStateOf(false)
        private set
    var gesture by mutableStateOf(Gesture.NONE)
        private set
    var handVisible by mutableStateOf(false)
        private set
    /** Latest landmarks (21 x,y,z) for drawing the test overlay; null when no hand. */
    @Volatile var landmarks: FloatArray? = null
        private set
    @Volatile var aspect = 1f
        private set
    @Volatile var onGesture: ((Gesture) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private var landmarker: HandLandmarker? = null
    private val debouncer = GestureDebouncer()
    private var preparing = false
    private var lastAnalysis = 0L
    private var frameAspect = 1f

    private fun modelFile() = File(ctx.filesDir, "hand_landmarker.task")

    /** Loads (or downloads) the model, then creates the landmarker. Safe to call repeatedly. */
    fun prepare() {
        if (landmarker != null || preparing) return
        preparing = true
        status = "Preparing hand tracking..."
        thread(name = "vistra-hand-init") {
            try {
                val f = modelFile()
                if (!f.exists() || f.length() < 1_000_000) {
                    val fromAssets = runCatching { ctx.assets.open("hand_landmarker.task").use { i -> f.outputStream().use { o -> i.copyTo(o) } }; true }.getOrDefault(false)
                    if (!fromAssets) download(f)
                }
                val bytes = f.readBytes()
                val buf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes)
                buf.rewind()
                val base = BaseOptions.builder().setModelAssetBuffer(buf).build()
                val opts = HandLandmarker.HandLandmarkerOptions.builder()
                    .setBaseOptions(base)
                    .setRunningMode(RunningMode.LIVE_STREAM)
                    .setNumHands(1)
                    .setMinHandDetectionConfidence(0.5f)
                    .setMinHandPresenceConfidence(0.5f)
                    .setMinTrackingConfidence(0.5f)
                    .setResultListener { result, _ -> onResult(result) }
                    .setErrorListener { e -> main.post { status = "Hand tracking error: ${e.message}" } }
                    .build()
                landmarker = HandLandmarker.createFromOptions(ctx, opts)
                main.post { modelReady = true; status = "Hand tracking ready" }
            } catch (e: Throwable) {
                main.post { modelReady = false; status = "Hand tracking unavailable: ${e.message}" }
            } finally {
                preparing = false
            }
        }
    }

    private fun download(dest: File) {
        main.post { status = "Downloading hand model (one time, ~8 MB)..." }
        val url = "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task"
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 30000
        val tmp = File(dest.path + ".part")
        try {
            if (c.responseCode != 200) throw RuntimeException("download failed: HTTP ${c.responseCode} (check internet)")
            c.inputStream.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
            if (!tmp.renameTo(dest)) throw RuntimeException("could not store model")
        } finally { c.disconnect(); tmp.delete() }
    }

    /** Called on the CameraX analysis thread. Always closes the image. */
    fun analyze(image: ImageProxy) {
        val lm = landmarker
        val now = SystemClock.uptimeMillis()
        if (lm == null || !prefs.gestures || now - lastAnalysis < 66) { image.close(); return }
        lastAnalysis = now
        try {
            val rot = image.imageInfo.rotationDegrees
            var bmp: Bitmap = image.toBitmap()
            if (rot != 0) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot.toFloat()) }, true)
            frameAspect = bmp.width.toFloat() / bmp.height
            lm.detectAsync(BitmapImageBuilder(bmp).build(), now)
        } catch (e: Throwable) {
            // ignore single frame failures
        } finally {
            image.close()
        }
    }

    private fun onResult(result: HandLandmarkerResult) {
        val hands = result.landmarks()
        val now = SystemClock.uptimeMillis()
        if (hands.isEmpty()) {
            landmarks = null
            val fired = debouncer.update(Gesture.NONE, now)
            main.post { handVisible = false; gesture = Gesture.NONE; if (fired != null) onGesture?.invoke(fired) }
            return
        }
        val h = hands[0]
        val arr = FloatArray(63)
        for (i in 0 until 21) { arr[i * 3] = h[i].x(); arr[i * 3 + 1] = h[i].y(); arr[i * 3 + 2] = h[i].z() }
        landmarks = arr; aspect = frameAspect
        val g = GestureClassifier.classify(arr, frameAspect)
        val fired = debouncer.update(g, now)
        main.post { handVisible = true; gesture = g; if (fired != null) onGesture?.invoke(fired) }
    }

    fun close() {
        landmarker?.close(); landmarker = null; modelReady = false
    }
}
