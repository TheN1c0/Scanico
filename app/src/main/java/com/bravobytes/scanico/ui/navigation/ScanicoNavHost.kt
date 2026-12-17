package com.bravobytes.scanico.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.bravobytes.scanico.ui.documents.DocumentsScreen
import com.bravobytes.scanico.ui.editor.EditorScreen
import kotlinx.serialization.Serializable

@Serializable
object DocumentsRoute

/**
 * Pantalla de hojas. Con [replace] edita el único documento de [documentIds]; si no, arma un
 * documento nuevo con las hojas de [documentIds] (unir) y de [pdfUris] (importar).
 */
@Serializable
data class EditorRoute(
    val documentIds: List<String> = emptyList(),
    val pdfUris: List<String> = emptyList(),
    val replace: Boolean = false,
)

/** Clave para que el editor deje un mensaje a la lista al cerrarse. */
private const val RESULT_MESSAGE = "message"

@Composable
fun ScanicoNavHost() {
    val nav = rememberNavController()
    NavHost(nav, startDestination = DocumentsRoute) {
        composable<DocumentsRoute> { entry ->
            val message by entry.savedStateHandle.getStateFlow<Int?>(RESULT_MESSAGE, null).collectAsState()
            DocumentsScreen(
                onOpenEditor = { if (entry.isResumed()) nav.navigate(it) },
                // El resultado del selector llega cuando la pantalla aún no está RESUMED (solo
                // STARTED), y llega una sola vez: no hay doble toque que evitar.
                onImport = { nav.navigate(it) },
                externalMessage = message,
                onExternalMessageShown = { entry.savedStateHandle[RESULT_MESSAGE] = null },
            )
        }
        composable<EditorRoute> { entry ->
            EditorScreen(
                onClose = { message ->
                    if (!entry.isResumed()) return@EditorScreen
                    if (message != null) nav.previousBackStackEntry?.savedStateHandle?.set(RESULT_MESSAGE, message)
                    nav.popBackStack()
                },
            )
        }
    }
}

/** Evita navegar dos veces con un doble toque: solo la pantalla visible y activa navega. */
private fun NavBackStackEntry.isResumed() = lifecycle.currentState == Lifecycle.State.RESUMED
