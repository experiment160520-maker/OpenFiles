package app.openfiles.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.openfiles.*
import app.openfiles.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/** Cached "N items" per folder, 2 lookups at a time, so fast scrolling never queues up hundreds of directory reads. */
object DirCounts {
    private val cache = android.util.LruCache<String, Int>(3000)
    private val gate = Semaphore(2)
    fun peek(p: String): Int? = cache.get(p)
    fun clear() = cache.evictAll()
    suspend fun get(p: String): Int = cache.get(p) ?: withContext(Dispatchers.IO) { gate.withPermit { File(p).list()?.size ?: 0 } }.also { cache.put(p, it) }
}

@Composable
fun PaneView(vm: BrowserViewModel, pane: Pane, index: Int, modifier: Modifier, onOpen: (Pane, FileItem) -> Unit) {
    val isActive = vm.active == index
    Column(modifier.background(MaterialTheme.colorScheme.background)
        .then(if (vm.dual && isActive) Modifier.border(2.dp, Teal) else Modifier)
        .then(if (vm.dual) Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); vm.active = index } } } else Modifier)) {
        when (val l = pane.loc) {
            Loc.Home -> HomeScreen(vm, pane)
            is Loc.Folder -> { Breadcrumb(vm, pane, l.dir); ItemsView(vm, pane, onOpen) }
            is Loc.Category -> {
                SimpleCrumb(pane, l.cat.label + (l.folder?.let { " › " + it.substringAfterLast('/') } ?: ""))
                if (l.cat.grouped && l.folder == null) GroupGrid(pane) else ItemsView(vm, pane, onOpen)
            }
            is Loc.Search -> { SimpleCrumb(pane, "Search results"); ItemsView(vm, pane, onOpen, showPath = true) }
            Loc.Trash -> { SimpleCrumb(pane, "Recycle bin"); ItemsView(vm, pane, onOpen, trash = true) }
            Loc.Analysis -> AnalysisScreen(vm, pane)
            Loc.Bookmarks -> BookmarksScreen(vm, pane)
            Loc.Settings -> SettingsScreen(vm)
        }
    }
}

// ---------- crumbs ----------
@Composable private fun CrumbRow(pane: Pane, content: @Composable RowScope.() -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Home, null, tint = LocalAppTheme.current.home, modifier = Modifier.size(32.dp).clickable { pane.go(Loc.Home) })
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, content = content)
        trailing()
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable fun SimpleCrumb(pane: Pane, label: String) = CrumbRow(pane, {
    Icon(Icons.Default.ChevronRight, null, tint = Color.Gray); Text(label, Modifier.padding(horizontal = 4.dp), fontSize = 16.sp)
})

@Composable fun Breadcrumb(vm: BrowserViewModel, pane: Pane, dir: File) {
    val root = vm.roots.firstOrNull { dir.path.startsWith(it.path) } ?: dir
    val parts = remember(dir, root) { generateSequence(dir) { if (it.path == root.path) null else it.parentFile }.toList().reversed() }
    val removable = vm.volumes.firstOrNull { it.dir == root }?.removable == true
    CrumbRow(pane, {
        parts.forEach { p ->
            Icon(Icons.Default.ChevronRight, null, tint = Color.Gray)
            if (p.path == root.path) Box(Modifier.clickable { pane.go(Loc.Folder(p)) }) { if (removable) SdIcon(30.dp) else DriveIcon(30.dp) }
            else Text(p.name, Modifier.clickable { pane.go(Loc.Folder(p)) }.padding(horizontal = 4.dp), fontSize = 16.sp, maxLines = 1)
        }
    }) {
        if (dir.path == root.path && root.totalSpace > 0) {
            val used = (100 - root.freeSpace * 100 / root.totalSpace).toInt()
            Row(Modifier.border(1.dp, Color.Gray, RoundedCornerShape(4.dp)).padding(8.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.PieChart, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("$used% USED", fontSize = 14.sp)
            }
        }
    }
}

@Composable private fun Indexing() {
    Column(Modifier.fillMaxWidth()) {
        LinearProgressIndicator(Modifier.fillMaxWidth(), color = Teal)
        Text("Indexing your files… ${String.format("%,d", FsIndex.scanned)} found so far.\nThis is only slow the first time.",
            Modifier.padding(16.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------- items ----------
@Composable
fun ItemsView(vm: BrowserViewModel, pane: Pane, onOpen: (Pane, FileItem) -> Unit, showPath: Boolean = false, trash: Boolean = false) {
    val ctx = LocalContext.current
    val cat = (pane.loc as? Loc.Category)?.cat
    val grid = (vm.prefs.grid || cat == Cat.IMAGES || cat == Cat.VIDEOS) && !trash
    val orig = remember(pane.items, trash) { if (trash) TrashStore.map(ctx) else emptyMap() }
    when {
        pane.items.isEmpty() && pane.loading -> if (cat != null) Indexing() else LinearProgressIndicator(Modifier.fillMaxWidth(), color = Teal)
        pane.items.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Empty", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        grid -> FileGrid(pane, onOpen)
        else -> Column(Modifier.fillMaxSize()) {
            if (pane.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Teal)
            FileList(pane, onOpen, when { showPath -> { f: FileItem -> f.file.parent }; trash -> { f: FileItem -> orig[f.path] }; else -> null })
        }
    }
}

private fun open(pane: Pane, i: FileItem, onOpen: (Pane, FileItem) -> Unit) =
    if (i.isDir && pane.loc !is Loc.Trash) pane.go(Loc.Folder(i.file)) else onOpen(pane, i)

@Composable private fun RowIcon(f: FileItem) {
    if (f.kind == Kind.IMAGE || f.kind == Kind.VIDEO || f.kind == Kind.APK) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(6.dp))) {
            Thumb(f, Modifier.fillMaxSize(), 128, 40.dp)
            if (f.kind == Kind.VIDEO) Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.align(Alignment.Center).size(22.dp))
        }
    } else ItemIcon(f, 46.dp)
}

private fun initialSub(f: FileItem, subtitleOf: ((FileItem) -> String?)?): String =
    subtitleOf?.invoke(f) ?: if (f.isDir) (DirCounts.peek(f.path)?.let { "$it items" } ?: "") else Fmt.size(f.size)

@Composable
fun FileList(pane: Pane, onOpen: (Pane, FileItem) -> Unit, subtitleOf: ((FileItem) -> String?)? = null) {
    val state = rememberLazyListState(); val items = pane.items; val sel = pane.selection
    val haptic = LocalHapticFeedback.current
    var anchor by remember { mutableIntStateOf(-1) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var viewH by remember { mutableFloatStateOf(0f) }
    fun indexAt(y: Float): Int? = state.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }?.index
    fun extend() { indexAt(dragY)?.let { if (anchor >= 0) sel.dragTo(anchor, it) } }
    AutoScroll(dragging, { dragY }, { viewH }, { state.scrollBy(it) }) { extend() }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = state, modifier = Modifier.fillMaxSize().onSizeChanged { viewH = it.height.toFloat() }.longPressDragSelect(sel,
            onStart = { o -> dragY = o.y; indexAt(o.y)?.let { anchor = it; sel.beginDrag(it) }; dragging = true; haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
            onMove = { o -> dragY = o.y; extend() },
            onEnd = { dragging = false })) {
            items(items.size, key = { items[it].path }, contentType = { if (items[it].isDir) 0 else 1 }) { i ->
                val f = items[i]; val checked = sel.isSelected(i); val active = sel.active
                val dateStr = remember(f.modified) { Fmt.date(f.modified) }
                val initial = remember(f.path, f.size) { initialSub(f, subtitleOf) }
                val sub by produceState(initial, f.path, subtitleOf == null) {
                    if (f.isDir && subtitleOf == null) value = "${DirCounts.get(f.path)} items"
                }
                Row(Modifier.fillMaxWidth().height(68.dp)
                    .background(if (checked) Teal.copy(alpha = .18f) else Color.Transparent)
                    .clickable { if (active) sel.toggle(i) else open(pane, f, onOpen) }
                    .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (active) Checkbox(checked, { sel.toggle(i) }, colors = CheckboxDefaults.colors(checkedColor = Teal))
                    RowIcon(f)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(f.name, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(sub, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(dateStr, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
        FastScroller(items.size,
            { state.firstVisibleItemIndex.toFloat() / maxOf(1, items.size - state.layoutInfo.visibleItemsInfo.size) },
            state.isScrollInProgress, { state.scrollToItem(it) },
            { fastLabel(items[it.coerceIn(0, items.lastIndex)], pane.sort) }, Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
fun FileGrid(pane: Pane, onOpen: (Pane, FileItem) -> Unit) {
    val state = rememberLazyGridState(); val items = pane.items; val sel = pane.selection
    val haptic = LocalHapticFeedback.current
    var anchor by remember { mutableIntStateOf(-1) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var viewH by remember { mutableFloatStateOf(0f) }
    fun indexAt(x: Float, y: Float): Int? = state.layoutInfo.visibleItemsInfo.firstOrNull {
        x >= it.offset.x && x < it.offset.x + it.size.width && y >= it.offset.y && y < it.offset.y + it.size.height }?.index
    fun extend() { indexAt(dragX, dragY)?.let { if (anchor >= 0) sel.dragTo(anchor, it) } }
    AutoScroll(dragging, { dragY }, { viewH }, { state.scrollBy(it) }) { extend() }

    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize().onSizeChanged { viewH = it.height.toFloat() }.longPressDragSelect(sel,
            onStart = { o -> dragX = o.x; dragY = o.y; indexAt(o.x, o.y)?.let { anchor = it; sel.beginDrag(it) }; dragging = true; haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
            onMove = { o -> dragX = o.x; dragY = o.y; extend() },
            onEnd = { dragging = false }),
            state = state, contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(items.size, key = { items[it].path }) { i ->
                val f = items[i]; val checked = sel.isSelected(i); val active = sel.active
                Column(Modifier.clickable { if (active) sel.toggle(i) else open(pane, f, onOpen) }.padding(bottom = 8.dp)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).background(if (checked) Teal.copy(alpha = .25f) else Color.Transparent)) {
                        if (f.isDir) Box(Modifier.fillMaxSize(), Alignment.Center) { ItemIcon(f, 72.dp) } else Thumb(f, Modifier.fillMaxSize())
                        if (f.kind == Kind.VIDEO) Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.align(Alignment.Center).size(32.dp))
                        if (active) Checkbox(checked, { sel.toggle(i) }, Modifier.align(Alignment.TopStart), colors = CheckboxDefaults.colors(checkedColor = Teal))
                    }
                    Text(f.name, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        FastScroller(items.size,
            { state.firstVisibleItemIndex.toFloat() / maxOf(1, items.size - state.layoutInfo.visibleItemsInfo.size) },
            state.isScrollInProgress, { state.scrollToItem(it) },
            { fastLabel(items[it.coerceIn(0, items.lastIndex)], pane.sort) }, Modifier.align(Alignment.CenterEnd))
    }
}

/** Images / Videos categories: one tile per folder, "name (count)", like the reference screenshot. */
@Composable
fun GroupGrid(pane: Pane) {
    val g = pane.groups; val cat = (pane.loc as Loc.Category).cat
    if (g.isEmpty()) {
        if (pane.loading) Indexing() else Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Empty") }
        return
    }
    val state = rememberLazyGridState()
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(g.size, key = { g[it].folder }) { i ->
                val x = g[i]
                Column(Modifier.clickable { pane.go(Loc.Category(cat, x.folder)) }.padding(bottom = 8.dp)) {
                    Thumb(FileItem(x.cover, x.cover.substringAfterLast('/'), false, 0, 0), Modifier.fillMaxWidth().aspectRatio(1f))
                    Text("${x.name} (${x.count})", fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        FastScroller(g.size, { state.firstVisibleItemIndex.toFloat() / maxOf(1, g.size - state.layoutInfo.visibleItemsInfo.size) },
            state.isScrollInProgress, { state.scrollToItem(it) },
            { g[it.coerceIn(0, g.lastIndex)].name.take(1).uppercase() }, Modifier.align(Alignment.CenterEnd))
    }
}
