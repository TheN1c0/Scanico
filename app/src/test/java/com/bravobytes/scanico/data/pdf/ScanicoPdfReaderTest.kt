package com.bravobytes.scanico.data.pdf

import com.bravobytes.scanico.data.ocr.PageText
import com.bravobytes.scanico.data.ocr.TextLine
import com.bravobytes.scanico.data.ocr.TextWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ScanicoPdfReaderTest {
    @get:Rule val tmp = TemporaryFolder()

    /** JPEG mínimo de [w]x[h] en gris; [tag] lo distingue de los otros. */
    private fun jpeg(w: Int, h: Int, tag: Int): ByteArray {
        val bytes = listOf(0xFF, 0xD8, 0xFF, 0xFE, 0x00, 0x03, tag, 0xFF, 0xC0, 0x00, 0x0B, 8, h shr 8, h and 0xFF, w shr 8, w and 0xFF, 1, 1, 0x11, 0, 0xFF, 0xD9)
        return ByteArray(bytes.size) { bytes[it].toByte() }
    }

    private fun write(vararg pages: PdfPage): File {
        val file = tmp.newFile()
        file.outputStream().use { PdfBuilder.write(pages.toList(), it) }
        return file
    }

    @Test
    fun readsImagesAndTextLayersBack() {
        val text = PageText(100, 141, listOf(TextLine(10f, 20f, listOf(TextWord("Señor", 10f, 50f), TextWord("(García)", 55f, 90f)))))
        val first = jpeg(100, 141, 1)
        val second = jpeg(200, 100, 2)
        val file = write(PdfPage({ first }, text), PdfPage({ second }))

        val pages = ScanicoPdfReader.read(file)
        assertEquals(2, pages.size)
        assertEquals(first.toList(), ScanicoPdfReader.readImage(file, pages[0]).toList())
        assertEquals(second.toList(), ScanicoPdfReader.readImage(file, pages[1]).toList())
        assertNull(pages[1].textLayer)
        assertEquals("Señor (García)", PdfBuilder.layerText(pages[0].textLayer!!))
    }

    @Test
    fun copiedLayerIsIdentical() {
        val text = PageText(100, 141, listOf(TextLine(10f, 20f, listOf(TextWord("Hola", 10f, 50f)))))
        val image = jpeg(100, 141, 1)
        val original = write(PdfPage({ image }, text))
        val stored = ScanicoPdfReader.read(original).single()

        val copy = write(PdfPage({ ScanicoPdfReader.readImage(original, stored) }, textLayer = stored.textLayer))
        assertEquals(original.readBytes().toList(), copy.readBytes().toList())
    }

    @Test
    fun readsManyPages() {
        val file = write(*Array(300) { i -> PdfPage({ jpeg(10, 10, i % 256) }) })
        assertEquals(300, ScanicoPdfReader.read(file).size)
    }

    @Test(expected = NotScanicoPdfException::class)
    fun rejectsOtherPdfs() {
        val file = tmp.newFile().apply {
            writeText("%PDF-1.4\n1 0 obj\n<< /Type /Catalog /Pages 2 0 R /Lang (es) >>\nendobj\n" + " ".repeat(64) + "\nstartxref\n0\n%%EOF\n")
        }
        ScanicoPdfReader.read(file)
    }

    @Test(expected = NotScanicoPdfException::class)
    fun rejectsTruncatedPdf() {
        val file = write(PdfPage({ jpeg(10, 10, 1) }))
        val bytes = file.readBytes()
        file.writeBytes(bytes.copyOf(bytes.size - 30))
        ScanicoPdfReader.read(file)
    }
}
