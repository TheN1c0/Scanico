package com.bravobytes.scanico.data

import java.text.Normalizer

/** Búsqueda por nombre y por texto, sin distinguir mayúsculas ni tildes. */
object DocumentSearch {
    private val marks = Regex("\\p{Mn}+")
    private val spaces = Regex("\\s+")

    /** "Camión Ñandú" → "camion nandu". Se aplica igual al texto guardado y a lo que se busca. */
    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "").lowercase()

    /** Documentos que contienen todas las palabras buscadas, en su nombre o en su texto. */
    fun filter(documents: List<DocumentSummary>, query: String): List<DocumentSummary> {
        val terms = normalize(query).split(spaces).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return documents
        return documents.filter { doc -> terms.all { doc.searchText.contains(it) } }
    }
}
