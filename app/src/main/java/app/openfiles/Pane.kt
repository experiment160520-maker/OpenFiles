package app.openfiles

import android.app.Application
import androidx.compose.runtime.*
import app.openfiles.data.*
import kotlinx.coroutines.*
import java.io.File

sealed interface Loc {
    data object Home : Loc
    data class Folder(val dir: File) : Loc
    data class Category(val cat: Cat, val folder: String? = null) : Loc
    data class Search(val roots: List<File>, val query: String) : Loc
    data object Trash : Loc
    data object Analysis : Loc
    data object Bookmarks : Loc
    data object Settings : Loc
}
data class Group(val name: String, val count: Int, val cover: String, val folder: String)

/** One browsing pane. The ViewModel owns two of them (second one is used in dual-pane mode). */
class Pane(private val scope: CoroutineScope, private val app: Application, private val prefs: Prefs) {
    var loc by mutableStateOf<Loc>(Loc.Home); private set
    var items by mutableStateOf<List<FileItem>>(emptyList()); private set
    var groups by mutableStateOf<List<Group>>(emptyList()); private set
    var loading by mutableStateOf(false); private set
    var sort by mutableStateOf(SortBy.NAME)
    val selection = Selection()
    private var job: Job? = null
    private var prev: Loc = Loc.Home
    val dir: File? get() = (loc as? Loc.Folder)?.dir

    fun go(l: Loc) { loc = l; reload() }
    fun search(roots: List<File>, q: String) { if (loc !is Loc.Search) prev = loc; loc = Loc.Search(roots, q); reload() }
    fun endSearch() { loc = prev; reload() }

    fun up(roots: List<File>): Boolean {
        when (val l = loc) {
            Loc.Home -> return false
            is Loc.Folder -> { val p = l.dir.parentFile; go(if (p != null && roots.any { p.path.startsWith(it.path) }) Loc.Folder(p) else Loc.Home) }
            is Loc.Category -> go(if (l.folder != null) Loc.Category(l.cat) else Loc.Home)
            is Loc.Search -> endSearch()
            else -> go(Loc.Home)
        }
        return true
    }

    fun reload() {
        job?.cancel(); selection.clear(); items = emptyList(); groups = emptyList(); loading = false
        when (val l = loc) {
            is Loc.Folder -> job = scope.launch { loading = true; DirectoryLister.list(l.dir, prefs.showHidden, sort).collect { items = it }; loading = false }
            is Loc.Category -> job = scope.launch {
                loading = true
                val all = runCatching { FsIndex.get(app, strict = true).list(l.cat) }.getOrDefault(emptyList())
                withContext(Dispatchers.Default) {
                    if (l.cat.grouped && l.folder == null) {
                        groups = all.groupBy { it.path.substringBeforeLast('/') }.map { (f, v) ->
                            Group(f.substringAfterLast('/'), v.size, v.maxByOrNull { it.modified }!!.path, f) }.sortedBy { it.name.lowercase() }
                    } else {
                        val f = if (l.folder != null) all.filter { it.path.substringBeforeLast('/') == l.folder } else all
                        items = DirectoryLister.sorted(f, if (l.cat == Cat.LARGE) SortBy.SIZE else sort)
                    }
                }
                loading = false
            }
            is Loc.Search -> job = scope.launch { loading = true; SearchEngine.search(l.roots, l.query, prefs.showHidden).collect { items = it }; loading = false }
            Loc.Trash -> job = scope.launch { loading = true; items = withContext(Dispatchers.IO) { DirectoryLister.sorted(TrashStore.items(app), sort) }; loading = false }
            else -> {}
        }
    }
}
