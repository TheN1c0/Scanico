package com.bravobytes.scanico.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import com.bravobytes.scanico.R
import com.bravobytes.scanico.data.pdf.PdfThumbnail
import com.bravobytes.scanico.ui.components.FileActionEffect
import kotlinx.coroutines.flow.first

/** Muestra un documento: deslizar cambia de hoja; pellizcar o tocar dos veces acerca. */
@Composable
fun ViewerScreen(
    onClose: (message: Int?) -> Unit,
    viewModel: ViewerViewModel = viewModel(factory = ViewerViewModel.Factory),
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    // Igual que en el editor: cerrar solo cuando la pantalla esté activa.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    state.closedBy?.let { message ->
        LaunchedEffect(message) {
            lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
            onClose(message)
        }
    }

    state.message?.let { message ->
        LaunchedEffect(message) {
            snackbar.showSnackbar(context.getString(message))
            viewModel.messageShown()
        }
    }

    FileActionEffect(state.fileAction, onError = viewModel::onError, onHandled = viewModel::fileActionHandled)

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TopBar(
                name = state.name,
                enabled = state.pages.isNotEmpty(),
                onBack = { onClose(null) },
                onShare = viewModel::share,
                onOpenWith = viewModel::openWithOtherApp,
            )
            if (state.pages.isNotEmpty()) Pages(state.pages)
        }
    }
}

@Composable
private fun TopBar(name: String, enabled: Boolean, onBack: () -> Unit, onShare: () -> Unit, onOpenWith: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(4.dp)) {
        IconButton(onClick = onBack) {
            Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back))
        }
        Text(
            name,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onShare, enabled = enabled) { Text(stringResource(R.string.share)) }
        Box {
            IconButton(onClick = { expanded = true }, enabled = enabled) {
                Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.document_actions))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.open_with)) }, onClick = { expanded = false; onOpenWith() })
            }
        }
    }
}

@Composable
private fun Pages(pages: List<PdfThumbnail>) {
    val pager = rememberPagerState { pages.size }
    var zoomed by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pager,
            // Con la hoja acercada, arrastrar la mueve en vez de cambiar de hoja.
            userScrollEnabled = !zoomed,
            modifier = Modifier.weight(1f).background(MaterialTheme.colorScheme.surfaceVariant),
        ) { index ->
            ZoomablePage(
                page = pages[index],
                number = index + 1,
                isCurrent = pager.settledPage == index,
                onZoomed = { zoomed = it },
            )
        }
        Text(
            stringResource(R.string.page_of, pager.currentPage + 1, pages.size),
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(12.dp),
        )
    }
}

@Composable
private fun ZoomablePage(page: PdfThumbnail, number: Int, isCurrent: Boolean, onZoomed: (Boolean) -> Unit) {
    val context = LocalContext.current
    var zoom by remember { mutableStateOf(Zoom()) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }

    // Al pasar a otra hoja, esta vuelve a verse completa.
    LaunchedEffect(isCurrent) { if (!isCurrent) zoom = Zoom() }
    val isZoomed = zoom.scale > 1f
    LaunchedEffect(isCurrent, isZoomed) { if (isCurrent) onZoomed(isZoomed) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { tap ->
                    zoom = zoom.toggle(tap.x - size.width / 2f, tap.y - size.height / 2f, size.width, size.height)
                })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var moved = Offset.Zero
                    var dragging = false
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        // Un dedo con la hoja completa se deja pasar: es para cambiar de hoja.
                        if (fingers > 1 || zoom.scale > 1f) {
                            val pan = event.calculatePan()
                            val change = event.calculateZoom()
                            moved += pan
                            // Ignora el temblor del dedo, para no anular el doble toque.
                            if (fingers > 1 || moved.getDistance() > viewConfiguration.touchSlop) dragging = true
                            if (dragging && (pan != Offset.Zero || change != 1f)) {
                                val center = event.calculateCentroid(useCurrent = false)
                                zoom = zoom.transform(
                                    centerX = center.x - size.width / 2f,
                                    centerY = center.y - size.height / 2f,
                                    panX = pan.x,
                                    panY = pan.y,
                                    change = change,
                                    width = size.width,
                                    height = size.height,
                                )
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
    ) {
        AsyncImage(
            // Más grande que la pantalla, para que siga nítida al acercarla.
            model = remember(page) { ImageRequest.Builder(context).data(page).size(PAGE_WIDTH_PX, PAGE_HEIGHT_PX).build() },
            contentDescription = stringResource(R.string.page_number, number),
            contentScale = ContentScale.Fit,
            onState = {
                loading = it is AsyncImagePainter.State.Loading
                failed = it is AsyncImagePainter.State.Error
            },
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom.scale
                scaleY = zoom.scale
                translationX = zoom.x
                translationY = zoom.y
            },
        )
        if (loading) CircularProgressIndicator()
        if (failed) {
            Text(
                stringResource(R.string.error_page_unreadable),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(32.dp),
            )
        }
    }
}

/** Una hoja A4 queda de ~2100 x 3000 px: unos 25 MB en memoria. */
private const val PAGE_WIDTH_PX = 3000
private const val PAGE_HEIGHT_PX = 3000
