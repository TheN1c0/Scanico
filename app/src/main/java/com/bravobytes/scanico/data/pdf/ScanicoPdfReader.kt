package com.bravobytes.scanico.data.pdf

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/** Hoja de un PDF armado por scanico: dónde está su JPEG dentro del archivo y su capa de texto (si tiene). */
class StoredPage(val imageOffset: Long, val imageLength: Int, val textLayer: String?)

/** El archivo no es un PDF con la estructura que escribe [PdfBuilder]. */
class NotScanicoPdfException(message: String) : IOException(message)

/**
 * Lee los PDF que escribe [PdfBuilder], y solo esos. Su estructura es fija (tabla xref clásica,
 * una imagen JPEG y un contenido por página), así que no hace falta un lector de PDF completo.
 * Cualquier otro PDF lanza [NotScanicoPdfException]: quien llama lo trata como PDF externo.
 */
object ScanicoPdfReader {
    fun read(file: File): List<StoredPage> = RandomAccessFile(file, "r").use { Reader(it).pages() }

    fun readImage(file: File, page: StoredPage): ByteArray = RandomAccessFile(file, "r").use { raf ->
        raf.seek(page.imageOffset)
        ByteArray(page.imageLength).also { raf.readFully(it) }
    }

    private val startXref = Regex("startxref\n(\\d+)\n%%EOF\n$")
    private val xrefHeader = Regex("^xref\n0 (\\d+)\n")
    private val kidsPattern = Regex("^<< /Type /Pages /Kids \\[([\\d R]*)] /Count (\\d+) >>$")
    private val pagePattern = Regex(
        "^<< /Type /Page /Parent 2 0 R /MediaBox \\[0 0 [\\d.]+ [\\d.]+] " +
            "/Resources << /XObject << /Im0 (\\d+) 0 R >>(?: /Font << /F0 3 0 R >>)? >> /Contents (\\d+) 0 R >>$",
    )
    private val imagePattern = Regex(
        "^<< /Type /XObject /Subtype /Image /Width \\d+ /Height \\d+ /ColorSpace /Device(?:Gray|RGB) " +
            "/BitsPerComponent 8 /Filter /DCTDecode /Length (\\d+) >>$",
    )
    private val lengthPattern = Regex("^<< /Length (\\d+) >>$")
    private val drawImage = Regex("^q [\\d.]+ 0 0 [\\d.]+ 0 0 cm /Im0 Do Q(?:\n(BT 3 Tr\n[\\s\\S]*ET))?$")

    private fun fail(why: String): Nothing = throw NotScanicoPdfException(why)

    private class PdfObject(val dict: String, val streamOffset: Long)

    private class Reader(private val raf: RandomAccessFile) {
        private val length = raf.length()
        private val offsets: LongArray

        init {
            if (length < 64 || text(0, 9) != "%PDF-1.4\n") fail("Cabecera distinta")
            val tailSize = minOf(length, 64L).toInt()
            val xref = startXref.find(text(length - tailSize, tailSize))?.groupValues?.get(1)?.toLong()
                ?: fail("Sin startxref")
            if (xref !in 0 until length) fail("startxref fuera del archivo")
            val count = xrefHeader.find(text(xref, minOf(32L, length - xref).toInt()))?.groupValues?.get(1)?.toInt()
                ?: fail("Sin tabla xref")
            val headerSize = "xref\n0 $count\n".length
            val tableSize = count * 20L
            if (count < 2 || xref + headerSize + tableSize > length) fail("Tabla xref inválida")
            val table = text(xref + headerSize, tableSize.toInt())
            offsets = LongArray(count) { i -> if (i == 0) -1 else table.substring(i * 20, i * 20 + 10).toLongOrNull() ?: fail("Entrada xref inválida") }
        }

        fun pages(): List<StoredPage> {
            if (obj(1).dict != "<< /Type /Catalog /Pages 2 0 R >>") fail("Catálogo distinto")
            val kids = kidsPattern.find(obj(2).dict) ?: fail("Árbol de páginas distinto")
            val pageNumbers = kids.groupValues[1].split(" 0 R").map { it.trim() }.filter { it.isNotEmpty() }.map { it.toInt() }
            if (pageNumbers.size != kids.groupValues[2].toInt()) fail("Cantidad de páginas no coincide")
            return pageNumbers.map(::page)
        }

        private fun page(number: Int): StoredPage {
            val match = pagePattern.find(obj(number).dict) ?: fail("Página distinta")
            val image = obj(match.groupValues[1].toInt())
            val imageLength = imagePattern.find(image.dict)?.groupValues?.get(1)?.toInt() ?: fail("Imagen distinta")
            val content = obj(match.groupValues[2].toInt())
            val contentLength = lengthPattern.find(content.dict)?.groupValues?.get(1)?.toInt() ?: fail("Contenido distinto")
            if (image.streamOffset < 0 || content.streamOffset < 0) fail("Falta un stream")
            if (image.streamOffset + imageLength > length || content.streamOffset + contentLength > length) fail("Stream truncado")
            val drawing = drawImage.find(text(content.streamOffset, contentLength)) ?: fail("Contenido distinto")
            return StoredPage(image.streamOffset, imageLength, drawing.groups[1]?.value)
        }

        /** Lee el diccionario del objeto [number] y, si tiene stream, dónde empiezan sus datos. */
        private fun obj(number: Int): PdfObject {
            val offset = offsets.getOrNull(number)?.takeIf { it in 0 until length } ?: fail("Objeto $number inexistente")
            var size = 4096
            while (true) {
                val chunk = text(offset, minOf(size.toLong(), length - offset).toInt())
                val prefix = "$number 0 obj\n"
                if (!chunk.startsWith(prefix)) fail("Objeto $number mal ubicado")
                val stream = chunk.indexOf("\nstream\n")
                val end = chunk.indexOf("\nendobj\n")
                when {
                    stream >= 0 && (end < 0 || stream < end) ->
                        return PdfObject(chunk.substring(prefix.length, stream), offset + stream + "\nstream\n".length)
                    end >= 0 -> return PdfObject(chunk.substring(prefix.length, end), -1)
                    offset + size >= length || size >= MAX_OBJECT -> fail("Objeto $number sin fin")
                    else -> size *= 4
                }
            }
        }

        private fun text(offset: Long, size: Int): String {
            raf.seek(offset)
            val bytes = ByteArray(size)
            raf.readFully(bytes)
            return String(bytes, Charsets.ISO_8859_1)
        }
    }

    /** Lista de páginas de un documento enorme: miles de hojas caben de sobra. */
    private const val MAX_OBJECT = 4 * 1024 * 1024
}
