package com.bravobytes.scanico.ui.components

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.bravobytes.scanico.R

/** Abre los selectores del sistema. Ninguno necesita permisos: la app solo ve lo que se elige. */
class ImportPickers(val photos: () -> Unit, val pdf: () -> Unit)

/** [onPhotos] y [onPdfs] reciben lo elegido; no se llaman si se canceló. */
@Composable
fun rememberImportPickers(
    onPhotos: (List<Uri>) -> Unit,
    onPdfs: (List<Uri>) -> Unit,
    onError: (message: Int) -> Unit,
): ImportPickers {
    val photoLauncher = rememberLauncherForActivityResult(PickMultipleVisualMedia()) { if (it.isNotEmpty()) onPhotos(it) }
    val pdfLauncher = rememberLauncherForActivityResult(OpenMultipleDocuments()) { if (it.isNotEmpty()) onPdfs(it) }

    fun open(launch: () -> Unit) = try {
        launch()
    } catch (_: ActivityNotFoundException) {
        onError(R.string.error_no_file_picker)
    }
    return ImportPickers(
        // Ordenada: las hojas quedan en el orden en que se tocaron las fotos.
        photos = { open { photoLauncher.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly, isOrderedSelection = true)) } },
        pdf = { open { pdfLauncher.launch(arrayOf("application/pdf")) } },
    )
}

/** Botón "Importar" con un menú: fotos o PDF. */
@Composable
fun ImportButton(pickers: ImportPickers, outlined: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    Box(modifier, propagateMinConstraints = true) {
        if (outlined) {
            OutlinedButton(onClick = { open = true }, enabled = enabled) {
                Text(stringResource(R.string.import_label))
            }
        } else {
            TextButton(onClick = { open = true }, enabled = enabled) { Text(stringResource(R.string.import_label)) }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.import_photos)) },
                onClick = { open = false; pickers.photos() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.import_pdf)) },
                onClick = { open = false; pickers.pdf() },
            )
        }
    }
}
