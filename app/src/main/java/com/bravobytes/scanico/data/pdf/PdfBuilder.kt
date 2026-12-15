package com.bravobytes.scanico.data.pdf

import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.Locale

/**
 * Arma un PDF con una página por JPEG. Cada JPEG se incrusta tal cual (filtro DCTDecode),
 * sin recomprimir: el PDF pesa casi lo mismo que las imágenes.
 */
object PdfBuilder {
    /** Ancho A4 en puntos; el alto sigue la proporción de la imagen. */
    private const val PAGE_WIDTH = 595f

    /** [pages] se leen de a una para no tener todas las imágenes en memoria a la vez. */
    fun write(pages: List<() -> ByteArray>, output: OutputStream) {
        require(pages.isNotEmpty()) { "El documento no tiene páginas" }
        val out = CountingStream(output)
        val offsets = LongArray(2 + pages.size * 3) // posición de cada objeto, para la tabla xref
        fun begin(obj: Int) { offsets[obj - 1] = out.count; out.ascii("$obj 0 obj\n") }

        out.ascii("%PDF-1.4\n")
        out.write(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))

        begin(1)
        out.ascii("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        begin(2)
        val kids = pages.indices.joinToString(" ") { "${pageObj(it)} 0 R" }
        out.ascii("<< /Type /Pages /Kids [$kids] /Count ${pages.size} >>\nendobj\n")

        pages.forEachIndexed { i, read ->
            val jpeg = read()
            val info = readJpegInfo(jpeg)
            val colorSpace = when (info.components) {
                1 -> "/DeviceGray"
                3 -> "/DeviceRGB"
                else -> throw IllegalArgumentException("JPEG con ${info.components} canales no soportado")
            }
            val page = pageObj(i)
            val width = PAGE_WIDTH
            val height = PAGE_WIDTH * info.height / info.width
            val w = num(width)
            val h = num(height)

            begin(page)
            out.ascii(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] " +
                    "/Resources << /XObject << /Im0 ${page + 1} 0 R >> >> /Contents ${page + 2} 0 R >>\nendobj\n",
            )

            begin(page + 1)
            out.ascii(
                "<< /Type /XObject /Subtype /Image /Width ${info.width} /Height ${info.height} " +
                    "/ColorSpace $colorSpace /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>\nstream\n",
            )
            out.write(jpeg)
            out.ascii("\nendstream\nendobj\n")

            val content = "q $w 0 0 $h 0 0 cm /Im0 Do Q"
            begin(page + 2)
            out.ascii("<< /Length ${content.length} >>\nstream\n$content\nendstream\nendobj\n")
        }

        val xref = out.count
        out.ascii("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { out.ascii(String.format(Locale.US, "%010d 00000 n \n", it)) }
        out.ascii("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        out.flush()
    }

    private fun pageObj(index: Int) = 3 + index * 3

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
