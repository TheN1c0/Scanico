package com.bravobytes.scanico.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Metadatos de un documento. El PDF vive en disco como documents/{id}.pdf. */
@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val pageCount: Int,
    val sizeBytes: Long,
    /** El OCR terminó bien (aunque la página no tuviera texto). false: se guardó sin texto y se puede reintentar. */
    val hasText: Boolean = false,
    /** Texto reconocido, normalizado para buscar (minúsculas, sin tildes). El texto real está en el PDF. */
    val textContent: String = "",
)
