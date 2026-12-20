package com.bravobytes.scanico.data

import java.io.File

/** De dónde sale cada hoja al armar un documento (escanear, unir, importar, editar hojas). */
sealed interface PageSource {
    /**
     * Hoja [index] de un PDF. Si lo armó scanico, su imagen y su texto se copian tal cual;
     * si no, se dibuja como imagen y pasa por el OCR.
     */
    data class Pdf(val file: File, val index: Int) : PageSource

    /** Imagen JPEG recién escaneada o foto importada. [key] la identifica (su Uri o su ruta). */
    class Jpeg(val key: String, val read: () -> ByteArray) : PageSource
}

/** Las hojas de un documento guardado, listas para editar o unir. */
data class DocumentPages(val name: String, val pages: List<PageSource.Pdf>)

/** Un PDF elegido por la usuaria, ya copiado a la app. [name] es su nombre de archivo sin ".pdf". */
data class ImportedPdf(val name: String?, val pages: List<PageSource.Pdf>)
