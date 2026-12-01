package com.ahmed.yawmiyati

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val bmpCache = LruCache<String, Bitmap>(40)

fun importUri(ctx: Context, uri: Uri, entryId: Long, kindHint: String? = null) {
    val cr = ctx.contentResolver
    var name = "file"
    cr.query(uri, null, null, null, null)?.use { c -> if (c.moveToFirst()) { val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (i >= 0) name = c.getString(i) ?: name } }
    val mime = cr.getType(uri) ?: ""
    val kind = kindHint ?: when { mime.startsWith("image") -> "photo"; mime.startsWith("video") -> "video"; mime.startsWith("audio") -> "audio"; mime == "application/pdf" -> "pdf"; else -> "file" }
    val dir = File(ctx.filesDir, "media"); dir.mkdirs()
    val dest = File(dir, "${System.currentTimeMillis()}_${name.replace(Regex("[^A-Za-z0-9._\\u0600-\\u06FF-]"), "_")}")
    cr.openInputStream(uri)?.use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
    store.addMedia(entryId, dest.absolutePath, kind, name)
}

fun decodeThumb(path: String, kind: String, max: Int): Bitmap? {
    val key = "$path@$max"
    bmpCache.get(key)?.let { return it }
    val bmp: Bitmap? = try {
        when (kind) {
            "photo" -> {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, o)
                var s = 1
                while (o.outWidth / (s * 2) >= max && o.outHeight / (s * 2) >= max) s *= 2
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
            }
            "video" -> MediaMetadataRetriever().let { r -> try { r.setDataSource(path); r.getFrameAtTime(0) } finally { r.release() } }
            else -> null
        }
    } catch (e: Throwable) { null }
    if (bmp != null) bmpCache.put(key, bmp)
    return bmp
}

fun openMedia(ctx: Context, m: M) {
    val f = File(m.path)
    val uri = FileProvider.getUriForFile(ctx, "com.ahmed.yawmiyati.fp", f)
    val mime = when (m.kind) { "photo" -> "image/*"; "video" -> "video/*"; "audio" -> "audio/*"; "pdf" -> "application/pdf"; else -> ctx.contentResolver.getType(uri) ?: "*/*" }
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    try { ctx.startActivity(i) } catch (e: Throwable) { android.widget.Toast.makeText(ctx, "No app to open this file", android.widget.Toast.LENGTH_SHORT).show() }
}

@Composable
fun Thumb(m: M, size: Dp, modifier: Modifier = Modifier, maxPx: Int = 400) {
    val bmp by produceState<Bitmap?>(null, m.path) { value = withContext(Dispatchers.IO) { decodeThumb(m.path, m.kind, maxPx) } }
    Box(modifier.size(size).clip(RoundedCornerShape(14.dp)).background(GlassFill), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(when (m.kind) { "audio" -> Icons.Filled.Mic; "pdf" -> Icons.Filled.PictureAsPdf; "video" -> Icons.Filled.Videocam; else -> Icons.Filled.InsertDriveFile }, null, tint = Ink)
        if (m.kind == "video") Icon(Icons.Filled.PlayCircle, null, tint = Ink, modifier = Modifier.size(28.dp))
    }
}
