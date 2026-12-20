package com.vistra.app.voice

sealed interface VoiceAction {
    data object Photo : VoiceAction
    data object StartRec : VoiceAction
    data object StopRec : VoiceAction
    data class Torch(val on: Boolean?) : VoiceAction
    data object ZoomIn : VoiceAction
    data object ZoomOut : VoiceAction
    data object ZoomReset : VoiceAction
    data class ZoomTo(val x: Float) : VoiceAction
    data object Focus : VoiceAction
    data object FocusLock : VoiceAction
    data object FocusUnlock : VoiceAction
    data object OpenGallery : VoiceAction
    data object OpenViewer : VoiceAction
    data object OpenTheatre : VoiceAction
    data object OpenSettings : VoiceAction
    data object Panorama : VoiceAction
    data object Back : VoiceAction
    data object Recenter : VoiceAction
    data object Play : VoiceAction
    data object Pause : VoiceAction
    data object HudShow : VoiceAction
    data object HudHide : VoiceAction
    data object HudExpand : VoiceAction
    data object HudCollapse : VoiceAction
    data object HudTop : VoiceAction
    data object HudBottom : VoiceAction
    data object AskTime : VoiceAction
    data object AskWeather : VoiceAction
}

object VoiceCommands {
    val help = listOf(
        "Take a photo", "Start recording / Stop recording", "Flashlight on / off", "Zoom in / Zoom out / Reset zoom / Zoom to 2",
        "Focus / Lock focus / Unlock focus", "Open gallery / 360 viewer / theatre / settings / panorama", "Recenter", "Go back",
        "Show information / Hide information", "Expand information / Collapse information",
        "Move information to the top / bottom", "What time is it? / What's the weather?", "Play / Pause",
    )

    fun parse(raw: String): VoiceAction? {
        val t = raw.lowercase().replace("'", "").replace(Regex("[^a-z0-9. ]"), " ").replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty()) return null
        fun has(vararg w: String) = w.any { t.contains(it) }
        return when {
            has("information", "info bar", "info ") || t.endsWith(" info") -> when {
                has("move", "put") && has("top", "up") -> VoiceAction.HudTop
                has("move", "put") && has("bottom", "down") -> VoiceAction.HudBottom
                has("expand", "more") -> VoiceAction.HudExpand
                has("collapse", "compact", "less") -> VoiceAction.HudCollapse
                has("hide", "disable", "close") -> VoiceAction.HudHide
                has("show", "enable", "open") -> VoiceAction.HudShow
                else -> null
            }
            has("what time", "current time", "tell me the time") -> VoiceAction.AskTime
            has("weather", "temperature") -> VoiceAction.AskWeather
            has("stop recording", "stop video", "stop record", "end recording") -> VoiceAction.StopRec
            has("start recording", "record video", "start video", "begin recording", "start record") -> VoiceAction.StartRec
            has("take a photo", "take photo", "take a picture", "take picture", "capture photo", "snapshot", "photo") -> VoiceAction.Photo
            has("reset zoom", "zoom reset", "normal zoom") -> VoiceAction.ZoomReset
            Regex("zoom to (\\d+(\\.\\d+)?)").find(t) != null ->
                VoiceAction.ZoomTo(Regex("zoom to (\\d+(\\.\\d+)?)").find(t)!!.groupValues[1].toFloat())
            has("zoom in") -> VoiceAction.ZoomIn
            has("zoom out") -> VoiceAction.ZoomOut
            has("unlock focus", "focus unlock") -> VoiceAction.FocusUnlock
            has("lock focus", "focus lock") -> VoiceAction.FocusLock
            has("focus") -> VoiceAction.Focus
            has("flashlight", "torch", "flash") -> when {
                has(" off") || t.endsWith("off") -> VoiceAction.Torch(false)
                has(" on") || t.endsWith("on") -> VoiceAction.Torch(true)
                else -> VoiceAction.Torch(null)
            }
            has("gallery") -> VoiceAction.OpenGallery
            has("360", "viewer") -> VoiceAction.OpenViewer
            has("theatre", "theater", "cinema") -> VoiceAction.OpenTheatre
            has("panorama") -> VoiceAction.Panorama
            has("settings") -> VoiceAction.OpenSettings
            has("recenter", "re center", "center view") -> VoiceAction.Recenter
            has("go back", "exit", "close", "back") -> VoiceAction.Back
            has("pause") -> VoiceAction.Pause
            has("play", "resume") -> VoiceAction.Play
            else -> null
        }
    }
}

