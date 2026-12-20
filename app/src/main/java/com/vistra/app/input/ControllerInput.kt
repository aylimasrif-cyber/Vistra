package com.vistra.app.input

import android.view.KeyEvent

enum class ControllerAction { SELECT, BACK, VIDEO, RECENTER, ZOOM_IN, ZOOM_OUT, TORCH, FOCUS, MENU, LEFT, RIGHT, UP, DOWN }

object ControllerInput {
    /** Fixed, documented mapping for common Bluetooth gamepads / VR remotes / media-key remotes. */
    val mapping: List<Triple<String, String, ControllerAction>> = listOf(
        Triple("A / Enter / Center / Play-Pause / Headset hook", "Select (photo or highlighted button)", ControllerAction.SELECT),
        Triple("B / Escape", "Back / exit", ControllerAction.BACK),
        Triple("X", "Start / stop video", ControllerAction.VIDEO),
        Triple("Y", "Recenter view", ControllerAction.RECENTER),
        Triple("Volume up / D-pad up", "Zoom in", ControllerAction.ZOOM_IN),
        Triple("Volume down / D-pad down", "Zoom out", ControllerAction.ZOOM_OUT),
        Triple("L1", "Flashlight", ControllerAction.TORCH),
        Triple("R1", "Focus", ControllerAction.FOCUS),
        Triple("Start", "Open / close More menu", ControllerAction.MENU),
        Triple("D-pad left / right", "Move highlight in the button bar", ControllerAction.LEFT),
    )

    fun map(keyCode: Int): ControllerAction? = when (keyCode) {
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> ControllerAction.SELECT
        KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_ESCAPE -> ControllerAction.BACK
        KeyEvent.KEYCODE_BUTTON_X -> ControllerAction.VIDEO
        KeyEvent.KEYCODE_BUTTON_Y -> ControllerAction.RECENTER
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_DPAD_UP -> ControllerAction.ZOOM_IN
        KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_DPAD_DOWN -> ControllerAction.ZOOM_OUT
        KeyEvent.KEYCODE_BUTTON_L1 -> ControllerAction.TORCH
        KeyEvent.KEYCODE_BUTTON_R1 -> ControllerAction.FOCUS
        KeyEvent.KEYCODE_BUTTON_START -> ControllerAction.MENU
        KeyEvent.KEYCODE_DPAD_LEFT -> ControllerAction.LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> ControllerAction.RIGHT
        else -> null
    }
}
