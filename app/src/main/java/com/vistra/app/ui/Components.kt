package com.vistra.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    corner: Dp = 16.dp,
    strong: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(corner)
    Box(
        modifier
            .clip(shape)
            .background(if (strong) VColors.GlassStrong else VColors.Glass)
            .border(1.dp, VColors.BlueDim, shape),
        content = content,
    )
}

@Composable
fun ScreenScaffold(
    title: String,
    onBack: () -> Unit,
    scroll: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(VColors.Midnight).systemBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = VColors.Text)
            }
            Text(title.uppercase(), color = VColors.Text, fontSize = 14.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Medium)
        }
        val m = Modifier.fillMaxWidth().weight(1f)
        Column(
            (if (scroll) m.verticalScroll(rememberScrollState()) else m).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text.uppercase(), color = VColors.Blue, fontSize = 11.sp, letterSpacing = 2.sp, modifier = Modifier.padding(top = 8.dp))
}

@Composable
fun BodyText(text: String, muted: Boolean = true) {
    Text(text, color = if (muted) VColors.Muted else VColors.Text, fontSize = 13.sp, lineHeight = 19.sp)
}

@Composable
fun ToggleRow(title: String, sub: String? = null, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    GlassPanel(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = if (enabled) VColors.Text else VColors.Muted, fontSize = 15.sp)
                if (sub != null) Text(sub, color = VColors.Muted, fontSize = 12.sp)
            }
            Switch(
                checked = checked, onCheckedChange = onChange, enabled = enabled,
                colors = SwitchDefaults.colors(checkedTrackColor = VColors.Blue, checkedThumbColor = VColors.Midnight),
            )
        }
    }
}

@Composable
fun SliderRow(
    title: String, value: Float, range: ClosedFloatingPointRange<Float>, label: String,
    enabled: Boolean = true, onChange: (Float) -> Unit,
) {
    GlassPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row {
                Text(title, color = VColors.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text(label, color = VColors.Blue, fontSize = 14.sp)
            }
            Slider(
                value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange,
                valueRange = range, enabled = enabled,
                colors = SliderDefaults.colors(thumbColor = VColors.Blue, activeTrackColor = VColors.Blue, inactiveTrackColor = VColors.Line),
            )
        }
    }
}

@Composable
fun ChoiceRow(title: String, options: List<String>, selected: Int, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    GlassPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = VColors.Text, fontSize = 15.sp)
            options.forEachIndexed { i, o ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled) { onSelect(i) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = i == selected, onClick = { if (enabled) onSelect(i) }, enabled = enabled,
                        colors = RadioButtonDefaults.colors(selectedColor = VColors.Blue, unselectedColor = VColors.Muted),
                    )
                    Text(o, color = if (enabled) VColors.Text else VColors.Muted, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
fun VButton(
    text: String, modifier: Modifier = Modifier, icon: ImageVector? = null,
    accent: Boolean = false, enabled: Boolean = true, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    OutlinedButton(
        onClick = onClick, enabled = enabled, shape = shape, modifier = modifier,
        border = BorderStroke(1.dp, if (accent) VColors.Blue else VColors.Line),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (accent) VColors.BlueDim else VColors.Glass, contentColor = VColors.Text,
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (accent) VColors.Blue else VColors.Text, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(text, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}

/** Asks for runtime permissions; shows [content] when all [required] are granted. */
@Composable
fun RequirePermissions(all: List<String>, required: List<String>, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    fun ok() = required.all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }
    var granted by remember { mutableStateOf(ok()) }
    var asked by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = ok(); asked = true
    }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(all.toTypedArray()) }
    if (granted) {
        content()
    } else {
        Column(
            Modifier.fillMaxSize().background(VColors.Midnight).systemBarsPadding().padding(24.dp),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("PERMISSION NEEDED", color = VColors.Blue, letterSpacing = 2.sp, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            val names = required.joinToString { it.substringAfterLast('.').lowercase().replace('_', ' ') }
            Text("VISTRA needs: $names", color = VColors.Text, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            VButton("Grant permission", accent = true, onClick = { launcher.launch(all.toTypedArray()) })
            if (asked) {
                Spacer(Modifier.height(10.dp))
                VButton("Open app settings", onClick = {
                    ctx.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                })
            }
        }
    }
}

val CAMERA_PERMS = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
