package com.bravobytes.scanico.data.ocr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** OCR de ML Kit con el modelo latino incluido en la app: funciona sin internet. */
class MlKitTextRecognizer : TextRecognizer {
    private val client by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    override suspend fun recognize(jpeg: ByteArray): PageText {
        val bitmap = decode(jpeg)
        try {
            val text = process(InputImage.fromBitmap(bitmap, 0))
            return PageText(bitmap.width, bitmap.height, text.textBlocks.flatMap { it.lines }.mapNotNull(::toLine))
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun process(image: InputImage): Text = suspendCancellableCoroutine { cont ->
        client.process(image)
            .addOnSuccessListener { cont.resume(it) }
            .addOnFailureListener { cont.resumeWithException(it) }
    }

    private fun toLine(line: Text.Line): TextLine? {
        val box = line.boundingBox ?: return null
        val words = line.elements.mapNotNull { element ->
            val wordBox = element.boundingBox ?: return@mapNotNull null
            TextWord(element.text, wordBox.left.toFloat(), wordBox.right.toFloat())
        }
        return if (words.isEmpty()) null else TextLine(box.top.toFloat(), box.bottom.toFloat(), words)
    }

    /**
     * Reduce a la mitad (o menos) las fotos muy grandes: el OCR no gana nitidez por encima de
     * ~3000 px y una imagen de 4000x3000 en memoria pesa casi 50 MB.
     */
    private fun decode(jpeg: ByteArray): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)
            ?: throw IllegalArgumentException("No se pudo leer la imagen")
    }

    private companion object {
        const val MAX_SIDE = 3000
    }
}
