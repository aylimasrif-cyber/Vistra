package com.vistra.app.video360

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import com.vistra.app.Prefs
import com.vistra.app.camera.CameraController
import com.vistra.app.camera.CameraDiagnostics
import com.vistra.app.vr.OrientationTracker
import java.io.File
import kotlin.math.tan

object TrackStore {
    private fun dir(ctx: Context) = File(ctx.filesDir, "tracks").also { it.mkdirs() }
    private fun idOf(uri: Uri): Long? = runCatching { ContentUris.parseId(uri) }.getOrNull()

    fun save(ctx: Context, uri: Uri, track: TrackData): Boolean {
        val id = idOf(uri) ?: return false
        return runCatching { File(dir(ctx), "$id.v360").outputStream().use { track.write(it) }; true }.getOrDefault(false)
    }

    fun load(ctx: Context, uri: Uri): TrackData? {
        val id = idOf(uri) ?: return null
        val f = File(dir(ctx), "$id.v360")
        return if (f.exists()) f.inputStream().use { TrackData.read(it) } else null
    }
}

/**
 * "Sensor-mapped 360 video": a normal video plus the camera orientation of every moment.
 * While recording, a coverage map shows which directions have been filmed. On playback the frames are
 * painted back onto the sphere where they were filmed (see Video360Screen).
 */
class Video360Session(
    private val ctx: Context,
    private val cam: CameraController,
    private val tracker: OrientationTracker,
    private val prefs: Prefs,
) {
    var coverage by mutableFloatStateOf(0f)
        private set
    var grid = CoverageGrid()
        private set
    private var rec: TrackRecorder? = null
    private var t0 = 0L
    private var started = false
    private var n = 0
    private var tanH = 0.6f
    private var tanV = 0.4f

    fun start(onMessage: (String) -> Unit) {
        val (shortFov, longFov) = CameraDiagnostics.portraitFov(ctx, cam.cameraId)
        val s = prefs.panoFovScale
        val h = longFov * s; val v = shortFov * s      // recording is always landscape
        tanH = tan(Math.toRadians(h / 2.0)).toFloat(); tanV = tan(Math.toRadians(v / 2.0)).toFloat()
        val tr = TrackRecorder(h, v)
        rec = tr; grid = CoverageGrid(); coverage = 0f; started = false; n = 0
        tracker.onSample = { ts, m ->
            if (started) {
                tr.add((ts - t0) / 1e6f, m)
                grid.mark(m, tanH, tanV)
                if (++n % 15 == 0) coverage = grid.fraction()
            }
        }
        cam.startRecording(
            relPath = "Movies/Vistra/360",
            onStarted = { t0 = tracker.lastTs; started = true },
            onFinished = { uri -> finish(uri, onMessage) },
            onMessage = onMessage,
        )
    }

    fun stop() { cam.stopRecording() }

    private fun finish(uri: Uri?, onMessage: (String) -> Unit) {
        tracker.onSample = null
        started = false
        coverage = grid.fraction()
        val tr = rec; rec = null
        if (uri != null && tr != null && tr.count > 10) {
            onMessage(if (TrackStore.save(ctx, uri, tr.build())) "360 video saved (${(coverage * 100).toInt()}% of sphere)" else "Video saved, orientation track failed")
        }
    }
}
