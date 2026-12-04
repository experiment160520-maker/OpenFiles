package app.openfiles.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.openfiles.data.FileItem
import app.openfiles.data.Fmt
import app.openfiles.data.SortBy
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Long-press then drag to select a range. While dragging, the events are consumed in the Initial pass so the list
 * itself does not scroll under your finger (that is what broke selecting downwards before); AutoScroll() scrolls it
 * when you hold near the top / bottom edge, like Google Files.
 */
fun Modifier.longPressDragSelect(key: Any?, onStart: (Offset) -> Unit, onMove: (Offset) -> Unit, onEnd: () -> Unit): Modifier =
    pointerInput(key) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val lp = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            onStart(lp.position)
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                c.consume()
                if (!c.pressed) break
                onMove(c.position)
            }
            onEnd()
        }
    }

@Composable
fun AutoScroll(active: Boolean, fingerY: () -> Float, viewH: () -> Float, scrollBy: suspend (Float) -> Unit, after: () -> Unit) {
    val edge = with(LocalDensity.current) { 96.dp.toPx() }
    val afterNow by rememberUpdatedState(after)
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        while (true) {
            val y = fingerY(); val h = viewH()
            val speed = when {
                y < edge -> -((edge - y) / edge).coerceIn(0f, 1.5f) * 38f
                y > h - edge -> ((y - (h - edge)) / edge).coerceIn(0f, 1.5f) * 38f
                else -> 0f
            }
            if (speed != 0f) { scrollBy(speed); afterNow() }
            withFrameNanos { }
        }
    }
}

/** Draggable scroll handle on the right edge (appears while scrolling) with a bubble showing where you are. */
@Composable
fun FastScroller(total: Int, fraction: () -> Float, scrolling: Boolean, scrollTo: suspend (Int) -> Unit, label: (Int) -> String, modifier: Modifier = Modifier) {
    if (total < 40) return
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableFloatStateOf(0f) }
    var heightPx by remember { mutableFloatStateOf(1f) }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(scrolling, dragging) { if (scrolling || dragging) visible = true else { delay(1400); visible = false } }
    val thumbH = 56.dp
    val thumbPx = with(LocalDensity.current) { thumbH.toPx() }
    val accent = Teal
    val frac = if (dragging) dragFrac else fraction().coerceIn(0f, 1f)
    Box(modifier.fillMaxHeight().width(48.dp).onSizeChanged { heightPx = it.height.toFloat() }) {
        AnimatedVisibility(visible, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                val y = ((heightPx - thumbPx) * frac).coerceAtLeast(0f)
                Row(Modifier.align(Alignment.TopEnd).offset { IntOffset(0, y.roundToInt()) }, verticalAlignment = Alignment.CenterVertically) {
                    if (dragging) Box(Modifier.padding(end = 6.dp).height(40.dp).background(accent, RoundedCornerShape(20.dp)).padding(horizontal = 16.dp), Alignment.Center) {
                        Text(label((dragFrac * (total - 1)).roundToInt()), color = Color.White, fontSize = 16.sp, maxLines = 1)
                    }
                    Box(Modifier.width(36.dp).height(thumbH).pointerInput(total) {
                        detectVerticalDragGestures(
                            onDragStart = { dragging = true; dragFrac = fraction().coerceIn(0f, 1f) },
                            onDragEnd = { dragging = false }, onDragCancel = { dragging = false }
                        ) { change, dy ->
                            change.consume()
                            dragFrac = (dragFrac + dy / (heightPx - thumbPx).coerceAtLeast(1f)).coerceIn(0f, 1f)
                            val idx = (dragFrac * (total - 1)).roundToInt()
                            scope.launch { scrollTo(idx) }
                        }
                    }, Alignment.CenterEnd) {
                        Box(Modifier.padding(end = 4.dp).width(if (dragging) 10.dp else 6.dp).height(44.dp)
                            .background(if (dragging) accent else Color(0xFF9E9E9E), RoundedCornerShape(5.dp)))
                    }
                }
            }
        }
    }
}

private val monthFmt = java.text.SimpleDateFormat("MMM yyyy", java.util.Locale.getDefault())
fun fastLabel(f: FileItem, sort: SortBy): String = when (sort) {
    SortBy.NAME -> f.name.firstOrNull()?.let { if (it.isLetter()) it.uppercaseChar().toString() else "#" } ?: "#"
    SortBy.SIZE -> if (f.isDir) "Folders" else Fmt.size(f.size)
    SortBy.DATE -> monthFmt.format(java.util.Date(f.modified))
    SortBy.TYPE -> if (f.isDir) "Folders" else f.ext.ifEmpty { "-" }.uppercase()
}
