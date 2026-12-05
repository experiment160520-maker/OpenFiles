package app.openfiles

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.openfiles.data.*
import app.openfiles.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: BrowserViewModel by viewModels()
    private var granted by mutableStateOf(false)
    private val notifLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { checkAccess() }

    private fun checkAccess() {
        val g = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        val was = granted
        granted = g
        if (g) {
            vm.refreshVolumes()
            // only when access has just been granted: reloading on every resume would wipe your selection
            if (!was) { vm.warmUp(); vm.reloadPanes() }
        }
    }
    override fun onResume() { super.onResume(); checkAccess() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { OpenFilesTheme(vm.prefs.mode, vm.prefs.themeId) { if (granted) App() else PermissionGate() } }
    }

    @Composable private fun PermissionGate() = Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("All-files access is needed to browse and manage your storage. Nothing ever leaves your device: this app has no internet permission.")
        Spacer(Modifier.height(16.dp))
        Button({
            if (Build.VERSION.SDK_INT >= 30) startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
            else permLauncher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
        }, colors = ButtonDefaults.buttonColors(containerColor = Teal)) { Text("Grant access") }
    }

    // ---- helpers ----
    private fun uriOf(f: java.io.File) = FileProvider.getUriForFile(this, "$packageName.files", f)
    private fun mimeOf(i: FileItem) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(i.ext) ?: "*/*"
    private fun openExternal(i: FileItem) = startActivity(Intent.createChooser(
        Intent(Intent.ACTION_VIEW).setDataAndType(uriOf(i.file), mimeOf(i)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Open with"))
    private fun share(list: List<FileItem>) {
        val files = list.filter { !it.isDir }
        if (files.isEmpty()) return toast("Select files to share")
        if (files.size > 500) return toast("Select up to 500 files to share")
        val i = if (files.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uriOf(files[0].file)).setType(mimeOf(files[0]))
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files.map { uriOf(it.file) })).setType("*/*")
        startActivity(Intent.createChooser(i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share"))
    }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun openItem(p: Pane, i: FileItem) {
        val files = p.items.filter { !it.isDir }
        when (i.kind) {
            Kind.IMAGE -> files.filter { it.kind == Kind.IMAGE }.let { vm.viewer = Viewer.Images(it, it.indexOf(i)) }
            Kind.AUDIO -> files.filter { it.kind == Kind.AUDIO }.let { vm.viewer = Viewer.Audio(it, it.indexOf(i)) }
            Kind.VIDEO -> files.filter { it.kind == Kind.VIDEO }.let { all ->
                val at = all.indexOf(i).coerceAtLeast(0); val from = (at - 100).coerceAtLeast(0); val to = (at + 100).coerceAtMost(all.size)
                vm.viewer = Viewer.Video(all.subList(from, to), at - from)
            }
            else -> openExternal(i)
        }
    }

    // ---- UI ----
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable private fun App() {
        val pane = vm.pane; val sel = pane.selection; val loc = pane.loc
        var menu by remember { mutableStateOf(false) }
        var dialog by remember { mutableStateOf<String?>(null) }
        var props by remember { mutableStateOf<List<FileItem>?>(null) }
        var searching by remember { mutableStateOf(false) }
        var query by remember { mutableStateOf("") }
        val drawer = rememberDrawerState(DrawerValue.Closed); val scope = rememberCoroutineScope()
        val tb = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent, titleContentColor = Color.White, navigationIconContentColor = Color.White, actionIconContentColor = Color.White)
        val isFolder = loc is Loc.Folder; val inTrash = loc is Loc.Trash
        val barMod = Modifier.toolbarBackground(vm.prefs.animate)

        BackHandler(enabled = vm.viewer != null || drawer.isOpen || sel.active || searching || loc != Loc.Home) {
            when {
                vm.viewer != null -> vm.viewer = null
                drawer.isOpen -> scope.launch { drawer.close() }
                sel.active -> sel.clear()
                searching -> { searching = false; query = ""; pane.endSearch() }
                else -> pane.up(vm.roots)
            }
        }
        LaunchedEffect(loc) { if (searching && loc !is Loc.Search && query.isNotBlank()) { searching = false; query = "" } }
        LaunchedEffect(query, searching) {
            if (!searching || query.isBlank()) return@LaunchedEffect
            delay(300)
            pane.search(if (isFolder) listOf((loc as Loc.Folder).dir) else vm.roots, query.trim())
        }

        Box(Modifier.fillMaxSize()) {
            ModalNavigationDrawer(drawerState = drawer, drawerContent = {
                ModalDrawerSheet {
                    Text("Open Files", Modifier.padding(20.dp), style = MaterialTheme.typography.titleLarge)
                    fun nav(l: Loc) { pane.go(l); scope.launch { drawer.close() } }
                    NavigationDrawerItem({ Text("Home") }, false, { nav(Loc.Home) }, icon = { Icon(Icons.Default.Home, null) })
                    vm.volumes.forEach { v -> NavigationDrawerItem({ Text(v.label) }, false, { nav(Loc.Folder(v.dir)) }, icon = { Icon(if (v.removable) Icons.Default.SdCard else Icons.Default.Storage, null) }) }
                    NavigationDrawerItem({ Text("Bookmarks") }, false, { nav(Loc.Bookmarks) }, icon = { Icon(Icons.Default.Star, null) })
                    NavigationDrawerItem({ Text("Recycle bin") }, false, { nav(Loc.Trash) }, icon = { Icon(Icons.Default.Delete, null) })
                    NavigationDrawerItem({ Text("Storage analysis") }, false, { nav(Loc.Analysis) }, icon = { Icon(Icons.Default.PieChart, null) })
                    NavigationDrawerItem({ Text("Settings") }, false, { nav(Loc.Settings) }, icon = { Icon(Icons.Default.Settings, null) })
                }
            }) {
                Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
                    if (sel.active) TopAppBar(
                        title = { Text("${sel.count} selected") },
                        navigationIcon = { IconButton({ sel.clear() }) { Icon(Icons.Default.Close, null) } },
                        actions = {
                            if (inTrash) {
                                IconButton({ vm.restore(false) }) { Icon(Icons.Default.Restore, "Restore") }
                                IconButton({ vm.purge(false) }) { Icon(Icons.Default.DeleteForever, "Delete forever") }
                            } else {
                                IconButton({ dialog = "delete" }) { Icon(Icons.Default.Delete, "Delete") }
                            }
                            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, null) }
                            DropdownMenu(menu, { menu = false }) {
                                val one = if (sel.count == 1) sel.pick(pane.items).first() else null
                                if (!inTrash) {
                                    DropdownMenuItem({ Text("Copy") }, { vm.copySel(false); menu = false })
                                    DropdownMenuItem({ Text("Move") }, { vm.copySel(true); menu = false })
                                }
                                DropdownMenuItem({ Text("Select all") }, { sel.selectAll(pane.items.size); menu = false })
                                DropdownMenuItem({ Text("Invert selection") }, { sel.invert(pane.items.size); menu = false })
                                if (!inTrash) {
                                    if (one != null) DropdownMenuItem({ Text("Rename") }, { dialog = "rename"; menu = false })
                                    DropdownMenuItem({ Text("Properties") }, { props = sel.pick(pane.items); menu = false })
                                    DropdownMenuItem({ Text("Share") }, { share(sel.pick(pane.items)); menu = false })
                                    if (one != null && !one.isDir) DropdownMenuItem({ Text("Open with…") }, { openExternal(one); menu = false })
                                    if (one != null && one.isDir) DropdownMenuItem({ Text(if (one.path in vm.bookmarks) "Remove bookmark" else "Add bookmark") }, { vm.toggleBookmark(one.path); menu = false })
                                    if (isFolder) {
                                        DropdownMenuItem({ Text("Compress to ZIP") }, { vm.compress("zip"); menu = false })
                                        DropdownMenuItem({ Text("Compress to 7z") }, { vm.compress("7z"); menu = false })
                                    }
                                    if (one != null && one.extractable) DropdownMenuItem({ Text("Extract here") }, { vm.extract(one); menu = false })
                                    if (vm.dual) {
                                        DropdownMenuItem({ Text("Copy to other pane") }, { vm.toOtherPane(false); menu = false })
                                        DropdownMenuItem({ Text("Move to other pane") }, { vm.toOtherPane(true); menu = false })
                                    }
                                }
                            }
                        }, modifier = barMod, colors = tb)
                    else if (searching) TopAppBar(
                        title = {
                            val fr = remember { FocusRequester() }
                            LaunchedEffect(Unit) { fr.requestFocus() }
                            TextField(query, { query = it }, Modifier.focusRequester(fr).fillMaxWidth(), singleLine = true, placeholder = { Text("Search…", color = Color.Gray) },
                                colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                                    focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                        },
                        navigationIcon = { IconButton({ searching = false; query = ""; pane.endSearch() }) { Icon(Icons.Default.ArrowBack, null) } }, modifier = barMod, colors = tb)
                    else TopAppBar(
                        title = { Text(when (loc) {
                            Loc.Home -> "Open Files"; is Loc.Folder -> vm.volumes.firstOrNull { it.dir == loc.dir }?.label ?: loc.dir.name
                            is Loc.Category -> loc.cat.label; is Loc.Search -> "Search"; Loc.Trash -> "Recycle bin"; Loc.Analysis -> "Storage Analysis"
                            Loc.Bookmarks -> "Bookmarks"; Loc.Settings -> "Settings" }) },
                        navigationIcon = { IconButton({ scope.launch { drawer.open() } }) { Icon(Icons.Default.Menu, null) } },
                        actions = {
                            if (loc != Loc.Home && loc != Loc.Analysis && loc != Loc.Settings && loc != Loc.Bookmarks) IconButton({ searching = true }) { Icon(Icons.Default.Search, null) }
                            if (inTrash) { IconButton({ vm.restore(true) }) { Icon(Icons.Default.Restore, "Restore all") }; IconButton({ dialog = "empty" }) { Icon(Icons.Default.DeleteForever, "Empty bin") } }
                            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, null) }
                            DropdownMenu(menu, { menu = false }) {
                                if (isFolder) {
                                    DropdownMenuItem({ Text("New folder") }, { dialog = "mkdir"; menu = false })
                                    DropdownMenuItem({ Text("New file") }, { dialog = "mkfile"; menu = false })
                                    DropdownMenuItem({ Text(if ((loc as Loc.Folder).dir.path in vm.bookmarks) "Remove bookmark" else "Add bookmark") }, { vm.toggleBookmark((loc as Loc.Folder).dir.path); menu = false })
                                }
                                if (isFolder || loc is Loc.Category || inTrash) {
                                    SortBy.entries.forEach { s -> DropdownMenuItem({ Text("Sort by ${s.name.lowercase()}") }, { pane.sort = s; pane.reload(); menu = false }) }
                                    DropdownMenuItem({ Text(if (vm.prefs.grid) "List view" else "Grid view") }, { vm.prefs.updateGrid(!vm.prefs.grid); menu = false })
                                    DropdownMenuItem({ Text(if (vm.prefs.showHidden) "Hide hidden files" else "Show hidden files") }, { vm.setHidden(!vm.prefs.showHidden); menu = false })
                                }
                                DropdownMenuItem({ Text(if (vm.dual) "Single pane" else "Dual pane") }, { vm.dual = !vm.dual; vm.active = 0; menu = false })
                                DropdownMenuItem({ Text("Settings") }, { pane.go(Loc.Settings); menu = false })
                            }
                        }, modifier = barMod, colors = tb)
                }, bottomBar = {
                    vm.clipboard?.let { (p, mv) -> if (isFolder) Button({ vm.pasteHere() }, Modifier.fillMaxWidth().padding(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Teal)) { Text("${if (mv) "Move" else "Paste"} ${p.size} item(s) here") } }
                }) { pad ->
                    Column(Modifier.padding(pad).fillMaxSize()) {
                        vm.op?.let { o ->
                            Column(Modifier.padding(12.dp)) {
                                Text(if (o.error != null) "Failed: ${o.error}" else "${o.label}: ${o.done} / ${o.total}")
                                if (o.error == null) {
                                    LinearProgressIndicator({ if (o.total == 0) 0f else o.done.toFloat() / o.total }, Modifier.fillMaxWidth(), color = Teal)
                                    Row { TextButton({ vm.togglePause() }) { Text(if (vm.paused) "Resume" else "Pause", color = Teal) }; TextButton({ vm.cancelOp() }) { Text("Cancel", color = Teal) } }
                                } else TextButton({ vm.dismissOp() }) { Text("Dismiss") }
                            }
                        }
                        val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                        if (!vm.dual) PaneView(vm, vm.pane, vm.active, Modifier.weight(1f).fillMaxWidth(), ::openItem)
                        else if (landscape) Row(Modifier.weight(1f)) { vm.panes.forEachIndexed { i, p -> PaneView(vm, p, i, Modifier.weight(1f).fillMaxHeight(), ::openItem) } }
                        else Column(Modifier.weight(1f)) { vm.panes.forEachIndexed { i, p -> PaneView(vm, p, i, Modifier.weight(1f).fillMaxWidth(), ::openItem) } }
                    }
                }
            }

            when (val v = vm.viewer) {
                is Viewer.Images -> ImageViewer(v.items, v.index.coerceAtLeast(0), { vm.viewer = null }, { share(listOf(it)) },
                    { vm.deletePaths(listOf(it.path), false); vm.viewer = null }, { props = listOf(it) })
                is Viewer.Video -> VideoPlayer(v.items, v.index.coerceAtLeast(0), { vm.viewer = null }, { openExternal(it) })
                is Viewer.Audio -> AudioPlayer(v.items, v.index.coerceAtLeast(0), { vm.viewer = null }, { share(listOf(it)) })
                null -> {}
            }
        }

        props?.let { PropertiesDialog(it) { props = null } }
        when (dialog) {
            "delete" -> if (inTrash) { vm.purge(false); dialog = null } else AlertDialog({ dialog = null }, title = { Text("Delete ${sel.count} item(s)?") },
                confirmButton = { TextButton({ vm.delete(false); dialog = null }) { Text("Recycle bin", color = Teal) } },
                dismissButton = { Row { TextButton({ vm.delete(true); dialog = null }) { Text("Delete forever", color = Teal) }; TextButton({ dialog = null }) { Text("Cancel", color = Teal) } } })
            "empty" -> AlertDialog({ dialog = null }, title = { Text("Empty recycle bin?") }, text = { Text("This permanently deletes everything in it.") },
                confirmButton = { TextButton({ vm.purge(true); dialog = null }) { Text("Empty", color = Teal) } }, dismissButton = { TextButton({ dialog = null }) { Text("Cancel", color = Teal) } })
            "mkdir", "mkfile", "rename" -> {
                val target = if (dialog == "rename") sel.pick(pane.items).firstOrNull() else null
                var name by remember { mutableStateOf(target?.name ?: "") }
                AlertDialog({ dialog = null }, title = { Text(when (dialog) { "mkdir" -> "New folder"; "mkfile" -> "New file"; else -> "Rename" }) },
                    text = { OutlinedTextField(name, { name = it }, singleLine = true) },
                    confirmButton = { TextButton({
                        if (name.isNotBlank() && !name.contains('/')) when (dialog) { "mkdir" -> vm.newFolder(name); "mkfile" -> vm.newFile(name); else -> target?.let { vm.rename(it, name) } }
                        dialog = null }) { Text("OK", color = Teal) } },
                    dismissButton = { TextButton({ dialog = null }) { Text("Cancel", color = Teal) } })
            }
        }
    }
}
