package com.vistra.app.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vistra.app.AppState
import com.vistra.app.Prefs
import com.vistra.app.Screen
import com.vistra.app.vistra
import java.util.Locale

class VoiceController(private val ctx: Context, private val prefs: Prefs) {
    var listening by mutableStateOf(false)
        private set
    var lastHeard by mutableStateOf("")
        private set
    var lastReply by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    fun available(): Boolean = SpeechRecognizer.isRecognitionAvailable(ctx)
    fun hasMic(): Boolean = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun say(text: String) {
        lastReply = text
        if (!prefs.voiceSpeak) return
        if (tts == null) {
            tts = TextToSpeech(ctx) { s ->
                ttsReady = s == TextToSpeech.SUCCESS
                if (ttsReady) { tts?.language = Locale.getDefault(); tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "vistra") }
            }
        } else if (ttsReady) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "vistra")
        }
    }

    private var muted = false
    private fun muteBeep(on: Boolean) {
        try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (on && !muted) {
                am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_MUTE, 0)
                am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_MUTE, 0)
                muted = true
            } else if (!on && muted) {
                am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_UNMUTE, 0)
                am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_UNMUTE, 0)
                muted = false
            }
        } catch (e: SecurityException) { /* Do-Not-Disturb policy forbids it: keep the beep */ }
    }

    fun start() {
        if (active) return
        if (!available()) { error = "Speech recognition is not available on this device"; return }
        if (!hasMic()) { error = "Microphone permission not granted"; return }
        error = null
        active = true
        if (prefs.voiceMuteBeep) muteBeep(true)
        listen(0)
    }

    fun stop() {
        muteBeep(false)
        active = false
        listening = false
        main.removeCallbacksAndMessages(null)
        recognizer?.let { runCatching { it.cancel(); it.destroy() } }
        recognizer = null
    }

    private fun listen(delayMs: Long) {
        main.postDelayed({
            if (!active) return@postDelayed
            val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(ctx).also { it.setRecognitionListener(listener); recognizer = it }
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.voiceLang)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 4)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
            runCatching { r.startListening(i) }.onFailure { error = it.message; listen(1500) }
        }, delayMs)
    }

    fun dispatch(a: VoiceAction) {
        val handled = AppState.voiceHandler?.invoke(a) ?: false
        if (!handled) GlobalCommands.handle(ctx, a)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { listening = true }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() { listening = false }
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
        override fun onError(code: Int) {
            listening = false
            when (code) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { error = "Microphone permission missing"; active = false }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_SERVER -> {
                    recognizer?.let { runCatching { it.destroy() } }; recognizer = null
                    listen(1200)
                }
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> { error = "Speech service needs internet/offline pack"; listen(3000) }
                else -> listen(250) // no match / timeout: keep listening
            }
        }

        override fun onResults(results: Bundle?) {
            listening = false
            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            if (list.isNotEmpty()) lastHeard = list[0]
            for (s in list) {
                val a = VoiceCommands.parse(s)
                if (a != null) { dispatch(a); break }
            }
            listen(250)
        }
    }
}

object GlobalCommands {
    fun handle(ctx: Context, a: VoiceAction) {
        val app = ctx.vistra
        val prefs = app.prefs
        val hud = app.hud
        when (a) {
            VoiceAction.HudShow -> { prefs.hudEnabled = true; prefs.hudVisible = true; hud.refresh() }
            VoiceAction.HudHide -> prefs.hudVisible = false
            VoiceAction.HudExpand -> { prefs.hudEnabled = true; prefs.hudVisible = true; prefs.hudExpanded = true }
            VoiceAction.HudCollapse -> prefs.hudExpanded = false
            VoiceAction.HudTop -> prefs.hudTop = true
            VoiceAction.HudBottom -> prefs.hudTop = false
            VoiceAction.AskTime -> app.voice.say(hud.timeSentence())
            VoiceAction.AskWeather -> { hud.refresh(); app.voice.say(hud.weatherSentence()) }
            VoiceAction.OpenGallery -> AppState.go(Screen.GALLERY)
            VoiceAction.OpenViewer -> AppState.go(Screen.VIEWER)
            VoiceAction.OpenTheatre -> AppState.go(Screen.THEATRE)
            VoiceAction.OpenSettings -> AppState.go(Screen.SETTINGS)
            VoiceAction.Panorama -> AppState.go(Screen.PANORAMA)
            VoiceAction.Back -> AppState.back()
            else -> {}
        }
    }
}

/** Runs voice recognition while the app is in the foreground and voice is enabled. */
@Composable
fun VoiceEffect() {
    val ctx = LocalContext.current
    val voice = ctx.vistra.voice
    val enabled = ctx.vistra.prefs.voiceEnabled
    val owner = LocalLifecycleOwner.current
    DisposableEffect(enabled, owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (!enabled) return@LifecycleEventObserver
            when (e) {
                Lifecycle.Event.ON_RESUME -> voice.start()
                Lifecycle.Event.ON_PAUSE -> voice.stop()
                else -> {}
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); voice.stop() }
    }
}
