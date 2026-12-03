package app.openfiles.ui

import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.openfiles.data.FileItem
import app.openfiles.data.Fmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Image viewer: swipe between photos, pinch to zoom, Share / Delete / Info bar (reference screenshot 7). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImageViewer(items: List<FileItem>, start: Int, onClose: () -> Unit, onShare: (FileItem) -> Unit, onDelete: (FileItem) -> Unit, onInfo: (FileItem) -> Unit) {
    val pager = rememberPagerState(start) { items.size }
    var zoomed by remember { mutableStateOf(false) }
    val cur = items[pager.currentPage.coerceIn(0, items.lastIndex)]
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed) { page -> ZoomImage(items[page]) { zoomed = it } }
        Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .6f)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose) { Icon(Icons.Default.ArrowBack, null, tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text("${pager.currentPage + 1} of ${items.size}", color = Color.White, fontSize = 20.sp)
                Text(cur.name, color = Color(0xFFBBBBBB), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = .6f)).padding(vertical = 10.dp), Arrangement.SpaceEvenly) {
            listOf(Triple("Share", Icons.Default.Share) { onShare(cur) }, Triple("Delete", Icons.Default.Delete) { onDelete(cur) }, Triple("Info", Icons.Default.Info) { onInfo(cur) })
                .forEach { (l, ic, f) -> Column(Modifier.clickable { f() }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) { Icon(ic, l, tint = Color.White); Text(l, color = Color.White, fontSize = 16.sp) } }
        }
    }
}

@Composable
private fun ZoomImage(item: FileItem, onZoom: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, item.path) { value = Thumbs.load(ctx, item.path, item.ext, 2048) }
    var scale by remember { mutableFloatStateOf(1f) }; var off by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        // only intercepts when pinching or already zoomed, so single-finger swipes still turn pages
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            do {
                val e = awaitPointerEvent(); val z = e.calculateZoom(); val pan = e.calculatePan()
                if (e.changes.size > 1 || scale > 1f) {
                    scale = (scale * z).coerceIn(1f, 5f); off = if (scale == 1f) Offset.Zero else off + pan
                    e.changes.forEach { if (it.positionChanged()) it.consume() }; onZoom(scale > 1f)
                }
            } while (e.changes.any { it.pressed })
        }
    }, Alignment.Center) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = off.x, translationY = off.y), contentScale = ContentScale.Fit) }
    }
}

/** Music player: cover art, title, seek bar, shuffle / prev / play / next / repeat (reference screenshot 6). */
@Composable
fun AudioPlayer(items: List<FileItem>, start: Int, onClose: () -> Unit, onShare: (FileItem) -> Unit) {
    var idx by remember { mutableIntStateOf(start) }; var playing by remember { mutableStateOf(false) }
    var pos by remember { mutableIntStateOf(0) }; var dur by remember { mutableIntStateOf(1) }
    var shuffle by remember { mutableStateOf(false) }; var repeat by remember { mutableStateOf(false) }
    val mp = remember { MediaPlayer() }
    fun load(i: Int) { runCatching { mp.reset(); mp.setDataSource(items[i].path); mp.prepare(); dur = mp.duration.coerceAtLeast(1); mp.start(); playing = true; idx = i; pos = 0 } }
    fun next() { val n = if (shuffle) items.indices.random() else if (idx + 1 < items.size) idx + 1 else if (repeat) 0 else -1; if (n >= 0) load(n) else playing = false }
    fun prev() { if (runCatching { mp.currentPosition }.getOrDefault(0) > 3000) mp.seekTo(0) else load((idx - 1 + items.size) % items.size) }
    DisposableEffect(Unit) { mp.setOnCompletionListener { next() }; load(start); onDispose { runCatching { mp.release() } } }
    LaunchedEffect(playing) { while (playing) { pos = runCatching { mp.currentPosition }.getOrDefault(pos); delay(500) } }

    val meta by produceState(Triple("", "", null as ImageBitmap?), idx) {
        value = withContext(Dispatchers.IO) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(items[idx].path)
                Triple(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: items[idx].name.substringBeforeLast('.'),
                    r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM) ?: "",
                    r.embeddedPicture?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() })
            } catch (e: Exception) { Triple(items[idx].name, "", null) } finally { r.release() }
        }
    }
    Box(Modifier.fillMaxSize().background(Color(0xFF101010))) {
        meta.third?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Icon(Icons.Default.MusicNote, null, Modifier.align(Alignment.Center).size(160.dp), tint = Color(0xFF333333))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEE000000)), startY = 900f)))
        Row(Modifier.fillMaxWidth().padding(8.dp)) {
            IconButton(onClose) { Icon(Icons.Default.ArrowBack, null, tint = Color.White) }; Spacer(Modifier.weight(1f))
            IconButton({ onShare(items[idx]) }) { Icon(Icons.Default.Share, null, tint = Color.White) }
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(meta.first, color = Color.White, fontSize = 24.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(meta.second, color = Color(0xFFBBBBBB), fontSize = 20.sp, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 16.dp)) {
                Text(Fmt.time(pos), color = Color.White); 
                Slider(pos.toFloat(), { pos = it.toInt(); runCatching { mp.seekTo(pos) } }, Modifier.weight(1f).padding(horizontal = 8.dp), valueRange = 0f..dur.toFloat(),
                    colors = SliderDefaults.colors(thumbColor = Teal, activeTrackColor = Teal))
                Text(Fmt.time(dur), color = Color.White)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                IconButton({ shuffle = !shuffle }) { Icon(Icons.Default.Shuffle, null, tint = if (shuffle) Teal else Color.Gray) }
                IconButton(::prev) { Icon(Icons.Default.SkipPrevious, null, tint = Color.White, modifier = Modifier.size(40.dp)) }
                IconButton({ runCatching { if (playing) mp.pause() else mp.start() }; playing = !playing }, Modifier.size(72.dp)) {
                    Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(56.dp)) }
                IconButton(::next) { Icon(Icons.Default.SkipNext, null, tint = Color.White, modifier = Modifier.size(40.dp)) }
                IconButton({ repeat = !repeat }) { Icon(Icons.Default.Repeat, null, tint = if (repeat) Teal else Color.Gray) }
            }
        }
    }
}
