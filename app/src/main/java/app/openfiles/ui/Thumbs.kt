package app.openfiles.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import app.openfiles.data.FileItem
import app.openfiles.data.Kind
import app.openfiles.data.kindOfExt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/** Local thumbnails via the system's own decoders (handles HEIC, rotation, video frames). 3 at a time, 48 MB LRU cache. */
object Thumbs {
    private val cache = object : LruCache<String, ImageBitmap>(48 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }
    private val gate = Semaphore(3)

    suspend fun load(ctx: Context, path: String, ext: String, px: Int): ImageBitmap? {
        val key = "$path@$px"; cache.get(key)?.let { return it }
        val bmp = withContext(Dispatchers.IO) { gate.withPermit { runCatching { decode(ctx, path, ext, px) }.getOrNull() } } ?: return null
        return bmp.asImageBitmap().also { cache.put(key, it) }
    }

    private fun decode(ctx: Context, path: String, ext: String, px: Int): Bitmap? {
        val f = File(path); val s = Size(px, px); val q = Build.VERSION.SDK_INT >= 29
        return when (kindOfExt(ext)) {
            Kind.IMAGE -> (if (q) runCatching { ThumbnailUtils.createImageThumbnail(f, s, null) }.getOrNull() else null) ?: sampled(path, px)
            Kind.VIDEO -> (if (q) runCatching { ThumbnailUtils.createVideoThumbnail(f, s, null) }.getOrNull() else null) ?: frame(path)
            Kind.AUDIO -> (if (q) runCatching { ThumbnailUtils.createAudioThumbnail(f, s, null) }.getOrNull() else null) ?: art(path)
            Kind.APK -> ctx.packageManager.getPackageArchiveInfo(path, 0)?.applicationInfo?.let {
                it.sourceDir = path; it.publicSourceDir = path; it.loadIcon(ctx.packageManager).toBitmap(px, px) }
            else -> null
        }
    }
    private fun sampled(path: String, px: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(path, o)
        var s = 1; while (o.outWidth / (s * 2) >= px && o.outHeight / (s * 2) >= px) s *= 2
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
    }
    private fun frame(path: String): Bitmap? = MediaMetadataRetriever().run {
        try { setDataSource(path); getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) } finally { release() } }
    private fun art(path: String): Bitmap? = MediaMetadataRetriever().run {
        try { setDataSource(path); embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } } finally { release() } }
}

@Composable fun Thumb(item: FileItem, modifier: Modifier, px: Int = 256, iconDp: Dp = 48.dp) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, item.path) {
        value = if (item.kind == Kind.IMAGE || item.kind == Kind.VIDEO || item.kind == Kind.AUDIO || item.kind == Kind.APK)
            Thumbs.load(ctx, item.path, item.ext, px) else null
    }
    val b = bmp
    if (b != null) Image(b, null, modifier, contentScale = ContentScale.Crop)
    else Box(modifier, Alignment.Center) { ItemIcon(item, iconDp) }
}
