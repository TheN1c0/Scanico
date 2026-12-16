package com.bravobytes.scanico.ui.documents

import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.bravobytes.scanico.R
import com.bravobytes.scanico.ScanicoApp
import com.bravobytes.scanico.data.DocumentRepository
import com.bravobytes.scanico.data.DocumentSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DocumentsUiState(
    /** Páginas escaneadas que esperan nombre. Mientras no esté vacía se muestra el diálogo. */
    val pendingPages: List<Uri> = emptyList(),
    val saving: Boolean = false,
    @StringRes val message: Int? = null,
)

class DocumentsViewModel(private val repository: DocumentRepository) : ViewModel() {
    /** null mientras carga la primera vez, para no mostrar el estado vacío por un instante. */
    val documents: StateFlow<List<DocumentSummary>?> =
        repository.documents.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _state = MutableStateFlow(DocumentsUiState())
    val state: StateFlow<DocumentsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { repository.deleteLeftovers() }
    }

    fun onScanned(pages: List<Uri>) = _state.update { it.copy(pendingPages = pages) }

    fun onError(@StringRes message: Int) = _state.update { it.copy(message = message) }

    fun messageShown() = _state.update { it.copy(message = null) }

    fun save(name: String) {
        val pages = _state.value.pendingPages
        _state.update { it.copy(pendingPages = emptyList(), saving = true) }
        viewModelScope.launch {
            try {
                repository.saveScan(name, pages)
                _state.update { it.copy(saving = false, message = R.string.saved) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo guardar", e)
                // Las páginas vuelven a quedar pendientes para reintentar sin escanear de nuevo.
                _state.update { it.copy(pendingPages = pages, saving = false, message = R.string.error_save_failed) }
            }
        }
    }

    companion object {
        private const val TAG = "DocumentsViewModel"

        val Factory = viewModelFactory {
            initializer {
                DocumentsViewModel((this[APPLICATION_KEY] as ScanicoApp).container.repository)
            }
        }
    }
}
