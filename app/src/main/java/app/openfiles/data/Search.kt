package app.openfiles.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.nio.file.Files

/** Recursive, cancellable, streaming name search. Results appear while the scan is still running. */
object SearchEngine {
    fun search(roots: List<File>, q: String, hidden: Boolean): Flow<List<FileItem>> = flow {
        val out = ArrayList<FileItem>(); var last = 0L; val ctx = currentCoroutineContext()
        val stack = ArrayDeque(roots)
        while (stack.isNotEmpty()) {
            ctx.ensureActive()
            val kids = stack.removeLast().listFiles() ?: continue
            for (f in kids) {
                val n = f.name
                if (!hidden && n.startsWith(".")) continue
                val dir = f.isDirectory
                if (n.contains(q, ignoreCase = true)) out.add(FileItem(f.path, n, dir, if (dir) 0 else f.length(), f.lastModified()))
                if (dir && !Files.isSymbolicLink(f.toPath())) stack.addLast(f)
            }
            val now = System.nanoTime()
            if (now - last > 150_000_000L && out.isNotEmpty()) { last = now; emit(ArrayList(out)) }
        }
        emit(ArrayList(out))
    }.flowOn(Dispatchers.IO)
}
