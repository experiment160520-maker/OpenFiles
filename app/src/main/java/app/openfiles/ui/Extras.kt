package app.openfiles.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.openfiles.*
import app.openfiles.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// ---------- Storage analysis (matches the reference "Storage Analysis" cards) ----------
@Composable
fun AnalysisScreen(vm: BrowserViewModel, pane: Pane) {
    val ctx = LocalContext.current; val root = vm.volumes[0].dir
    val snap by produceState<Snapshot?>(null, FsIndex.version) { value = runCatching { FsIndex.get(ctx) }.getOrNull() }
    val a = snap
    val top = remember(a) { a?.list(Cat.LARGE)?.sortedByDescending { it.size }?.take(3) ?: emptyList() }
    val total = root.totalSpace; val usedB = total - root.freeSpace; val pct = if (total == 0L) 0 else (usedB * 100 / total).toInt()
    var more by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(setOf<String>()) }
    val bg = MaterialTheme.colorScheme.surfaceContainer

    Column(Modifier.fillMaxSize().background(bg).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AnalysisCard {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("Main storage", fontSize = 26.sp); Spacer(Modifier.width(10.dp))
                Text("${Fmt.size(root.freeSpace)} free", fontSize = 22.sp, color = Teal)
            }
            Text("$pct%", fontSize = 36.sp, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            LinearProgressIndicator({ pct / 100f }, Modifier.fillMaxWidth().padding(vertical = 8.dp), color = Teal, trackColor = Color(0xFFDDDDDD))
            fun sz(c: Cat) = a?.size(c) ?: 0L
            val known = listOf(Cat.IMAGES, Cat.AUDIO, Cat.VIDEOS, Cat.DOCUMENTS, Cat.ARCHIVES).sumOf { sz(it) }
            val rows = mutableListOf<Triple<String, ImageVector, Long>>(
                Triple("Images", Icons.Default.Image, sz(Cat.IMAGES)), Triple("Audio", Icons.Default.MusicNote, sz(Cat.AUDIO)),
                Triple("Videos", Icons.Default.Movie, sz(Cat.VIDEOS)), Triple("Documents", Icons.Default.Notes, sz(Cat.DOCUMENTS)),
                Triple("Archives", Icons.Default.FolderZip, sz(Cat.ARCHIVES)), Triple("Others", Icons.Default.MoreHoriz, (usedB - known).coerceAtLeast(0)))
            if (more) { rows.add(Triple("Apps", Icons.Default.Android, sz(Cat.APPS))); rows.add(Triple("Downloads", Icons.Default.Download, sz(Cat.DOWNLOADS))) }
            rows.chunked(2).forEach { r -> Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) { r.forEach { (n, ic, v) ->
                Row(Modifier.weight(1f).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(ic, null, Modifier.size(22.dp), tint = Color(0xFF777777)); Spacer(Modifier.width(10.dp))
                    Text(n, Modifier.weight(1f), fontSize = 17.sp); Text(if (a == null) "…" else Fmt.size(v), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } } } }
            HorizontalDivider(Modifier.padding(top = 4.dp)); TextButton({ more = !more }, Modifier.fillMaxWidth()) { Text(if (more) "LESS" else "MORE", color = MaterialTheme.colorScheme.onSurface) }
        }
        AnalysisCard {
            Row(verticalAlignment = Alignment.Bottom) { Text("Large files", fontSize = 26.sp); Spacer(Modifier.width(10.dp)); Text(Fmt.size(a?.size(Cat.LARGE) ?: 0), fontSize = 22.sp, color = Teal) }
            Text("Files larger than 10 MB", fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
            top.forEach { f ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(f.path in chosen, { chosen = if (it) chosen + f.path else chosen - f.path }, colors = CheckboxDefaults.colors(checkedColor = Teal))
                    Column(Modifier.weight(1f)) {
                        Text(f.name, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(f.file.parent ?: "", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(Fmt.size(f.size), fontSize = 17.sp, color = Teal)
                }
            }
            if (chosen.isNotEmpty()) Button({ vm.deletePaths(chosen.toList(), false); chosen = emptySet() }, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Teal)) { Text("Move ${chosen.size} to recycle bin") }
            HorizontalDivider(Modifier.padding(top = 4.dp)); TextButton({ pane.go(Loc.Category(Cat.LARGE)) }, Modifier.fillMaxWidth()) { Text("MORE", color = MaterialTheme.colorScheme.onSurface) }
        }
    }
}

@Composable private fun AnalysisCard(content: @Composable ColumnScope.() -> Unit) =
    Card(Modifier.fillMaxWidth(), RoundedCornerShape(4.dp), CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        CardDefaults.cardElevation(2.dp)) { Column(Modifier.padding(16.dp), content = content) }

// ---------- Bookmarks ----------
@Composable
fun BookmarksScreen(vm: BrowserViewModel, pane: Pane) {
    SimpleCrumb(pane, "Bookmarks")
    if (vm.bookmarks.isEmpty()) { Box(Modifier.fillMaxSize(), Alignment.Center) { Text("No bookmarks yet. Use ⋮ › Add bookmark inside a folder.", color = MaterialTheme.colorScheme.onSurfaceVariant) }; return }
    LazyColumn {
        items(vm.bookmarks.size) { i ->
            val f = File(vm.bookmarks[i])
            Row(Modifier.fillMaxWidth().clickable { pane.go(Loc.Folder(if (f.isDirectory) f else f.parentFile ?: f)) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                FolderIcon(40.dp); Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(f.name.ifEmpty { f.path }, fontSize = 18.sp); Text(f.path, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                IconButton({ vm.toggleBookmark(f.path) }) { Icon(Icons.Default.Close, "Remove") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

// ---------- Settings ----------
@Composable
fun SettingsScreen(vm: BrowserViewModel) {
    val p = vm.prefs
    @Composable fun Toggle(title: String, sub: String, v: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().clickable { set(!v) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, fontSize = 18.sp); Text(sub, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Switch(v, set, colors = SwitchDefaults.colors(checkedTrackColor = Teal))
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().height(56.dp).toolbarBackground(p.animate), Alignment.CenterStart) {
            Text("Live preview of your toolbar", Modifier.padding(start = 20.dp), color = Color.White, fontSize = 18.sp)
        }
        Text("Appearance", Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Teal)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark", ThemeMode.BLACK to "AMOLED black").forEach { (m, n) ->
                FilterChip(p.mode == m, { p.updateMode(m) }, { Text(n) })
            }
        }
        Text("Theme  (Classic = original look)", Modifier.padding(16.dp, 14.dp, 16.dp, 4.dp), fontSize = 16.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
            AppThemes.forEachIndexed { i, t ->
                val on = p.themeId == i
                Column(Modifier.clickable { p.updateTheme(i) }.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(48.dp).clip(CircleShape).background(Brush.linearGradient(listOf(t.barA, t.barB)))
                        .border(if (on) 3.dp else 1.dp, if (on) t.accent else Color.Gray, CircleShape), Alignment.Center) {
                        Box(Modifier.size(20.dp).clip(CircleShape).background(t.accent))
                    }
                    Text(t.name, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        Toggle("Animated toolbar colours", "Slow colour shift in the top bar", p.animate, p::updateAnimate)
        HorizontalDivider()
        Toggle("Show hidden files", "Files starting with a dot", p.showHidden, vm::setHidden)
        Toggle("Grid view", "Thumbnails instead of rows", p.grid, p::updateGrid)
        HorizontalDivider()
        Column(Modifier.padding(16.dp)) {
            Text("Privacy", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("Nothing ever leaves your device. This app has no internet permission, no analytics, no ads and no tracking. Backups are disabled.",
                fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

// ---------- Properties ----------
@Composable
fun PropertiesDialog(items: List<FileItem>, onDismiss: () -> Unit) {
    val size by produceState(-1L to 0, items) {
        value = withContext(Dispatchers.IO) {
            var s = 0L; var n = 0
            fun walk(f: File) { if (f.isDirectory) f.listFiles()?.forEach { walk(it) } else { s += f.length(); n++ } }
            items.forEach { walk(it.file) }; s to n
        }
    }
    AlertDialog(onDismiss, confirmButton = { TextButton(onDismiss) { Text("Close") } }, title = { Text("Properties") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (items.size == 1) { val i = items[0]
                Text("Name: ${i.name}"); Text("Path: ${i.file.parent}"); Text("Type: ${if (i.isDir) "Folder" else i.ext.ifEmpty { "File" }}")
                Text("Modified: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(i.modified))}")
                Text("Readable: ${i.file.canRead()}   Writable: ${i.file.canWrite()}")
            } else Text("${items.size} items selected")
            Text(if (size.first < 0) "Size: calculating…" else "Size: ${Fmt.size(size.first)} (${size.second} files)")
        }
    })
}
