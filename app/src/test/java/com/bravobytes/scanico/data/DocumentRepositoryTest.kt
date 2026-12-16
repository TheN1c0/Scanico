package com.bravobytes.scanico.data

import com.bravobytes.scanico.data.db.DocumentDao
import com.bravobytes.scanico.data.db.DocumentEntity
import com.bravobytes.scanico.data.files.DocumentFiles
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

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
    }

    /** JPEG mínimo en gris de 10x10: SOI, SOF0, EOI. */
    private val jpeg = listOf(0xFF, 0xD8, 0xFF, 0xC0, 0x00, 0x0B, 8, 0, 10, 0, 10, 1, 1, 0x11, 0, 0xFF, 0xD9)
        .map { it.toByte() }.toByteArray()

    private fun repo(dao: DocumentDao) = DocumentRepository(dao, DocumentFiles(tmp.root), readUri = { error("no usado") }, clock = { 42L })

    private fun docsDir() = File(tmp.root, "documents").listFiles().orEmpty().map { it.name }

    @Test
    fun saveWritesFileAndRow() = runBlocking {
        val dao = FakeDao()
        repo(dao).save("Factura", listOf({ jpeg }, { jpeg }))

        val row = dao.rows.single()
        assertEquals("Factura", row.name)
        assertEquals(2, row.pageCount)
        assertEquals(42L, row.createdAt)
        assertEquals(listOf("${row.id}.pdf"), docsDir())
        assertEquals(File(tmp.root, "documents/${row.id}.pdf").length(), row.sizeBytes)
    }

    @Test
    fun documentsPointToTheSavedFile() = runBlocking {
        val repo = repo(FakeDao())
        repo.save("Contrato", listOf({ jpeg }))

        val doc = repo.documents.first().single()
        assertEquals("Contrato", doc.name)
        assertEquals(1, doc.pageCount)
        assertEquals(File(tmp.root, "documents/${doc.id}.pdf"), doc.thumbnail.file)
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
        val dir = File(tmp.root, "documents").apply { mkdirs() }
        File(dir, "a.pdf.tmp").writeText("x")
        File(dir, "b.pdf").writeText("x")
        repo(FakeDao()).deleteLeftovers()
        assertEquals(listOf("b.pdf"), docsDir())
    }
}
