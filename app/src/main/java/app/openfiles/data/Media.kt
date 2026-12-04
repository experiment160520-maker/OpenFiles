package app.openfiles.data

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns as C

enum class Cat(val label: String, val grouped: Boolean = false) {
    IMAGES("Images", true), AUDIO("Audio"), VIDEOS("Videos", true), DOCUMENTS("Documents"),
    ARCHIVES("Archives"), APPS("Apps"), DOWNLOADS("Downloads"), NEW("New files"), LARGE("Large files")
}

/** Category views come from the local MediaStore index: instant, no directory walking, no network. */
object MediaRepo {
    private val URI = MediaStore.Files.getContentUri("external")
    private val NOT_DIR = "${C.FORMAT} != 12289"
    private fun like(vararg ext: String) = "(" + ext.joinToString(" OR ") { "${C.DATA} LIKE '%.$it'" } + ")"

    private fun where(c: Cat): Pair<String, Array<String>> = when (c) {
        Cat.IMAGES -> "${C.MEDIA_TYPE}=?" to arrayOf(C.MEDIA_TYPE_IMAGE.toString())
        Cat.AUDIO -> "${C.MEDIA_TYPE}=?" to arrayOf(C.MEDIA_TYPE_AUDIO.toString())
        Cat.VIDEOS -> "${C.MEDIA_TYPE}=?" to arrayOf(C.MEDIA_TYPE_VIDEO.toString())
        Cat.DOCUMENTS -> ("(${C.MIME_TYPE}='application/pdf' OR ${C.MIME_TYPE}='application/msword' OR ${C.MIME_TYPE} LIKE 'application/vnd.%' OR ${C.MIME_TYPE} LIKE 'text/%') AND $NOT_DIR") to emptyArray()
        Cat.ARCHIVES -> "${like("zip", "7z", "rar", "tar", "gz")} AND $NOT_DIR" to emptyArray()
        Cat.APPS -> "${like("apk")} AND $NOT_DIR" to emptyArray()
        Cat.DOWNLOADS -> "${C.DATA} LIKE ? AND $NOT_DIR" to arrayOf(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).path + "/%")
        Cat.NEW -> "${C.DATE_ADDED} > ? AND $NOT_DIR AND ${C.SIZE} > 0" to arrayOf((System.currentTimeMillis() / 1000 - 7 * 86400).toString())
        Cat.LARGE -> "${C.SIZE} > ? AND $NOT_DIR" to arrayOf("10485760")
    }

    fun query(ctx: Context, cat: Cat): List<FileItem> {
        val (sel, args) = where(cat); val out = ArrayList<FileItem>()
        ctx.contentResolver.query(URI, arrayOf(C.DATA, C.SIZE, C.DATE_MODIFIED), sel, args, null)?.use { c ->
            while (c.moveToNext()) { val p = c.getString(0) ?: continue; out.add(FileItem(p, p.substringAfterLast('/'), false, c.getLong(1), c.getLong(2) * 1000)) }
        }
        return out
    }

    /** (file count, total bytes) */
    fun stats(ctx: Context, cat: Cat): Pair<Int, Long> {
        val (sel, args) = where(cat); var n = 0; var sum = 0L
        ctx.contentResolver.query(URI, arrayOf(C.SIZE), sel, args, null)?.use { c -> while (c.moveToNext()) { n++; sum += c.getLong(0) } }
        return n to sum
    }

    /** total size of all files > 10 MB, plus the 3 biggest */
    fun large(ctx: Context): Pair<Long, List<FileItem>> {
        val (sel, args) = where(Cat.LARGE); var sum = 0L; val top = ArrayList<FileItem>()
        ctx.contentResolver.query(URI, arrayOf(C.DATA, C.SIZE, C.DATE_MODIFIED), sel, args, "${C.SIZE} DESC")?.use { c ->
            while (c.moveToNext()) {
                sum += c.getLong(1)
                if (top.size < 3) c.getString(0)?.let { p -> top.add(FileItem(p, p.substringAfterLast('/'), false, c.getLong(1), c.getLong(2) * 1000)) }
            }
        }
        return sum to top
    }
}
