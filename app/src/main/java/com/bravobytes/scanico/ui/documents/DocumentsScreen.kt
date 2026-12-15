package com.bravobytes.scanico.ui.documents

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.bravobytes.scanico.R
import com.bravobytes.scanico.data.DocumentNames
import com.bravobytes.scanico.data.scanner.DocumentScanner
import com.bravobytes.scanico.ui.components.NameDialog
import java.time.LocalDateTime

@Composable
fun DocumentsScreen(viewModel: DocumentsViewModel = viewModel(factory = DocumentsViewModel.Factory)) {
    val count by viewModel.documentCount.collectAsState()
    val state by viewModel.state.collectAsState()
    val activity = LocalActivity.current
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    val scanLauncher = rememberLauncherForActivityResult(StartIntentSenderForResult()) { result ->
        when (result.resultCode) {
            Activity.RESULT_OK -> {
                val pages = DocumentScanner.pages(result.data)
                if (pages.isEmpty()) viewModel.onError(R.string.error_scan_failed) else viewModel.onScanned(pages)
            }
            Activity.RESULT_CANCELED -> Unit // la usuaria canceló: solo volver
            else -> viewModel.onError(R.string.error_scan_failed)
        }
    }

    fun startScan() {
        if (activity == null) return
        DocumentScanner.client.getStartScanIntent(activity)
            .addOnSuccessListener { scanLauncher.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { viewModel.onError(R.string.error_scanner_unavailable) }
    }

    state.message?.let { message ->
        LaunchedEffect(message) {
            snackbar.showSnackbar(context.getString(message))
            viewModel.messageShown()
        }
    }

    if (state.pendingPages.isNotEmpty()) {
        val defaultName = stringResource(R.string.default_document_name, remember { DocumentNames.timestamp(LocalDateTime.now()) })
        NameDialog(initialName = defaultName, onConfirm = viewModel::save)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (!state.saving) {
                ExtendedFloatingActionButton(onClick = ::startScan) { Text(stringResource(R.string.scan)) }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (state.saving) {
                CircularProgressIndicator()
                Text(stringResource(R.string.saving))
            } else {
                // Temporal (etapa 1): solo confirma que el guardado persiste. La lista llega en la etapa 2.
                val text = if (count == 0) stringResource(R.string.no_documents)
                else pluralStringResource(R.plurals.documents_saved, count, count)
                Text(text, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
