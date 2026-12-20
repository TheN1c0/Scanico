package com.bravobytes.scanico.ui.viewer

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
import com.bravobytes.scanico.data.pdf.PdfThumbnail
import com.bravobytes.scanico.ui.components.FileAction
import com.bravobytes.scanico.ui.components.isNoSpace
import com.bravobytes.scanico.ui.navigation.ViewerRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

data class ViewerUiState(
    val name: String = "",
    /** Hojas del documento; vacía mientras carga. */
    val pages: List<PdfThumbnail> = emptyList(),
    @StringRes val message: Int? = null,
    /** Copia lista para compartir o abrir con otra app. */
    val fileAction: FileAction? = null,
    /** No se pudo abrir el documento: cerrar y mostrar este mensaje en la lista. */
    @StringRes val closedBy: Int? = null,
)

class ViewerViewModel(private val documentId: String, private val repository: DocumentRepository) : ViewModel() {
    private val _state = MutableStateFlow(ViewerUiState())
    val state: StateFlow<ViewerUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                val document = repository.documentPages(documentId)
                val pages = withContext(Dispatchers.IO) {
                    document.pages.map { PdfThumbnail(it.file, it.file.lastModified(), it.index) }
                }
                _state.update { it.copy(name = document.name, pages = pages) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo abrir el documento", e)
                _state.update { it.copy(closedBy = R.string.error_file_missing) }
            }
        }
    }

    fun share() = prepareFile(share = true)

    fun openWithOtherApp() = prepareFile(share = false)

    fun fileActionHandled() = _state.update { it.copy(fileAction = null) }

    fun onError(@StringRes message: Int) = _state.update { it.copy(message = message) }

    fun messageShown() = _state.update { it.copy(message = null) }

    private fun prepareFile(share: Boolean) {
        viewModelScope.launch {
            try {
                val file = repository.fileToShare(documentId, _state.value.name)
                _state.update { it.copy(fileAction = FileAction(file, share)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo preparar la copia", e)
                onError(
                    when {
                        e.isNoSpace() -> R.string.error_no_space
                        e is FileNotFoundException -> R.string.error_file_missing
                        else -> R.string.error_action_failed
                    },
                )
            }
        }
    }

    companion object {
        private const val TAG = "ViewerViewModel"

        val Factory = viewModelFactory {
            initializer {
                ViewerViewModel(
                    documentId = createSavedStateHandle().toRoute<ViewerRoute>().documentId,
                    repository = (this[APPLICATION_KEY] as ScanicoApp).container.repository,
                )
            }
        }
    }
}
