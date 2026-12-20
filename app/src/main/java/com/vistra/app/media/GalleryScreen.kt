package com.vistra.app.media

import android.content.Intent
import android.graphics.Bitmap
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.vistra.app.AppState
import com.vistra.app.Screen
import com.vistra.app.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TabChips(tabs: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tabs.forEachIndexed { i, t ->
            val shape = RoundedCornerShape(20.dp)
            Text(
                t, color = if (i == selected) VColors.Blue else VColors.Text, fontSize = 13.sp,
                modifier = Modifier.clip(shape).border(1.dp, if (i == selected) VColors.Blue else VColors.Line, shape)
                    .background(if (i == selected) VColors.BlueDim else VColors.Glass)
                    .clickable { onSelect(i) }.padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
    }
}

@Composable
fun Thumb(entry: MediaEntry, size: Int, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(null, entry.uri) {
        value = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.loadThumbnail(entry.uri, Size(size, size), null) }.getOrNull() }
    }
    Box(modifier.background(VColors.Panel)) {
        bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = scale) }
        if (entry.video) Icon(Icons.Outlined.PlayCircle, null, tint = VColors.Text, modifier = Modifier.align(Alignment.Center).size(28.dp))
    }
}

@Composable
fun MediaGrid(entries: List<MediaEntry>, modifier: Modifier = Modifier, onClick: (MediaEntry) -> Unit) {
    if (entries.isEmpty()) {
        Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            Text("Nothing here yet", color = VColors.Muted, fontSize = 13.sp)
        }
        return
    }
    LazyVerticalGrid(GridCells.Adaptive(96.dp), modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(entries, key = { it.uri.toString() }) { e ->
            Thumb(e, 300, Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).clickable { onClick(e) })
        }
    }
}

@Composable
fun GalleryScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(AppState.galleryTab) }
    var refresh by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<MediaEntry?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    val entries by produceState(emptyList<MediaEntry>(), tab, refresh) {
        value = withContext(Dispatchers.IO) { MediaStoreUtil.query(ctx, tab) }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { list ->
        scope.launch {
            val n = withContext(Dispatchers.IO) { list.count { MediaStoreUtil.importFrom(ctx, it) != null } }
            msg = "Imported $n of ${list.size}"; tab = 4; refresh++
        }
    }
    ScreenScaffold("Gallery", { AppState.back() }, scroll = false) {
        TabChips(MediaStoreUtil.tabs, tab) { tab = it; AppState.galleryTab = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VButton("Import", icon = Icons.Outlined.Download, onClick = { importer.launch(arrayOf("image/*", "video/*")) })
            VButton("Refresh", icon = Icons.Outlined.Refresh, onClick = { refresh++ })
        }
        msg?.let { Text(it, color = VColors.Blue, fontSize = 12.sp) }
        MediaGrid(entries, Modifier.weight(1f)) { selected = it }
    }
    selected?.let { e ->
        Dialog(onDismissRequest = { selected = null }) {
            GlassPanel(Modifier.fillMaxWidth(), strong = true) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Thumb(e, 1024, Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(12.dp)), ContentScale.Fit)
                    Text(e.name, color = VColors.Muted, fontSize = 11.sp, maxLines = 1)
                    if (e.video) {
                        VButton("Play as 360\u00B0 video", Modifier.fillMaxWidth(), Icons.Outlined.ThreeDRotation, accent = tab == 3) {
                            AppState.video360Uri = e.uri; selected = null; AppState.go(Screen.VIDEO360)
                        }
                        VButton("Watch in VR Theatre", Modifier.fillMaxWidth(), Icons.Outlined.Movie, accent = true) {
                            AppState.theatreUri = e.uri; selected = null; AppState.go(Screen.THEATRE)
                        }
                    } else {
                        VButton("View in 360\u00B0 viewer", Modifier.fillMaxWidth(), Icons.Outlined.Language, accent = true) {
                            AppState.viewerUri = e.uri; selected = null; AppState.go(Screen.VIEWER)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VButton("Share", Modifier.weight(1f), Icons.Outlined.Share) {
                            val send = Intent(Intent.ACTION_SEND).setType(ctx.contentResolver.getType(e.uri) ?: "*/*")
                                .putExtra(Intent.EXTRA_STREAM, e.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            ctx.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                        VButton("Delete", Modifier.weight(1f), Icons.Outlined.Delete) {
                            msg = try { ctx.contentResolver.delete(e.uri, null, null); "Deleted" } catch (ex: Exception) { "Cannot delete this item" }
                            selected = null; refresh++
                        }
                    }
                    VButton("Close", Modifier.fillMaxWidth()) { selected = null }
                }
            }
        }
    }
}
