package com.vistra.app

import android.Manifest
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.vistra.app.camera.ProCameraScreen
import com.vistra.app.hud.LocationHelper
import com.vistra.app.input.ControllerAction
import com.vistra.app.input.ControllerInput
import com.vistra.app.media.GalleryScreen
import com.vistra.app.pano.PanoramaScreen
import com.vistra.app.pano.ViewerScreen
import com.vistra.app.ui.*
import com.vistra.app.voice.VoiceEffect
import com.vistra.app.vr.CalibrationScreen
import com.vistra.app.vr.TheatreScreen
import com.vistra.app.vr.VrCameraScreen
import com.vistra.app.video360.Video360RecorderScreen
import com.vistra.app.video360.Video360Screen

class MainActivity : ComponentActivity() {
    private val locLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vistra.hud.refresh(force = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        AppState.requestLocationPermission = {
            vistra.prefs.locAsked = true
            locLauncher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
        }
        setContent { VistraTheme { Root() } }
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val action = ControllerInput.map(e.keyCode)
        val enabled = vistra.prefs.controllerEnabled
        if (e.action == KeyEvent.ACTION_DOWN) {
            AppState.lastKey = "${KeyEvent.keyCodeToString(e.keyCode)} (${e.keyCode}) -> ${action ?: "unmapped"}"
            if (action != null && enabled) {
                val h = AppState.controllerHandler
                val handled = when {
                    h != null -> h(action)
                    action == ControllerAction.BACK && e.keyCode != KeyEvent.KEYCODE_BACK && AppState.screen != Screen.MENU -> { AppState.back(); true }
                    else -> false
                }
                if (handled) return true
            }
        } else if (e.action == KeyEvent.ACTION_UP && action != null && enabled && AppState.controllerHandler != null) {
            return true
        }
        return super.dispatchKeyEvent(e)
    }
}

@Composable
private fun Root() {
    val act = LocalContext.current as MainActivity
    val prefs = act.vistra.prefs
    val screen = AppState.screen
    val vrViewer = prefs.viewerVr

    BackHandler(enabled = screen != Screen.MENU) {
        if ((screen == Screen.VIEWER || screen == Screen.VIDEO360) && prefs.viewerVr) prefs.viewerVr = false
        else { if (screen == Screen.VIEWER) AppState.viewerUri = null; if (screen == Screen.VIDEO360) AppState.video360Uri = null; AppState.back() }
    }
    VoiceEffect()

    LaunchedEffect(Unit) {
        act.vistra.hud.refresh()
        if (prefs.hudEnabled && prefs.hudDeviceLoc && !LocationHelper.hasPermission(act) && !prefs.locAsked) AppState.requestLocationPermission()
    }

    LaunchedEffect(screen, vrViewer, prefs.keepScreenOn) {
        val vrScreens = setOf(Screen.VR_CAMERA, Screen.CALIBRATION, Screen.THEATRE, Screen.VIDEO360_REC)
        act.requestedOrientation = when {
            screen in vrScreens || ((screen == Screen.VIEWER || screen == Screen.VIDEO360) && vrViewer) -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            screen == Screen.PANORAMA -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        val ctl = WindowInsetsControllerCompat(act.window, act.window.decorView)
        if (screen in vrScreens || screen == Screen.VIEWER || screen == Screen.VIDEO360) {
            ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(WindowInsetsCompat.Type.systemBars())
        } else ctl.show(WindowInsetsCompat.Type.systemBars())
        val keepOn = prefs.keepScreenOn && screen in (vrScreens + setOf(Screen.VIEWER, Screen.VIDEO360, Screen.PANORAMA, Screen.PRO_CAMERA, Screen.GESTURES))
        if (keepOn) act.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    Box(Modifier.fillMaxSize().background(VColors.Midnight)) {
        when (screen) {
            Screen.MENU -> MenuScreen()
            Screen.VR_CAMERA -> VrCameraScreen()
            Screen.PRO_CAMERA -> ProCameraScreen()
            Screen.PANORAMA -> PanoramaScreen()
            Screen.VIEWER -> ViewerScreen()
            Screen.THEATRE -> TheatreScreen()
            Screen.GALLERY -> GalleryScreen()
            Screen.CAMERA_SETTINGS -> CameraSettingsScreen()
            Screen.CALIBRATION -> CalibrationScreen()
            Screen.HUD_SETTINGS -> HudSettingsScreen()
            Screen.VOICE -> VoiceScreen()
            Screen.CONTROLLER -> ControllerScreen()
            Screen.SETTINGS -> GeneralSettingsScreen()
            Screen.DIAGNOSTICS -> DiagnosticsScreen()
            Screen.HELP -> HelpScreen()
            Screen.GESTURES -> GestureScreen()
            Screen.VIDEO360_REC -> Video360RecorderScreen()
            Screen.VIDEO360 -> Video360Screen()
        }
    }
}
