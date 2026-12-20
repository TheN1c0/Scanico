package com.bravobytes.scanico.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

/** Convierte una foto de cualquier formato que lea el teléfono en un JPEG listo para una hoja. */
fun interface PhotoConverter {
    /** IOException si la imagen está dañada o el teléfono no conoce el formato. */
    fun toJpeg(photo: File): ByteArray
}

/**
 * El PDF solo lleva JPEG y no entiende de orientación EXIF, así que cada foto se decodifica
 * (JPEG, PNG, WebP, HEIC), se endereza, se reduce a [MAX_SIDE] y se vuelve a comprimir.
 * De paso se pierden los datos EXIF: la ubicación de la foto no queda en el PDF.
 */
class AndroidPhotoConverter : PhotoConverter {
    override fun toJpeg(photo: File): ByteArray {
        val decoded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) decode(photo) else decodeLegacy(photo)
        val bitmap = if (decoded.hasAlpha()) onWhite(decoded) else decoded
        try {
            return ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                out.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    /** ImageDecoder ya aplica la orientación. Colores a sRGB, que es lo que asume el PDF. */
    @RequiresApi(Build.VERSION_CODES.P)
    private fun decode(photo: File): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(photo)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > MAX_SIDE) {
                val scale = MAX_SIDE.toFloat() / longest
                decoder.setTargetSize(
                    (info.size.width * scale).roundToInt().coerceAtLeast(1),
                    (info.size.height * scale).roundToInt().coerceAtLeast(1),
                )
            }
        }

    /** Android 8: hay que enderezar a mano. */
    private fun decodeLegacy(photo: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(photo.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
        val bitmap = BitmapFactory.decodeFile(photo.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("No se pudo leer la imagen")

        val orientation = try {
            ExifInterface(photo.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (_: IOException) {
            ExifInterface.ORIENTATION_NORMAL // formato sin EXIF
        }
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also { bitmap.recycle() }
    }

    /** JPEG no tiene transparencia: sin esto, el fondo de un PNG transparente saldría negro. */
    private fun onWhite(source: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        Canvas(result).apply {
            drawColor(Color.WHITE)
            drawBitmap(source, 0f, 0f, null)
        }
        source.recycle()
        return result
    }

    private companion object {
        /** Igual que las hojas dibujadas de un PDF: nítido para leer, imprimir y para el OCR. */
        const val MAX_SIDE = 3000
        const val JPEG_QUALITY = 85
    }
}
