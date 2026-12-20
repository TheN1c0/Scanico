# scanico

El plan completo y las reglas de trabajo están en [PLAN.md](PLAN.md). Léelo antes de empezar.

## Cómo compilar

- Java de la terminal es 11: compilar con el de Android Studio.
  PowerShell: `$env:JAVA_HOME="C:\Program Files\Android\Android Studio\jbr"; .\gradlew.bat testDebugUnitTest assembleDebug`
- No hay cable USB: copiar `app/build/outputs/apk/debug/app-debug.apk` al Escritorio como `scanico-debug.apk`.
- Para mandar el APK al celular por Remote Control (límite 30 MB), solo arm64: `.\gradlew.bat assembleDebug "-Pandroid.injected.build.abi=arm64-v8a" "-Pandroid.injected.testOnly=false"` → `app/build/intermediates/apk/debug/app-debug.apk`.
- Revisar permisos del APK: `aapt2 dump permissions` (build-tools 35.0.0). No debe aparecer `INTERNET`.
- sdkmanager nuevo usa barra: `platforms/android-37.2`, no `platforms;android-37.2`.

## Estado actual (20-12-2026, versión 1.1 en curso, rama `version-1.1`)

### Hecho
- **Etapa 0** (commit `fea7d9c`): proyecto base, package `com.bravobytes.scanico`, Version Catalog, tema M3, `AppContainer`, wrapper Gradle 9.9.4.
- **Etapa 1**: escanear y guardar.
  - Escáner ML Kit (`SCANNER_MODE_FULL`, JPEG, galería) en `data/scanner/DocumentScanner.kt`.
  - `PdfBuilder` propio (`data/pdf/`): incrusta los JPEG tal cual (DCTDecode), sin recomprimir.
  - Room v1 (`documents`), esquema en `app/schemas/`.
  - Guardado atómico en `DocumentFiles` (`.tmp` → renombrar → insertar fila; si falla, no queda nada). Al abrir se borran `.tmp` sueltos.
  - Diálogo de nombre (no se cierra tocando fuera/atrás), nombre por defecto "Documento dd-MM-yyyy HH:mm".
  - Errores: escáner no disponible, escaneo fallido, guardado fallido (las páginas quedan pendientes para reintentar).
  - Pantalla temporal con contador "N documentos guardados" (se reemplaza en la etapa 2).
  - 9 pruebas unitarias: `PdfBuilderTest`, `DocumentNamesTest`, `DocumentRepositoryTest`.
  - Probada en el teléfono (15-12-2026): el escáner funciona sin el permiso `INTERNET` y el contador sube.

- **Etapa 2** (probada en el teléfono el 15-12-2026):
  - Lista por fecha (más reciente primero) con miniatura, nombre, fecha y páginas; estado vacío con botón Escanear.
  - Coil 3.7.0 (`coil-compose`, sin módulo de red) aprobado. `PdfThumbnail` (`data/pdf/`): `Fetcher` propio que dibuja la página 1 con `PdfRenderer` (con candado, un render a la vez).
  - Miniaturas solo en caché de memoria: se vuelven a dibujar al abrir la app. Si es lento con muchos documentos, guardarlas en `filesDir/thumbnails/`.
  - 13 pruebas unitarias (nuevas: `PdfThumbnailTest`, lista en `DocumentRepositoryTest`).

- **Etapa 3** (probada en el teléfono el 15-12-2026):
  - Tocar un documento lo abre en el visor de PDF; menú ⋮ con Compartir, Cambiar nombre y Borrar (con confirmación).
  - Abrir y compartir usan una **copia** en `cache/shared/{uuid}/{nombre}.pdf` para que la otra app vea el nombre y no el id. `FileProvider` solo expone `cache/shared/`. Las copias se borran al abrir la app.
  - `DocumentNames.fileName` limpia `\ / : * ? " < > |` (resuelve el pendiente del ":"; la etapa 6 lo reutiliza al exportar).
  - Renombrar no cambia `updatedAt` (marca cambios de contenido y de miniatura).
  - Borrar: primero la fila, después el archivo (si falla, queda un archivo invisible, nunca una fila sin PDF).
  - Ícono ⋮ como vector propio (`ic_more_vert.xml`), sin agregar librería de íconos.
  - 18 pruebas unitarias.

- **Etapa 4** (probada en el teléfono el 17-12-2026): OCR, texto invisible y búsqueda.
  - OCR con ML Kit `text-recognition` 16.0.1 (modelo latino incluido, sin internet) en `data/ocr/`. Interfaz `TextRecognizer` para poder reemplazarlo en pruebas. Imágenes de más de 3000 px se reducen antes del OCR.
  - Al guardar: primero el OCR de cada página ("Reconociendo texto… página N de M"), después el PDF. Si el OCR falla, se guarda igual sin texto (`hasText = false`) y se avisa.
  - `PdfBuilder` escribe la capa invisible: modo de dibujo 3, Helvetica estándar sin incrustar, `WinAnsiEncoding` (cubre el español; lo que no cubre se omite), `/Widths` fijas de 500 y `Tz` por palabra para que la selección calce con la imagen. La fuente es el objeto 3; las páginas empiezan en el 4. Verificado con Poppler y MuPDF.
  - `hasText = true` significa que el OCR terminó bien (aunque no hubiera texto). `textContent` se guarda normalizado (minúsculas, sin tildes); el texto real está en el PDF.
  - Búsqueda por nombre **y** texto en un solo campo (se adelantó la de nombre de la etapa 6). Filtra en Kotlin (`DocumentSearch`), no con `LIKE`: SQLite no ignora tildes. Todas las palabras buscadas deben aparecer. Medido: 1.000 documentos de 10 hojas, ~4 ms en el PC; el límite real es la memoria (~60 MB en ese caso) → FTS cuando haga falta.
  - Documentos guardados antes de la etapa 4 no tienen texto (solo se encuentran por nombre).
  - `testOptions.unitTests.isReturnDefaultValues = true` para que `Log` no falle en pruebas JVM.
  - 27 pruebas unitarias. APK debug: 58 MB (OCR nativo para 4 arquitecturas; desde Play, ~11 MB más en arm64).

- **Etapa 5** (probada en el teléfono el 17-12-2026): unir, importar PDF y editar hojas. Alcance ampliado en `PLAN.md` (sección "Unir e importar").
  - Toda hoja es JPEG + texto invisible. `PageSource.Pdf(file, index)` o `PageSource.Jpeg` (escaneada); `DocumentRepository.prepare` decide: PDF de scanico → copia JPEG y capa tal cual (`ScanicoPdfReader`); hoja propia sin capa (anterior a la etapa 4) → OCR; otro PDF → `PdfRasterizer` (PdfRenderer, 200 ppp, máx. 3000 px, JPEG 85) + OCR.
  - `ScanicoPdfReader` solo acepta la estructura exacta de `PdfBuilder` (también el formato viejo sin objeto de fuente); cualquier otra cosa → `NotScanicoPdfException` → se trata como externo. `PdfBuilder.layerText` saca el texto de una capa copiada para la búsqueda.
  - `saveNew` crea un documento (originales intactos); `replacePages` reescribe `{id}.pdf` de forma atómica y actualiza la fila (`updateContent`), conserva id, nombre y `createdAt`.
  - `hasText = false` si el OCR falló en alguna hoja (antes: en el documento). `SaveProgress.Page` reemplaza a `Recognizing`.
  - Importar: SAF (`OpenMultipleDocuments`, sin permisos), copia a `cache/imports/`; hojas dibujadas en `cache/work/{uuid}/`. Ambas se borran al abrir la app. PDF con contraseña → `SecurityException` → mensaje.
  - Navigation Compose 2.10.2 con rutas tipadas (`DocumentsRoute`, `EditorRoute(documentIds, pdfUris, replace)`) + plugin `kotlin-serialization`. El editor deja su mensaje a la lista vía `savedStateHandle`. Navegar solo si la pantalla está `RESUMED` (doble toque).
  - Lista: mantener presionado selecciona (orden de selección = orden al unir), "Unir" con ≥2, "Importar PDF" junto al título, "Editar hojas" en el menú ⋮. Editor: grilla de miniaturas (`PdfThumbnail` ahora con `page`), flechas ‹ › para mover, Escanear, Agregar PDF, Guardar. Atrás bloqueado mientras guarda.
  - `PdfRenderLock` comparte el candado de PdfRenderer entre miniaturas y dibujado.
  - 38 pruebas unitarias (nuevas: `ScanicoPdfReaderTest`, unir/importar/editar en `DocumentRepositoryTest`).

- **Etapa 6** (probada en el teléfono el 19-12-2026): exportar.
  - "Guardar copia en…" en el menú ⋮: SAF `CreateDocument`, sin permisos, nombre sugerido con `DocumentNames.fileName`.
  - `ContentReader` pasó a ser `ContentFiles` (ahora también escribe y borra por Uri). Escribe con modo `"wt"` y, si el proveedor no lo acepta, `"w"`.
  - Si la copia falla, se borra el archivo creado. El id que se exporta queda en `SavedStateHandle` mientras el selector está abierto.
  - 41 pruebas unitarias.

- **Etapa 7** (cerrada; probada en el teléfono el 19-12-2026):
  - Reintentar el OCR: "Reconocer texto" en el menú ⋮, solo si `hasText = false` (la lista muestra "Falta reconocer texto"). `recognizeText` = `replacePages` con las mismas hojas: las que tienen capa se copian y el OCR corre solo en las demás. Sirve también para documentos anteriores a la etapa 4.
  - Errores: sin espacio (`isNoSpace`, busca `ENOSPC` en las causas), destino de exportación, sin app de archivos, permiso caducado al importar (antes decía "contraseña"), falta de memoria en el OCR (se guarda sin texto).
  - Si falla guardar un escaneo, el diálogo de nombre muestra el error y permite descartarlo (antes no se podía salir).
  - Las hojas sin nombre se guardan en `SavedStateHandle`: el diálogo vuelve si Android cierra la app.
  - Mientras se guarda, el menú ⋮ y "Unir" quedan desactivados.
  - Ícono adaptativo propio (con versión monocroma).
  - Calidad de imagen: se queda el filtro del escáner de ML Kit, sin filtros propios (decisión del 19-12-2026).
  - 45 pruebas unitarias.

- **Versión 1.1, visor de PDF** (probado en el teléfono el 19-12-2026):
  - Tocar un documento abre `ui/viewer/` (`ViewerRoute`): una hoja por pantalla (`HorizontalPager`), deslizar cambia de hoja, pellizco o doble toque acerca (hasta 5x). Con la hoja acercada, arrastrar la mueve y no cambia de hoja.
  - Dibuja con `PdfThumbnail` + Coil a 3000 px máx. (~25 MB por hoja A4). `Zoom` es la matemática pura, con pruebas.
  - Compartir y "Abrir con otra app" (el visor externo de antes) van en el visor; `FileActionEffect` es común con la lista.
  - Solo muestra documentos de scanico. Sin selección de texto ni búsqueda dentro de la hoja.
  - Para simular un doble toque con `adb`: pausa de ~100 ms entre toques (con menos de 40 ms Android lo ignora).
  - 49 pruebas unitarias.

- **Versión 1.1, imagen a PDF** (probado en el emulador el 19-12-2026, **falta probarlo en el teléfono**, incluido HEIC):
  - "Importar" (lista, estado vacío y editor) abre un menú: Fotos o PDF. `ui/components/ImportButton.kt` tiene el botón y los selectores. Fotos usa `PickMultipleVisualMedia`, sin permisos, en el orden en que se tocan.
  - Las fotos entran a la pantalla de hojas (`EditorRoute.photoUris`): una foto = una hoja.
  - `PhotoConverter` (`data/`): toda foto se decodifica, se endereza (EXIF), se reduce a 3000 px y se recomprime en JPEG 85, sin EXIF (tampoco ubicación). `ImageDecoder` desde Android 9; en Android 8, `BitmapFactory` + `ExifInterface` (esa rama no se ha probado).
  - Las copias van en `cache/imports/*.jpg`. Una foto que no se puede leer se salta, con aviso.
  - Sin recorte ni corrección de perspectiva: para eso está el escáner.
  - 51 pruebas unitarias.

- **Versión 1.1, PDF a imagen** (probado en el emulador el 20-12-2026, **falta probarlo en el teléfono**):
  - "Guardar como imágenes" en el menú ⋮: cada hoja va a la galería, en `Pictures/scanico` ("Nombre - 1.jpg"). Es el JPEG del PDF copiado tal cual, sin recomprimir.
  - `Gallery` (`data/`) usa MediaStore, sin permisos desde Android 10. En Android 8 y 9 la opción no aparece (pediría permiso de almacenamiento).
  - Todas o ninguna: si algo falla, se borran las ya guardadas. Repetirlo crea copias con "(1)".
  - Guarda el documento completo; no se puede elegir una sola hoja.
  - 54 pruebas unitarias.

- **Versión 1.1, PDF a Word** (probado en el emulador y abierto con Word el 20-12-2026, **falta probarlo en el teléfono**):
  - "Guardar como Word…" en el menú ⋮: .docx con el texto reconocido, una página por hoja, sin imágenes ni formato. Usa el mismo selector que "Guardar copia en…".
  - `data/word/`: `WordBuilder` escribe el .docx a mano (zip + XML, sin librerías). `Paragraphs` junta los renglones del OCR en párrafos por posición y devuelve los montos a su fila (tabulación). Es aproximado: ante la duda, renglón aparte.
  - El texto sale de la capa invisible (`PdfBuilder.layerLines`); no se repite el OCR. Los errores del OCR pasan tal cual ("llaves" → "Ilaves", "Ñuñoa" → "Nuñoa").
  - Si falta reconocer texto o no hay texto, avisa y no abre el selector.
  - 61 pruebas unitarias.

### Decisiones
- **Versiones:** AGP 9.5.3 (Kotlin integrado, sin plugin `kotlin-android`), Kotlin 2.5.0, KSP 2.3.15, Compose BOM 2026.12.00, Room 2.8.5 (la 3.x está en alfa), ML Kit Document Scanner 16.0.0, ML Kit Text Recognition 16.0.1 (incluido, no el de Play Services), JUnit 4.13.2 (solo pruebas).
- **compileSdk 37.2** (lo exigen core-ktx 1.19.1 y Compose), **targetSdk 36**, minSdk 26.
- **Sin PdfBox-Android por ahora:** última versión de enero de 2023, sin mantenimiento real. Se usa `PdfBuilder` propio.
- **Unir PDFs:** sin PdfBox (PdfBox-Android abandonado; Apache PDFBox 3 usa `java.awt`). Los PDF externos se convierten a imagen + OCR: se pierden vectores, enlaces y formularios. Si hace falta conservarlos, prototipo con PDFBox 3.
- **Permisos:** ML Kit (`datatransport`, telemetría) agrega `INTERNET` y `ACCESS_NETWORK_STATE`; se quitan con `tools:node="remove"` en el manifest.
- Commits solo después de probar en el teléfono. Desde la 1.1, cada versión va en su rama (`version-1.1`) y `master` queda en lo último terminado.

### Pendiente / riesgos conocidos
- Si la app se cierra durante el guardado, se cancela (sin basura, pero se pierde ese escaneo). Si pasa en la práctica: WorkManager.
- Editor: mover hojas solo con flechas (si molesta con muchas hojas: arrastrar). No se pueden quitar hojas (fuera de la 1.0). Salir sin guardar descarta sin preguntar (los originales no se tocan).
- Si Android mata el proceso en el editor, al volver se reimportan los PDF de la ruta (el permiso del Uri puede haber caducado → mensaje de error); las hojas agregadas dentro del editor se pierden.

### Próximo paso
**1.1:** las cuatro funciones están hechas. Falta confirmar en el teléfono imagen → PDF, PDF → imagen y PDF → Word, y después pasar la rama a `master`.

**Etapa 8 (publicar en Play) en pausa:** no hay presupuesto para la cuenta de desarrollador (19-12-2026). Antes de publicar, confirmar lo que no quedó registrado en la etapa 7: documento de 20 páginas (tiempo y memoria) y prueba en el teléfono de ella.
