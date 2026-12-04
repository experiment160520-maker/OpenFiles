package app.openfiles.data

import android.content.Context
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.*
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes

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
 * storage analysis all read this single cached snapshot (instant after the first scan). It does not depend on the
 * system media index, so Images / Videos / everything always get counts.
 */
object FsIndex {
    var version by mutableIntStateOf(0); private set
    @Volatile private var snap: Snapshot? = null
    @Volatile private var at = 0L
    @Volatile private var gen = 0
    private var job: Deferred<Snapshot>? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun invalidate() { gen++; at = 0L; version++ }

    suspend fun get(ctx: Context): Snapshot {
        val s = snap
        if (s != null && System.currentTimeMillis() - at < 90_000L) return s
        val app = ctx.applicationContext
        val d = synchronized(this) {
            job?.takeIf { it.isActive } ?: scope.async {
                val g = gen
                val r = runCatching { scan(app) }
                val res = r.getOrElse { Snapshot(emptyMap()) }
                snap = res
                if (r.isSuccess && g == gen) at = System.currentTimeMillis()
                res
            }.also { job = it }
        }
        return d.await()
    }

    private fun scan(ctx: Context): Snapshot {
        val roots = Volumes.list(ctx).map { it.dir }
        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).path + "/"
        val lists = Cat.entries.associateWith { ArrayList<FileItem>() }
        fun add(c: Cat, i: FileItem) { lists.getValue(c).add(i) }
        val weekAgo = System.currentTimeMillis() - 7L * 86_400_000L
        val big = 10L * 1024 * 1024
        val stack = ArrayDeque<Pair<File, Boolean>>()
        roots.forEach { stack.addLast(it to false) }
        while (stack.isNotEmpty()) {
            val (dir, hidden) = stack.removeLast()
            val ds = try { Files.newDirectoryStream(dir.toPath()) } catch (e: Exception) { continue }
            try {
                for (p in ds) {
                    val name = p.fileName.toString()
                    val a = try { Files.readAttributes(p, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS) } catch (e: Exception) { continue }
                    if (a.isSymbolicLink) continue
                    if (a.isDirectory) {
                        if (name == "Android" && roots.contains(dir)) continue
                        if (name == ".OpenFilesTrash") continue
                        stack.addLast(p.toFile() to (hidden || name.startsWith(".")))
                        continue
                    }
                    val size = a.size(); val mod = a.lastModifiedTime().toMillis(); val path = p.toString()
                    val item = FileItem(path, name, false, size, mod)
                    if (size > big) add(Cat.LARGE, item)              // hidden files count here only (e.g. .thumbnails)
                    if (hidden || name.startsWith(".")) continue
                    when (item.kind) {
                        Kind.IMAGE -> add(Cat.IMAGES, item)
                        Kind.AUDIO -> add(Cat.AUDIO, item)
                        Kind.VIDEO -> add(Cat.VIDEOS, item)
                        Kind.DOC, Kind.SHEET, Kind.SLIDES -> add(Cat.DOCUMENTS, item)
                        Kind.ARCHIVE -> add(Cat.ARCHIVES, item)
                        Kind.APK -> add(Cat.APPS, item)
                        else -> {}
                    }
                    if (path.startsWith(dl)) add(Cat.DOWNLOADS, item)
                    if (mod > weekAgo) add(Cat.NEW, item)
                }
            } finally { try { ds.close() } catch (e: Exception) { } }
        }
        return Snapshot(lists)
    }
}
