package com.bravobytes.scanico.data.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfThumbnailTest {
    @Test
    fun portraitPageFitsByHeight() {
        // Carta (612×792 pt) en una caja de 168×216 px: manda el alto.
        assertEquals(167 to 216, PdfThumbnail.fitInside(612, 792, 168, 216))
    }

    @Test
    fun landscapePageFitsByWidth() {
        assertEquals(168 to 130, PdfThumbnail.fitInside(792, 612, 168, 216))
    }

    @Test
    fun undefinedHeightUsesWidth() {
        assertEquals(256 to 331, PdfThumbnail.fitInside(612, 792, 256, Int.MAX_VALUE))
    }
}
