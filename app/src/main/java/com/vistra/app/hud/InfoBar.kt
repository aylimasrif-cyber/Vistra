package com.vistra.app.hud

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vistra.app.Prefs
import com.vistra.app.ui.VColors
import kotlinx.coroutines.delay

/**
 * Real-time glass information bar. Compact: "16:00 | 18 DEC | 8°C | CLOUDY | STOCKHOLM".
 * [drive] = true for exactly one instance on screen: it ticks the clock and refreshes weather.
 */
@Composable
fun InfoBar(hud: HudController, prefs: Prefs, modifier: Modifier = Modifier, drive: Boolean = true) {
    if (!prefs.hudEnabled || !prefs.hudVisible) return
    if (drive) {
        LaunchedEffect(Unit) {
            while (true) { hud.tick(); delay(1000L - System.currentTimeMillis() % 1000L) }
        }
        LaunchedEffect(Unit) {
            while (true) { hud.refresh(); delay(30_000) }
        }
    }
    val now = hud.now
    val w = hud.weather
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .clip(shape)
            .background(VColors.Glass)
            .border(1.dp, VColors.BlueDim, shape)
            .clickable { prefs.hudExpanded = !prefs.hudExpanded }
            .animateContentSize()
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        // compact line
        Row(verticalAlignment = Alignment.CenterVertically) {
            Seg(hud.fmtClock(now), bold = true)
            Sep(); Seg(hud.fmtShortDate(now))
            Sep()
            val stale = hud.isStale()
            if (w != null && !stale) {
                Seg(hud.fmtTemp(w.tempC)); Sep(); Seg(w.condition.uppercase())
            } else if (w != null) {
                Seg("WEATHER OUTDATED", color = VColors.Muted)
            } else {
                val s = hud.statusLabel().ifEmpty { "NO WEATHER DATA" }
                Seg(s, color = VColors.Muted)
            }
            Sep()
            Seg(w?.place?.uppercase() ?: "--", modifier = Modifier.weight(1f, fill = false))
        }
        if (prefs.hudExpanded) {
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(VColors.Line))
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Line("TIME", hud.fmtClock(now, seconds = true))
                    Line("DATE", hud.fmtLongDate(now))
                    Line("PLACE", w?.place ?: "--")
                    if (w != null) Line("SUN", "\u2191 ${w.sunrise}   \u2193 ${w.sunset}")
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (w != null) {
                        Line("NOW", "${hud.fmtTemp(w.tempC)}, ${w.condition}")
                        Line("FEELS", hud.fmtTemp(w.feelsC))
                        Line("HIGH / LOW", "${hud.fmtTemp(w.highC)} / ${hud.fmtTemp(w.lowC)}")
                        Line("HUMIDITY", "${w.humidity}%  WIND ${Math.round(w.windKmh)} km/h")
                        Line("PRESSURE", "${Math.round(w.pressureHpa)} hPa")
                    } else {
                        Line("WEATHER", hud.statusLabel().ifEmpty { "No data yet" })
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            val upd = if (w == null) "never" else {
                val min = ((now - w.fetchedAt) / 60_000L).coerceAtLeast(0)
                "${hud.fmtClock(w.fetchedAt)} (${if (min < 1) "just now" else "$min min ago"})"
            }
            val extra = hud.statusLabel().let { if (it.isNotEmpty() && w != null) "  \u2022  $it" else "" }
            Text(
                "UPDATED $upd$extra", color = if (hud.isStale()) VColors.Red else VColors.Muted,
                fontSize = 9.sp, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Seg(text: String, modifier: Modifier = Modifier, bold: Boolean = false, color: androidx.compose.ui.graphics.Color = VColors.Text) {
    Text(
        text, modifier = modifier, color = color, fontSize = 11.sp, letterSpacing = 0.8.sp,
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Sep() {
    Box(Modifier.padding(horizontal = 7.dp).width(1.dp).height(10.dp).background(VColors.Blue.copy(alpha = 0.6f)))
}

@Composable
private fun Line(label: String, value: String) {
    Row {
        Text(label, color = VColors.Blue, fontSize = 9.sp, letterSpacing = 1.sp, modifier = Modifier.width(62.dp))
        Text(value, color = VColors.Text, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
