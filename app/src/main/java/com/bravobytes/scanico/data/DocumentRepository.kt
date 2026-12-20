package com.bravobytes.scanico.data

import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.bravobytes.scanico.data.db.DocumentDao
import com.bravobytes.scanico.data.db.DocumentEntity
import com.bravobytes.scanico.data.files.DocumentFiles
import com.bravobytes.scanico.data.ocr.TextRecognizer
import com.bravobytes.scanico.data.pdf.PdfBuilder
import com.bravobytes.scanico.data.pdf.PdfPage
import com.bravobytes.scanico.data.pdf.PdfRasterizer
import com.bravobytes.scanico.data.pdf.PdfThumbnail
import com.bravobytes.scanico.data.pdf.ScanicoPdfReader
import com.bravobytes.scanico.data.pdf.StoredPage
import com.bravobytes.scanico.data.word.Paragraphs
import com.bravobytes.scanico.data.word.WordBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID

/** Único punto de acceso a datos para la UI. */
class DocumentRepository(
    private val dao: DocumentDao,
    private val files: DocumentFiles,
    private val content: ContentFiles,
    private val recognizer: TextRecognizer,
    private val rasterizer: PdfRasterizer,
    private val photos: PhotoConverter,
    private val gallery: Gallery,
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
                hasText = it.hasText,
                searchText = DocumentSearch.normalize(it.name) + "\n" + it.textContent,
                hasContent = it.textContent.isNotBlank(),
            )
        }
    }.flowOn(Dispatchers.Default)

    suspend fun deleteLeftovers() = withContext(Dispatchers.IO) {
        files.deleteTempFiles()
        files.deleteSharedCopies()
        files.deleteCacheWork()
    }

    /** Copia con el nombre del documento, lista para abrir o compartir. FileNotFoundException si falta el PDF. */
    suspend fun fileToShare(id: String, name: String): File = withContext(Dispatchers.IO) {
        files.copyForSharing(id, DocumentNames.fileName(name))
    }

    /**
     * Guarda una copia del documento en [target], un archivo que la usuaria creó con el selector
     * del sistema. Si algo falla se borra ese archivo, para no dejar un PDF vacío o a medias.
     * FileNotFoundException solo si falta el documento; si falla el destino, otra IOException.
     */
    suspend fun export(id: String, target: Uri) = withContext(Dispatchers.IO) {
        export(id, write = { content.write(it, target) }, discard = { content.delete(target) })
    }

    /** Igual que [export], pero como .docx con el texto reconocido, una página por hoja. */
    suspend fun exportWord(id: String, target: Uri) = withContext(Dispatchers.IO) {
        exportWord(id, write = { content.write(it, target) }, discard = { content.delete(target) })
    }

    internal fun exportWord(id: String, write: (File) -> Unit, discard: () -> Unit) = export(
        id,
        write = { pdf ->
            files.withWorkDir { work ->
                val pages = ScanicoPdfReader.read(pdf).map { page ->
                    page.textLayer?.let { Paragraphs.from(PdfBuilder.layerLines(it)) }.orEmpty()
                }
                val docx = File(work, "documento.docx")
                docx.outputStream().buffered().use { WordBuilder.write(pages, it) }
                write(docx)
            }
        },
        discard = discard,
    )

    /** Borra un archivo creado para exportar que no se va a llenar. */
    suspend fun discardExport(target: Uri) = withContext(Dispatchers.IO) { content.delete(target) }

    internal fun export(id: String, write: (File) -> Unit, discard: () -> Unit) {
        try {
            val source = files.file(id)
            if (!source.isFile) throw FileNotFoundException(source.path)
            try {
                write(source)
            } catch (e: FileNotFoundException) {
                throw IOException("No se pudo escribir en el destino", e)
            }
        } catch (e: Throwable) {
            discard()
            throw e
        }
    }

    /**
     * Guarda cada hoja del documento como imagen en la galería. Todas o ninguna: si algo falla,
     * se borran las que se alcanzaron a guardar. FileNotFoundException solo si falta el documento.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    suspend fun saveToGallery(id: String, onProgress: (SaveProgress) -> Unit = {}) = withContext(Dispatchers.IO) {
        exportImages(id, gallery::save, gallery::delete, onProgress)
    }

    /** La imagen de cada hoja se copia tal como está en el PDF, sin volver a comprimirla. */
    internal suspend fun <T> exportImages(
        id: String,
        save: (fileName: String, jpeg: ByteArray) -> T,
        discard: (T) -> Unit,
        onProgress: (SaveProgress) -> Unit = {},
    ) {
        val document = documentPages(id)
        val count = document.pages.size
        val file = files.file(id)
        val own = readOwnPdf(file)
        val saved = ArrayList<T>(count)
        try {
            for (i in 0 until count) {
                currentCoroutineContext().ensureActive()
                onProgress(SaveProgress.Page(page = i + 1, pageCount = count))
                val jpeg = if (own != null) ScanicoPdfReader.readImage(file, own[i]) else rasterizer.renderJpeg(file, i)
                try {
                    saved += save(DocumentNames.imageName(document.name, i, count), jpeg)
                } catch (e: FileNotFoundException) {
                    throw IOException("No se pudo escribir en la galería", e)
                }
            }
        } catch (e: Throwable) {
            saved.forEach(discard)
            throw e
        }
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

    /** Hojas de un documento guardado. FileNotFoundException si ya no existe. */
    suspend fun documentPages(id: String): DocumentPages = withContext(Dispatchers.IO) {
        val row = dao.get(id) ?: throw FileNotFoundException(id)
        val file = files.file(id)
        if (!file.exists()) throw FileNotFoundException(file.name)
        DocumentPages(row.name, List(row.pageCount) { PageSource.Pdf(file, it) })
    }

    /**
     * Copia a la app un PDF elegido por la usuaria y cuenta sus hojas.
     * SecurityException si tiene contraseña; IOException si está dañado.
     */
    suspend fun importPdf(uri: Uri): ImportedPdf = withContext(Dispatchers.IO) {
        importPdf(content.displayName(uri)) { content.copy(uri, it) }
    }

    internal suspend fun importPdf(displayName: String?, copyTo: (File) -> Unit): ImportedPdf {
        val copy = files.newImportFile()
        return try {
            try {
                copyTo(copy)
            } catch (e: SecurityException) {
                // El permiso para leer el archivo caducó: no confundirlo con un PDF con contraseña.
                throw IOException("Sin permiso para leer el PDF", e)
            }
            val count = rasterizer.pageCount(copy)
            val name = displayName?.removeSuffix(".pdf")?.removeSuffix(".PDF")?.let(DocumentNames::clean)
            ImportedPdf(name, List(count) { PageSource.Pdf(copy, it) })
        } catch (e: Throwable) {
            copy.delete()
            throw e
        }
    }

    /**
     * Copia a la app una foto elegida por la usuaria, derecha y como JPEG. La original no se toca.
     * IOException si no se puede leer.
     */
    suspend fun importPhoto(uri: Uri): File = withContext(Dispatchers.IO) { importPhoto { content.copy(uri, it) } }

    internal fun importPhoto(copyTo: (File) -> Unit): File {
        val original = files.newImportFile("foto")
        val jpeg = files.newImportFile("jpg")
        try {
            copyTo(original)
            jpeg.writeBytes(photos.toJpeg(original))
            return jpeg
        } catch (e: Throwable) {
            jpeg.delete()
            // Sin memoria para una imagen enorme: falla esa foto, no la app.
            throw if (e is OutOfMemoryError) IOException("Sin memoria para la foto", e) else e
        } finally {
            original.delete()
        }
    }

    fun scannedPages(uris: List<Uri>): List<PageSource> =
        uris.map { uri -> PageSource.Jpeg(uri.toString()) { content.read(uri) } }

    /** Devuelve false si el OCR falló en alguna hoja y el documento quedó sin todo su texto. */
    suspend fun saveScan(name: String, pages: List<Uri>, onProgress: (SaveProgress) -> Unit = {}): Boolean =
        saveNew(name, scannedPages(pages), onProgress)

    /** Para pruebas: un documento nuevo a partir de imágenes JPEG. */
    internal suspend fun save(name: String, pages: List<() -> ByteArray>, onProgress: (SaveProgress) -> Unit = {}) =
        saveNew(name, pages.mapIndexed { i, read -> PageSource.Jpeg("$i", read) }, onProgress)

    /**
     * Crea un documento con [pages] en ese orden (escanear, unir, importar). Los documentos de
     * origen no se tocan. Guardado atómico: si algo falla al escribir, no queda ni fila ni archivo.
     * Devuelve false si el OCR falló en alguna hoja.
     */
    suspend fun saveNew(name: String, pages: List<PageSource>, onProgress: (SaveProgress) -> Unit = {}): Boolean =
        withContext(Dispatchers.IO) {
            files.withWorkDir { work ->
                val prepared = prepare(pages, work, onProgress)
                onProgress(SaveProgress.Writing)
                val id = UUID.randomUUID().toString()
                val file = files.writeAtomically(id) { PdfBuilder.write(prepared.pages, it) }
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
                            hasText = prepared.complete,
                            textContent = prepared.searchText,
                        ),
                    )
                } catch (e: Throwable) {
                    file.delete()
                    throw e
                }
                prepared.complete
            }
        }

    /**
     * Reemplaza las hojas del documento [id] (editar: ordenar o agregar). El PDF nuevo se escribe
     * aparte y solo cuando está completo reemplaza al anterior; si algo falla, el documento queda como estaba.
     */
    suspend fun replacePages(id: String, pages: List<PageSource>, onProgress: (SaveProgress) -> Unit = {}): Boolean =
        withContext(Dispatchers.IO) {
            dao.get(id) ?: throw FileNotFoundException(id)
            files.withWorkDir { work ->
                val prepared = prepare(pages, work, onProgress)
                onProgress(SaveProgress.Writing)
                val file = files.writeAtomically(id) { PdfBuilder.write(prepared.pages, it) }
                dao.updateContent(
                    id = id,
                    pageCount = pages.size,
                    sizeBytes = file.length(),
                    updatedAt = clock(),
                    hasText = prepared.complete,
                    textContent = prepared.searchText,
                )
                prepared.complete
            }
        }

    /**
     * Reintenta el OCR de las hojas que quedaron sin texto (falló, o son de antes de que hubiera OCR).
     * Las demás se copian tal cual. Devuelve false si volvió a fallar en alguna.
     */
    suspend fun recognizeText(id: String, onProgress: (SaveProgress) -> Unit = {}): Boolean =
        replacePages(id, documentPages(id).pages, onProgress)

    /** Hojas listas para [PdfBuilder], el texto para buscar y si el OCR anduvo en todas. */
    private class Prepared(val pages: List<PdfPage>, val searchText: String, val complete: Boolean)

    /**
     * Cada hoja termina como JPEG + texto:
     * - de un PDF de scanico: se copian la imagen y la capa de texto (OCR solo si no tenía);
     * - de otro PDF: se dibuja como JPEG en [work] y pasa por el OCR;
     * - escaneada o foto: OCR.
     */
    private suspend fun prepare(sources: List<PageSource>, work: File, onProgress: (SaveProgress) -> Unit): Prepared {
        val ownPdfs = HashMap<File, List<StoredPage>?>()
        val pages = ArrayList<PdfPage>(sources.size)
        val texts = ArrayList<String>(sources.size)
        var complete = true

        suspend fun recognize(read: () -> ByteArray) {
            val text = try {
                recognizer.recognize(read())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Falló el OCR: la hoja queda sin texto", e)
                null
            } catch (e: OutOfMemoryError) {
                // Imagen muy grande para este teléfono: mejor sin texto que perder el escaneo.
                Log.w(TAG, "Sin memoria para el OCR: la hoja queda sin texto", e)
                null
            }
            if (text == null) complete = false
            pages += PdfPage(read, text)
            texts += text?.plainText.orEmpty()
        }

        sources.forEachIndexed { i, source ->
            onProgress(SaveProgress.Page(page = i + 1, pageCount = sources.size))
            when (source) {
                is PageSource.Jpeg -> recognize(source.read)
                is PageSource.Pdf -> {
                    val own = if (source.file in ownPdfs) ownPdfs[source.file] else readOwnPdf(source.file).also { ownPdfs[source.file] = it }
                    if (own != null) {
                        val stored = own.getOrNull(source.index) ?: throw FileNotFoundException("Falta la hoja ${source.index + 1}")
                        val read = { ScanicoPdfReader.readImage(source.file, stored) }
                        val layer = stored.textLayer
                        if (layer == null) {
                            recognize(read)
                        } else {
                            pages += PdfPage(read, textLayer = layer)
                            texts += PdfBuilder.layerText(layer)
                        }
                    } else {
                        val image = File(work, "$i.jpg")
                        image.writeBytes(rasterizer.renderJpeg(source.file, source.index))
                        recognize { image.readBytes() }
                    }
                }
            }
        }
        return Prepared(pages, DocumentSearch.normalize(texts.joinToString("\n\n")), complete)
    }

    /** Las hojas si el PDF lo armó scanico; null si es un PDF de otro origen. */
    private fun readOwnPdf(file: File): List<StoredPage>? = try {
        ScanicoPdfReader.read(file)
    } catch (e: FileNotFoundException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val TAG = "DocumentRepository"
    }
}
