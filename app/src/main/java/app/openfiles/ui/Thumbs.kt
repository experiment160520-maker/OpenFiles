package app.openfiles.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.unit.dp
import app.openfiles.data.FileItem
import app.openfiles.data.Kind
import app.openfiles.data.kindOfExt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Local thumbnail loader: 4 concurrent decodes, 48 MB LRU, sampled decoding so huge photos never blow memory. */
object Thumbs {
    private val cache = object : LruCache<String, ImageBitmap>(48 * 1024) {
        override fun sizeOf(key: String, v: ImageBitmap) = v.width * v.height * 4 / 1024
    }
    private val gate = Semaphore(4)

    suspend fun load(ctx: Context, path: String, ext: String, px: Int): ImageBitmap? {
        val key = "$path@$px"; cache[key]?.let { return it }
        val bmp = withContext(Dispatchers.IO) { gate.withPermit { runCatching { decode(ctx, path, ext, px) }.getOrNull() } } ?: return null
        return bmp.asImageBitmap().also { cache.put(key, it) }
    }

    private fun decode(ctx: Context, path: String, ext: String, px: Int): Bitmap? = when (kindOfExt(ext)) {
        Kind.IMAGE -> {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(path, o)
            var s = 1; while (o.outWidth / (s * 2) >= px && o.outHeight / (s * 2) >= px) s *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
        }
        Kind.VIDEO -> MediaMetadataRetriever().run { try { setDataSource(path); getFrameAtTime(0) } finally { release() } }
        Kind.AUDIO -> MediaMetadataRetriever().run { try { setDataSource(path); embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } } finally { release() } }
        Kind.APK -> ctx.packageManager.getPackageArchiveInfo(path, 0)?.applicationInfo?.let {
            it.sourceDir = path; it.publicSourceDir = path; it.loadIcon(ctx.packageManager).toBitmap(px, px) }
        else -> null
    }
}

@Composable fun Thumb(item: FileItem, modifier: Modifier, px: Int = 256) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, item.path) {
        value = if (item.kind in setOf(Kind.IMAGE, Kind.VIDEO, Kind.AUDIO, Kind.APK)) Thumbs.load(ctx, item.path, item.ext, px) else null
    }
    val b = bmp
    if (b != null) Image(b, null, modifier, contentScale = ContentScale.Crop)
    else Box(modifier, Alignment.Center) { ItemIcon(item, 48.dp) }
}
