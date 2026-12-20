package com.bravobytes.scanico.data.pdf

import com.bravobytes.scanico.data.ocr.PageText
import com.bravobytes.scanico.data.ocr.TextLine
import com.bravobytes.scanico.data.ocr.TextWord
import org.junit.Assert.assertEquals
import org.junit.Test

class LayerLinesTest {
    @Test
    fun recoversTextAndPositionFromTheLayer() {
        val text = PageText(
            595, 842,
            listOf(
                TextLine(100f, 120f, listOf(TextWord("Año", 50f, 90f), TextWord("(2026)", 100f, 170f))),
                TextLine(130f, 140f, listOf(TextWord("fin", 50f, 80f))),
            ),
        )
        val (first, second) = PdfBuilder.layerLines(PdfBuilder.textLayer(text, 595f, 842f))
        assertEquals("Año (2026)", first.text)
        assertEquals(50f, first.left, 0.1f)
        assertEquals(170f, first.right, 0.1f)
        assertEquals(20f, first.size, 0.1f)
        assertEquals(726f, first.baseline, 0.1f) // 842 - 120 + 20 % de 20
        assertEquals("fin", second.text)
    }
}
