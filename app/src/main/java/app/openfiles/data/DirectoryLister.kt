package app.openfiles.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

/**
 * Streams a directory off the main thread. For huge folders it emits sorted snapshots at
 * 500 / 2000 / 8000 ... entries so the UI shows content immediately, then the final list.
 * Cancelling the collector (navigating away) stops the scan.
 */
object DirectoryLister {
    fun list(dir: File, showHidden: Boolean, sort: SortBy): Flow<List<FileItem>> = flow {
        val all = ArrayList<FileItem>()
        var nextEmit = 500
        val ctx = currentCoroutineContext()
        runCatching {
            Files.newDirectoryStream(dir.toPath()).use { ds ->
                for (p in ds) {
                    ctx.ensureActive()
                    val name = p.fileName.toString()
                    if (!showHidden && name.startsWith(".")) continue
                    val a = runCatching { Files.readAttributes(p, BasicFileAttributes::class.java) }.getOrNull() ?: continue
                    all.add(FileItem(p.toString(), name, a.isDirectory, if (a.isDirectory) 0 else a.size(), a.lastModifiedTime().toMillis()))
                    if (all.size == nextEmit) { emit(sorted(all, sort)); nextEmit *= 4 }
                }
            }
        }
        emit(sorted(all, sort))
    }.flowOn(Dispatchers.IO)

    fun sorted(l: List<FileItem>, s: SortBy): List<FileItem> {
        val c: Comparator<FileItem> = when (s) {
            SortBy.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortBy.SIZE -> compareByDescending { it.size }
            SortBy.DATE -> compareByDescending { it.modified }
            SortBy.TYPE -> compareBy<FileItem> { it.ext }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        return l.sortedWith(compareByDescending<FileItem> { it.isDir }.then(c))
    }
}
