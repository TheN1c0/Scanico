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
}
