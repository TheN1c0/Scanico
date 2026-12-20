package com.bravobytes.scanico.data.pdf

import com.bravobytes.scanico.data.ocr.PageText
import java.io.ByteArrayOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.nio.charset.Charset
import java.util.Locale

/**
 * Una página: su imagen JPEG (se lee al escribirla) y su texto, que puede venir del OCR ([text])
 * o copiado tal cual de otro PDF de scanico ([textLayer], ya en puntos de la página).
 */
class PdfPage(val jpeg: () -> ByteArray, val text: PageText? = null, val textLayer: String? = null)

/** Renglón de una capa de texto, en puntos desde la esquina inferior izquierda de la hoja. [size] es su alto. */
data class LayerLine(val text: String, val left: Float, val right: Float, val baseline: Float, val size: Float)

/**
 * Arma un PDF con una página por JPEG. Cada JPEG se incrusta tal cual (filtro DCTDecode),
 * sin recomprimir: el PDF pesa casi lo mismo que las imágenes.
 *
 * Si la página trae texto, encima de la imagen va una capa de texto invisible (modo de dibujo 3),
 * cada palabra en su lugar: los visores de PDF la usan para buscar, seleccionar y copiar.
 */
object PdfBuilder {
    /** Ancho A4 en puntos; el alto sigue la proporción de la imagen. */
    private const val PAGE_WIDTH = 595f

    private const val FONT_OBJ = 3

    /** [pages] se leen de a una para no tener todas las imágenes en memoria a la vez. */
    fun write(pages: List<PdfPage>, output: OutputStream) {
        require(pages.isNotEmpty()) { "El documento no tiene páginas" }
        val out = CountingStream(output)
        val offsets = LongArray(FONT_OBJ + pages.size * 3) // posición de cada objeto, para la tabla xref
        fun begin(obj: Int) { offsets[obj - 1] = out.count; out.ascii("$obj 0 obj\n") }

        out.ascii("%PDF-1.4\n")
        out.write(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))

        begin(1)
        out.ascii("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        begin(2)
        val kids = pages.indices.joinToString(" ") { "${pageObj(it)} 0 R" }
        out.ascii("<< /Type /Pages /Kids [$kids] /Count ${pages.size} >>\nendobj\n")
        begin(FONT_OBJ)
        out.ascii("$FONT_DICT\nendobj\n")

        pages.forEachIndexed { i, page ->
            val jpeg = page.jpeg()
            val info = readJpegInfo(jpeg)
            val colorSpace = when (info.components) {
                1 -> "/DeviceGray"
                3 -> "/DeviceRGB"
                else -> throw IllegalArgumentException("JPEG con ${info.components} canales no soportado")
            }
            val obj = pageObj(i)
            val width = PAGE_WIDTH
            val height = PAGE_WIDTH * info.height / info.width
            val w = num(width)
            val h = num(height)
            val layer = page.text?.let { textLayer(it, width, height) } ?: page.textLayer
            val font = if (layer != null) " /Font << /F0 $FONT_OBJ 0 R >>" else ""

            begin(obj)
            out.ascii(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] " +
                    "/Resources << /XObject << /Im0 ${obj + 1} 0 R >>$font >> /Contents ${obj + 2} 0 R >>\nendobj\n",
            )

            begin(obj + 1)
            out.ascii(
                "<< /Type /XObject /Subtype /Image /Width ${info.width} /Height ${info.height} " +
                    "/ColorSpace $colorSpace /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>\nstream\n",
            )
            out.write(jpeg)
            out.ascii("\nendstream\nendobj\n")

            var content = "q $w 0 0 $h 0 0 cm /Im0 Do Q"
            if (layer != null) content += "\n" + layer
            begin(obj + 2)
            out.ascii("<< /Length ${content.length} >>\nstream\n$content\nendstream\nendobj\n")
        }

        val xref = out.count
        out.ascii("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { out.ascii(String.format(Locale.US, "%010d 00000 n \n", it)) }
        out.ascii("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        out.flush()
    }

    /**
     * Fuente estándar Helvetica (todos los visores la traen, no se incrusta) con la codificación
     * WinAnsi, que cubre el español: á é í ó ú ñ ü ¿ ¡ « » “ ” —. Todos los caracteres miden lo mismo
     * (medio cuerpo) para poder calcular cuánto estirar cada palabra.
     */
    private val FONT_DICT = "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding " +
        "/FirstChar 32 /LastChar 255 /Widths [${List(224) { "500" }.joinToString(" ")}] >>"

    private const val GLYPH_WIDTH = 0.5f

    /** Parte del alto del renglón que queda bajo la línea base (la cola de la "g", la "p"...). */
    private const val DESCENT = 0.2f

    /**
     * Capa de texto invisible de una página de [width] x [height] puntos. Cada renglón usa su alto
     * como tamaño de letra y cada palabra se estira a lo ancho (Tz) hasta cubrir la palabra en la
     * imagen, así la selección del visor coincide con lo que se ve. ASCII puro: lo demás va en octal.
     */
    internal fun textLayer(text: PageText, width: Float, height: Float): String {
        if (text.imageWidth <= 0) return "BT 3 Tr\nET"
        val scale = width / text.imageWidth
        val sb = StringBuilder("BT 3 Tr")
        for (line in text.lines) {
            val size = (line.bottom - line.top) * scale
            if (size <= 0f) continue
            val baseline = height - line.bottom * scale + size * DESCENT
            sb.append("\n/F0 ").append(num(size)).append(" Tf")
            for (word in line.words) {
                val bytes = encodeWinAnsi(word.text)
                val wordWidth = (word.right - word.left) * scale
                if (bytes.isEmpty() || wordWidth <= 0f) continue
                val stretch = 100f * wordWidth / (bytes.size * GLYPH_WIDTH * size)
                sb.append("\n").append(num(stretch)).append(" Tz 1 0 0 1 ")
                    .append(num(word.left * scale)).append(' ').append(num(baseline)).append(" Tm (")
                for (b in bytes) appendPdfByte(sb, b.toInt() and 0xFF)
                sb.append(" ) Tj") // el espacio separa palabras al copiar
            }
        }
        return sb.append("\nET").toString()
    }

    /**
     * Texto plano de una capa escrita por [textLayer]. Sirve para buscar en hojas copiadas de otro
     * PDF de scanico sin repetir el OCR.
     */
    fun layerText(layer: String): String = layerLines(layer).joinToString("\n") { it.text }

    private val fontOp = Regex("""^/F0 ([\d.]+) Tf$""")
    private val wordOp = Regex("""^([\d.]+) Tz 1 0 0 1 (-?[\d.]+) (-?[\d.]+) Tm \((.*)\) Tj$""")

    /** Los renglones de una capa escrita por [textLayer]: cada "Tf" empieza uno y cada "Tj" es una palabra. */
    fun layerLines(layer: String): List<LayerLine> {
        val lines = mutableListOf<LayerLine>()
        var size = 0f
        var newLine = true
        for (op in layer.lineSequence()) {
            fontOp.find(op)?.let {
                size = it.groupValues[1].toFloat()
                newLine = true
            }
            val (stretch, x, y, literal) = wordOp.find(op)?.destructured ?: continue
            val word = decodeLiteral(literal).trimEnd()
            val left = x.toFloat()
            val right = left + stretch.toFloat() / 100f * word.length * GLYPH_WIDTH * size
            if (newLine) {
                lines += LayerLine(word, left, right, y.toFloat(), size)
            } else {
                val line = lines.removeAt(lines.lastIndex)
                lines += line.copy(text = line.text + " " + word, right = right)
            }
            newLine = false
        }
        return lines
    }

    /** Deshace los escapes de [appendPdfByte] y vuelve de WinAnsi a texto. */
    private fun decodeLiteral(literal: String): String {
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < literal.length) {
            val c = literal[i]
            if (c == '\\' && i + 1 < literal.length) {
                val octal = literal.substring(i + 1, minOf(i + 4, literal.length))
                if (octal.length == 3 && octal.all { it in '0'..'7' }) {
                    out.write(octal.toInt(8))
                    i += 4
                } else {
                    out.write(literal[i + 1].code)
                    i += 2
                }
            } else {
                out.write(c.code)
                i++
            }
        }
        return String(out.toByteArray(), winAnsi)
    }

    private val winAnsi = Charset.forName("windows-1252")

    /** Caracteres que WinAnsi no tiene (u otros alfabetos) se omiten. */
    internal fun encodeWinAnsi(text: String): ByteArray {
        val encoder = winAnsi.newEncoder()
        val out = ByteArrayOutputStream()
        for (ch in text) {
            if (ch < ' ' || ch in '\u007F'..'\u009F' || !encoder.canEncode(ch)) continue
            out.write(ch.toString().toByteArray(winAnsi))
        }
        return out.toByteArray()
    }

    private fun appendPdfByte(sb: StringBuilder, b: Int) {
        when {
            b == '('.code || b == ')'.code || b == '\\'.code -> sb.append('\\').append(b.toChar())
            b < 32 || b > 126 -> sb.append('\\').append(Integer.toOctalString(b).padStart(3, '0'))
            else -> sb.append(b.toChar())
        }
    }

    private fun pageObj(index: Int) = FONT_OBJ + 1 + index * 3

    private fun num(value: Float) = String.format(Locale.US, "%.2f", value)

    private fun OutputStream.ascii(text: String) = write(text.toByteArray(Charsets.US_ASCII))

    private class CountingStream(out: OutputStream) : FilterOutputStream(out) {
        var count = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            count += len
        }
    }
}

internal data class JpegInfo(val width: Int, val height: Int, val components: Int)

/** Lee ancho, alto y canales de la cabecera SOF del JPEG, sin decodificar la imagen. */
internal fun readJpegInfo(bytes: ByteArray): JpegInfo {
    fun u8(i: Int) = bytes[i].toInt() and 0xFF
    fun u16(i: Int) = (u8(i) shl 8) or u8(i + 1)

    require(bytes.size > 4 && u8(0) == 0xFF && u8(1) == 0xD8) { "No es un JPEG" }
    var i = 2
    while (i + 4 <= bytes.size) {
        require(u8(i) == 0xFF) { "JPEG mal formado" }
        val marker = u8(i + 1)
        if (marker == 0xFF) { i++; continue } // byte de relleno
        i += 2
        if (marker == 0x01 || marker in 0xD0..0xD7) continue // marcadores sin longitud
        if (marker == 0xDA) break // empiezan los datos de imagen sin haber visto SOF
        val isSof = marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC
        if (isSof) {
            require(i + 8 <= bytes.size) { "JPEG truncado" }
            return JpegInfo(width = u16(i + 5), height = u16(i + 3), components = u8(i + 7))
        }
        i += u16(i)
    }
    throw IllegalArgumentException("JPEG sin cabecera de tamaño")
}
