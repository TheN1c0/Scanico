package com.bravobytes.scanico.data

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import java.io.IOException

/**
 * Guarda imágenes en la galería del teléfono, en el álbum "scanico".
 * Desde Android 10 no hace falta ningún permiso; antes sí, por eso ahí no se ofrece.
 */
class Gallery(private val resolver: ContentResolver) {
    /** La imagen aparece en la galería solo cuando está completa. Si el nombre ya existe, Android agrega "(1)". */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun save(fileName: String, jpeg: ByteArray): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: throw IOException("La galería no aceptó la imagen")
        try {
            val output = resolver.openOutputStream(uri) ?: throw IOException("No se pudo escribir en la galería")
            output.use { it.write(jpeg) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Throwable) {
            delete(uri)
            throw e
        }
    }

    fun delete(uri: Uri) {
        try {
            resolver.delete(uri, null, null)
        } catch (e: Exception) {
            Log.w("Gallery", "No se pudo borrar $uri", e)
        }
    }

    private companion object {
        const val ALBUM = "scanico"
    }
}
