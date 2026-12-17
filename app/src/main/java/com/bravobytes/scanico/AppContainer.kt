package com.bravobytes.scanico

import android.content.Context
import androidx.room.Room
import com.bravobytes.scanico.data.DocumentRepository
import com.bravobytes.scanico.data.db.ScanicoDatabase
import com.bravobytes.scanico.data.files.DocumentFiles
import com.bravobytes.scanico.data.ocr.MlKitTextRecognizer
import java.io.FileNotFoundException

/** Crea una sola vez las dependencias de la app. */
class AppContainer(context: Context) {
    private val database = Room.databaseBuilder(context, ScanicoDatabase::class.java, "scanico.db").build()

    val repository = DocumentRepository(
        dao = database.documentDao(),
        files = DocumentFiles(context.filesDir, context.cacheDir),
        readUri = { uri ->
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw FileNotFoundException(uri.toString())
        },
        recognizer = MlKitTextRecognizer(),
    )
}
