package app.openfiles.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

enum class ThemeMode { SYSTEM, LIGHT, DARK, BLACK }

/** All app state is plain local files / SharedPreferences. Nothing is ever transmitted. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("prefs", 0)
    var mode by mutableStateOf(ThemeMode.entries.getOrElse(sp.getInt("mode", 1)) { ThemeMode.LIGHT }); private set
    var themeId by mutableIntStateOf(sp.getInt("theme", 0)); private set
    var animate by mutableStateOf(sp.getBoolean("animate", true)); private set
    var showHidden by mutableStateOf(sp.getBoolean("hidden", false)); private set
    var grid by mutableStateOf(sp.getBoolean("grid", false)); private set
    fun updateMode(m: ThemeMode) { mode = m; sp.edit().putInt("mode", m.ordinal).apply() }
    fun updateTheme(i: Int) { themeId = i; sp.edit().putInt("theme", i).apply() }
    fun updateAnimate(v: Boolean) { animate = v; sp.edit().putBoolean("animate", v).apply() }
    fun setHidden(v: Boolean) { showHidden = v; sp.edit().putBoolean("hidden", v).apply() }
    fun updateGrid(v: Boolean) { grid = v; sp.edit().putBoolean("grid", v).apply() }
}

object Bookmarks {
    private fun f(ctx: Context) = File(ctx.filesDir, "bookmarks.txt")
    fun load(ctx: Context): List<String> = f(ctx).takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() } ?: emptyList()
    fun toggle(ctx: Context, path: String): List<String> {
        val l = load(ctx).toMutableList(); if (!l.remove(path)) l.add(path)
        f(ctx).writeText(l.joinToString("\n")); return l
    }
}

/** Recycle bin. Each volume has its own .OpenFilesTrash folder; index maps trashed path -> original path. */
object TrashStore {
    private fun index(ctx: Context) = File(ctx.filesDir, "trash_index.tsv")
    private fun read(ctx: Context): List<Pair<String, String>> =
        index(ctx).takeIf { it.exists() }?.readLines()?.mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] } } ?: emptyList()
    private fun write(ctx: Context, l: List<Pair<String, String>>) = index(ctx).writeText(l.joinToString("\n") { "${it.first}\t${it.second}" })

    fun add(ctx: Context, trashed: File, orig: File) { index(ctx).appendText("${trashed.path}\t${orig.path}\n") }
    fun map(ctx: Context): Map<String, String> = read(ctx).toMap()
    fun origOf(ctx: Context, trashed: String): String? = read(ctx).firstOrNull { it.first == trashed }?.second
    fun items(ctx: Context): List<FileItem> = read(ctx).mapNotNull { (t, o) ->
        val f = File(t); if (!f.exists()) null else FileItem(t, File(o).name, f.isDirectory, if (f.isDirectory) 0 else f.length(), f.lastModified())
    }
    fun restore(ctx: Context, paths: Set<String>) {
        val all = read(ctx)
        all.filter { it.first in paths }.forEach { (t, o) ->
            val src = File(t); var dst = File(o); dst.parentFile?.mkdirs()
            if (dst.exists()) dst = app.openfiles.ops.uniqueFile(dst.parentFile!!, dst.name)
            if (!src.renameTo(dst)) { src.copyRecursively(dst); src.deleteRecursively() }
        }
        write(ctx, all.filter { it.first !in paths })
    }
    fun purge(ctx: Context, paths: Set<String>) {
        val all = read(ctx)
        all.filter { it.first in paths }.forEach { File(it.first).deleteRecursively() }
        write(ctx, all.filter { it.first !in paths })
    }
    fun purgeAll(ctx: Context) = purge(ctx, read(ctx).map { it.first }.toSet())
}
