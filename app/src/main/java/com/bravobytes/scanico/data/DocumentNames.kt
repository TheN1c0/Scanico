package com.bravobytes.scanico.data

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

object DocumentNames {
    const val MAX_LENGTH = 100

    private val timestampFormat = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")

    /**
     * Parte variable del nombre por defecto ("Documento 15-12-2026 14:30").
     * Lleva ":", que no vale en nombres de archivo: usar [fileName] al compartir o exportar.
     */
    fun timestamp(now: LocalDateTime): String = now.format(timestampFormat)

    /** Nombre listo para guardar, o null si no es válido (vacío o demasiado largo). */
    fun clean(input: String): String? =
        input.trim().takeIf { it.isNotEmpty() && it.length <= MAX_LENGTH }

    private val forbiddenInFileName = Regex("""[\\/:*?"<>|\u0000-\u001F]""")

    /** Nombre de archivo válido en Android, Windows y apps de destino: "Documento 15-12-2026 14-30.pdf". */
    fun fileName(name: String, extension: String = "pdf"): String = baseName(name) + ".$extension"

    /**
     * Nombre de la imagen de la hoja [index] (desde 0): "Boleta - 03.jpg", o "Boleta.jpg" si hay una sola.
     * Con ceros a la izquierda, para que ordenadas por nombre queden en el orden del documento.
     */
    fun imageName(name: String, index: Int, pageCount: Int): String {
        if (pageCount == 1) return baseName(name) + ".jpg"
        val number = "${index + 1}".padStart("$pageCount".length, '0')
        return "${baseName(name)} - $number.jpg"
    }

    private fun baseName(name: String) =
        name.replace(forbiddenInFileName, "-").trim().trimEnd('.').ifEmpty { "Documento" }
}
