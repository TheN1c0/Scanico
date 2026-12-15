package com.bravobytes.scanico.data.files

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/** Archivos de los documentos dentro del almacenamiento privado (root = filesDir). */
class DocumentFiles(private val root: File) {
    private val documentsDir get() = File(root, DOCUMENTS_DIR)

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

    private companion object {
        const val DOCUMENTS_DIR = "documents"
        const val TEMP_SUFFIX = ".tmp"
    }
}
