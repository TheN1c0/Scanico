package com.bravobytes.scanico.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class DocumentNamesTest {
    @Test
    fun timestampFormat() {
        assertEquals("05-03-2026 09:07", DocumentNames.timestamp(LocalDateTime.of(2026, 3, 5, 9, 7)))
    }

    @Test
    fun cleanTrimsAndRejectsInvalid() {
        assertEquals("Contrato año 2026", DocumentNames.clean("  Contrato año 2026 "))
        assertNull(DocumentNames.clean(""))
        assertNull(DocumentNames.clean("   "))
        assertNull(DocumentNames.clean("x".repeat(DocumentNames.MAX_LENGTH + 1)))
        assertEquals(DocumentNames.MAX_LENGTH, DocumentNames.clean("x".repeat(DocumentNames.MAX_LENGTH))!!.length)
    }

    @Test
    fun fileNameReplacesForbiddenCharacters() {
        assertEquals("Documento 15-12-2026 14-30.pdf", DocumentNames.fileName("Documento 15-12-2026 14:30"))
        assertEquals("a-b-c-d-e-f-g-h-i.pdf", DocumentNames.fileName("a/b\\c:d*e?f\"g<h>i"))
        assertEquals("Contrato año 2026.pdf", DocumentNames.fileName("Contrato año 2026"))
        assertEquals("Notas.pdf", DocumentNames.fileName("Notas..."))
        assertEquals("Documento.pdf", DocumentNames.fileName("..."))
    }

    @Test
    fun imageNamesSortInPageOrder() {
        assertEquals("Boleta.jpg", DocumentNames.imageName("Boleta", 0, 1))
        assertEquals("Boleta - 2.jpg", DocumentNames.imageName("Boleta", 1, 9))
        assertEquals("Doc 14-30 - 03.jpg", DocumentNames.imageName("Doc 14:30", 2, 12))
    }
}
