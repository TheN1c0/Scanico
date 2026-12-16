package com.bravobytes.scanico.data

import android.net.Uri
import android.util.Log
import com.bravobytes.scanico.data.db.DocumentDao
import com.bravobytes.scanico.data.db.DocumentEntity
import com.bravobytes.scanico.data.files.DocumentFiles
import com.bravobytes.scanico.data.pdf.PdfBuilder
import com.bravobytes.scanico.data.pdf.PdfThumbnail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Único punto de acceso a datos para la UI. */
class DocumentRepository(
    private val dao: DocumentDao,
    private val files: DocumentFiles,
    private val readUri: (Uri) -> ByteArray,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    val documents: Flow<List<DocumentSummary>> = dao.observeAll().map { rows ->
        rows.map {
            DocumentSummary(
                id = it.id,
                name = it.name,
                createdAt = it.createdAt,
                pageCount = it.pageCount,
                thumbnail = PdfThumbnail(files.file(it.id), it.updatedAt),
            )
        }
    }

    suspend fun deleteLeftovers() = withContext(Dispatchers.IO) {
        files.deleteTempFiles()
        files.deleteSharedCopies()
    }

    /** Copia con el nombre del documento, lista para abrir o compartir. FileNotFoundException si falta el PDF. */
    suspend fun fileToShare(document: DocumentSummary): File = withContext(Dispatchers.IO) {
        files.copyForSharing(document.id, DocumentNames.fileName(document.name))
    }

    suspend fun rename(id: String, name: String) = dao.rename(id, name)

    /**
     * Primero la fila y después el archivo: si borrar el archivo fallara, queda un archivo
     * invisible (espacio perdido), nunca un documento en la lista sin su PDF.
     */
    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        dao.delete(id)
        if (!files.delete(id)) Log.w(TAG, "No se pudo borrar el PDF de $id")
    }

    suspend fun saveScan(name: String, pages: List<Uri>) = save(name, pages.map { uri -> { readUri(uri) } })

    /** Guardado atómico: si algo falla, no queda ni fila ni archivo. */
    internal suspend fun save(name: String, pages: List<() -> ByteArray>) = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val file = files.writeAtomically(id) { PdfBuilder.write(pages, it) }
        val now = clock()
        try {
            dao.insert(
                DocumentEntity(
                    id = id,
                    name = name,
                    createdAt = now,
                    updatedAt = now,
                    pageCount = pages.size,
                    sizeBytes = file.length(),
                ),
            )
        } catch (e: Throwable) {
            file.delete()
            throw e
        }
    }

    private companion object {
        const val TAG = "DocumentRepository"
    }
}
