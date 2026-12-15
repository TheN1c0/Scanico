package com.bravobytes.scanico.data.pdf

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
        val pages = listOf({ fakeJpeg(1000, 1414, 3) }, { fakeJpeg(800, 600, 1) })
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
        assertEquals(8, entries.size) // catálogo + páginas + 3 objetos por página
        entries.forEachIndexed { i, offset -> assertTrue("objeto ${i + 1}", pdf.startsWith("${i + 1} 0 obj\n", offset)) }
    }
}
