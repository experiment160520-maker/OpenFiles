package app.openfiles.data

import android.content.Context
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.atomic.AtomicInteger

enum class Cat(val label: String, val grouped: Boolean = false) {
    IMAGES("Images", true), AUDIO("Audio"), VIDEOS("Videos", true), DOCUMENTS("Documents"),
    ARCHIVES("Archives"), APPS("Apps"), DOWNLOADS("Downloads"), NEW("New files"), LARGE("Large files")
}

class Snapshot(val items: Map<Cat, List<FileItem>>) {
    val sizes: Map<Cat, Long> = items.mapValues { e -> e.value.sumOf { it.size } }
    fun list(c: Cat): List<FileItem> = items[c] ?: emptyList()
    fun count(c: Cat): Int = items[c]?.size ?: 0
    fun size(c: Cat): Long = sizes[c] ?: 0L
}

/**
 * One background pass over all volumes classifies every file by extension. Home counts, category views and the
 * storage analysis all read this single snapshot.
 *  - The scan runs in parallel (several folders at once) and starts as soon as the app opens.
 *  - The last result is kept and shown instantly; a refresh runs quietly in the background when it is older than a minute.
 *  - After you copy / move / delete something, category screens wait for a fresh scan so they never show ghost files.
 */
object FsIndex {
    var version by mutableIntStateOf(0); private set
    var scanned by mutableIntStateOf(0); private set
    var scanning by mutableStateOf(false); private set
    @Volatile private var snap: Snapshot? = null
    @Volatile private var at = 0L
    @Volatile private var dirty = false
    @Volatile private var gen = 0
    private var job: Deferred<Snapshot>? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(6)

    fun invalidate() { dirty = true; gen++ }

    private fun refresh(app: Context): Deferred<Snapshot> = synchronized(this) {
        job?.takeIf { it.isActive } ?: scope.async {
            val g = gen
            scanning = true
            val res = runCatching { scan(app) }.getOrNull()
            if (res != null) {
                snap = res; at = System.currentTimeMillis()
                if (g == gen) dirty = false
                version++
            }
            scanning = false
            res ?: (snap ?: Snapshot(emptyMap()))
        }.also { job = it }
    }

    /** strict = wait for fresh data if files changed since the last scan (used by category screens). */
    suspend fun get(ctx: Context, strict: Boolean = false): Snapshot {
        val app = ctx.applicationContext
        val s = snap
        if (s != null) {
            val stale = System.currentTimeMillis() - at > 60_000L
            if (dirty || stale) { val d = refresh(app); if (strict && dirty) return d.await() }
            return s
        }
        return refresh(app).await()
    }

    // ---------- scanning ----------
    private class Acc {
        val lists = Cat.entries.associateWith { ArrayList<FileItem>() }
        fun add(c: Cat, i: FileItem) { lists.getValue(c).add(i) }
        fun merge(o: Acc) { Cat.entries.forEach { lists.getValue(it).addAll(o.lists.getValue(it)) } }
    }
    private class Ctx(val roots: List<File>, val dl: String, val weekAgo: Long, val counter: AtomicInteger)

    private suspend fun scan(ctx: Context): Snapshot {
        val roots = Volumes.list(ctx).map { it.dir }
        val c = Ctx(roots, Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).path + "/",
            System.currentTimeMillis() - 7L * 86_400_000L, AtomicInteger())
        scanned = 0
        val parts = coroutineScope { roots.map { r -> async { walk(r, false, 0, c) } }.awaitAll() }
        val acc = Acc()
        parts.forEach { acc.merge(it) }
        scanned = c.counter.get()
        return Snapshot(acc.lists)
    }

    /** First two folder levels are scanned in parallel; deeper levels sequentially inside one task. */
    private suspend fun walk(dir: File, hidden: Boolean, depth: Int, c: Ctx): Acc = coroutineScope {
        val acc = Acc(); val subs = ArrayList<Pair<File, Boolean>>()
        if (depth < 2) {
            gate.withPermit { listInto(dir, hidden, c, acc, subs) }
            subs.map { (d, h) -> async { walk(d, h, depth + 1, c) } }.awaitAll().forEach { acc.merge(it) }
        } else {
            gate.withPermit {
                val stack = ArrayDeque<Pair<File, Boolean>>()
                stack.addLast(dir to hidden)
                while (stack.isNotEmpty()) {
                    val (d, h) = stack.removeLast()
                    subs.clear(); listInto(d, h, c, acc, subs); stack.addAll(subs)
                }
            }
        }
        acc
    }

    private fun listInto(dir: File, hidden: Boolean, c: Ctx, acc: Acc, subs: MutableList<Pair<File, Boolean>>) {
        val ds = try { Files.newDirectoryStream(dir.toPath()) } catch (e: Exception) { return }
        try {
            for (p in ds) {
                val name = p.fileName.toString()
                val a = try { Files.readAttributes(p, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS) } catch (e: Exception) { continue }
                if (a.isSymbolicLink) continue
                if (a.isDirectory) {
                    if (name == "Android" && c.roots.contains(dir)) continue
                    if (name == ".OpenFilesTrash") continue
                    subs.add(p.toFile() to (hidden || name.startsWith(".")))
                } else {
                    classify(FileItem(p.toString(), name, false, a.size(), a.lastModifiedTime().toMillis()), hidden, c, acc)
                    val n = c.counter.incrementAndGet()
                    if (n % 3000 == 0) scanned = n
                }
            }
        } finally { try { ds.close() } catch (e: Exception) { } }
    }

    private fun classify(item: FileItem, hidden: Boolean, c: Ctx, acc: Acc) {
        if (item.size > 10L * 1024 * 1024) acc.add(Cat.LARGE, item)     // hidden files count here only (e.g. .thumbnails)
        if (hidden || item.name.startsWith(".")) return
        when (item.kind) {
            Kind.IMAGE -> acc.add(Cat.IMAGES, item)
            Kind.AUDIO -> acc.add(Cat.AUDIO, item)
            Kind.VIDEO -> acc.add(Cat.VIDEOS, item)
            Kind.DOC, Kind.SHEET, Kind.SLIDES -> acc.add(Cat.DOCUMENTS, item)
            Kind.ARCHIVE -> acc.add(Cat.ARCHIVES, item)
            Kind.APK -> acc.add(Cat.APPS, item)
            else -> {}
        }
        if (item.path.startsWith(c.dl)) acc.add(Cat.DOWNLOADS, item)
        if (item.modified > c.weekAgo) acc.add(Cat.NEW, item)
    }
}
