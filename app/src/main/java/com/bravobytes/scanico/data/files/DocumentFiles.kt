package com.bravobytes.scanico.data.files

import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.UUID

/**
 * Archivos de los documentos dentro del almacenamiento privado (root = filesDir).
 * Las copias para compartir van en cache/shared/, la única carpeta que ve el FileProvider.
 * cache/imports/ guarda los PDF y las fotos que se están importando y cache/work/ las hojas dibujadas al guardar.
 */
class DocumentFiles(private val root: File, private val cache: File) {
    private val documentsDir get() = File(root, DOCUMENTS_DIR)
    private val sharedDir get() = File(cache, SHARED_DIR)
    private val importsDir get() = File(cache, IMPORTS_DIR)
    private val workDir get() = File(cache, WORK_DIR)

    fun relativePath(id: String) = "$DOCUMENTS_DIR/$id.pdf"

    fun file(id: String) = File(root, relativePath(id))

    /**
     * Escribe en {id}.pdf.tmp y solo si todo salió bien lo renombra a {id}.pdf.
     * Si algo falla, no queda ningún archivo.
     */
    fun writeAtomically(id: String, write: (OutputStream) -> Unit): File {
        val target = file(id)
        val temp = File(target.path + TEMP_SUFFIX)
        try {
            documentsDir.mkdirs()
            FileOutputStream(temp).use { stream ->
                val buffered = stream.buffered()
                write(buffered)
                buffered.flush()
                stream.fd.sync()
            }
            if (!temp.renameTo(target)) throw IOException("No se pudo renombrar ${temp.name}")
            return target
        } catch (e: Throwable) {
            temp.delete()
            throw e
        }
    }

    /** Borra temporales que quedaron si la app se cerró a mitad de un guardado. */
    fun deleteTempFiles() {
        documentsDir.listFiles { f -> f.name.endsWith(TEMP_SUFFIX) }?.forEach { it.delete() }
    }

    /**
     * Copia el PDF a cache/shared/{carpeta única}/{fileName}, para que la otra app vea el nombre
     * del documento y no el id. La carpeta única evita choques entre documentos con el mismo nombre.
     */
    fun copyForSharing(id: String, fileName: String): File {
        val source = file(id)
        if (!source.exists()) throw FileNotFoundException(source.name)
        val target = File(File(sharedDir, UUID.randomUUID().toString()), fileName)
        return source.copyTo(target)
    }

    /** Las copias compartidas se borran al abrir la app: para entonces la otra app ya las leyó. */
    fun deleteSharedCopies() {
        sharedDir.deleteRecursively()
    }

    fun delete(id: String): Boolean = file(id).delete()

    /** Archivo nuevo en cache/imports/ para copiar ahí un PDF o una foto que eligió la usuaria. */
    fun newImportFile(extension: String = "pdf"): File = File(importsDir.apply { mkdirs() }, "${UUID.randomUUID()}.$extension")

    /** Carpeta temporal para un guardado; se borra al terminar, salga bien o mal. */
    inline fun <T> withWorkDir(block: (File) -> T): T {
        val dir = newWorkDir()
        try {
            return block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    fun newWorkDir(): File = File(workDir, UUID.randomUUID().toString()).apply { mkdirs() }

    /** Importaciones y hojas temporales que quedaron de una sesión anterior. */
    fun deleteCacheWork() {
        importsDir.deleteRecursively()
        workDir.deleteRecursively()
    }

    private companion object {
        const val DOCUMENTS_DIR = "documents"
        const val SHARED_DIR = "shared"
        const val IMPORTS_DIR = "imports"
        const val WORK_DIR = "work"
        const val TEMP_SUFFIX = ".tmp"
    }
}
