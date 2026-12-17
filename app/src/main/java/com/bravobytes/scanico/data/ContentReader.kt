package com.bravobytes.scanico.data

import android.net.Uri
import java.io.File

/** Acceso a archivos de otras apps (escáner, selector de archivos) por su Uri. */
interface ContentReader {
    fun read(uri: Uri): ByteArray
    fun copy(uri: Uri, target: File)
    /** Nombre del archivo que ve la usuaria (por ejemplo "Boleta.pdf"), si el proveedor lo informa. */
    fun displayName(uri: Uri): String?
}
