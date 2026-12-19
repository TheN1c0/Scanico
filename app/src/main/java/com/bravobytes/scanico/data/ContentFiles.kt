package com.bravobytes.scanico.data

import android.net.Uri
import java.io.File

/** Archivos de otras apps o carpetas (escáner, selector de archivos), por su Uri. */
interface ContentFiles {
    fun read(uri: Uri): ByteArray
    fun copy(uri: Uri, target: File)
    /** Nombre del archivo que ve la usuaria (por ejemplo "Boleta.pdf"), si el proveedor lo informa. */
    fun displayName(uri: Uri): String?
    /** Escribe [source] en [target], reemplazando lo que tuviera. */
    fun write(source: File, target: Uri)
    /** Borra [target] si se puede (por ejemplo, un archivo recién creado que no se alcanzó a llenar). */
    fun delete(target: Uri)
}
