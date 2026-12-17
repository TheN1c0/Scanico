package com.bravobytes.scanico.data.pdf

import com.bravobytes.scanico.data.ocr.PageText
import com.bravobytes.scanico.data.ocr.TextLine
import com.bravobytes.scanico.data.ocr.TextWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class PdfBuilderTest {
    /** JPEG mínimo: SOI, un segmento APP0 (a saltar), SOF0 de [w]x[h] con [components] canales, EOI. */
    private fun fakeJpeg(w: Int, h: Int, components: Int): ByteArray {
        val sofLength = 8 + components * 3
        val bytes = mutableListOf(0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x04, 0x00, 0x00)
        bytes += listOf(0xFF, 0xC0, sofLength shr 8, sofLength and 0xFF, 8, h shr 8, h and 0xFF, w shr 8, w and 0xFF, components)
        repeat(components) { bytes += listOf(it + 1, 0x11, 0) }
        bytes += listOf(0xFF, 0xD9)
        return ByteArray(bytes.size) { bytes[it].toByte() }
    }

    @Test
    fun readsJpegSize() {
        assertEquals(JpegInfo(width = 300, height = 2, components = 3), readJpegInfo(fakeJpeg(300, 2, 3)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonJpeg() {
        readJpegInfo("%PDF-1.4".toByteArray())
    }

    @Test
    fun writesValidStructure() {
        val text = PageText(1000, 1414, listOf(TextLine(100f, 140f, listOf(TextWord("Camión", 100f, 300f)))))
        val pages = listOf(PdfPage({ fakeJpeg(1000, 1414, 3) }, text), PdfPage({ fakeJpeg(800, 600, 1) }))
        val out = ByteArrayOutputStream()
        PdfBuilder.write(pages, out)
        val pdf = String(out.toByteArray(), Charsets.ISO_8859_1)

        assertTrue(pdf.startsWith("%PDF-1.4\n"))
        assertTrue(pdf.endsWith("%%EOF\n"))
        assertTrue(pdf.contains("/Count 2"))
        assertTrue(pdf.contains("/ColorSpace /DeviceRGB"))
        assertTrue(pdf.contains("/ColorSpace /DeviceGray"))
        assertTrue(pdf.contains("/MediaBox [0 0 595.00 841.33]"))

        // Cada entrada de la tabla xref debe apuntar exactamente al inicio de su objeto.
        val xrefStart = Regex("startxref\n(\\d+)\n").find(pdf)!!.groupValues[1].toInt()
        assertTrue(pdf.startsWith("xref\n", xrefStart))
        val entries = Regex("(\\d{10}) 00000 n \n").findAll(pdf, xrefStart).map { it.groupValues[1].toInt() }.toList()
        assertEquals(9, entries.size) // catálogo + páginas + fuente + 3 objetos por página
        entries.forEachIndexed { i, offset -> assertTrue("objeto ${i + 1}", pdf.startsWith("${i + 1} 0 obj\n", offset)) }

        // Solo la página con texto lleva la fuente y la capa invisible.
        assertEquals(1, Regex("/Font << /F0 3 0 R >>").findAll(pdf).count())
        assertEquals(1, Regex("BT 3 Tr").findAll(pdf).count())
        assertTrue(pdf.contains("(Cami\\363n ) Tj"))
    }

    @Test
    fun textLayerPlacesWordsOverTheImage() {
        // Imagen de 1190 px en una página de 595 pt: escala 0,5.
        val text = PageText(
            1190, 1684,
            listOf(TextLine(top = 100f, bottom = 140f, words = listOf(TextWord("Hola", 200f, 280f), TextWord("(año)", 300f, 400f)))),
        )
        val layer = PdfBuilder.textLayer(text, width = 595f, height = 842f)
        val expected = listOf(
            "BT 3 Tr",
            "/F0 20.00 Tf", // renglón de 40 px = 20 pt
            // 4 letras de medio cuerpo = 40 pt; la palabra mide 40 pt: sin estirar. Base: 842 - 70 + 4.
            "100.00 Tz 1 0 0 1 100.00 776.00 Tm (Hola ) Tj",
            "100.00 Tz 1 0 0 1 150.00 776.00 Tm (\\(a\\361o\\) ) Tj",
            "ET",
        ).joinToString("\n")
        assertEquals(expected, layer)
    }

    @Test
    fun encodesSpanishAndSkipsWhatWinAnsiLacks() {
        val bytes = PdfBuilder.encodeWinAnsi("¿Ñandú? “sí” — 日本")
        assertEquals("¿Ñandú? “sí” — ", String(bytes, charset("windows-1252")))
    }
}
