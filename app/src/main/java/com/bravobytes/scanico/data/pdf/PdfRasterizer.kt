package com.bravobytes.scanico.data.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt

/** Dibuja hojas de cualquier PDF como imágenes. */
interface PdfRasterizer {
    /** Lanza SecurityException si el PDF tiene contraseña e IOException si está dañado. */
    suspend fun pageCount(file: File): Int

    suspend fun renderJpeg(file: File, index: Int): ByteArray
}

/** Con PdfRenderer, incluido en Android (es el motor PDFium de Chrome). */
class AndroidPdfRasterizer : PdfRasterizer {
    override suspend fun pageCount(file: File): Int = open(file) { it.pageCount }

    override suspend fun renderJpeg(file: File, index: Int): ByteArray = open(file) { renderer ->
        renderer.openPage(index).use { page ->
            // page.width/height están en puntos (1/72 de pulgada).
            var scale = DPI / 72f
            val longest = maxOf(page.width, page.height) * scale
            if (longest > MAX_SIDE) scale *= MAX_SIDE / longest
            val bitmap = Bitmap.createBitmap(
                maxOf(1, (page.width * scale).roundToInt()),
                maxOf(1, (page.height * scale).roundToInt()),
                Bitmap.Config.ARGB_8888,
            )
            try {
                bitmap.eraseColor(Color.WHITE) // fondo de hoja; el PDF es transparente donde no dibuja
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                ByteArrayOutputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                    out.toByteArray()
                }
            } finally {
                bitmap.recycle()
            }
        }
    }

    private suspend fun <T> open(file: File, block: (PdfRenderer) -> T): T = PdfRenderLock.mutex.withLock {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use(block)
        }
    }

    private companion object {
        /** Nítido para leer, imprimir y para el OCR, sin que cada hoja pese demasiado. */
        const val DPI = 200f
        const val MAX_SIDE = 3000f
        const val JPEG_QUALITY = 85
    }
}
