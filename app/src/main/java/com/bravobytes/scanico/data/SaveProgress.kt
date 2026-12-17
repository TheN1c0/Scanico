package com.bravobytes.scanico.data

/** En qué va el guardado de un documento, para mostrarlo en pantalla. */
sealed interface SaveProgress {
    /** Preparando la hoja [page] de [pageCount]: copiarla, dibujarla o hacerle el OCR. */
    data class Page(val page: Int, val pageCount: Int) : SaveProgress
    data object Writing : SaveProgress
}
