package app.openfiles.data

import java.io.File
import java.text.DateFormat
import java.util.Date

enum class Kind { FOLDER, IMAGE, AUDIO, VIDEO, DOC, SHEET, SLIDES, ARCHIVE, APK, OTHER }

fun kindOfExt(e: String): Kind = when (e) {
    "jpg", "jpeg", "png", "gif", "webp", "heic", "bmp" -> Kind.IMAGE
    "mp3", "m4a", "wav", "flac", "ogg", "opus", "aac" -> Kind.AUDIO
    "mp4", "mkv", "avi", "mov", "webm", "3gp" -> Kind.VIDEO
    "txt", "doc", "docx", "odt", "pdf", "md", "rtf" -> Kind.DOC
    "ods", "xls", "xlsx", "csv" -> Kind.SHEET
    "odp", "ppt", "pptx" -> Kind.SLIDES
    "zip", "7z", "rar", "tar", "gz" -> Kind.ARCHIVE
    "apk" -> Kind.APK
    else -> Kind.OTHER
}

data class FileItem(val path: String, val name: String, val isDir: Boolean, val size: Long, val modified: Long) {
    val file get() = File(path)
    val ext get() = name.substringAfterLast('.', "").lowercase()
    val kind get() = if (isDir) Kind.FOLDER else kindOfExt(ext)
    val extractable get() = !isDir && (ext == "zip" || ext == "7z")
}

enum class SortBy { NAME, SIZE, DATE, TYPE }

object Fmt {
    private val trail = Regex("\\.?0+ ")
    private val df = DateFormat.getDateInstance(DateFormat.SHORT)
    fun size(b: Long): String {
        if (b < 1024) return "$b B"
        val u = arrayOf("KB", "MB", "GB", "TB"); var v = b / 1024.0; var i = 0
        while (v >= 1024 && i < u.lastIndex) { v /= 1024; i++ }
        return if (v >= 100) "%.0f %s".format(v, u[i]) else "%.2f %s".format(v, u[i]).replace(trail, " ")
    }
    fun date(ms: Long): String = df.format(Date(ms))
    fun time(ms: Int): String { val s = ms / 1000; return "%02d:%02d".format(s / 60, s % 60) }
    fun clock(ms: Long): String {
        val s = ms / 1000; val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    }
}
