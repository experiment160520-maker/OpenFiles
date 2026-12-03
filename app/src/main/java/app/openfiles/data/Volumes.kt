package app.openfiles.data

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import java.io.File

data class Volume(val label: String, val dir: File, val removable: Boolean)

/** Internal storage, SD card and USB OTG drives (all mounted volumes; with all-files access they are plain paths). */
object Volumes {
    fun list(ctx: Context): List<Volume> {
        val out = mutableListOf<Volume>()
        if (Build.VERSION.SDK_INT >= 30) {
            ctx.getSystemService(StorageManager::class.java).storageVolumes.forEach { v ->
                val d = v.directory ?: return@forEach
                if (v.state != Environment.MEDIA_MOUNTED) return@forEach
                out.add(Volume(if (v.isPrimary) "Main storage" else (v.getDescription(ctx) ?: "SD card"), d, v.isRemovable))
            }
        } else {
            out.add(Volume("Main storage", Environment.getExternalStorageDirectory(), false))
            ctx.getExternalFilesDirs(null).drop(1).filterNotNull().forEach { f ->
                val r = File(f.path.substringBefore("/Android")); if (out.none { it.dir == r }) out.add(Volume("SD card", r, true))
            }
        }
        if (out.isEmpty()) out.add(Volume("Main storage", Environment.getExternalStorageDirectory(), false))
        return out
    }
    fun rootOf(ctx: Context, f: File): File =
        list(ctx).map { it.dir }.firstOrNull { f.path == it.path || f.path.startsWith(it.path + "/") } ?: Environment.getExternalStorageDirectory()
}
