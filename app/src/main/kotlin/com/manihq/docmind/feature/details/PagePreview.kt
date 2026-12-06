package com.manihq.docmind.feature.details

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Renders PDF pages to bitmaps for preview, with a small memory cache. PdfRenderer is not thread-safe, hence the lock. */
object PdfPagePreviews {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val lock = Mutex()

    suspend fun render(path: String, pageNumber: Int, widthPx: Int = 1080): Bitmap? = withContext(Dispatchers.IO) {
        val key = "$path#$pageNumber#$widthPx"
        cache.get(key)?.let { return@withContext it }
        lock.withLock {
            runCatching {
                ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { renderer ->
                        if (pageNumber !in 1..renderer.pageCount) return@use null
                        renderer.openPage(pageNumber - 1).use { page ->
                            val height = (widthPx.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                            Bitmap.createBitmap(widthPx, height, Bitmap.Config.ARGB_8888).also {
                                it.eraseColor(Color.WHITE)
                                page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                    }
                }
            }.getOrNull()?.also { cache.put(key, it) }
        }
    }
}

@Composable
fun PdfPageImage(path: String, pageNumber: Int, modifier: Modifier = Modifier) {
    val bitmap by produceState<Bitmap?>(null, path, pageNumber) { value = PdfPagePreviews.render(path, pageNumber) }
    Box(
        modifier.fillMaxWidth().aspectRatio(bitmap?.let { it.width.toFloat() / it.height } ?: 0.707f).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val b = bitmap
        if (b == null) {
            CircularProgressIndicator()
        } else {
            Image(
                b.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Page $pageNumber preview" },
            )
        }
    }
}

