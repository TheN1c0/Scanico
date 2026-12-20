package com.bravobytes.scanico.ui.components

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.bravobytes.scanico.R
import java.io.File

/** Una copia de un documento lista para compartirla ([share]) o abrirla con otra app. */
data class FileAction(val file: File, val share: Boolean)

/** Lanza [action] una vez, cuando aparece. */
@Composable
fun FileActionEffect(action: FileAction?, onError: (Int) -> Unit, onHandled: () -> Unit) {
    val context = LocalContext.current
    if (action == null) return
    LaunchedEffect(action) {
        try {
            context.startActivity(fileIntent(context, action))
        } catch (_: ActivityNotFoundException) {
            onError(R.string.error_no_pdf_app)
        }
        onHandled()
    }
}

/** Abrir con el visor de PDF del teléfono, o compartir con el selector del sistema. */
private fun fileIntent(context: Context, action: FileAction): Intent {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", action.file)
    return if (action.share) {
        val send = Intent(Intent.ACTION_SEND)
            .setType(PDF)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(action.file.name, uri) // muestra el nombre en el selector
        Intent.createChooser(send, context.getString(R.string.share_title))
    } else {
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, PDF)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

private const val PDF = "application/pdf"
