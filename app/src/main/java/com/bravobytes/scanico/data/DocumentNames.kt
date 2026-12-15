package com.bravobytes.scanico.data

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

object DocumentNames {
    const val MAX_LENGTH = 100

    private val timestampFormat = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")

    /**
     * Parte variable del nombre por defecto ("Documento 15-12-2026 14:30").
     * PENDIENTE etapa 6: el nombre lleva ":", que no es válido en nombres de archivo
     * (Windows, algunas carpetas de SAF). Al exportar hay que limpiar el nombre de archivo.
     */
    fun timestamp(now: LocalDateTime): String = now.format(timestampFormat)

    /** Nombre listo para guardar, o null si no es válido (vacío o demasiado largo). */
    fun clean(input: String): String? =
        input.trim().takeIf { it.isNotEmpty() && it.length <= MAX_LENGTH }
}
