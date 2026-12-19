package com.bravobytes.scanico.ui.editor

import android.app.Activity
import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.flow.first
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.bravobytes.scanico.R
import com.bravobytes.scanico.data.DocumentNames
import com.bravobytes.scanico.data.scanner.DocumentScanner
import com.bravobytes.scanico.ui.components.NameDialog
import com.bravobytes.scanico.ui.components.ProgressText
import com.bravobytes.scanico.ui.components.SavingProgress
import java.time.LocalDateTime

/** Hojas de un documento en armado: cambiarlas de orden, agregar escaneadas o de un PDF, y guardar. */
@Composable
fun EditorScreen(
    onClose: (message: Int?) -> Unit,
    viewModel: EditorViewModel = viewModel(factory = EditorViewModel.Factory),
) {
    val state by viewModel.state.collectAsState()
    val activity = LocalActivity.current
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val busy = state.saving != null

    val scanLauncher = rememberLauncherForActivityResult(StartIntentSenderForResult()) { result ->
        when (result.resultCode) {
            Activity.RESULT_OK -> {
                val pages = DocumentScanner.pages(result.data)
                if (pages.isEmpty()) viewModel.onError(R.string.error_scan_failed) else viewModel.addScanned(pages)
            }
            Activity.RESULT_CANCELED -> Unit
            else -> viewModel.onError(R.string.error_scan_failed)
        }
    }
    val pdfLauncher = rememberLauncherForActivityResult(OpenMultipleDocuments()) { viewModel.addPdfs(it) }

    fun addPdf() = try {
        pdfLauncher.launch(arrayOf(PDF))
    } catch (_: ActivityNotFoundException) {
        viewModel.onError(R.string.error_no_file_picker)
    }

    fun startScan() {
        if (activity == null) return
        DocumentScanner.client.getStartScanIntent(activity)
            .addOnSuccessListener { scanLauncher.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { viewModel.onError(R.string.error_scanner_unavailable) }
    }

    // Mientras guarda, "atrás" no hace nada: cerrar cancelaría el guardado.
    BackHandler(enabled = busy) {}

    // Cerrar solo con la pantalla activa: si el guardado termina con la app en segundo plano,
    // se espera a que vuelva (antes el cierre se descartaba y el editor quedaba abierto).
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    state.closed?.let { closed ->
        LaunchedEffect(closed) {
            lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
            onClose(closed.message)
        }
    }

    state.message?.let { message ->
        LaunchedEffect(message) {
            snackbar.showSnackbar(context.getString(message))
            viewModel.messageShown()
        }
    }

    if (state.naming) {
        val defaultName = state.suggestedName ?: stringResource(
            R.string.default_document_name,
            remember { DocumentNames.timestamp(LocalDateTime.now()) },
        )
        NameDialog(
            title = stringResource(R.string.name_dialog_title),
            initialName = defaultName,
            onConfirm = viewModel::confirmName,
            onDismiss = viewModel::cancelName,
        )
    }

    val title = when (viewModel.mode) {
        EditorMode.EditPages -> R.string.editor_title_edit
        EditorMode.Merge -> R.string.editor_title_merge
        EditorMode.New -> R.string.editor_title_new
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
                IconButton(onClick = { onClose(null) }, enabled = !busy) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
                }
                Text(stringResource(title), style = MaterialTheme.typography.headlineSmall)
            }

            when {
                state.saving != null -> SavingProgress(state.saving!!)
                state.loading -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    ProgressText(stringResource(R.string.opening_pdf))
                }
            }

            Box(Modifier.weight(1f)) {
                if (state.pages.isEmpty() && !state.loading) {
                    Text(
                        stringResource(R.string.editor_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                    )
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 112.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(state.pages, key = { _, page -> page.key }) { index, page ->
                        PageCell(
                            number = index + 1,
                            page = page,
                            canMoveBefore = !busy && index > 0,
                            canMoveAfter = !busy && index < state.pages.lastIndex,
                            onMove = { delta -> viewModel.move(index, delta) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }

            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = ::startScan, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.scan))
                    }
                    OutlinedButton(
                        onClick = ::addPdf,
                        enabled = !busy && !state.loading,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.add_pdf))
                    }
                }
                Button(
                    onClick = viewModel::save,
                    enabled = !busy && !state.loading && state.pages.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.save))
                }
            }
        }
    }
}

private const val PDF = "application/pdf"

@Composable
private fun PageCell(
    number: Int,
    page: EditorPage,
    canMoveBefore: Boolean,
    canMoveAfter: Boolean,
    onMove: (delta: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(4.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(A4_RATIO)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        ) {
            AsyncImage(
                model = page.thumbnail,
                contentDescription = stringResource(R.string.page_number, number),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onMove(-1) }, enabled = canMoveBefore, modifier = Modifier.size(40.dp)) {
                Icon(painterResource(R.drawable.ic_chevron_left), contentDescription = stringResource(R.string.move_before))
            }
            Text("$number", style = MaterialTheme.typography.labelLarge)
            IconButton(onClick = { onMove(1) }, enabled = canMoveAfter, modifier = Modifier.size(40.dp)) {
                Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = stringResource(R.string.move_after))
            }
        }
    }
}

/** Proporción ancho/alto de una hoja A4: las miniaturas se ven ordenadas aunque las hojas varíen. */
private const val A4_RATIO = 0.707f
