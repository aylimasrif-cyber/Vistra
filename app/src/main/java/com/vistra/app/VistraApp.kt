package com.vistra.app

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vistra.app.hud.HudController
import com.vistra.app.input.ControllerAction
import com.vistra.app.voice.VoiceAction
import com.vistra.app.voice.VoiceController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class VistraApp : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var hud: HudController
        private set
    lateinit var voice: VoiceController
        private set
    lateinit var gestures: com.vistra.app.gesture.GestureController
        private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        hud = HudController(this, prefs, scope)
        voice = VoiceController(this, prefs)
        gestures = com.vistra.app.gesture.GestureController(this, prefs)
    }
}

val Context.vistra: VistraApp get() = applicationContext as VistraApp

enum class Screen {
    MENU, VR_CAMERA, PRO_CAMERA, PANORAMA, VIEWER, THEATRE, GALLERY, CAMERA_SETTINGS,
    CALIBRATION, HUD_SETTINGS, VOICE, CONTROLLER, SETTINGS, DIAGNOSTICS, HELP,
    GESTURES, VIDEO360_REC, VIDEO360
}

/** Navigation + cross-screen state (single activity, no nav library). */
object AppState {
    var screen by mutableStateOf(Screen.MENU)
    private val stack = ArrayDeque<Screen>()
    var viewerUri by mutableStateOf<Uri?>(null)
    var theatreUri by mutableStateOf<Uri?>(null)
    var video360Uri by mutableStateOf<Uri?>(null)
    var galleryTab by mutableIntStateOf(0)
    var lastKey by mutableStateOf("-")

    /** Set by the active screen; return true if the action was handled. */
    var voiceHandler: ((VoiceAction) -> Boolean)? = null
    var controllerHandler: ((ControllerAction) -> Boolean)? = null

    fun go(s: Screen) {
        if (s == screen) return
        stack.addLast(screen)
        screen = s
    }

    fun back() {
        screen = if (stack.isEmpty()) Screen.MENU else stack.removeLast()
    }

    fun home() {
        stack.clear()
        screen = Screen.MENU
    }

    /** Hooks installed by MainActivity (permission launchers). */
    var requestLocationPermission: () -> Unit = {}
}
