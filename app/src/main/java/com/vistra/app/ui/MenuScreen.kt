package com.vistra.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import com.vistra.app.AppState
import com.vistra.app.Screen
import com.vistra.app.hud.InfoBar
import com.vistra.app.vistra

@Composable
fun MenuScreen() {
    val ctx = LocalContext.current
    val app = ctx.vistra
    Column(Modifier.fillMaxSize().background(VColors.Midnight).systemBarsPadding().padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(8.dp))
        InfoBar(app.hud, app.prefs, Modifier.fillMaxWidth())
        Column(
            Modifier.fillMaxWidth().padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Outlined.Vrpano, null, tint = VColors.Blue, modifier = Modifier.size(40.dp))
            Spacer(Modifier.height(6.dp))
            Text("VISTRA", color = VColors.Text, fontSize = 30.sp, letterSpacing = 8.sp)
            Text("SEE BEYOND REALITY.", color = VColors.Blue, fontSize = 11.sp, letterSpacing = 3.sp, textAlign = TextAlign.Center)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Item("Enter VR Camera", Icons.Outlined.Vrpano, primary = true) { AppState.go(Screen.VR_CAMERA) }
            Item("Pro Camera", Icons.Outlined.Tune) { AppState.go(Screen.PRO_CAMERA) }
            Item("Panorama Assistant", Icons.Outlined.Panorama) { AppState.go(Screen.PANORAMA) }
            Item("Record 360\u00B0 Video", Icons.Outlined.ThreeDRotation) { AppState.go(Screen.VIDEO360_REC) }
            Item("360\u00B0 Video Player", Icons.Outlined.SlowMotionVideo) { AppState.video360Uri = null; AppState.go(Screen.VIDEO360) }
            Item("360\u00B0 Viewer", Icons.Outlined.Language) { AppState.viewerUri = null; AppState.go(Screen.VIEWER) }
            Item("VR Theatre", Icons.Outlined.Movie) { AppState.go(Screen.THEATRE) }
            Item("Gallery", Icons.Outlined.PhotoLibrary) { AppState.go(Screen.GALLERY) }
            Item("Camera Settings", Icons.Outlined.Settings) { AppState.go(Screen.CAMERA_SETTINGS) }
            Item("VR Calibration", Icons.Outlined.CenterFocusStrong) { AppState.go(Screen.CALIBRATION) }
            Item("Information HUD", Icons.Outlined.Schedule) { AppState.go(Screen.HUD_SETTINGS) }
            Item("Hand Gestures", Icons.Outlined.PanTool) { AppState.go(Screen.GESTURES) }
            Item("Voice Commands", Icons.Outlined.Mic) { AppState.go(Screen.VOICE) }
            Item("Bluetooth Controller", Icons.Outlined.Gamepad) { AppState.go(Screen.CONTROLLER) }
            Item("Settings", Icons.Outlined.Build) { AppState.go(Screen.SETTINGS) }
            Item("Diagnostics", Icons.Outlined.BugReport) { AppState.go(Screen.DIAGNOSTICS) }
            Item("Help & Information", Icons.Outlined.Info) { AppState.go(Screen.HELP) }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun Item(text: String, icon: ImageVector, primary: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (primary) VColors.BlueDim else VColors.Glass)
            .border(1.dp, if (primary) VColors.Blue else VColors.Line, shape)
            .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (primary) VColors.Blue else VColors.Text, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(text, color = VColors.Text, fontSize = 15.sp)
    }
}
