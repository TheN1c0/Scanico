package com.bravobytes.scanico

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import androidx.room.Room
import com.bravobytes.scanico.data.AndroidPhotoConverter
import com.bravobytes.scanico.data.ContentFiles
import com.bravobytes.scanico.data.DocumentRepository
import com.bravobytes.scanico.data.Gallery
import com.bravobytes.scanico.data.db.ScanicoDatabase
import com.bravobytes.scanico.data.files.DocumentFiles
import com.bravobytes.scanico.data.ocr.MlKitTextRecognizer
import com.bravobytes.scanico.data.pdf.AndroidPdfRasterizer
import java.io.File
import java.io.FileNotFoundException

/** Crea una sola vez las dependencias de la app. */
class AppContainer(context: Context) {
    private val database = Room.databaseBuilder(context, ScanicoDatabase::class.java, "scanico.db").build()

    private val content = object : ContentFiles {
        private val resolver = context.contentResolver

        private fun open(uri: Uri) = resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())

        override fun read(uri: Uri): ByteArray = open(uri).use { it.readBytes() }

        override fun copy(uri: Uri, target: File) {
            open(uri).use { input -> target.outputStream().use { input.copyTo(it) } }
        }

        override fun displayName(uri: Uri): String? =
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }

        override fun write(source: File, target: Uri) {
            // "wt" vacía el archivo antes de escribir (si se elige uno existente, no quedan restos
            // del anterior). Algunos proveedores no aceptan "wt": ahí "w".
            val output = try {
                resolver.openOutputStream(target, "wt")
            } catch (e: IllegalArgumentException) {
                resolver.openOutputStream(target, "w")
            } catch (e: FileNotFoundException) {
                resolver.openOutputStream(target, "w")
            } ?: throw FileNotFoundException(target.toString())
            output.use { out -> source.inputStream().use { it.copyTo(out) } }
        }

        override fun delete(target: Uri) {
            try {
                DocumentsContract.deleteDocument(resolver, target)
            } catch (e: Exception) {
                Log.w("AppContainer", "No se pudo borrar $target", e)
            }
        }
    }

    val repository = DocumentRepository(
        dao = database.documentDao(),
        files = DocumentFiles(context.filesDir, context.cacheDir),
        content = content,
        recognizer = MlKitTextRecognizer(),
        rasterizer = AndroidPdfRasterizer(),
        photos = AndroidPhotoConverter(),
        gallery = Gallery(context.contentResolver),
    )
}
