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
    val hasText: Boolean = false,
    val textContent: String = "",
)
