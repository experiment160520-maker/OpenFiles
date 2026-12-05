package app.openfiles.ui

import android.os.Environment
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.openfiles.*
import app.openfiles.data.*

private class Tile(val label: String, val sub: @Composable () -> String, val icon: @Composable () -> Unit, val onClick: () -> Unit)

@Composable private fun Boxed(icon: ImageVector, tint: Color) = Box(
    Modifier.size(64.dp).border(1.dp, LocalAppTheme.current.let { if (it.vivid) it.accent.copy(alpha = .45f) else MaterialTheme.colorScheme.outlineVariant }, RoundedCornerShape(16.dp)), Alignment.Center) {
    Icon(icon, null, tint = tint, modifier = Modifier.size(38.dp))
}

@Composable
fun HomeScreen(vm: BrowserViewModel, pane: Pane) {
    val ctx = LocalContext.current
    @Composable fun catSub(c: Cat): String {
        val s by produceState("…", c, FsIndex.version) {
            value = runCatching { FsIndex.get(ctx).let { snap -> "${Fmt.size(snap.size(c))} (${String.format("%,d", snap.count(c))})" } }.getOrDefault("")
        }
        return s
    }
    val tiles = buildList {
        vm.volumes.forEach { v -> add(Tile(v.label, { "${Fmt.size(v.dir.totalSpace - v.dir.freeSpace)} / ${Fmt.size(v.dir.totalSpace)}" },
            { if (v.removable) SdIcon() else DriveIcon() }) { pane.go(Loc.Folder(v.dir)) }) }
        add(Tile("Downloads", { catSub(Cat.DOWNLOADS) }, { FolderIcon(64.dp, Icons.Default.Download, Color(0xFF29A3E5)) }) {
            pane.go(Loc.Folder(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))) })
        add(Tile("Images", { catSub(Cat.IMAGES) }, { Boxed(Icons.Default.Image, ImgPurple) }) { pane.go(Loc.Category(Cat.IMAGES)) })
        add(Tile("Audio", { catSub(Cat.AUDIO) }, { Boxed(Icons.Default.MusicNote, AudioGreen) }) { pane.go(Loc.Category(Cat.AUDIO)) })
        add(Tile("Videos", { catSub(Cat.VIDEOS) }, { Boxed(Icons.Default.Movie, VideoRed) }) { pane.go(Loc.Category(Cat.VIDEOS)) })
        add(Tile("Documents", { catSub(Cat.DOCUMENTS) }, { Boxed(Icons.Default.Notes, Color(0xFF1E88E5)) }) { pane.go(Loc.Category(Cat.DOCUMENTS)) })
        add(Tile("Apps", { catSub(Cat.APPS) }, { Boxed(Icons.Default.Android, Color(0xFF7CB342)) }) { pane.go(Loc.Category(Cat.APPS)) })
        add(Tile("New files", { catSub(Cat.NEW) }, { Boxed(Icons.Default.Schedule, Color(0xFF546E7A)) }) { pane.go(Loc.Category(Cat.NEW)) })
        add(Tile("Bookmarks", { "(${vm.bookmarks.size})" }, { Boxed(Icons.Default.Star, Color(0xFFF9A825)) }) { pane.go(Loc.Bookmarks) })
        add(Tile("Recycle bin", { "" }, { Boxed(Icons.Default.Delete, Color(0xFF8D6E63)) }) { pane.go(Loc.Trash) })
        add(Tile("Analysis", { "" }, { Boxed(Icons.Default.PieChart, Teal) }) { pane.go(Loc.Analysis) })
    }
    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp)) {
        items(tiles.size) { i ->
            val t = tiles[i]
            Column(Modifier.clickable { t.onClick() }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                t.icon(); Spacer(Modifier.height(6.dp))
                Text(t.label, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t.sub(), fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
        }
    }
}
