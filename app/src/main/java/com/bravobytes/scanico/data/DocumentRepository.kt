package com.bravobytes.scanico.data

import android.net.Uri
import android.util.Log
import com.bravobytes.scanico.data.db.DocumentDao
import com.bravobytes.scanico.data.db.DocumentEntity
import com.bravobytes.scanico.data.files.DocumentFiles
import com.bravobytes.scanico.data.ocr.PageText
import com.bravobytes.scanico.data.ocr.TextRecognizer
import com.bravobytes.scanico.data.pdf.PdfBuilder
import com.bravobytes.scanico.data.pdf.PdfPage
import com.bravobytes.scanico.data.pdf.PdfThumbnail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Único punto de acceso a datos para la UI. */
class DocumentRepository(
    private val dao: DocumentDao,
    private val files: DocumentFiles,
    private val readUri: (Uri) -> ByteArray,
    private val recognizer: TextRecognizer,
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
                searchText = DocumentSearch.normalize(it.name) + "\n" + it.textContent,
            )
        }
    }.flowOn(Dispatchers.Default)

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

    /** Devuelve false si el OCR falló y el documento se guardó sin texto. */
    suspend fun saveScan(name: String, pages: List<Uri>, onProgress: (SaveProgress) -> Unit = {}): Boolean =
        save(name, pages.map { uri -> { readUri(uri) } }, onProgress)

    /**
     * Primero el OCR de cada página y después el PDF con la capa de texto. Si el OCR falla,
     * el documento se guarda igual, sin texto (hasText = false).
     * Guardado atómico: si algo falla al escribir, no queda ni fila ni archivo.
     */
    internal suspend fun save(
        name: String,
        pages: List<() -> ByteArray>,
        onProgress: (SaveProgress) -> Unit = {},
    ): Boolean = withContext(Dispatchers.IO) {
        val texts = recognize(pages, onProgress)
        onProgress(SaveProgress.Writing)
        val id = UUID.randomUUID().toString()
        val file = files.writeAtomically(id) { out ->
            PdfBuilder.write(pages.mapIndexed { i, read -> PdfPage(read, texts?.get(i)) }, out)
        }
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
                    hasText = texts != null,
                    textContent = texts?.let { pageTexts ->
                        DocumentSearch.normalize(pageTexts.joinToString("\n\n") { it.plainText })
                    }.orEmpty(),
                ),
            )
        } catch (e: Throwable) {
            file.delete()
            throw e
        }
        texts != null
    }

    /** Texto de cada página, o null si el OCR falló en alguna. */
    private suspend fun recognize(pages: List<() -> ByteArray>, onProgress: (SaveProgress) -> Unit): List<PageText>? =
        try {
            pages.mapIndexed { i, read ->
                onProgress(SaveProgress.Recognizing(page = i + 1, pageCount = pages.size))
                recognizer.recognize(read())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Falló el OCR: se guarda sin texto", e)
            null
        }

    private companion object {
        const val TAG = "DocumentRepository"
    }
}
