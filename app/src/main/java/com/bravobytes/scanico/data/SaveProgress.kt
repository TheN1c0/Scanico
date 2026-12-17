package com.bravobytes.scanico.data

/** En qué va el guardado de un escaneo, para mostrarlo en pantalla. */
sealed interface SaveProgress {
    data class Recognizing(val page: Int, val pageCount: Int) : SaveProgress
    data object Writing : SaveProgress
}
