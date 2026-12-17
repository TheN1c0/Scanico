package com.bravobytes.scanico.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.bravobytes.scanico.R
import com.bravobytes.scanico.data.SaveProgress

/** Barra y texto con el avance de un guardado. */
@Composable
fun SavingProgress(progress: SaveProgress) {
    when (progress) {
        is SaveProgress.Page -> {
            // Avanza con cada hoja; el último tramo es escribir el PDF.
            LinearProgressIndicator(
                progress = { (progress.page - 1f) / progress.pageCount },
                modifier = Modifier.fillMaxWidth(),
            )
            ProgressText(stringResource(R.string.processing_page, progress.page, progress.pageCount))
        }
        SaveProgress.Writing -> {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            ProgressText(stringResource(R.string.saving))
        }
    }
}

@Composable
fun ProgressText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}
