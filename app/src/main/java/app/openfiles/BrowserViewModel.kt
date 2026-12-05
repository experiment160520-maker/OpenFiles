package app.openfiles

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import app.openfiles.data.*
import app.openfiles.ops.OpControl
import app.openfiles.ui.DirCounts
import app.openfiles.ops.Ops
import app.openfiles.ops.uniqueFile
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

data class OpState(val id: UUID, val label: String, val done: Int, val total: Int, val error: String? = null)
sealed interface Viewer {
    data class Images(val items: List<FileItem>, val index: Int) : Viewer
    data class Audio(val items: List<FileItem>, val index: Int) : Viewer
    data class Video(val items: List<FileItem>, val index: Int) : Viewer
}

class BrowserViewModel(private val app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    val panes = listOf(Pane(viewModelScope, app, prefs), Pane(viewModelScope, app, prefs))
    var dual by mutableStateOf(false)
    var active by mutableIntStateOf(0)
    val pane get() = panes[active]
    var volumes by mutableStateOf(Volumes.list(app)); private set
    var bookmarks by mutableStateOf(Bookmarks.load(app)); private set
    var op by mutableStateOf<OpState?>(null); private set
    var paused by mutableStateOf(false); private set
    var clipboard by mutableStateOf<Pair<List<String>, Boolean>?>(null); private set
    var viewer by mutableStateOf<Viewer?>(null)
    val roots get() = volumes.map { it.dir }

    init { panes[0].go(Loc.Home); panes[1].go(Loc.Folder(volumes[0].dir)) }

    fun warmUp() { viewModelScope.launch { runCatching { FsIndex.get(app) } } }
    fun reloadPanes() { panes.forEach { it.reload() } }
    fun refreshVolumes() { volumes = Volumes.list(app) }
    fun reloadAll() { FsIndex.invalidate(); DirCounts.clear(); panes.forEach { it.reload() } }
    fun setHidden(v: Boolean) { prefs.setHidden(v); panes.forEach { it.reload() } }
    fun toggleBookmark(path: String) { bookmarks = Bookmarks.toggle(app, path) }
    fun selectedPaths() = pane.selection.pick(pane.items).map { it.path }

    // clipboard
    fun copySel(move: Boolean) { clipboard = selectedPaths() to move; pane.selection.clear() }
    fun pasteHere() { val (p, mv) = clipboard ?: return; val d = pane.dir ?: return; run(if (mv) Ops.MOVE else Ops.COPY, p, d.path); clipboard = null }
    fun toOtherPane(move: Boolean) { val d = panes[1 - active].dir ?: return; run(if (move) Ops.MOVE else Ops.COPY, selectedPaths(), d.path) }

    // delete
    fun delete(permanent: Boolean) = run(if (permanent) Ops.DELETE else Ops.TRASH, selectedPaths(), null)
    fun deletePaths(p: List<String>, permanent: Boolean) = run(if (permanent) Ops.DELETE else Ops.TRASH, p, null)

    // recycle bin
    fun restore(all: Boolean) {
        val paths = (if (all) pane.items else pane.selection.pick(pane.items)).map { it.path }.toSet()
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { TrashStore.restore(app, paths); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { reloadAll() } }
    }
    fun purge(all: Boolean) {
        val paths = (if (all) pane.items else pane.selection.pick(pane.items)).map { it.path }.toSet()
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { TrashStore.purge(app, paths); kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { reloadAll() } }
    }

    // archives
    fun compress(ext: String) {
        val d = pane.dir ?: return; val sel = pane.selection.pick(pane.items)
        val base = if (sel.size == 1) sel[0].name.substringBeforeLast('.', sel[0].name) else "Archive"
        run(Ops.COMPRESS, sel.map { it.path }, uniqueFile(d, "$base.$ext").path)
    }
    fun extract(a: FileItem) {
        val out = uniqueFile(a.file.parentFile!!, a.name.substringBeforeLast('.'))
        run(Ops.EXTRACT, listOf(a.path), out.path)
    }

    // create / rename
    fun newFolder(n: String) { pane.dir?.let { File(it, n).mkdirs(); pane.reload() } }
    fun newFile(n: String) { pane.dir?.let { runCatching { File(it, n).createNewFile() }; pane.reload() } }
    fun rename(i: FileItem, n: String) { i.file.renameTo(File(i.file.parentFile, n)); reloadAll() }

    // progress
    fun togglePause() { paused = !paused; OpControl.paused = paused }
    fun cancelOp() { op?.let { WorkManager.getInstance(app).cancelWorkById(it.id) } }
    fun dismissOp() { op = null }

    private fun run(kind: String, paths: List<String>, dest: String?) {
        val id = Ops.enqueue(app, kind, paths, dest)
        panes.forEach { it.selection.clear() }; paused = false
        var j: Job? = null
        j = viewModelScope.launch {
            WorkManager.getInstance(app).getWorkInfoByIdFlow(id).collect { wi ->
                if (wi == null) return@collect
                op = OpState(id, kind, wi.progress.getInt("done", 0), wi.progress.getInt("total", 0), wi.outputData.getString("error"))
                if (wi.state.isFinished) { if (op?.error == null) op = null; reloadAll(); j?.cancel() }
            }
        }
    }
}
