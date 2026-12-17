package com.bravobytes.scanico.data

import com.bravobytes.scanico.data.db.DocumentDao
import com.bravobytes.scanico.data.db.DocumentEntity
import com.bravobytes.scanico.data.files.DocumentFiles
import com.bravobytes.scanico.data.ocr.PageText
import com.bravobytes.scanico.data.ocr.TextLine
import com.bravobytes.scanico.data.ocr.TextRecognizer
import com.bravobytes.scanico.data.ocr.TextWord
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
    }

    /** JPEG mínimo en gris de 10x10: SOI, SOF0, EOI. */
    private val jpeg = listOf(0xFF, 0xD8, 0xFF, 0xC0, 0x00, 0x0B, 8, 0, 10, 0, 10, 1, 1, 0x11, 0, 0xFF, 0xD9)
        .map { it.toByte() }.toByteArray()

    private val noText = TextRecognizer { PageText(10, 10, emptyList()) }

    private fun repo(dao: DocumentDao, recognizer: TextRecognizer = noText) = DocumentRepository(
        dao,
        DocumentFiles(File(tmp.root, "files"), File(tmp.root, "cache")),
        readUri = { error("no usado") },
        recognizer = recognizer,
        clock = { 42L },
    )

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

        val copy = repo.fileToShare(doc)
        assertEquals("Documento 15-12-2026 14-30.pdf", copy.name)
        assertTrue(copy.path.startsWith(File(tmp.root, "cache/shared").path))
        assertEquals(doc.thumbnail.file.readBytes().toList(), copy.readBytes().toList())

        // Dos documentos con el mismo nombre no se pisan.
        assertNotEquals(copy, repo.fileToShare(doc))
    }

    @Test(expected = FileNotFoundException::class)
    fun fileToShareFailsIfPdfIsMissing() = runBlocking<Unit> {
        val repo = repo(FakeDao())
        repo.save("Perdido", listOf({ jpeg }))
        val doc = repo.documents.first().single()
        doc.thumbnail.file.delete()
        repo.fileToShare(doc)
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
            listOf(SaveProgress.Recognizing(1, 2), SaveProgress.Recognizing(2, 2), SaveProgress.Writing),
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
}
