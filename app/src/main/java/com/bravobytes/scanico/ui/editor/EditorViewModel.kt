package com.bravobytes.scanico.ui.editor

import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.toRoute
import com.bravobytes.scanico.R
import com.bravobytes.scanico.ScanicoApp
import com.bravobytes.scanico.data.DocumentRepository
import com.bravobytes.scanico.data.ImportedPdf
import com.bravobytes.scanico.data.PageSource
import com.bravobytes.scanico.data.SaveProgress
import com.bravobytes.scanico.data.pdf.PdfThumbnail
import com.bravobytes.scanico.ui.components.isNoSpace
import com.bravobytes.scanico.ui.navigation.EditorRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

/** Una hoja en pantalla. [key] es estable al moverla, para que la grilla anime el cambio. */
data class EditorPage(val key: Long, val source: PageSource, val thumbnail: Any)

enum class EditorMode { EditPages, Merge, New }

data class EditorUiState(
    val pages: List<EditorPage> = emptyList(),
    /** Abriendo documentos, PDF o fotos. */
    val loading: Boolean = true,
    /** Avance del guardado; null si no se está guardando. */
    val saving: SaveProgress? = null,
    /** Diálogo de nombre abierto (solo documentos nuevos). */
    val naming: Boolean = false,
    /** Nombre propuesto en el diálogo; null usa "Documento" + fecha. */
    val suggestedName: String? = null,
    @StringRes val message: Int? = null,
    /** La pantalla terminó: cerrarla y mostrar este mensaje en la lista. */
    val closed: Closed? = null,
)

data class Closed(@StringRes val message: Int?)

/**
 * Hojas de un documento en armado: unir documentos, importar PDF o fotos, o editar las hojas de uno.
 * Nada se guarda hasta tocar Guardar; los documentos de origen no se tocan (salvo al editar, que reemplaza).
 */
class EditorViewModel(private val route: EditorRoute, private val repository: DocumentRepository) : ViewModel() {
    val mode = when {
        route.replace -> EditorMode.EditPages
        route.documentIds.size >= 2 -> EditorMode.Merge
        else -> EditorMode.New
    }

    private val _state = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    private var nextKey = 0L

    init {
        viewModelScope.launch {
            for (id in route.documentIds) {
                try {
                    val document = repository.documentPages(id)
                    append(document.pages.map { toEditorPage(it) })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "No se pudo abrir el documento $id", e)
                    if (mode == EditorMode.EditPages) {
                        _state.update { it.copy(closed = Closed(R.string.error_file_missing)) }
                        return@launch
                    }
                    _state.update { it.copy(message = R.string.error_file_missing) }
                }
            }
            val imported = importAll(route.pdfUris.map(Uri::parse))
            importPhotos(route.photoUris.map(Uri::parse))
            // Un solo PDF importado: su nombre de archivo es mejor sugerencia que la fecha.
            val suggested = imported.singleOrNull()?.name?.takeIf { route.documentIds.isEmpty() }
            _state.update { it.copy(loading = false, suggestedName = suggested) }
        }
    }

    fun addScanned(uris: List<Uri>) {
        append(repository.scannedPages(uris).zip(uris) { source, uri -> EditorPage(nextKey++, source, uri) })
    }

    fun addPdfs(uris: List<Uri>) = load { importAll(uris) }

    fun addPhotos(uris: List<Uri>) = load { importPhotos(uris) }

    private fun load(import: suspend () -> Unit) {
        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            import()
            _state.update { it.copy(loading = false) }
        }
    }

    /** Agrega cada foto como una hoja, en orden. Las que no se puedan leer se saltan, con aviso. */
    private suspend fun importPhotos(uris: List<Uri>) {
        for (uri in uris) {
            try {
                val photo = repository.importPhoto(uri)
                append(listOf(EditorPage(nextKey++, PageSource.Jpeg(photo.path) { photo.readBytes() }, photo)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo abrir la foto", e)
                onError(if (e.isNoSpace()) R.string.error_no_space else R.string.error_photo_unreadable)
            }
        }
    }

    /** Importa cada PDF y agrega sus hojas al final. Devuelve los que se pudieron abrir. */
    private suspend fun importAll(uris: List<Uri>): List<ImportedPdf> = uris.mapNotNull { uri ->
        try {
            val pdf = repository.importPdf(uri)
            append(pdf.pages.map { toEditorPage(it) })
            pdf
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            Log.e(TAG, "PDF con contraseña", e)
            onError(R.string.error_pdf_protected)
            null
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo abrir el PDF", e)
            onError(if (e.isNoSpace()) R.string.error_no_space else R.string.error_pdf_unreadable)
            null
        }
    }

    private suspend fun toEditorPage(source: PageSource.Pdf): EditorPage {
        // La fecha del archivo cambia si se reemplaza: la caché de miniaturas no muestra una hoja vieja.
        val version = withContext(Dispatchers.IO) { source.file.lastModified() }
        return EditorPage(nextKey++, source, PdfThumbnail(source.file, version, source.index))
    }

    private fun append(pages: List<EditorPage>) = _state.update { it.copy(pages = it.pages + pages) }

    /** Mueve la hoja [index] una posición antes ([delta] = -1) o después (+1). */
    fun move(index: Int, delta: Int) = _state.update { state ->
        val target = index + delta
        if (index !in state.pages.indices || target !in state.pages.indices) return@update state
        val pages = state.pages.toMutableList()
        pages.add(target, pages.removeAt(index))
        state.copy(pages = pages)
    }

    fun onError(@StringRes message: Int) = _state.update { it.copy(message = message) }

    fun messageShown() = _state.update { it.copy(message = null) }

    fun save() {
        val state = _state.value
        if (state.pages.isEmpty() || state.loading || state.saving != null) return
        if (mode == EditorMode.EditPages) write(name = null) else _state.update { it.copy(naming = true) }
    }

    fun cancelName() = _state.update { it.copy(naming = false) }

    fun confirmName(name: String) {
        _state.update { it.copy(naming = false) }
        write(name)
    }

    private fun write(name: String?) {
        val sources = _state.value.pages.map { it.source }
        _state.update { it.copy(saving = SaveProgress.Writing) }
        viewModelScope.launch {
            try {
                val onProgress = { progress: SaveProgress -> _state.update { it.copy(saving = progress) } }
                val withText = if (name == null) {
                    repository.replacePages(route.documentIds.single(), sources, onProgress)
                } else {
                    repository.saveNew(name, sources, onProgress)
                }
                val message = if (withText) R.string.saved else R.string.saved_without_text
                _state.update { it.copy(saving = null, closed = Closed(message)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: FileNotFoundException) {
                Log.e(TAG, "Falta un archivo", e)
                _state.update { it.copy(saving = null, message = if (e.isNoSpace()) R.string.error_no_space else R.string.error_file_missing) }
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo guardar", e)
                _state.update { it.copy(saving = null, message = if (e.isNoSpace()) R.string.error_no_space else R.string.error_save_failed) }
            }
        }
    }

    companion object {
        private const val TAG = "EditorViewModel"

        val Factory = viewModelFactory {
            initializer {
                EditorViewModel(
                    route = createSavedStateHandle().toRoute<EditorRoute>(),
                    repository = (this[APPLICATION_KEY] as ScanicoApp).container.repository,
                )
            }
        }
    }
}
