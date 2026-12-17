package com.bravobytes.scanico

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.Room
import com.bravobytes.scanico.data.ContentReader
import com.bravobytes.scanico.data.DocumentRepository
import com.bravobytes.scanico.data.db.ScanicoDatabase
import com.bravobytes.scanico.data.files.DocumentFiles
import com.bravobytes.scanico.data.ocr.MlKitTextRecognizer
import com.bravobytes.scanico.data.pdf.AndroidPdfRasterizer
import java.io.File
import java.io.FileNotFoundException

/** Crea una sola vez las dependencias de la app. */
class AppContainer(context: Context) {
    private val database = Room.databaseBuilder(context, ScanicoDatabase::class.java, "scanico.db").build()

    private val content = object : ContentReader {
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
    }

    val repository = DocumentRepository(
        dao = database.documentDao(),
        files = DocumentFiles(context.filesDir, context.cacheDir),
        content = content,
        recognizer = MlKitTextRecognizer(),
        rasterizer = AndroidPdfRasterizer(),
    )
}
