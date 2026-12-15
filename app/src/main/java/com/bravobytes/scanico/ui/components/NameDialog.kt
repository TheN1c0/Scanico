package com.bravobytes.scanico.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import com.bravobytes.scanico.R
import com.bravobytes.scanico.data.DocumentNames

/** Pide el nombre del documento. No se cierra tocando fuera ni con "atrás": cerrar perdería el escaneo. */
@Composable
fun NameDialog(initialName: String, onConfirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    val cleaned = DocumentNames.clean(name)

    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.name_dialog_title)) },
        text = {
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
        },
        confirmButton = {
            TextButton(onClick = { cleaned?.let(onConfirm) }, enabled = cleaned != null) {
                Text(stringResource(R.string.save))
            }
        },
    )
}
