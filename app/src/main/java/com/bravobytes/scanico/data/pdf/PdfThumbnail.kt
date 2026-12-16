package com.bravobytes.scanico.data.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.request.Options
import coil3.size.pxOrElse
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Miniatura de la primera página de un PDF, para usar como `model` de Coil.
 * [version] (updatedAt) cambia cuando el documento cambia, así la caché no muestra una imagen vieja.
 */
data class PdfThumbnail(val file: File, val version: Long) {

    class Key : Keyer<PdfThumbnail> {
        override fun key(data: PdfThumbnail, options: Options) = "pdf-thumb:${data.file.path}:${data.version}"
    }

    /** Dibuja la primera página con PdfRenderer (incluido en Android) al tamaño que pide la vista. */
    class Fetch(private val data: PdfThumbnail, private val options: Options) : Fetcher {
        override suspend fun fetch(): FetchResult = renderLock.withLock {
            ParcelFileDescriptor.open(data.file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { renderer ->
                    renderer.openPage(0).use { page ->
                        val (w, h) = fitInside(
                            page.width, page.height,
                            options.size.width.pxOrElse { DEFAULT_PX },
                            options.size.height.pxOrElse { Int.MAX_VALUE },
                        )
                        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE) // la página del PDF es transparente donde no hay imagen
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        ImageFetchResult(bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
                    }
                }
            }
        }

        class Factory : Fetcher.Factory<PdfThumbnail> {
            override fun create(data: PdfThumbnail, options: Options, imageLoader: ImageLoader) = Fetch(data, options)
        }
    }

    companion object {
        private const val DEFAULT_PX = 256

        /** En algunas versiones de Android PdfRenderer falla si se usa desde varios hilos a la vez. */
        private val renderLock = Mutex()

        /** Tamaño en píxeles que conserva la proporción de la página y cabe en maxWidth × maxHeight. */
        internal fun fitInside(pageWidth: Int, pageHeight: Int, maxWidth: Int, maxHeight: Int): Pair<Int, Int> {
            val scale = min(maxWidth.toFloat() / pageWidth, maxHeight.toFloat() / pageHeight)
            return max(1, (pageWidth * scale).roundToInt()) to max(1, (pageHeight * scale).roundToInt())
        }
    }
}
