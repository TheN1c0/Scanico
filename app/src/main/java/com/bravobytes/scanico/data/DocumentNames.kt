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
    fun fileName(name: String): String {
        val base = name.replace(forbiddenInFileName, "-").trim().trimEnd('.').ifEmpty { "Documento" }
        return "$base.pdf"
    }
}
