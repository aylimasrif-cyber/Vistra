package com.vistra.app.ui

import android.Manifest
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vistra.app.AppState
import com.vistra.app.Screen
import com.vistra.app.camera.CameraController
import com.vistra.app.camera.CameraDiagnostics
import com.vistra.app.hud.GeoResult
import com.vistra.app.hud.InfoBar
import com.vistra.app.hud.LocationHelper
import com.vistra.app.hud.WeatherRepository
import com.vistra.app.input.ControllerInput
import com.vistra.app.vistra
import com.vistra.app.voice.VoiceCommands
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun CameraSettingsScreen() {
    val ctx = LocalContext.current
    val prefs = ctx.vistra.prefs
    val hdrOk = remember { CameraDiagnostics.hdrSupported(ctx) }
    ScreenScaffold("Camera Settings", { AppState.back() }) {
        ChoiceRow("Capture format", listOf("Normal photo", "360\u00B0 / Panoramic", "Both formats"), prefs.captureFormat) { prefs.captureFormat = it }
        BodyText("Applies to the Photo button in VR Camera. 360\u00B0 opens the Panorama Assistant; Both saves a normal photo first, then opens the assistant.")
        ToggleRow("HDR", if (hdrOk) "Uses the camera's HDR scene mode (applies next time the camera opens)" else "Not supported by this camera", prefs.hdr, enabled = hdrOk) { prefs.hdr = it }
        ToggleRow("Maximum photo quality", "Off = faster capture", prefs.photoMaxQuality) { prefs.photoMaxQuality = it }
        ChoiceRow("Video quality", listOf("SD", "HD 720p", "Full HD 1080p", "4K (if supported)"), prefs.videoQuality) { prefs.videoQuality = it }
        BodyText("If the chosen quality is unavailable VISTRA falls back to the nearest supported one.")
        ToggleRow("Record audio with video", null, prefs.recordAudio) { prefs.recordAudio = it }
        SectionTitle("Panorama")
        ChoiceRow("Panorama width", listOf("3072 px (faster, less memory)", "4096 px"), if (prefs.panoRes == 3072) 0 else 1) { prefs.panoRes = if (it == 0) 3072 else 4096 }
        SliderRow("Field-of-view correction", prefs.panoFovScale, 0.8f..1.2f, "%.2f".format(Locale.US, prefs.panoFovScale)) { prefs.panoFovScale = it }
        BodyText("If stitched seams show doubled objects, lower this value; if gaps appear, raise it.")
        SectionTitle("Mixed reality")
        ToggleRow("Rotational time-warp", "Shifts the camera image to cancel head movement since it was captured (needs sensor clock = realtime; test with Calibration > Warp)", prefs.timewarp) { prefs.timewarp = it }
        ToggleRow("Pin information bar in space", "Off = fixed to the view. On = floats in the world above the horizon", prefs.hudPinned) { prefs.hudPinned = it }
        SliderRow("Headset lens vertical field of view", prefs.lensFov, 60f..110f, "%.0f\u00B0".format(Locale.US, prefs.lensFov)) { prefs.lensFov = it }
        var trueMsg by remember { mutableStateOf<String?>(null) }
        VButton("Apply true-size passthrough scale", Modifier.fillMaxWidth(), Icons.Outlined.Straighten) {
            val dm = ctx.resources.displayMetrics
            val va = (maxOf(dm.widthPixels, dm.heightPixels) / 2f) / minOf(dm.widthPixels, dm.heightPixels)
            val vImg = CameraDiagnostics.portraitFov(ctx, null).first
            prefs.calScale = com.vistra.app.vr.Warp.trueScale(vImg, prefs.lensFov, 16f / 9f, va)
            trueMsg = "Scale set to %.2f - objects now appear at their real angular size".format(Locale.US, prefs.calScale)
        }
        trueMsg?.let { BodyText(it) }
        BodyText("Depth occlusion and surface anchors need ARCore depth, which is not available for this phone/headset setup.")
        SectionTitle("Samsung Galaxy A25 compatibility")
        ToggleRow("Performance mode (720p preview)", "Cooler and lower latency; image slightly softer", prefs.perfMode) { prefs.perfMode = it }
        ToggleRow("Lock passthrough to 30 fps", "Steady frame timing in VR camera", prefs.vrFps30) { prefs.vrFps30 = it }
        VButton("Hand gestures", Modifier.fillMaxWidth(), Icons.Outlined.PanTool) { AppState.go(Screen.GESTURES) }
        VButton("Pro camera controls", Modifier.fillMaxWidth(), Icons.Outlined.Tune) { AppState.go(Screen.PRO_CAMERA) }
    }
}

@Composable
fun VoiceScreen() {
    val ctx = LocalContext.current
    val app = ctx.vistra
    val prefs = app.prefs
    val voice = app.voice
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> prefs.voiceEnabled = ok }
    ScreenScaffold("Voice Commands", { AppState.back() }) {
        ToggleRow("Voice commands", "Listens while the app is open", prefs.voiceEnabled) { on ->
            if (!on) prefs.voiceEnabled = false
            else if (voice.hasMic()) prefs.voiceEnabled = true
            else launcher.launch(Manifest.permission.RECORD_AUDIO)
        }
        ToggleRow("Spoken answers", "Time and weather are read aloud", prefs.voiceSpeak) { prefs.voiceSpeak = it }
        ToggleRow("Mute recogniser beep", "Silences the Samsung/Google listening sound while voice is on", prefs.voiceMuteBeep) { prefs.voiceMuteBeep = it }
        ChoiceRow("Recognition language", listOf("English (US)", "English (UK)"), if (prefs.voiceLang == "en-GB") 1 else 0) { prefs.voiceLang = if (it == 1) "en-GB" else "en-US" }
        BodyText("Service available: ${voice.available()}   Microphone: ${voice.hasMic()}   Listening: ${voice.listening}")
        voice.error?.let { Text(it, color = VColors.Red, fontSize = 12.sp) }
        if (voice.lastHeard.isNotEmpty()) BodyText("Last heard: \"${voice.lastHeard}\"", false)
        if (voice.lastReply.isNotEmpty()) BodyText("Last reply: ${voice.lastReply}", false)
        BodyText("Android's speech service restarts after every phrase and may play a short sound; commands are English only.")
        SectionTitle("Commands")
        VoiceCommands.help.forEach { BodyText("\u2022 $it", false) }
    }
}

@Composable
fun ControllerScreen() {
    val prefs = LocalContext.current.vistra.prefs
    ScreenScaffold("Bluetooth Controller", { AppState.back() }) {
        BodyText("Pair your controller in Android Bluetooth settings first. VISTRA reads its key presses directly; nothing else is needed.")
        ToggleRow("Enable controller input", "Also captures the phone's volume keys in VR screens", prefs.controllerEnabled) { prefs.controllerEnabled = it }
        SectionTitle("Test: press any button")
        GlassPanel(Modifier.fillMaxWidth()) { Text(AppState.lastKey, color = VColors.Blue, fontFamily = FontFamily.Monospace, fontSize = 13.sp, modifier = Modifier.padding(14.dp)) }
        BodyText("Shows the key code received and the action it maps to. If nothing appears, the controller is not sending key events (e.g. it is in mouse/mode-B).")
        SectionTitle("Mapping in VR Camera")
        ControllerInput.mapping.forEach { (keys, action, _) ->
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) { Text(keys, color = VColors.Text, fontSize = 13.sp); Text(action, color = VColors.Muted, fontSize = 12.sp) }
            }
        }
    }
}

@Composable
fun HudSettingsScreen() {
    val ctx = LocalContext.current
    val app = ctx.vistra
    val prefs = app.prefs
    val hud = app.hud
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<GeoResult>>(emptyList()) }
    var searchMsg by remember { mutableStateOf<String?>(null) }
    val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { hud.refresh(force = true) }
    LaunchedEffect(Unit) { hud.tick() }

    ScreenScaffold("Information HUD", { AppState.back() }) {
        InfoBar(hud, prefs, Modifier.fillMaxWidth())
        if (!prefs.hudEnabled || !prefs.hudVisible) BodyText(if (!prefs.hudEnabled) "The information bar is disabled." else "The information bar is hidden.")
        ToggleRow("Enable information bar", "Off disables it completely (no weather requests)", prefs.hudEnabled) { prefs.hudEnabled = it; if (it) hud.refresh() }
        ToggleRow("Show information bar", "Quick show / hide", prefs.hudVisible, enabled = prefs.hudEnabled) { prefs.hudVisible = it }
        ToggleRow("Expanded", "Compact line or detailed panel (tap the bar to toggle)", prefs.hudExpanded, enabled = prefs.hudEnabled) { prefs.hudExpanded = it }
        ChoiceRow("Position", listOf("Top", "Bottom"), if (prefs.hudTop) 0 else 1, enabled = prefs.hudEnabled) { prefs.hudTop = it == 0 }
        ToggleRow("24-hour clock", null, prefs.hud24h) { prefs.hud24h = it }
        ToggleRow("Fahrenheit", "Off = Celsius", prefs.hudFahrenheit) { prefs.hudFahrenheit = it }

        SectionTitle("Location & weather")
        ToggleRow("Use device location", "Asks for permission only when this is on", prefs.hudDeviceLoc) { on ->
            prefs.hudDeviceLoc = on
            if (on && !LocationHelper.hasPermission(ctx)) locLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            else hud.refresh(force = true)
        }
        BodyText("Manual location: " + if (prefs.hudManualName.isBlank()) "none selected" else prefs.hudManualName, false)
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true, label = { Text("Search a city") },
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = VColors.Blue, unfocusedBorderColor = VColors.Line, focusedLabelColor = VColors.Blue,
                focusedTextColor = VColors.Text, unfocusedTextColor = VColors.Text, cursorColor = VColors.Blue,
            ),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VButton("Search", Modifier.weight(1f), Icons.Outlined.Search, enabled = query.isNotBlank()) {
                scope.launch {
                    searchMsg = "Searching..."
                    try {
                        results = withContext(Dispatchers.IO) { WeatherRepository.geocode(query) }
                        searchMsg = if (results.isEmpty()) "No results" else null
                    } catch (e: Exception) { searchMsg = "Search failed - check your internet connection" }
                }
            }
            VButton("Clear manual", Modifier.weight(1f), enabled = prefs.hudManualName.isNotBlank()) {
                prefs.hudManualName = ""; prefs.hudDeviceLoc = true
            }
        }
        searchMsg?.let { BodyText(it) }
        results.forEach { r ->
            GlassPanel(Modifier.fillMaxWidth().clickable {
                prefs.hudManualName = r.name; prefs.hudManualLat = r.lat.toFloat(); prefs.hudManualLon = r.lon.toFloat()
                prefs.hudDeviceLoc = false; results = emptyList(); hud.refresh(force = true)
            }) { Column(Modifier.padding(12.dp)) { Text(r.name, color = VColors.Text, fontSize = 14.sp); Text(r.detail, color = VColors.Muted, fontSize = 12.sp) } }
        }
        VButton("Refresh weather now", Modifier.fillMaxWidth(), Icons.Outlined.Refresh, enabled = prefs.hudEnabled) { hud.refresh(force = true) }
        val st = hud.statusLabel()
        BodyText("Status: ${if (st.isEmpty()) "OK" else st}.  Weather refreshes about every 15 minutes while the bar is shown; data older than 60 minutes is marked OUTDATED.")
        BodyText("Weather data: Open-Meteo.com", true)
    }
}

@Composable
fun GeneralSettingsScreen() {
    val ctx = LocalContext.current
    val prefs = ctx.vistra.prefs
    var confirm by remember { mutableStateOf(false) }
    ScreenScaffold("Settings", { AppState.back() }) {
        ToggleRow("Keep screen on", "In camera, panorama, viewer and theatre", prefs.keepScreenOn) { prefs.keepScreenOn = it }
        ToggleRow("Gaze selection", "Look at a VR button to select it", prefs.gazeEnabled) { prefs.gazeEnabled = it }
        SliderRow("Gaze dwell time", prefs.dwellMs.toFloat(), 600f..3000f, "${prefs.dwellMs} ms", enabled = prefs.gazeEnabled) { prefs.dwellMs = it.toInt() }
        VButton("Headset calibration", Modifier.fillMaxWidth(), Icons.Outlined.CenterFocusStrong) { AppState.go(Screen.CALIBRATION) }
        VButton("Information HUD", Modifier.fillMaxWidth(), Icons.Outlined.Info) { AppState.go(Screen.HUD_SETTINGS) }
        VButton("Diagnostics & self-test", Modifier.fillMaxWidth(), Icons.Outlined.BugReport) { AppState.go(Screen.DIAGNOSTICS) }
        SectionTitle("Reset")
        if (!confirm) VButton("Reset all settings", Modifier.fillMaxWidth(), Icons.Outlined.RestartAlt) { confirm = true }
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VButton("Confirm reset", Modifier.weight(1f), accent = true) { prefs.resetAll(); confirm = false }
            VButton("Cancel", Modifier.weight(1f)) { confirm = false }
        }
        SectionTitle("About")
        BodyText("VISTRA 1.0.0 \u2013 SEE BEYOND REALITY.", false)
        BodyText("Primary device: Samsung Galaxy A25 5G with a plastic phone headset that leaves the rear camera uncovered. Compatibility with your exact headset must be verified on the device.")
    }
}

@Composable
fun HelpScreen() {
    ScreenScaffold("Help & Information", { AppState.back() }) {
        SectionTitle("First use")
        BodyText("1. Open Headset calibration on the phone first and make the grid/cross line up, then insert the phone in the headset.\n2. Look slightly downward to see the button bar. Keep the centre dot on a button until the ring fills, or tap it with a finger before you put the headset on.\n3. Use Recenter (More menu, controller Y, or say \"recenter\") whenever the bar drifts.", false)
        SectionTitle("VR Camera")
        BodyText("Live passthrough from the rear camera, split for both eyes. Photo, Video, Flash, Zoom, Focus and Gallery are on the bar; More has the information bar controls, recenter, 360 and exit.", false)
        SectionTitle("Information bar")
        BodyText("Shows time, date, real weather and place. Tap it (or say \"expand information\") for details. Hide, disable, top/bottom and units are in Information HUD settings.", false)
        SectionTitle("360\u00B0 Viewer & Panorama")
        BodyText("Panorama Assistant guides a full-circle capture (portrait) and stitches it using the motion sensors. The viewer shows 360\u00B0 images with touch, gyro or split VR mode. 360\u00B0 video is not supported.", false)
        SectionTitle("Known limits")
        BodyText("\u2022 Passthrough is a camera image, not depth-correct mixed reality; objects look slightly different in size and position than with the naked eye.\n\u2022 Sensor-based stitching can show seams; feature-based stitching is not included.\n\u2022 Voice commands are English only.\n\u2022 Hand gestures are not implemented.", false)
        SectionTitle("Testing")
        BodyText("Settings > Diagnostics & self-test runs checks and produces a report you can share. A full device/headset checklist is in docs/TESTING.md.", false)
    }
}

@Composable
fun DiagnosticsScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf(CameraDiagnostics.report(ctx)) }
    var tests by remember { mutableStateOf<List<TestResult>?>(null) }
    var running by remember { mutableStateOf(false) }
    ScreenScaffold("Diagnostics", { AppState.back() }) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VButton(if (running) "Running..." else "Run self-test", Modifier.weight(1f), Icons.Outlined.PlayArrow, accent = true, enabled = !running) {
                running = true
                scope.launch { tests = SelfTest.run(ctx); report = CameraDiagnostics.report(ctx); running = false }
            }
            VButton("Refresh", Modifier.weight(1f), Icons.Outlined.Refresh) { report = CameraDiagnostics.report(ctx) }
        }
        tests?.forEach { t ->
            val c = when (t.status) { "PASS" -> VColors.Green; "FAIL" -> VColors.Red; else -> VColors.Muted }
            Row {
                Text(t.status, color = c, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(44.dp))
                Text(t.name + if (t.detail.isNotEmpty()) " \u2013 ${t.detail}" else "", color = VColors.Text, fontSize = 12.sp)
            }
        }
        VButton("Share report", Modifier.fillMaxWidth(), Icons.Outlined.Share) {
            val text = (tests?.joinToString("\n", postfix = "\n\n") { "${it.status} ${it.name} ${it.detail}" } ?: "") + report
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        GlassPanel(Modifier.fillMaxWidth()) {
            Text(report, color = VColors.Text, fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 14.sp, modifier = Modifier.padding(10.dp))
        }
    }
}
