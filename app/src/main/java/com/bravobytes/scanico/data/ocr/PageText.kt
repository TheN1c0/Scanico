package com.bravobytes.scanico.data.ocr

/**
 * Texto reconocido en una página. Las posiciones están en píxeles de la imagen que leyó el OCR
 * ([imageWidth] x [imageHeight], origen arriba a la izquierda); quien las use las escala a su tamaño.
 */
data class PageText(val imageWidth: Int, val imageHeight: Int, val lines: List<TextLine>) {
    /** Texto plano: una línea por renglón, palabras separadas por espacio. */
    val plainText: String get() = lines.joinToString("\n") { line -> line.words.joinToString(" ") { it.text } }
}

/** Un renglón. [top] y [bottom] marcan su alto, que comparten todas sus palabras. */
data class TextLine(val top: Float, val bottom: Float, val words: List<TextWord>)

/** Una palabra y dónde empieza y termina en el renglón. */
data class TextWord(val text: String, val left: Float, val right: Float)

/** Lee el texto de una imagen JPEG. */
fun interface TextRecognizer {
    suspend fun recognize(jpeg: ByteArray): PageText
}
