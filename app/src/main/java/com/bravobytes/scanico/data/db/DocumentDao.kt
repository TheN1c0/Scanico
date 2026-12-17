package com.bravobytes.scanico.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Insert
    suspend fun insert(document: DocumentEntity)

    /** Más recientes primero. Room vuelve a emitir cada vez que cambia la tabla. */
    @Query("SELECT * FROM documents ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DocumentEntity>>

    /** Solo cambia el nombre: updatedAt marca cambios del contenido (y de la miniatura). */
    @Query("UPDATE documents SET name = :name WHERE id = :id")
    suspend fun rename(id: String, name: String)

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun get(id: String): DocumentEntity?

    /** Después de reemplazar el PDF (editar hojas): todo menos id, nombre y fecha de creación. */
    @Query(
        "UPDATE documents SET pageCount = :pageCount, sizeBytes = :sizeBytes, updatedAt = :updatedAt, " +
            "hasText = :hasText, textContent = :textContent WHERE id = :id",
    )
    suspend fun updateContent(id: String, pageCount: Int, sizeBytes: Long, updatedAt: Long, hasText: Boolean, textContent: String)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun delete(id: String)
}
