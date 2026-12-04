package app.openfiles.ops

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import app.openfiles.data.TrashStore
import app.openfiles.data.Volumes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import java.io.*
import java.nio.file.Files
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object OpControl { @Volatile var paused = false }

fun uniqueFile(dir: File, name: String): File {
    var t = File(dir, name); var n = 1
    val dot = name.lastIndexOf('.')
    val base = if (dot > 0) name.substring(0, dot) else name
    val ext = if (dot > 0) name.substring(dot) else ""
    while (t.exists()) t = File(dir, "$base (${n++})$ext")
    return t
}

object Ops {
    const val COPY = "copy"; const val MOVE = "move"; const val TRASH = "trash"; const val DELETE = "delete"
    const val COMPRESS = "compress"; const val EXTRACT = "extract"

    /** Paths go in a cache file: WorkManager Data is capped at ~10 KB, far too small for 100k paths. */
    fun enqueue(ctx: Context, op: String, paths: List<String>, dest: String?): UUID {
        val list = File(ctx.cacheDir, "ops_${System.nanoTime()}.txt").apply { writeText(paths.joinToString("\n")) }
        OpControl.paused = false
        val req = OneTimeWorkRequestBuilder<FileOpsWorker>()
            .setInputData(workDataOf("op" to op, "list" to list.path, "dest" to dest))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build()
        WorkManager.getInstance(ctx).enqueue(req)
        return req.id
    }
}

class FileOpsWorker(private val ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    private var done = 0; private var total = 0; private var bytes = 0L; private var lastReport = 0L
    private val buf = ByteArray(1 shl 20)

    override suspend fun getForegroundInfo() = info()
    private fun info(): ForegroundInfo {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("ops", "File operations", NotificationManager.IMPORTANCE_LOW))
        val n = NotificationCompat.Builder(ctx, "ops").setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Working on files").setProgress(total, done, total == 0).setOngoing(true).build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(1, n)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val listFile = File(inputData.getString("list")!!)
        try {
            val op = inputData.getString("op")!!
            val dest = inputData.getString("dest")?.let(::File)
            val srcs = listFile.readLines().filter { it.isNotBlank() }.map(::File)
            setForeground(info())
            val counts = srcs.map { countFiles(it) }; total = counts.sum(); report(true)
            when (op) {
                Ops.COMPRESS -> compress(srcs, dest!!)
                Ops.EXTRACT -> extract(srcs[0], dest!!)
                else -> for ((i, s) in srcs.withIndex()) {
                    if (isStopped) return@withContext Result.failure()
                    when (op) {
                        Ops.COPY -> { guard(s, dest!!); copyTree(s, uniqueFile(dest, s.name)) }
                        Ops.MOVE -> {
                            guard(s, dest!!)
                            if (s.parentFile?.canonicalPath == dest.canonicalPath) { done += counts[i]; report() }
                            else {
                                val t = uniqueFile(dest, s.name)
                                if (s.renameTo(t)) { done += counts[i]; report() } else { copyTree(s, t); deleteTree(s, false) }
                            }
                        }
                        Ops.TRASH -> trash(s, counts[i])
                        Ops.DELETE -> deleteTree(s, true)
                    }
                }
            }
            report(true); Result.success()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Result.failure(workDataOf("error" to (e.message ?: e.javaClass.simpleName)))
        } finally { listFile.delete() }
    }

    private suspend fun report(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastReport < 100) return   // ~10 UI updates/s regardless of file count
        lastReport = now
        setProgress(workDataOf("done" to done, "total" to total, "bytes" to bytes))
    }
    private suspend fun gate() { while (OpControl.paused && !isStopped) delay(200) }
    private fun countFiles(f: File): Int =
        if (f.isDirectory && !Files.isSymbolicLink(f.toPath())) 1 + (f.listFiles()?.sumOf { countFiles(it) } ?: 0) else 1

    /** A folder can't be copied or moved into itself (would recurse forever). */
    private fun guard(s: File, d: File) {
        if (!s.isDirectory) return
        val sp = s.canonicalPath; val dp = d.canonicalPath
        if (dp == sp || dp.startsWith(sp + File.separator)) throw IOException("Can't copy or move a folder into itself")
    }

    // ---- copy / move / delete / trash ----
    private suspend fun copyTree(src: File, dst: File) {
        if (isStopped) return
        if (Files.isSymbolicLink(src.toPath())) { done++; return }
        if (src.isDirectory) {
            dst.mkdirs(); done++
            src.listFiles()?.forEach { copyTree(it, File(dst, it.name)) }
        } else {
            gate()
            FileInputStream(src).use { i -> FileOutputStream(dst).use { o ->
                while (true) { val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n); bytes += n; if (isStopped) return; gate() }
            } }
            dst.setLastModified(src.lastModified()); done++
        }
        report()
    }
    private suspend fun deleteTree(f: File, count: Boolean) {
        if (isStopped) return
        if (f.isDirectory && !Files.isSymbolicLink(f.toPath())) f.listFiles()?.forEach { deleteTree(it, count) }
        f.delete(); if (count) { done++; report() }
    }
    private suspend fun trash(src: File, n: Int) {
        val dir = File(Volumes.rootOf(ctx, src), ".OpenFilesTrash").apply { mkdirs() }
        val t = File(dir, "${System.currentTimeMillis()}_${src.name}")
        if (!src.renameTo(t)) { copyTree(src, t); deleteTree(src, false) } else { done += n; report() }
        TrashStore.add(ctx, t, src)
    }

    // ---- archives (zip + 7z) ----
    private suspend fun compress(srcs: List<File>, out: File) {
        if (out.extension.equals("7z", true)) {
            SevenZOutputFile(out).use { z -> for (s in srcs) add7z(z, s, s.name); z.finish() }
        } else ZipOutputStream(BufferedOutputStream(FileOutputStream(out))).use { z -> for (s in srcs) addZip(z, s, s.name) }
    }
    private suspend fun addZip(z: ZipOutputStream, f: File, name: String) {
        if (isStopped || Files.isSymbolicLink(f.toPath())) return
        if (f.isDirectory) {
            z.putNextEntry(ZipEntry("$name/")); z.closeEntry(); done++
            f.listFiles()?.forEach { addZip(z, it, "$name/${it.name}") }
        } else {
            z.putNextEntry(ZipEntry(name).apply { time = f.lastModified() })
            FileInputStream(f).use { i -> while (true) { val n = i.read(buf); if (n < 0) break; z.write(buf, 0, n); bytes += n; if (isStopped) return; gate() } }
            z.closeEntry(); done++
        }
        report()
    }
    private suspend fun add7z(z: SevenZOutputFile, f: File, name: String) {
        if (isStopped || Files.isSymbolicLink(f.toPath())) return
        z.putArchiveEntry(z.createArchiveEntry(f, if (f.isDirectory) "$name/" else name))
        if (f.isDirectory) {
            z.closeArchiveEntry(); done++
            f.listFiles()?.forEach { add7z(z, it, "$name/${it.name}") }
        } else {
            FileInputStream(f).use { i -> while (true) { val n = i.read(buf); if (n < 0) break; z.write(buf, 0, n); bytes += n; if (isStopped) return; gate() } }
            z.closeArchiveEntry(); done++
        }
        report()
    }

    /** Every entry path is checked against the target folder (zip-slip protection). */
    private suspend fun extract(arc: File, dir: File) {
        dir.mkdirs(); val base = dir.canonicalPath + File.separator
        fun target(name: String): File? = File(dir, name).takeIf { it.canonicalPath.startsWith(base) }
        when (arc.extension.lowercase()) {
            "7z" -> {
                SevenZFile(arc).use { total = it.entries.count() }
                SevenZFile(arc).use { s ->
                    var e = s.nextEntry
                    while (e != null && !isStopped) {
                        val t = target(e.name)
                        if (t != null) {
                            if (e.isDirectory) t.mkdirs() else {
                                t.parentFile?.mkdirs()
                                FileOutputStream(t).use { o -> while (true) { val n = s.read(buf); if (n < 0) break; o.write(buf, 0, n); bytes += n } }
                            }
                        }
                        done++; report(); gate(); e = s.nextEntry
                    }
                }
            }
            "zip" -> {
                ZipFile(arc).use { total = it.size() }
                ZipInputStream(BufferedInputStream(FileInputStream(arc))).use { z ->
                    var e = z.nextEntry
                    while (e != null && !isStopped) {
                        val t = target(e.name)
                        if (t != null) {
                            if (e.isDirectory) t.mkdirs() else {
                                t.parentFile?.mkdirs()
                                FileOutputStream(t).use { o -> while (true) { val n = z.read(buf); if (n < 0) break; o.write(buf, 0, n); bytes += n } }
                            }
                        }
                        done++; report(); gate(); e = z.nextEntry
                    }
                }
            }
            else -> throw IOException("Unsupported archive format")
        }
    }
}
