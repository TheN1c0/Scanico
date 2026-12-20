package com.bravobytes.scanico.data

import com.bravobytes.scanico.data.pdf.PdfThumbnail

/** Lo que la lista necesita de un documento. */
data class DocumentSummary(
    val id: String,
    val name: String,
    val createdAt: Long,
    val pageCount: Int,
    val thumbnail: PdfThumbnail,
    /** Nombre y texto normalizados (ver [DocumentSearch.normalize]), para buscar. */
    val searchText: String = "",
    /** false si el OCR no encontró texto en ninguna hoja (por ejemplo, solo fotos). */
    val hasContent: Boolean = true,
    /** false: alguna hoja quedó sin reconocer y se puede reintentar. */
    val hasText: Boolean = true,
)
