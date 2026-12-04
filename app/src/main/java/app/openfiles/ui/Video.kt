@file:OptIn(UnstableApi::class)

package app.openfiles.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.openfiles.data.FileItem
import app.openfiles.data.Fmt
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.roundToInt

fun Context.findActivity(): ComponentActivity {
    var c: Context = this
    while (c is ContextWrapper) { if (c is ComponentActivity) return c; c = c.baseContext }
    error("No activity")
}

private fun subsFor(f: FileItem): List<MediaItem.SubtitleConfiguration> {
    val base = f.path.substringBeforeLast('.')
    return listOf("srt" to MimeTypes.APPLICATION_SUBRIP, "vtt" to MimeTypes.TEXT_VTT, "ass" to MimeTypes.TEXT_SSA, "ssa" to MimeTypes.TEXT_SSA)
        .mapNotNull { (e, m) ->
            File("$base.$e").takeIf { it.exists() }?.let {
                MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(it)).setMimeType(m).setLanguage("und").setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
            }
        }
}

private fun trackName(f: Format, i: Int): String {
    val lang = f.language?.takeIf { it != "und" }?.let { java.util.Locale(it).displayLanguage }
    return f.label ?: lang ?: "Track ${i + 1}"
}

private fun savePos(p: ExoPlayer, sp: SharedPreferences) {
    val id = p.currentMediaItem?.mediaId ?: return
    val d = p.duration; val pos = p.currentPosition
    sp.edit().putLong(id, if (d > 0 && pos > d - 5000) 0L else pos).apply()
}

/**
 * Full video player on Media3 ExoPlayer (hardware decoding with software fallback): double-tap to seek 10 s,
 * swipe left side for brightness / right side for volume, speed, audio tracks, subtitles (embedded or same-name .srt/.vtt/.ass),
 * rotate, fit/fill, playlist of the folder, resume position. Fully offline.
 */
@Composable
fun VideoPlayer(items: List<FileItem>, start: Int, onClose: () -> Unit, onExternal: (FileItem) -> Unit) {
    val ctx = LocalContext.current; val view = LocalView.current
    val activity = remember { ctx.findActivity() }
    val saved = remember { ctx.getSharedPreferences("video_pos", Context.MODE_PRIVATE) }
    val am = remember { ctx.getSystemService(AudioManager::class.java) }
    val accent = Teal

    val exo = remember {
        ExoPlayer.Builder(ctx)
            .setRenderersFactory(DefaultRenderersFactory(ctx).setEnableDecoderFallback(true))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000)
            .build()
    }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var index by remember { mutableIntStateOf(start.coerceIn(0, items.lastIndex)) }
    var controls by remember { mutableStateOf(true) }
    var touch by remember { mutableIntStateOf(0) }
    var speed by remember { mutableFloatStateOf(1f) }
    var zoom by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var error by remember { mutableStateOf<String?>(null) }
    var hud by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf<String?>(null) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    var bright by remember { mutableFloatStateOf(0.5f) }
    var vol by remember { mutableFloatStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)) }

    DisposableEffect(exo) {
        val list = items.map { f -> MediaItem.Builder().setUri(Uri.fromFile(File(f.path))).setMediaId(f.path).setSubtitleConfigurations(subsFor(f)).build() }
        val s = start.coerceIn(0, items.lastIndex)
        exo.setMediaItems(list, s, saved.getLong(items[s].path, 0L))
        exo.prepare(); exo.playWhenReady = true
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlaybackStateChanged(state: Int) { buffering = state == Player.STATE_BUFFERING; dur = exo.duration.coerceAtLeast(0L) }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { index = exo.currentMediaItemIndex; error = null }
            override fun onPlayerError(e: PlaybackException) { error = e.message ?: "This video can't be played" }
            override fun onTracksChanged(t: Tracks) { tracks = t }
        }
        exo.addListener(l)
        view.keepScreenOn = true
        val ctrl = WindowCompat.getInsetsController(activity.window, view)
        ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctrl.hide(WindowInsetsCompat.Type.systemBars())
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) exo.pause() }
        activity.lifecycle.addObserver(obs)
        onDispose {
            savePos(exo, saved)
            activity.lifecycle.removeObserver(obs)
            exo.removeListener(l); exo.release()
            view.keepScreenOn = false
            ctrl.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity.window.attributes = activity.window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        }
    }
    LaunchedEffect(controls) { while (controls) { pos = exo.currentPosition; dur = exo.duration.coerceAtLeast(0L); delay(250) } }
    LaunchedEffect(controls, playing, touch, menu) { if (controls && playing && menu == null) { delay(3500); controls = false } }
    LaunchedEffect(hud) { if (hud != null) { delay(700); hud = null } }

    fun seekRel(d: Long) {
        val max = if (exo.duration > 0) exo.duration else Long.MAX_VALUE
        exo.seekTo((exo.currentPosition + d).coerceIn(0L, max)); pos = exo.currentPosition
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { c ->
            PlayerView(c).apply {
                useController = false
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                setKeepContentOnPlayerReset(true)
                player = exo
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
        }, update = { it.resizeMode = if (zoom) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT }, modifier = Modifier.fillMaxSize())

        // gesture layer
        Box(Modifier.fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { controls = !controls; touch++ },
                    onDoubleTap = { o -> val fwd = o.x > size.width / 2; seekRel(if (fwd) 10_000L else -10_000L); hud = if (fwd) "+10 s" else "-10 s" })
            }
            .pointerInput(Unit) {
                var left = true
                detectVerticalDragGestures(onDragStart = { o -> left = o.x < size.width / 2 }) { change, dy ->
                    change.consume()
                    val d = -dy / size.height * 1.3f
                    if (left) {
                        bright = (bright + d).coerceIn(0.02f, 1f)
                        activity.window.attributes = activity.window.attributes.apply { screenBrightness = bright }
                        hud = "Brightness ${(bright * 100).toInt()}%"
                    } else {
                        vol = (vol + d).coerceIn(0f, 1f)
                        val mx = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, (vol * mx).roundToInt(), 0)
                        hud = "Volume ${(vol * 100).toInt()}%"
                    }
                }
            })

        if (buffering && error == null) CircularProgressIndicator(Modifier.align(Alignment.Center), color = accent)
        hud?.let { Text(it, Modifier.align(Alignment.Center).background(Color(0xAA000000), RoundedCornerShape(12.dp)).padding(horizontal = 20.dp, vertical = 10.dp), color = Color.White, fontSize = 20.sp) }

        error?.let { msg ->
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(msg, color = Color.White, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Button({ onExternal(items[index]) }, colors = ButtonDefaults.buttonColors(containerColor = accent)) { Text("Open with another app") }
                TextButton(onClose) { Text("Close", color = Color.White) }
            }
        }

        AnimatedVisibility(controls, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                // top bar
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))).padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClose) { Icon(Icons.Default.ArrowBack, null, tint = Color.White) }
                    Text(items[index.coerceIn(0, items.lastIndex)].name, Modifier.weight(1f), color = Color.White, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box {
                        TextButton({ menu = "speed" }) { Text(if (speed == 1f) "1x" else "${speed}x", color = Color.White, fontSize = 16.sp) }
                        DropdownMenu(menu == "speed", { menu = null }) {
                            listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                                DropdownMenuItem({ Text("${s}x" + if (s == speed) "  ✓" else "") }, { exo.setPlaybackSpeed(s); speed = s; menu = null })
                            }
                        }
                    }
                    IconButton({ menu = "audio" }) { Icon(Icons.Default.Audiotrack, null, tint = Color.White) }
                    IconButton({ menu = "text" }) { Icon(Icons.Default.Subtitles, null, tint = Color.White) }
                    IconButton({ zoom = !zoom }) { Icon(if (zoom) Icons.Default.FullscreenExit else Icons.Default.Fullscreen, null, tint = Color.White) }
                    IconButton({
                        val land = activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                        activity.requestedOrientation = if (land) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    }) { Icon(Icons.Default.ScreenRotation, null, tint = Color.White) }
                }
                // centre controls
                Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ seekRel(-10_000L) }) { Icon(Icons.Default.Replay10, null, tint = Color.White, modifier = Modifier.size(36.dp)) }
                    if (items.size > 1) IconButton({ exo.seekToPreviousMediaItem() }) { Icon(Icons.Default.SkipPrevious, null, tint = Color.White, modifier = Modifier.size(40.dp)) }
                    IconButton({ if (exo.isPlaying) exo.pause() else { if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(0); exo.play() }; touch++ }, Modifier.size(72.dp)) {
                        Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(60.dp))
                    }
                    if (items.size > 1) IconButton({ exo.seekToNextMediaItem() }) { Icon(Icons.Default.SkipNext, null, tint = Color.White, modifier = Modifier.size(40.dp)) }
                    IconButton({ seekRel(10_000L) }) { Icon(Icons.Default.Forward10, null, tint = Color.White, modifier = Modifier.size(36.dp)) }
                }
                // bottom bar
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(Fmt.clock(scrub?.toLong() ?: pos), color = Color.White, fontSize = 14.sp)
                    Slider(scrub ?: pos.toFloat(), { scrub = it; touch++ },
                        Modifier.weight(1f).padding(horizontal = 8.dp),
                        valueRange = 0f..maxOf(dur, 1L).toFloat(),
                        onValueChangeFinished = { scrub?.let { exo.seekTo(it.toLong()); pos = it.toLong() }; scrub = null },
                        colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = Color(0x66FFFFFF)))
                    Text(Fmt.clock(dur), color = Color.White, fontSize = 14.sp)
                }
            }
        }
    }

    if (menu == "audio" || menu == "text") {
        val type = if (menu == "audio") C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
        val groups = tracks.groups.filter { it.type == type }
        AlertDialog({ menu = null }, confirmButton = { TextButton({ menu = null }) { Text("Close") } },
            title = { Text(if (type == C.TRACK_TYPE_AUDIO) "Audio track" else "Subtitles") },
            text = {
                Column {
                    if (type == C.TRACK_TYPE_TEXT) Text("Off", Modifier.fillMaxWidth().clickable {
                        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build(); menu = null
                    }.padding(12.dp), fontSize = 17.sp)
                    if (groups.isEmpty()) Text("None available", Modifier.padding(12.dp))
                    groups.forEachIndexed { gi, g ->
                        Text(trackName(g.getTrackFormat(0), gi) + if (g.isSelected) "  ✓" else "", Modifier.fillMaxWidth().clickable {
                            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, false)
                                .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, 0)).build()
                            menu = null
                        }.padding(12.dp), fontSize = 17.sp)
                    }
                }
            })
    }
}
