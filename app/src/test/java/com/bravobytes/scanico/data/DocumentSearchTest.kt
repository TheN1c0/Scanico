package com.bravobytes.scanico.data

import com.bravobytes.scanico.data.pdf.PdfThumbnail
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class DocumentSearchTest {
    private fun doc(name: String, text: String = "") = DocumentSummary(
        id = name,
        name = name,
        createdAt = 0,
        pageCount = 1,
        thumbnail = PdfThumbnail(File("$name.pdf"), 0),
        searchText = DocumentSearch.normalize(name) + "\n" + DocumentSearch.normalize(text), // como lo guarda el repositorio
    )

    private val docs = listOf(
        doc("Boleta luz", "enel total a pagar camion"),
        doc("Contrato Camión", "arriendo departamento"),
        doc("Receta", "doctor pérez"),
    )

    private fun names(query: String) = DocumentSearch.filter(docs, query).map { it.name }

    @Test
    fun ignoresCaseAndAccents() {
        assertEquals("camion nandu pinguino", DocumentSearch.normalize("Camión ÑANDÚ Pingüino"))
    }

    @Test
    fun emptyQueryReturnsEverything() {
        assertEquals(docs.map { it.name }, names("  "))
    }

    @Test
    fun findsByNameOrText() {
        assertEquals(listOf("Boleta luz", "Contrato Camión"), names("CAMIÓN"))
        assertEquals(listOf("Receta"), names("perez"))
    }

    @Test
    fun allWordsMustMatch() {
        assertEquals(listOf("Contrato Camión"), names("camion arriendo"))
        assertEquals(emptyList<String>(), names("camion receta"))
    }
}
