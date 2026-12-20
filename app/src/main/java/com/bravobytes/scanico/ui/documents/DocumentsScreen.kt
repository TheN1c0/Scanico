package com.bravobytes.scanico.ui.documents

import android.app.Activity
import android.os.Build
import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.ListItemDefaults
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.bravobytes.scanico.R
import com.bravobytes.scanico.data.DocumentNames
import com.bravobytes.scanico.data.DocumentSummary
import com.bravobytes.scanico.data.SaveProgress
import com.bravobytes.scanico.data.scanner.DocumentScanner
import com.bravobytes.scanico.data.word.WordBuilder
import com.bravobytes.scanico.ui.components.FileActionEffect
import com.bravobytes.scanico.ui.components.ImportButton
import com.bravobytes.scanico.ui.components.ImportPickers
import com.bravobytes.scanico.ui.components.NameDialog
import com.bravobytes.scanico.ui.navigation.EditorRoute
import com.bravobytes.scanico.ui.components.SavingProgress
import com.bravobytes.scanico.ui.components.rememberImportPickers
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Lista de documentos. [onOpenDocument] abre el visor. [onOpenEditor] abre la pantalla de hojas (unir, editar) desde un toque;
 * [onImport] la abre con los PDF o las fotos elegidos en el selector del sistema.
 * [externalMessage] es un mensaje que dejó esa pantalla al cerrarse.
 */
@Composable
fun DocumentsScreen(
    onOpenDocument: (id: String) -> Unit,
    onOpenEditor: (EditorRoute) -> Unit,
    onImport: (EditorRoute) -> Unit,
    externalMessage: Int?,
    onExternalMessageShown: () -> Unit,
    viewModel: DocumentsViewModel = viewModel(factory = DocumentsViewModel.Factory),
) {
    val documents by viewModel.documents.collectAsState()
    val results by viewModel.results.collectAsState()
    val query by viewModel.query.collectAsState()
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

    val pickers = rememberImportPickers(
        onPhotos = { uris -> onImport(EditorRoute(photoUris = uris.map { it.toString() })) },
        onPdfs = { uris -> onImport(EditorRoute(pdfUris = uris.map { it.toString() })) },
        onError = viewModel::onError,
    )

    // El selector del sistema crea el archivo donde la usuaria elija (Descargas, Drive, USB…):
    // no hace falta ningún permiso de almacenamiento.
    val exportLauncher = rememberLauncherForActivityResult(CreateDocument(PDF)) { viewModel.export(it) }

    fun export(doc: DocumentSummary) = try {
        exportLauncher.launch(viewModel.startExport(doc))
    } catch (_: ActivityNotFoundException) {
        viewModel.onError(R.string.error_no_file_picker)
    }

    val wordLauncher = rememberLauncherForActivityResult(CreateDocument(WordBuilder.MIME)) { viewModel.exportWord(it) }

    fun exportWord(doc: DocumentSummary) {
        val fileName = viewModel.startWordExport(doc) ?: return
        try {
            wordLauncher.launch(fileName)
        } catch (_: ActivityNotFoundException) {
            viewModel.onError(R.string.error_no_file_picker)
        }
    }

    fun startScan() {
        if (activity == null) return
        DocumentScanner.client.getStartScanIntent(activity)
            .addOnSuccessListener { scanLauncher.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { viewModel.onError(R.string.error_scanner_unavailable) }
    }

    externalMessage?.let { message ->
        LaunchedEffect(message) {
            viewModel.onError(message)
            onExternalMessageShown()
        }
    }

    // Con documentos seleccionados, "atrás" solo quita la selección.
    BackHandler(enabled = state.selected.isNotEmpty(), onBack = viewModel::clearSelection)

    state.message?.let { message ->
        LaunchedEffect(message) {
            snackbar.showSnackbar(context.getString(message))
            viewModel.messageShown()
        }
    }

    if (state.pendingPages.isNotEmpty()) {
        val defaultName = stringResource(R.string.default_document_name, remember { DocumentNames.timestamp(LocalDateTime.now()) })
        NameDialog(
            title = stringResource(R.string.name_dialog_title),
            initialName = state.pendingName ?: defaultName,
            onConfirm = viewModel::save,
            error = state.saveError?.let { stringResource(it) },
            onDiscard = if (state.saveError != null) viewModel::discardScan else null,
        )
    }

    state.renaming?.let { doc ->
        key(doc.id) { // al renombrar otro documento, el campo parte con su nombre
            NameDialog(
                title = stringResource(R.string.rename_dialog_title),
                initialName = doc.name,
                onConfirm = viewModel::rename,
                onDismiss = viewModel::cancelRename,
            )
        }
    }

    state.deleting?.let { doc ->
        AlertDialog(
            onDismissRequest = viewModel::cancelDelete,
            title = { Text(stringResource(R.string.delete_dialog_title)) },
            text = { Text(stringResource(R.string.delete_dialog_text, doc.name)) },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDelete) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = viewModel::cancelDelete) { Text(stringResource(R.string.cancel)) } },
        )
    }

    FileActionEffect(state.fileAction, onError = viewModel::onError, onHandled = viewModel::fileActionHandled)

    val list = documents
    val isEmpty = list != null && list.isEmpty()

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            // Con la lista vacía el botón está en el centro de la pantalla.
            if (state.saving == null && !isEmpty && state.selected.isEmpty()) {
                ExtendedFloatingActionButton(onClick = ::startScan) { Text(stringResource(R.string.scan)) }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.selected.isEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                ) {
                    Text(
                        stringResource(R.string.documents_title),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f),
                    )
                    if (!isEmpty) ImportButton(pickers, outlined = false)
                }
            } else {
                SelectionBar(
                    count = state.selected.size,
                    canMerge = state.saving == null,
                    onCancel = viewModel::clearSelection,
                    onMerge = {
                        onOpenEditor(EditorRoute(documentIds = state.selected))
                        viewModel.clearSelection()
                    },
                )
            }
            state.saving?.let { SavingProgress(it) }
            val found = results
            when {
                list == null || found == null -> Unit // cargando: un instante, sin parpadeo
                list.isEmpty() -> EmptyState(canScan = state.saving == null, onScan = ::startScan, pickers = pickers)
                else -> {
                    SearchField(query = query, onQueryChange = viewModel::search)
                    if (found.isEmpty()) NoResults(query) else DocumentList(
                        documents = found,
                        selected = state.selected,
                        onOpen = { doc -> if (state.selected.isEmpty()) onOpenDocument(doc.id) else viewModel.toggleSelection(doc.id) },
                        onSelect = { doc -> viewModel.toggleSelection(doc.id) },
                        onShare = viewModel::share,
                        canAct = state.saving == null,
                        onExport = ::export,
                        onExportWord = ::exportWord,
                        onSaveImages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) viewModel::saveToGallery else null,
                        onRecognize = viewModel::recognizeText,
                        onEditPages = { doc -> onOpenEditor(EditorRoute(documentIds = listOf(doc.id), replace = true)) },
                        onRename = viewModel::askRename,
                        onDelete = viewModel::askDelete,
                    )
                }
            }
        }
    }
}

/** Reemplaza al título mientras hay documentos seleccionados. Unir pide al menos dos. */
@Composable
private fun SelectionBar(count: Int, canMerge: Boolean, onCancel: () -> Unit, onMerge: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
    ) {
        IconButton(onClick = onCancel) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.cancel))
        }
        Text(
            pluralStringResource(R.plurals.selected_count, count, count),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f),
        )
        Button(onClick = onMerge, enabled = canMerge && count >= 2) { Text(stringResource(R.string.merge)) }
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text(stringResource(R.string.search_hint)) },
        singleLine = true,
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange(""); focus.clearFocus() }) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.search_clear))
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun NoResults(query: String) {
    Text(
        stringResource(R.string.search_no_results, query.trim()),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(32.dp),
    )
}

@Composable
private fun EmptyState(canScan: Boolean, onScan: () -> Unit, pickers: ImportPickers) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.no_documents), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.no_documents_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onScan, enabled = canScan, modifier = Modifier.padding(top = 8.dp)) {
            Text(stringResource(R.string.scan))
        }
        ImportButton(pickers, outlined = true, enabled = canScan)
    }
}

private const val PDF = "application/pdf"

@Composable
private fun DocumentList(
    documents: List<DocumentSummary>,
    selected: List<String>,
    /** false mientras se guarda: cambiar o borrar el documento que se está escribiendo lo dañaría. */
    canAct: Boolean,
    onOpen: (DocumentSummary) -> Unit,
    onSelect: (DocumentSummary) -> Unit,
    onShare: (DocumentSummary) -> Unit,
    onExport: (DocumentSummary) -> Unit,
    onExportWord: (DocumentSummary) -> Unit,
    /** null si este Android no permite guardar en la galería sin permisos (antes de Android 10). */
    onSaveImages: ((DocumentSummary) -> Unit)?,
    onRecognize: (DocumentSummary) -> Unit,
    onEditPages: (DocumentSummary) -> Unit,
    onRename: (DocumentSummary) -> Unit,
    onDelete: (DocumentSummary) -> Unit,
) {
    val dateFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    // Espacio abajo para que el botón Escanear no tape el último documento.
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        items(documents, key = { it.id }) { doc ->
            val date = Instant.ofEpochMilli(doc.createdAt).atZone(ZoneId.systemDefault()).format(dateFormat)
            ListItem(
                leadingContent = { Thumbnail(doc) },
                headlineContent = { Text(doc.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Column {
                        Text("$date · ${pluralStringResource(R.plurals.page_count, doc.pageCount, doc.pageCount)}")
                        if (!doc.hasText) Text(stringResource(R.string.text_missing))
                    }
                },
                trailingContent = {
                    // Mientras se selecciona, el menú no aparece: tocar solo marca o desmarca.
                    if (selected.isEmpty()) {
                        ActionsMenu(
                            enabled = canAct,
                            onRecognize = if (doc.hasText) null else ({ onRecognize(doc) }),
                            onShare = { onShare(doc) },
                            onExport = { onExport(doc) },
                            onExportWord = { onExportWord(doc) },
                            onSaveImages = onSaveImages?.let { save -> { save(doc) } },
                            onEditPages = { onEditPages(doc) },
                            onRename = { onRename(doc) },
                            onDelete = { onDelete(doc) },
                        )
                    }
                },
                colors = if (doc.id in selected) {
                    ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                } else {
                    ListItemDefaults.colors()
                },
                // Mantener presionado selecciona, para unir varios documentos.
                modifier = Modifier.combinedClickable(onClick = { onOpen(doc) }, onLongClick = { onSelect(doc) }),
            )
            HorizontalDivider(Modifier.padding(start = 88.dp))
        }
    }
}

@Composable
private fun ActionsMenu(
    enabled: Boolean,
    /** null si el documento ya tiene todo su texto. */
    onRecognize: (() -> Unit)?,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onExportWord: () -> Unit,
    onSaveImages: (() -> Unit)?,
    onEditPages: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, enabled = enabled) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.document_actions))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.share)) }, onClick = { expanded = false; onShare() })
            DropdownMenuItem(text = { Text(stringResource(R.string.export)) }, onClick = { expanded = false; onExport() })
            DropdownMenuItem(text = { Text(stringResource(R.string.export_word)) }, onClick = { expanded = false; onExportWord() })
            if (onSaveImages != null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.save_images)) }, onClick = { expanded = false; onSaveImages() })
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.edit_pages)) }, onClick = { expanded = false; onEditPages() })
            if (onRecognize != null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.recognize_text)) }, onClick = { expanded = false; onRecognize() })
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.rename)) }, onClick = { expanded = false; onRename() })
            DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = { expanded = false; onDelete() })
        }
    }
}

@Composable
private fun Thumbnail(doc: DocumentSummary) {
    val shape = RoundedCornerShape(4.dp)
    Box(
        Modifier
            .size(width = 56.dp, height = 72.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
    ) {
        AsyncImage(
            model = doc.thumbnail,
            contentDescription = null, // el nombre ya describe el documento
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
