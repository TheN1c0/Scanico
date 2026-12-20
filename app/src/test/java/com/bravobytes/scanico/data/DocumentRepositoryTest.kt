package com.bravobytes.scanico.data

import com.bravobytes.scanico.data.db.DocumentDao
import com.bravobytes.scanico.data.db.DocumentEntity
import com.bravobytes.scanico.data.files.DocumentFiles
import com.bravobytes.scanico.data.ocr.PageText
import com.bravobytes.scanico.data.ocr.TextLine
import com.bravobytes.scanico.data.ocr.TextRecognizer
import com.bravobytes.scanico.data.ocr.TextWord
import com.bravobytes.scanico.data.pdf.PdfRasterizer
import android.net.Uri
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileNotFoundException

class DocumentRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakeDao(val failInsert: Boolean = false) : DocumentDao {
        val table = MutableStateFlow(emptyList<DocumentEntity>())
        val rows get() = table.value
        override suspend fun insert(document: DocumentEntity) {
            if (failInsert) error("disco lleno")
            table.value = listOf(document) + table.value
        }
        override fun observeAll(): Flow<List<DocumentEntity>> = table
        override suspend fun rename(id: String, name: String) {
            table.value = table.value.map { if (it.id == id) it.copy(name = name) else it }
        }
        override suspend fun delete(id: String) {
            table.value = table.value.filterNot { it.id == id }
        }
        override suspend fun get(id: String) = table.value.firstOrNull { it.id == id }
        override suspend fun updateContent(id: String, pageCount: Int, sizeBytes: Long, updatedAt: Long, hasText: Boolean, textContent: String) {
            table.value = table.value.map {
                if (it.id == id) it.copy(pageCount = pageCount, sizeBytes = sizeBytes, updatedAt = updatedAt, hasText = hasText, textContent = textContent) else it
            }
        }
    }

    /** "Dibuja" cualquier PDF externo como el JPEG de prueba y anota qué hojas dibujó. */
    private inner class FakeRasterizer(val pages: Int = 2) : PdfRasterizer {
        val rendered = mutableListOf<Int>()
        override suspend fun pageCount(file: File) = if (file.readText() == "con clave") throw SecurityException("clave") else pages
        override suspend fun renderJpeg(file: File, index: Int): ByteArray {
            rendered += index
            return jpeg
        }
    }

    private class FakeContent : ContentFiles {
        override fun read(uri: Uri): ByteArray = error("no usado")
        override fun copy(uri: Uri, target: File) = error("no usado")
        override fun displayName(uri: Uri): String? = error("no usado")
        override fun write(source: File, target: Uri) = error("no usado")
        override fun delete(target: Uri) = error("no usado")
    }

    /** JPEG mínimo en gris de 10x10: SOI, SOF0, EOI. */
    private val jpeg = listOf(0xFF, 0xD8, 0xFF, 0xC0, 0x00, 0x0B, 8, 0, 10, 0, 10, 1, 1, 0x11, 0, 0xFF, 0xD9)
        .map { it.toByte() }.toByteArray()

    private val noText = TextRecognizer { PageText(10, 10, emptyList()) }

    private fun repo(
        dao: DocumentDao,
        recognizer: TextRecognizer = noText,
        rasterizer: PdfRasterizer = FakeRasterizer(),
        photos: PhotoConverter = PhotoConverter { jpeg },
        clock: () -> Long = { 42L },
    ) = DocumentRepository(
        dao,
        DocumentFiles(File(tmp.root, "files"), File(tmp.root, "cache")),
        content = FakeContent(),
        recognizer = recognizer,
        rasterizer = rasterizer,
        photos = photos,
        gallery = Gallery(object : android.content.ContentResolver(null) {}),
        clock = clock,
    )

    /** OCR de prueba que devuelve "hoja N" (N cuenta las llamadas). */
    private class CountingRecognizer : TextRecognizer {
        var calls = 0
        override suspend fun recognize(jpeg: ByteArray): PageText {
            calls++
            return PageText(10, 10, listOf(TextLine(0f, 5f, listOf(TextWord("hoja", 0f, 2f), TextWord("$calls", 3f, 5f)))))
        }
    }

    private fun pageWith(vararg lines: String) =
        PageText(10, 10, lines.map { line -> TextLine(0f, 5f, line.split(" ").map { TextWord(it, 0f, 5f) }) })

    private fun docsDir() = File(tmp.root, "files/documents").listFiles().orEmpty().map { it.name }

    @Test
    fun saveWritesFileAndRow() = runBlocking {
        val dao = FakeDao()
        repo(dao).save("Factura", listOf({ jpeg }, { jpeg }))

        val row = dao.rows.single()
        assertEquals("Factura", row.name)
        assertEquals(2, row.pageCount)
        assertEquals(42L, row.createdAt)
        assertEquals(listOf("${row.id}.pdf"), docsDir())
        assertEquals(File(tmp.root, "files/documents/${row.id}.pdf").length(), row.sizeBytes)
    }

    @Test
    fun documentsPointToTheSavedFile() = runBlocking {
        val repo = repo(FakeDao())
        repo.save("Contrato", listOf({ jpeg }))

        val doc = repo.documents.first().single()
        assertEquals("Contrato", doc.name)
        assertEquals(1, doc.pageCount)
        assertEquals(File(tmp.root, "files/documents/${doc.id}.pdf"), doc.thumbnail.file)
        assertTrue(doc.thumbnail.file.exists())
        assertEquals(42L, doc.thumbnail.version)
    }

    @Test
    fun failedPdfLeavesNothing() = runBlocking {
        val dao = FakeDao()
        try {
            repo(dao).save("Roto", listOf({ jpeg }, { "no es jpeg".toByteArray() }))
            fail("debía fallar")
        } catch (_: IllegalArgumentException) {
        }
        assertTrue(dao.rows.isEmpty())
        assertTrue(docsDir().isEmpty())
    }

    @Test
    fun failedInsertLeavesNoFile() = runBlocking {
        try {
            repo(FakeDao(failInsert = true)).save("Sin fila", listOf({ jpeg }))
            fail("debía fallar")
        } catch (_: IllegalStateException) {
        }
        assertTrue(docsDir().isEmpty())
    }

    @Test
    fun deleteLeftoversRemovesOnlyTempFiles() = runBlocking {
        val dir = File(tmp.root, "files/documents").apply { mkdirs() }
        File(dir, "a.pdf.tmp").writeText("x")
        File(dir, "b.pdf").writeText("x")
        val shared = File(tmp.root, "cache/shared/x/Factura.pdf").apply { parentFile!!.mkdirs(); writeText("x") }
        repo(FakeDao()).deleteLeftovers()
        assertEquals(listOf("b.pdf"), docsDir())
        assertFalse(shared.exists())
    }

    @Test
    fun fileToShareCopiesWithDocumentName() = runBlocking {
        val repo = repo(FakeDao())
        repo.save("Documento 15-12-2026 14:30", listOf({ jpeg }))
        val doc = repo.documents.first().single()

        val copy = repo.fileToShare(doc.id, doc.name)
        assertEquals("Documento 15-12-2026 14-30.pdf", copy.name)
        assertTrue(copy.path.startsWith(File(tmp.root, "cache/shared").path))
        assertEquals(doc.thumbnail.file.readBytes().toList(), copy.readBytes().toList())

        // Dos documentos con el mismo nombre no se pisan.
        assertNotEquals(copy, repo.fileToShare(doc.id, doc.name))
    }

    @Test(expected = FileNotFoundException::class)
    fun fileToShareFailsIfPdfIsMissing() = runBlocking<Unit> {
        val repo = repo(FakeDao())
        repo.save("Perdido", listOf({ jpeg }))
        val doc = repo.documents.first().single()
        doc.thumbnail.file.delete()
        repo.fileToShare(doc.id, doc.name)
    }

    @Test
    fun renameChangesOnlyTheName() = runBlocking {
        val dao = FakeDao()
        val repo = repo(dao)
        repo.save("Viejo", listOf({ jpeg }))
        val before = dao.rows.single()

        repo.rename(before.id, "Nuevo")
        assertEquals(before.copy(name = "Nuevo"), dao.rows.single())
    }

    @Test
    fun saveStoresRecognizedTextForSearch() = runBlocking {
        val dao = FakeDao()
        val pages = listOf(pageWith("Boleta de LUZ", "Camión"), pageWith("Total \$12.990"))
        var call = 0
        val progress = mutableListOf<SaveProgress>()
        val withText = repo(dao, recognizer = { pages[call++] }).save("Boleta", listOf({ jpeg }, { jpeg }), progress::add)

        assertTrue(withText)
        val row = dao.rows.single()
        assertTrue(row.hasText)
        assertEquals("boleta de luz\ncamion\n\ntotal \$12.990", row.textContent)
        assertEquals(
            listOf(SaveProgress.Page(1, 2), SaveProgress.Page(2, 2), SaveProgress.Writing),
            progress,
        )
        val pdf = File(tmp.root, "files/documents/${row.id}.pdf").readText(Charsets.ISO_8859_1)
        assertTrue(pdf.contains("(LUZ ) Tj"))
    }

    @Test
    fun failedOcrStillSavesWithoutText() = runBlocking {
        val dao = FakeDao()
        val withText = repo(dao, recognizer = { error("sin modelo") }).save("Sin OCR", listOf({ jpeg }))

        assertFalse(withText)
        val row = dao.rows.single()
        assertFalse(row.hasText)
        assertEquals("", row.textContent)
        assertEquals(listOf("${row.id}.pdf"), docsDir())
    }

    @Test
    fun documentsCarrySearchableNameAndText() = runBlocking {
        val repo = repo(FakeDao(), recognizer = { pageWith("Señor García") })
        repo.save("Carta Ñuñoa", listOf({ jpeg }))

        assertEquals("carta nunoa\nsenor garcia", repo.documents.first().single().searchText)
    }

    @Test
    fun mergeCopiesTextOfOwnPagesWithoutOcr() = runBlocking {
        val dao = FakeDao()
        val ocr = CountingRecognizer()
        val repo = repo(dao, recognizer = ocr)
        repo.save("A", listOf({ jpeg }, { jpeg })) // hoja 1, hoja 2
        repo.save("B", listOf({ jpeg }))           // hoja 3
        val a = dao.rows.first { it.name == "A" }
        val b = dao.rows.first { it.name == "B" }
        assertEquals(3, ocr.calls)

        val pages = repo.documentPages(b.id).pages + repo.documentPages(a.id).pages.reversed()
        assertTrue(repo.saveNew("Unido", pages))

        assertEquals(3, ocr.calls) // el texto se copió, no se volvió a reconocer
        val merged = dao.rows.first { it.name == "Unido" }
        assertEquals(3, merged.pageCount)
        assertTrue(merged.hasText)
        assertEquals("hoja 3\n\nhoja 2\n\nhoja 1", merged.textContent)
        assertEquals(listOf("A", "B", "Unido").sorted(), dao.rows.map { it.name }.sorted())
    }

    @Test
    fun externalPdfIsRenderedAndRecognized() = runBlocking {
        val dao = FakeDao()
        val ocr = CountingRecognizer()
        val rasterizer = FakeRasterizer(pages = 2)
        val external = File(tmp.root, "descarga.pdf").apply { writeText("%PDF-1.7 de otra app") }

        repo(dao, recognizer = ocr, rasterizer = rasterizer).saveNew("Importado", listOf(PageSource.Pdf(external, 1), PageSource.Pdf(external, 0)))

        assertEquals(listOf(1, 0), rasterizer.rendered)
        assertEquals(2, ocr.calls)
        assertEquals("hoja 1\n\nhoja 2", dao.rows.single().textContent)
        assertTrue(File(tmp.root, "cache/work").listFiles().orEmpty().isEmpty()) // sin temporales
    }

    @Test
    fun oldPagesWithoutTextGetOcrWhenMerged() = runBlocking {
        val dao = FakeDao()
        val repo = repo(dao, recognizer = { error("sin OCR") })
        repo.save("Viejo", listOf({ jpeg }))
        assertFalse(dao.rows.single().hasText)

        val ocr = CountingRecognizer()
        repo(dao, recognizer = ocr).saveNew("Con texto", repo.documentPages(dao.rows.single().id).pages)
        assertEquals(1, ocr.calls)
        assertTrue(dao.rows.first { it.name == "Con texto" }.hasText)
    }

    @Test
    fun recognizeTextRetriesOnlyThePagesWithoutText() = runBlocking {
        val dao = FakeDao()
        var calls = 0
        repo(dao, recognizer = { if (++calls == 2) error("falló") else pageWith("primera") })
            .save("Doc", listOf({ jpeg }, { jpeg }))
        val before = dao.rows.single()
        assertFalse(before.hasText)

        val retry = CountingRecognizer()
        assertTrue(repo(dao, recognizer = retry).recognizeText(before.id))

        assertEquals(1, retry.calls)
        val after = dao.rows.single()
        assertTrue(after.hasText)
        assertEquals("primera\n\nhoja 1", after.textContent)
        assertEquals(before.id, after.id)
        assertEquals(listOf("${before.id}.pdf"), docsDir())
    }

    @Test
    fun outOfMemoryInOcrStillSaves() = runBlocking {
        val dao = FakeDao()
        assertFalse(repo(dao, recognizer = { throw OutOfMemoryError() }).save("Grande", listOf({ jpeg })))
        assertFalse(dao.rows.single().hasText)
    }

    @Test
    fun expiredPermissionIsNotReportedAsPassword() = runBlocking {
        try {
            repo(FakeDao()).importPdf("a.pdf") { throw SecurityException("permiso caducado") }
            fail("debía fallar")
        } catch (_: java.io.IOException) {
        }
    }

    @Test
    fun missingExportTargetIsNotReportedAsMissingDocument() = runBlocking {
        val dao = FakeDao()
        val repo = repo(dao)
        repo.save("Boleta", listOf({ jpeg }))
        try {
            repo.export(dao.rows.single().id, write = { throw FileNotFoundException("destino") }, discard = {})
            fail("debía fallar")
        } catch (e: java.io.IOException) {
            assertFalse(e is FileNotFoundException)
        }
    }

    @Test
    fun replacePagesReordersAndKeepsIdentity() = runBlocking {
        val dao = FakeDao()
        var now = 42L
        val repo = repo(dao, recognizer = CountingRecognizer(), clock = { now })
        repo.save("Doc", listOf({ jpeg }, { jpeg }))
        val before = dao.rows.single()

        now = 99L
        val pages = repo.documentPages(before.id).pages
        repo.replacePages(before.id, pages.reversed() + pages.first())

        val after = dao.rows.single()
        assertEquals(before.id, after.id)
        assertEquals("Doc", after.name)
        assertEquals(42L, after.createdAt)
        assertEquals(99L, after.updatedAt)
        assertEquals(3, after.pageCount)
        assertEquals("hoja 2\n\nhoja 1\n\nhoja 1", after.textContent)
        assertEquals(listOf("${before.id}.pdf"), docsDir())
    }

    @Test
    fun failedReplaceLeavesDocumentUntouched() = runBlocking {
        val dao = FakeDao()
        val repo = repo(dao)
        repo.save("Doc", listOf({ jpeg }))
        val row = dao.rows.single()
        val file = File(tmp.root, "files/documents/${row.id}.pdf")
        val bytes = file.readBytes().toList()

        try {
            repo.replacePages(row.id, listOf(PageSource.Jpeg("roto") { "no es jpeg".toByteArray() }))
            fail("debía fallar")
        } catch (_: IllegalArgumentException) {
        }
        assertEquals(row, dao.rows.single())
        assertEquals(bytes, file.readBytes().toList())
        assertEquals(listOf("${row.id}.pdf"), docsDir())
    }

    @Test
    fun importCopiesPdfAndCountsPages() = runBlocking {
        val repo = repo(FakeDao(), rasterizer = FakeRasterizer(pages = 3))
        val pdf = repo.importPdf("Boleta.pdf") { it.writeText("pdf") }
        assertEquals("Boleta", pdf.name)
        assertEquals(listOf(0, 1, 2), pdf.pages.map { it.index })
        assertEquals("pdf", pdf.pages.first().file.readText())

        try {
            repo.importPdf("Clave.pdf") { it.writeText("con clave") }
            fail("debía fallar")
        } catch (_: SecurityException) {
        }
        assertEquals(1, File(tmp.root, "cache/imports").listFiles()!!.size) // la copia fallida se borró
    }

    @Test
    fun importedPhotoBecomesAJpegPage() = runBlocking {
        val dao = FakeDao()
        val repo = repo(dao, recognizer = CountingRecognizer(), photos = { if (it.readText() == "png") jpeg else error("otro archivo") })

        val photo = repo.importPhoto { it.writeText("png") }
        assertEquals(listOf(photo), File(tmp.root, "cache/imports").listFiles()!!.toList()) // sin la copia original
        repo.saveNew("Fotos", listOf(PageSource.Jpeg(photo.path) { photo.readBytes() }))

        assertEquals(1, dao.rows.single().pageCount)
        assertEquals("hoja 1", dao.rows.single().textContent)
    }

    @Test
    fun unreadablePhotoLeavesNothing() {
        for (failure in listOf(java.io.IOException("dañada"), OutOfMemoryError())) {
            try {
                repo(FakeDao(), photos = { throw failure }).importPhoto { it.writeText("x") }
                fail("debía fallar")
            } catch (_: java.io.IOException) {
            }
            assertTrue(File(tmp.root, "cache/imports").listFiles()!!.isEmpty())
        }
    }

    @Test
    fun deleteRemovesRowAndFile() = runBlocking {
        val dao = FakeDao()
        val repo = repo(dao)
        repo.save("Borrar", listOf({ jpeg }))
        repo.save("Conservar", listOf({ jpeg }))
        val target = dao.rows.first { it.name == "Borrar" }

        repo.delete(target.id)
        assertEquals(listOf("Conservar"), dao.rows.map { it.name })
        assertEquals(listOf("${dao.rows.single().id}.pdf"), docsDir())
    }

    @Test
    fun exportWritesAnIdenticalCopy() = runBlocking {
        val dao = FakeDao()
        val repo = repo(dao)
        repo.save("Boleta", listOf({ jpeg }))
        val id = dao.rows.single().id
        var written: ByteArray? = null
        var discarded = false

        repo.export(id, write = { written = it.readBytes() }, discard = { discarded = true })

        assertTrue(File(tmp.root, "files/documents/$id.pdf").readBytes().contentEquals(written))
        assertTrue(!discarded)
    }

    @Test
    fun failedExportDiscardsTheTarget() = runBlocking {
        val dao = FakeDao()
        val repo = repo(dao)
        repo.save("Boleta", listOf({ jpeg }))
        var discarded = false
        try {
            repo.export(dao.rows.single().id, write = { throw java.io.IOException("sin espacio") }, discard = { discarded = true })
            fail("debía fallar")
        } catch (_: java.io.IOException) {
        }
        assertTrue(discarded)
    }

    @Test
    fun exportImagesCopiesEachPageInOrder() = runBlocking {
        val dao = FakeDao()
        val repo = repo(dao)
        val other = jpeg.copyOf().also { it[8] = 20 } // misma estructura, otra altura
        repo.save("Boleta 1/2", listOf({ jpeg }, { other }))
        val saved = mutableListOf<Pair<String, List<Byte>>>()
        val progress = mutableListOf<SaveProgress>()

        repo.exportImages(dao.rows.single().id, { name, bytes -> saved += name to bytes.toList() }, { fail("no debía borrar") }, progress::add)

        assertEquals(listOf("Boleta 1-2 - 1.jpg" to jpeg.toList(), "Boleta 1-2 - 2.jpg" to other.toList()), saved)
        assertEquals(listOf<SaveProgress>(SaveProgress.Page(1, 2), SaveProgress.Page(2, 2)), progress)
    }

    @Test
    fun failedExportImagesDiscardsTheSavedOnes() = runBlocking {
        val dao = FakeDao()
        val repo = repo(dao)
        repo.save("Boleta", listOf({ jpeg }, { jpeg }, { jpeg }))
        val discarded = mutableListOf<String>()
        try {
            repo.exportImages(
                dao.rows.single().id,
                save = { name, _ -> if (name.endsWith("3.jpg")) throw FileNotFoundException("galería") else name },
                discard = { discarded += it },
            )
            fail("debía fallar")
        } catch (e: java.io.IOException) {
            assertFalse(e is FileNotFoundException) // no confundir con un documento perdido
        }
        assertEquals(listOf("Boleta - 1.jpg", "Boleta - 2.jpg"), discarded)
    }

    @Test
    fun exportWordWritesTheRecognizedText() = runBlocking {
        val dao = FakeDao()
        var call = 0
        val texts = listOf(pageWith("Señor García", "R&D <1>"), PageText(10, 10, emptyList()), pageWith("Última"))
        val repo = repo(dao, recognizer = { texts[call++] })
        repo.save("Carta", listOf({ jpeg }, { jpeg }, { jpeg }))
        var xml = ""

        repo.exportWord(dao.rows.single().id, write = { file ->
            xml = java.util.zip.ZipFile(file).use { zip -> zip.getInputStream(zip.getEntry("word/document.xml")).readBytes().decodeToString() }
        }, discard = { fail("no debía borrar") })

        assertTrue(xml, xml.contains("Señor García"))
        assertTrue(xml, xml.contains("R&amp;D &lt;1&gt;"))
        assertEquals(2, Regex("pageBreakBefore").findAll(xml).count()) // la hoja sin texto también cuenta
        assertTrue(File(tmp.root, "cache/work").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun exportOfMissingFileDiscardsTheTarget() {
        var discarded = false
        try {
            repo(FakeDao()).export("no-existe", write = { fail("no debía escribir") }, discard = { discarded = true })
            fail("debía fallar")
        } catch (_: java.io.FileNotFoundException) {
        }
        assertTrue(discarded)
    }
}
