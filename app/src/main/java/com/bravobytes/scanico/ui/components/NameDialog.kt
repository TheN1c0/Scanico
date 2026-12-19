package com.bravobytes.scanico.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.bravobytes.scanico.R
import com.bravobytes.scanico.data.DocumentNames

/**
 * Pide el nombre de un documento.
 * Sin [onDismiss] (después de escanear) no se puede cerrar tocando fuera ni con "atrás":
 * cerrar perdería el escaneo. Con [onDismiss] (renombrar) muestra "Cancelar".
 * Si el guardado falló, [error] dice por qué y [onDiscard] agrega un botón para descartar el escaneo.
 */
@Composable
fun NameDialog(
    title: String,
    initialName: String,
    onConfirm: (String) -> Unit,
    onDismiss: (() -> Unit)? = null,
    error: String? = null,
    onDiscard: (() -> Unit)? = null,
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    val cleaned = DocumentNames.clean(name)
    val cancellable = onDismiss != null

    AlertDialog(
        onDismissRequest = { onDismiss?.invoke() },
        properties = DialogProperties(dismissOnBackPress = cancellable, dismissOnClickOutside = cancellable),
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(DocumentNames.MAX_LENGTH) },
                    label = { Text(stringResource(R.string.name_label)) },
                    singleLine = true,
                    isError = cleaned == null,
                    supportingText = if (cleaned == null) {
                        { Text(stringResource(R.string.name_invalid)) }
                    } else null,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { cleaned?.let(onConfirm) }, enabled = cleaned != null) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = when {
            onDismiss != null -> {
                { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
            }
            onDiscard != null -> {
                {
                    TextButton(onClick = onDiscard) {
                        Text(stringResource(R.string.discard_scan), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            else -> null
        },
    )
}
