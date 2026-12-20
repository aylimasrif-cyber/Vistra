@file:OptIn(ExperimentalCamera2Interop::class)

package com.vistra.app.camera

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.vistra.app.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** Wraps CameraX: preview, photo, video, zoom, focus, torch, exposure and Camera2 pro controls. */
class CameraController(private val ctx: Context, private val prefs: Prefs) {
    private var provider: ProcessCameraProvider? = null
    var camera: Camera? = null
        private set
    private var preview: Preview? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private val bg = Executors.newSingleThreadExecutor()
    private val main = ContextCompat.getMainExecutor(ctx)
    private var released = false

    // observable state
    var ready by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var zoom by mutableFloatStateOf(1f); private set
    var minZoom by mutableFloatStateOf(1f); private set
    var maxZoom by mutableFloatStateOf(1f); private set
    var torch by mutableStateOf(false); private set
    var hasFlash by mutableStateOf(false); private set
    var isRecording by mutableStateOf(false); private set
    var recSeconds by mutableIntStateOf(0); private set
    var expIndex by mutableIntStateOf(0); private set
    var expMin by mutableIntStateOf(0); private set
    var expMax by mutableIntStateOf(0); private set
    var expStep by mutableFloatStateOf(0f); private set
    var afLocked by mutableStateOf(false); private set
    var videoSupported by mutableStateOf(true); private set
    var analysisActive by mutableStateOf(false); private set
    var cameraId by mutableStateOf(""); private set
    val hdrSupported: Boolean = CameraDiagnostics.hdrSupported(ctx)

    // pro controls
    var awbMode by mutableIntStateOf(CaptureRequest.CONTROL_AWB_MODE_AUTO); private set
    var manualExposure by mutableStateOf(false); private set
    var iso by mutableIntStateOf(100); private set
    var shutterNs by mutableStateOf(10_000_000L); private set
    var manualFocus by mutableStateOf(false); private set
    var focusDiopter by mutableFloatStateOf(0f); private set
    var isoRange: ClosedRange<Int>? = null; private set
    var shutterRange: ClosedRange<Long>? = null; private set
    var minFocusDiopter = 0f; private set
    var awbModes: List<Int> = emptyList(); private set

    private fun timestamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    fun bind(
        owner: LifecycleOwner, surfaceProvider: Preview.SurfaceProvider,
        analysis: ((ImageProxy) -> Unit)? = null, lowLatency: Boolean = false,
    ) {
        released = false
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            if (released) return@addListener
            try {
                val p = future.get()
                provider = p
                val hdr = prefs.hdr && hdrSupported
                try {
                    bindUseCases(p, owner, surfaceProvider, hdr, analysis, lowLatency)
                } catch (e: Exception) {
                    if (!hdr) throw e
                    bindUseCases(p, owner, surfaceProvider, false, analysis, lowLatency) // HDR scene mode rejected: fall back
                }
            } catch (e: Exception) {
                error = "Camera failed: ${e.message}"
            }
        }, main)
    }

    private fun bindUseCases(
        p: ProcessCameraProvider, owner: LifecycleOwner, sp: Preview.SurfaceProvider, useHdr: Boolean,
        analysis: ((ImageProxy) -> Unit)?, lowLatency: Boolean,
    ) {
        p.unbindAll()
        val previewSize = if (prefs.perfMode) Size(1280, 720) else Size(1920, 1080)
        val previewRes = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(ResolutionStrategy(previewSize, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
            .build()
        val photoRes = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .build()
        val pb = Preview.Builder().setResolutionSelector(previewRes)
        val ib = ImageCapture.Builder().setResolutionSelector(photoRes).setCaptureMode(
            if (prefs.photoMaxQuality) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
        )
        if (lowLatency && prefs.vrFps30) {
            CameraDiagnostics.pickFpsRange(ctx)?.let { r ->
                Camera2Interop.Extender(pb).setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, r)
            }
        }
        if (useHdr) {
            Camera2Interop.Extender(pb)
                .setCaptureRequestOption(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_USE_SCENE_MODE)
                .setCaptureRequestOption(CaptureRequest.CONTROL_SCENE_MODE, CaptureRequest.CONTROL_SCENE_MODE_HDR)
            Camera2Interop.Extender(ib)
                .setCaptureRequestOption(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_USE_SCENE_MODE)
                .setCaptureRequestOption(CaptureRequest.CONTROL_SCENE_MODE, CaptureRequest.CONTROL_SCENE_MODE_HDR)
        }
        val q = when (prefs.videoQuality) { 0 -> Quality.SD; 1 -> Quality.HD; 3 -> Quality.UHD; else -> Quality.FHD }
        val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(q, FallbackStrategy.lowerQualityOrHigherThan(q)))
            .build()
        val vc = VideoCapture.withOutput(recorder)
        val pv = pb.build().also { it.setSurfaceProvider(sp) }
        val ic = ib.build()
        val ia: ImageAnalysis? = analysis?.let { cb ->
            ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                        .build()
                )
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build().also { it.setAnalyzer(bg, cb) }
        }
        val sel = CameraSelector.DEFAULT_BACK_CAMERA
        // Samsung A-series (LIMITED hardware level) may refuse 4 simultaneous use cases: degrade gracefully.
        val attempts = ArrayList<List<UseCase>>()
        if (ia != null) { attempts.add(listOf(pv, ic, vc, ia)); attempts.add(listOf(pv, ic, ia)) }
        attempts.add(listOf(pv, ic, vc)); attempts.add(listOf(pv, ic))
        var bound: Camera? = null
        var used: List<UseCase> = emptyList()
        var lastErr: Exception? = null
        for (a in attempts) {
            try {
                p.unbindAll()
                bound = p.bindToLifecycle(owner, sel, *a.toTypedArray())
                used = a
                break
            } catch (e: IllegalArgumentException) { lastErr = e }
        }
        val cam: Camera = bound ?: throw (lastErr ?: IllegalStateException("No camera use-case combination is supported"))
        videoSupported = used.contains(vc)
        analysisActive = ia != null && used.contains(ia)
        preview = pv; imageCapture = ic; videoCapture = if (videoSupported) vc else null
        camera = cam
        cameraId = runCatching { Camera2CameraInfo.from(cam.cameraInfo).cameraId }.getOrDefault("")
        hasFlash = cam.cameraInfo.hasFlashUnit()
        cam.cameraInfo.zoomState.observe(owner) { z -> zoom = z.zoomRatio; minZoom = z.minZoomRatio; maxZoom = z.maxZoomRatio }
        cam.cameraInfo.torchState.observe(owner) { torch = it == TorchState.ON }
        val es = cam.cameraInfo.exposureState
        expMin = es.exposureCompensationRange.lower; expMax = es.exposureCompensationRange.upper
        expStep = es.exposureCompensationStep.toFloat(); expIndex = es.exposureCompensationIndex
        val info = Camera2CameraInfo.from(cam.cameraInfo)
        isoRange = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)?.let { it.lower..it.upper }
        shutterRange = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.let { it.lower..it.upper }
        minFocusDiopter = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        awbModes = info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)?.toList().orEmpty()
        ready = true
        error = null
    }

    /** Locks auto exposure + white balance (used during panorama capture so all shots match). */
    fun lockAeAwb(lock: Boolean) {
        val c = camera ?: return
        val b = CaptureRequestOptions.Builder()
        if (lock) {
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, true)
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, true)
        }
        Camera2CameraControl.from(c.cameraControl).setCaptureRequestOptions(b.build())
    }

    fun release() {
        released = true
        runCatching { recording?.stop() }
        recording = null
        runCatching { provider?.unbindAll() }
        camera = null; ready = false; isRecording = false
    }

    fun setRotation(rotation: Int) {
        preview?.targetRotation = rotation
        imageCapture?.targetRotation = rotation
        videoCapture?.targetRotation = rotation
    }

    // ---- basic controls
    fun applyZoom(ratio: Float) { camera?.cameraControl?.setZoomRatio(ratio.coerceIn(minZoom, maxZoom)) }
    fun zoomBy(factor: Float) = applyZoom(zoom * factor)
    fun resetZoom() = applyZoom(1f)
    fun toggleTorch() { if (hasFlash) camera?.cameraControl?.enableTorch(!torch) }
    fun applyTorch(on: Boolean) { if (hasFlash) camera?.cameraControl?.enableTorch(on) }
    fun setExposureIndex(i: Int) {
        camera?.cameraControl?.setExposureCompensationIndex(i.coerceIn(expMin, expMax)); expIndex = i.coerceIn(expMin, expMax)
    }

    fun focusAt(point: MeteringPoint, lock: Boolean = false) {
        val c = camera ?: return
        val b = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB)
        if (lock) b.disableAutoCancel() else b.setAutoCancelDuration(3, java.util.concurrent.TimeUnit.SECONDS)
        c.cameraControl.startFocusAndMetering(b.build())
        afLocked = lock
    }

    fun focusCenter(lock: Boolean = false) {
        focusAt(SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f), lock)
    }

    fun unlockFocus() { camera?.cameraControl?.cancelFocusAndMetering(); afLocked = false }

    // ---- pro controls (Camera2 interop)
    fun setAwb(mode: Int) { awbMode = mode; applyPro() }
    fun applyManualExposure(on: Boolean) { manualExposure = on; applyPro() }
    fun applyIso(v: Int) { iso = v; applyPro() }
    fun setShutter(ns: Long) { shutterNs = ns; applyPro() }
    fun applyManualFocus(on: Boolean) { manualFocus = on; applyPro() }
    fun applyFocusDiopter(v: Float) { focusDiopter = v; applyPro() }

    private fun applyPro() {
        val c = camera ?: return
        val b = CaptureRequestOptions.Builder()
        if (awbMode != CaptureRequest.CONTROL_AWB_MODE_AUTO) b.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, awbMode)
        if (manualExposure) {
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            b.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
            b.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, shutterNs)
        }
        if (manualFocus) {
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            b.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, focusDiopter)
        }
        Camera2CameraControl.from(c.cameraControl).setCaptureRequestOptions(b.build())
    }

    // ---- capture
    fun takePhoto(onDone: (Boolean, String) -> Unit) {
        val ic = imageCapture ?: return onDone(false, "Camera not ready")
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "VISTRA_${timestamp()}")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Vistra")
        }
        val opts = ImageCapture.OutputFileOptions.Builder(ctx.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values).build()
        ic.takePicture(opts, main, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(r: ImageCapture.OutputFileResults) { onDone(true, "Photo saved") }
            override fun onError(e: ImageCaptureException) { onDone(false, "Photo failed: ${e.message}") }
        })
    }

    /** Upright, downscaled bitmap for the panorama stitcher. */
    fun captureBitmap(maxSide: Int, onDone: (Bitmap?) -> Unit) {
        val ic = imageCapture ?: return onDone(null)
        ic.takePicture(bg, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val out: Bitmap? = try {
                    val rot = image.imageInfo.rotationDegrees
                    val src = image.toBitmap()
                    val s = maxSide.toFloat() / maxOf(src.width, src.height)
                    val m = Matrix().apply { postRotate(rot.toFloat()); if (s < 1f) postScale(s, s) }
                    Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true).also { if (it !== src) src.recycle() }
                } catch (e: Throwable) { null } finally { image.close() }
                main.execute { onDone(out) }
            }
            override fun onError(e: ImageCaptureException) { main.execute { onDone(null) } }
        })
    }

    @SuppressLint("MissingPermission")
    fun startRecording(
        relPath: String = "Movies/Vistra",
        onStarted: (() -> Unit)? = null,
        onFinished: ((Uri?) -> Unit)? = null,
        onMessage: (String) -> Unit,
    ) {
        val vc = videoCapture ?: return onMessage("Video recording is not available with this camera configuration")
        if (recording != null) return
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "VISTRA_${timestamp()}")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
        }
        val out = MediaStoreOutputOptions.Builder(ctx.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values).build()
        var pending = vc.output.prepareRecording(ctx, out)
        val micOk = ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (prefs.recordAudio && micOk) pending = pending.withAudioEnabled()
        recSeconds = 0
        recording = pending.start(main) { ev ->
            when (ev) {
                is VideoRecordEvent.Start -> { isRecording = true; onStarted?.invoke() }
                is VideoRecordEvent.Status -> recSeconds = (ev.recordingStats.recordedDurationNanos / 1_000_000_000L).toInt()
                is VideoRecordEvent.Finalize -> {
                    isRecording = false; recording = null
                    onMessage(if (ev.hasError()) "Recording error (${ev.error})" else "Video saved")
                    onFinished?.invoke(if (ev.hasError()) null else ev.outputResults.outputUri)
                }
                else -> {}
            }
        }
    }

    fun stopRecording() { recording?.stop() }
}
