package app.openfiles.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.openfiles.*
import app.openfiles.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun PaneView(vm: BrowserViewModel, pane: Pane, index: Int, modifier: Modifier, onOpen: (Pane, FileItem) -> Unit) {
    val isActive = vm.active == index
    Column(modifier.background(MaterialTheme.colorScheme.background)
        .then(if (vm.dual && isActive) Modifier.border(2.dp, Teal) else Modifier)
        .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); vm.active = index } } }) {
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
        Icon(Icons.Default.Home, null, tint = Color(0xFFE53935), modifier = Modifier.size(32.dp).clickable { pane.go(Loc.Home) })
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

// ---------- items ----------
@Composable
fun ItemsView(vm: BrowserViewModel, pane: Pane, onOpen: (Pane, FileItem) -> Unit, showPath: Boolean = false, trash: Boolean = false) {
    val ctx = LocalContext.current
    when {
        pane.items.isEmpty() && pane.loading -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = Teal)
        pane.items.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Empty", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        vm.prefs.grid && !trash -> FileGrid(pane, onOpen)
        else -> {
            if (pane.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Teal)
            FileList(pane, onOpen, when { showPath -> { i -> i.file.parent }; trash -> { i -> TrashStore.origOf(ctx, i.path) }; else -> null })
        }
    }
}

private fun open(pane: Pane, i: FileItem, onOpen: (Pane, FileItem) -> Unit) =
    if (i.isDir && pane.loc !is Loc.Trash) pane.go(Loc.Folder(i.file)) else onOpen(pane, i)

@Composable
fun FileList(pane: Pane, onOpen: (Pane, FileItem) -> Unit, subtitleOf: ((FileItem) -> String?)? = null) {
    val state = rememberLazyListState(); val items = pane.items; val sel = pane.selection
    var anchor by remember { mutableIntStateOf(-1) }
    fun indexAt(y: Float) = state.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }?.index

    LazyColumn(state = state, modifier = Modifier.fillMaxSize().pointerInput(items) {
        detectDragGesturesAfterLongPress(
            onDragStart = { o -> indexAt(o.y)?.let { anchor = it; sel.beginDrag(it) } },
            onDrag = { c, _ -> indexAt(c.position.y)?.let { if (anchor >= 0) sel.dragTo(anchor, it) } })
    }) {
        items(items.size, key = { items[it].path }) { i ->
            val it = items[i]; val checked = sel.isSelected(i); val active = sel.active
            Row(Modifier.fillMaxWidth().height(68.dp)
                .background(if (checked) Teal.copy(alpha = .18f) else Color.Transparent)
                .clickable { if (active) sel.toggle(i) else open(pane, it, onOpen) }
                .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (active) Checkbox(checked, { sel.toggle(i) }, colors = CheckboxDefaults.colors(checkedColor = Teal))
                ItemIcon(it, 46.dp)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(it.name, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub by produceState(subtitleOf?.invoke(it) ?: if (it.isDir) "" else Fmt.size(it.size), it) {
                        if (it.isDir && subtitleOf == null) value = withContext(Dispatchers.IO) { "${it.file.list()?.size ?: 0} items" }
                    }
                    Text(sub, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(Fmt.date(it.modified), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
fun FileGrid(pane: Pane, onOpen: (Pane, FileItem) -> Unit) {
    val state = rememberLazyGridState(); val items = pane.items; val sel = pane.selection
    var anchor by remember { mutableIntStateOf(-1) }
    fun indexAt(o: Offset) = state.layoutInfo.visibleItemsInfo.firstOrNull {
        o.x >= it.offset.x && o.x < it.offset.x + it.size.width && o.y >= it.offset.y && o.y < it.offset.y + it.size.height }?.index

    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize().pointerInput(items) {
        detectDragGesturesAfterLongPress(
            onDragStart = { o -> indexAt(o)?.let { anchor = it; sel.beginDrag(it) } },
            onDrag = { c, _ -> indexAt(c.position)?.let { if (anchor >= 0) sel.dragTo(anchor, it) } })
    }, state = state, contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(items.size, key = { items[it].path }) { i ->
            val it = items[i]; val checked = sel.isSelected(i); val active = sel.active
            Column(Modifier.clickable { if (active) sel.toggle(i) else open(pane, it, onOpen) }.padding(bottom = 8.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).background(if (checked) Teal.copy(alpha = .25f) else Color.Transparent)) {
                    if (it.isDir) Box(Modifier.fillMaxSize(), Alignment.Center) { ItemIcon(it, 72.dp) } else Thumb(it, Modifier.fillMaxSize())
                    if (active) Checkbox(checked, { sel.toggle(i) }, Modifier.align(Alignment.TopStart), colors = CheckboxDefaults.colors(checkedColor = Teal))
                }
                Text(it.name, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** Images / Videos categories: one tile per folder, "name (count)", like the reference screenshot. */
@Composable
fun GroupGrid(pane: Pane) {
    val g = pane.groups; val cat = (pane.loc as Loc.Category).cat
    if (g.isEmpty()) { if (pane.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Teal) else Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Empty") }; return }
    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(g.size, key = { g[it].folder }) { i ->
            val x = g[i]
            Column(Modifier.clickable { pane.go(Loc.Category(cat, x.folder)) }.padding(bottom = 8.dp)) {
                Thumb(FileItem(x.cover, x.cover.substringAfterLast('/'), false, 0, 0), Modifier.fillMaxWidth().aspectRatio(1f))
                Text("${x.name} (${x.count})", fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}
