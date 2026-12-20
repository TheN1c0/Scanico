package com.bravobytes.scanico.ui.documents

import android.net.Uri
import android.util.Log
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.bravobytes.scanico.R
import com.bravobytes.scanico.ScanicoApp
import com.bravobytes.scanico.data.DocumentNames
import com.bravobytes.scanico.data.DocumentRepository
import com.bravobytes.scanico.data.DocumentSearch
import com.bravobytes.scanico.data.DocumentSummary
import com.bravobytes.scanico.data.SaveProgress
import com.bravobytes.scanico.ui.components.FileAction
import com.bravobytes.scanico.ui.components.isNoSpace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.FileNotFoundException

data class DocumentsUiState(
    /** Páginas escaneadas que esperan nombre. Mientras no esté vacía se muestra el diálogo. */
    val pendingPages: List<Uri> = emptyList(),
    /** Por qué falló el guardado de [pendingPages]; se muestra en el diálogo, que permite descartarlas. */
    @StringRes val saveError: Int? = null,
    /** Nombre que se había escrito antes de que fallara el guardado. */
    val pendingName: String? = null,
    /** Avance del guardado en curso; null si no se está guardando. */
    val saving: SaveProgress? = null,
    @StringRes val message: Int? = null,
    /** Documento con el diálogo de renombrar abierto. */
    val renaming: DocumentSummary? = null,
    /** Documento con la confirmación de borrado abierta. */
    val deleting: DocumentSummary? = null,
    /** Copia lista para que la UI la comparta con otra app. */
    val fileAction: FileAction? = null,
    /** Documentos seleccionados para unir, en el orden en que se marcaron. */
    val selected: List<String> = emptyList(),
)

class DocumentsViewModel(
    private val repository: DocumentRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    /** Todos los documentos. null mientras carga la primera vez, para no mostrar el estado vacío por un instante. */
    val documents: StateFlow<List<DocumentSummary>?> =
        repository.documents.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /** Los documentos que coinciden con la búsqueda (todos si no se busca nada). */
    val results: StateFlow<List<DocumentSummary>?> =
        combine(documents, _query) { docs, query -> docs?.let { DocumentSearch.filter(it, query) } }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun search(query: String) = _query.update { query }

    fun toggleSelection(id: String) = _state.update {
        it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id)
    }

    fun clearSelection() = _state.update { it.copy(selected = emptyList()) }

    private val _state = MutableStateFlow(DocumentsUiState(pendingPages = savedState.get<ArrayList<Uri>>(PENDING).orEmpty()))
    val state: StateFlow<DocumentsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { repository.deleteLeftovers() }
    }

    fun onScanned(pages: List<Uri>) = setPending(pages)

    /** Las hojas sin nombre van también en [savedState]: si Android cierra la app, el diálogo vuelve. */
    private fun setPending(pages: List<Uri>, name: String? = null, @StringRes error: Int? = null) {
        savedState[PENDING] = ArrayList(pages)
        _state.update { it.copy(pendingPages = pages, pendingName = name, saveError = error) }
    }

    /** Solo se ofrece después de un guardado fallido. */
    fun discardScan() = setPending(emptyList())

    fun onError(@StringRes message: Int) = _state.update { it.copy(message = message) }

    fun messageShown() = _state.update { it.copy(message = null) }

    fun save(name: String) {
        val pages = _state.value.pendingPages
        setPending(emptyList())
        _state.update { it.copy(saving = SaveProgress.Writing) }
        viewModelScope.launch {
            try {
                val withText = repository.saveScan(name, pages) { progress -> _state.update { it.copy(saving = progress) } }
                val message = if (withText) R.string.saved else R.string.saved_without_text
                _state.update { it.copy(saving = null, message = message) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo guardar", e)
                // Las páginas vuelven a quedar pendientes para reintentar sin escanear de nuevo.
                _state.update { it.copy(saving = null) }
                setPending(pages, name, if (e.isNoSpace()) R.string.error_no_space else R.string.error_save_failed)
            }
        }
    }

    /** Reintenta el OCR de un documento que quedó con hojas sin texto. */
    fun recognizeText(document: DocumentSummary) {
        if (_state.value.saving != null) return
        _state.update { it.copy(saving = SaveProgress.Writing) }
        runAction {
            try {
                val complete = repository.recognizeText(document.id) { progress -> _state.update { it.copy(saving = progress) } }
                onError(if (complete) R.string.text_recognized else R.string.error_text_not_recognized)
            } finally {
                _state.update { it.copy(saving = null) }
            }
        }
    }

    /** Guarda las hojas como imágenes en la galería. */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun saveToGallery(document: DocumentSummary) {
        if (_state.value.saving != null) return
        _state.update { it.copy(saving = SaveProgress.Writing) }
        runAction(R.string.error_gallery_failed) {
            try {
                repository.saveToGallery(document.id) { progress -> _state.update { it.copy(saving = progress) } }
                _state.update { it.copy(message = R.string.saved_to_gallery) }
            } finally {
                _state.update { it.copy(saving = null) }
            }
        }
    }

    fun share(document: DocumentSummary) = runAction {
        val file = repository.fileToShare(document.id, document.name)
        _state.update { it.copy(fileAction = FileAction(file, share = true)) }
    }

    fun fileActionHandled() = _state.update { it.copy(fileAction = null) }

    /**
     * Recuerda qué documento se exporta mientras el selector de carpeta está abierto (en
     * [savedState], por si Android cierra la app entretanto). Devuelve el nombre de archivo sugerido.
     */
    fun startExport(document: DocumentSummary): String {
        savedState[EXPORTING] = document.id
        return DocumentNames.fileName(document.name)
    }

    /** Igual que [startExport]. Sin texto reconocido no hay nada que guardar: avisa y devuelve null. */
    fun startWordExport(document: DocumentSummary): String? {
        val problem = when {
            !document.hasText -> R.string.error_word_text_missing
            !document.hasContent -> R.string.error_word_no_text
            else -> null
        }
        if (problem != null) {
            onError(problem)
            return null
        }
        savedState[EXPORTING] = document.id
        return DocumentNames.fileName(document.name, "docx")
    }

    /** Resultado del selector: [target] es el archivo creado, o null si se canceló. */
    fun export(target: Uri?) = export(target) { id, uri -> repository.export(id, uri) }

    fun exportWord(target: Uri?) = export(target) { id, uri -> repository.exportWord(id, uri) }

    private fun export(target: Uri?, write: suspend (id: String, target: Uri) -> Unit) {
        val id = savedState.remove<String>(EXPORTING)
        if (target == null) return
        runAction(R.string.error_export_failed) {
            if (id == null) {
                // No debería pasar: no se sabe qué copiar, así que no se deja el archivo vacío.
                repository.discardExport(target)
                onError(R.string.error_action_failed)
            } else {
                write(id, target)
                _state.update { it.copy(message = R.string.exported) }
            }
        }
    }

    fun askRename(document: DocumentSummary) = _state.update { it.copy(renaming = document) }

    fun cancelRename() = _state.update { it.copy(renaming = null) }

    fun rename(name: String) {
        val document = _state.value.renaming ?: return
        _state.update { it.copy(renaming = null) }
        runAction { repository.rename(document.id, name) }
    }

    fun askDelete(document: DocumentSummary) = _state.update { it.copy(deleting = document) }

    fun cancelDelete() = _state.update { it.copy(deleting = null) }

    fun confirmDelete() {
        val document = _state.value.deleting ?: return
        _state.update { it.copy(deleting = null) }
        runAction {
            repository.delete(document.id)
            _state.update { it.copy(selected = it.selected - document.id) }
            _state.update { it.copy(message = R.string.deleted) }
        }
    }

    /** Ejecuta una acción sobre un documento y muestra un mensaje claro si falla. */
    private fun runAction(@StringRes failure: Int = R.string.error_action_failed, action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: FileNotFoundException) {
                Log.e(TAG, "Falta el archivo", e)
                onError(if (e.isNoSpace()) R.string.error_no_space else R.string.error_file_missing)
            } catch (e: Exception) {
                Log.e(TAG, "Falló la acción", e)
                onError(if (e.isNoSpace()) R.string.error_no_space else failure)
            }
        }
    }

    companion object {
        private const val TAG = "DocumentsViewModel"
        private const val EXPORTING = "exporting"
        private const val PENDING = "pending"

        val Factory = viewModelFactory {
            initializer {
                DocumentsViewModel((this[APPLICATION_KEY] as ScanicoApp).container.repository, createSavedStateHandle())
            }
        }
    }
}
