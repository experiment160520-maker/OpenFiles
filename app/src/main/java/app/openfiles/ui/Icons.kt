package app.openfiles.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.openfiles.data.FileItem
import app.openfiles.data.Kind

/** Stacked-paper tan folder with an optional white badge tile (Movies, Music, Pictures ...). */
@Composable fun FolderIcon(dp: Dp = 48.dp, badge: ImageVector? = null, tint: Color = Color.Gray) {
    val th = LocalAppTheme.current
    val c1 = if (th.vivid) lerp(th.folder, Color.White, .55f) else Color(0xFFF0D9AE)
    val c2 = if (th.vivid) lerp(th.folder, Color.White, .30f) else Color(0xFFEBC98A)
    val c3 = th.folder
    Box(Modifier.size(dp), Alignment.BottomStart) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            drawRoundRect(c1, Offset(w * .10f, h * .10f), Size(w * .80f, h * .30f), CornerRadius(w * .05f))
            drawRoundRect(c2, Offset(w * .05f, h * .18f), Size(w * .90f, h * .30f), CornerRadius(w * .05f))
            drawRoundRect(c3, Offset(0f, h * .28f), Size(w, h * .64f), CornerRadius(w * .07f))
        }
        if (badge != null) Box(Modifier.padding(start = dp * .10f, bottom = dp * .14f).size(dp * .46f)
            .background(Color.White, RoundedCornerShape(dp * .08f)), Alignment.Center) { Icon(badge, null, tint = tint, modifier = Modifier.size(dp * .34f)) }
    }
}

/** Coloured document page with folded corner and a white badge tile, like the reference file icons. */
@Composable fun PageIcon(dp: Dp = 48.dp, color: Color, badge: ImageVector, tint: Color = color) {
    Box(Modifier.size(dp), Alignment.BottomStart) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height; val x0 = w * .14f; val x1 = w * .88f; val f = w * .24f; val y0 = h * .04f
            drawPath(Path().apply { moveTo(x0, y0); lineTo(x1 - f, y0); lineTo(x1, y0 + f); lineTo(x1, h * .96f); lineTo(x0, h * .96f); close() }, color)
            drawPath(Path().apply { moveTo(x1 - f, y0); lineTo(x1 - f, y0 + f); lineTo(x1, y0 + f); close() }, Color.Black.copy(alpha = .20f))
        }
        Box(Modifier.padding(start = dp * .06f, bottom = dp * .20f).size(dp * .46f)
            .background(Color.White, RoundedCornerShape(dp * .08f)), Alignment.Center) { Icon(badge, null, tint = tint, modifier = Modifier.size(dp * .34f)) }
    }
}

@Composable fun DriveIcon(dp: Dp = 64.dp) = Canvas(Modifier.size(dp)) {
    val w = size.width; val h = size.height
    drawRoundRect(Color(0xFFD0D0D0), Offset(w * .22f, h * .04f), Size(w * .56f, h * .92f), CornerRadius(w * .04f))
    drawRoundRect(Color(0xFF9E9E9E), Offset(w * .22f, h * .78f), Size(w * .56f, h * .18f), CornerRadius(w * .04f))
    drawCircle(Color(0xFF7CB342), w * .03f, Offset(w * .30f, h * .87f))
}

@Composable fun SdIcon(dp: Dp = 64.dp) = Canvas(Modifier.size(dp)) {
    val w = size.width; val h = size.height
    drawPath(Path().apply { moveTo(w * .22f, h * .04f); lineTo(w * .78f, h * .04f); lineTo(w * .78f, h * .72f); lineTo(w * .62f, h * .96f); lineTo(w * .22f, h * .96f); close() }, Color(0xFF4A4863))
    for (i in 0..3) drawRect(Color(0xFFF5C518), Offset(w * (.27f + i * .12f), h * .08f), Size(w * .08f, h * .16f))
}

private fun folderBadge(n: String): Pair<ImageVector?, Color> = when (n.lowercase()) {
    "movies", "video", "videos" -> Icons.Default.Movie to VideoRed
    "music", "audio" -> Icons.Default.MusicNote to AudioGreen
    "pictures", "dcim", "images" -> Icons.Default.Image to ImgPurple
    "download", "downloads" -> Icons.Default.Download to Color(0xFF29A3E5)
    "documents" -> Icons.Default.Notes to TextBlue
    else -> null to Color.Gray
}

@Composable fun ItemIcon(item: FileItem, dp: Dp = 44.dp) {
    if (item.isDir) { val (b, t) = folderBadge(item.name); FolderIcon(dp, b, t); return }
    val (c, b) = when (item.kind) {
        Kind.IMAGE -> ImgPurple to Icons.Default.Image
        Kind.AUDIO -> AudioGreen to Icons.Default.MusicNote
        Kind.VIDEO -> VideoRed to Icons.Default.Movie
        Kind.SLIDES -> DocOrange to Icons.Default.Slideshow
        Kind.SHEET -> SheetGreen to Icons.Default.TableChart
        Kind.DOC -> TextBlue to Icons.Default.Notes
        Kind.ARCHIVE -> Color(0xFF8D6E63) to Icons.Default.FolderZip
        Kind.APK -> Color(0xFF7CB342) to Icons.Default.Android
        else -> Color(0xFF9E9E9E) to Icons.Default.InsertDriveFile
    }
    PageIcon(dp, c, b)
}
