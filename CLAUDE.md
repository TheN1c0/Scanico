# scanico

El plan completo y las reglas de trabajo están en [PLAN.md](PLAN.md). Léelo antes de empezar.

## Cómo compilar

- Java de la terminal es 11: compilar con el de Android Studio.
  PowerShell: `$env:JAVA_HOME="C:\Program Files\Android\Android Studio\jbr"; .\gradlew.bat testDebugUnitTest assembleDebug`
- No hay cable USB: copiar `app/build/outputs/apk/debug/app-debug.apk` al Escritorio como `scanico-debug.apk`.
- Revisar permisos del APK: `aapt2 dump permissions` (build-tools 35.0.0). No debe aparecer `INTERNET`.
- sdkmanager nuevo usa barra: `platforms/android-37.2`, no `platforms;android-37.2`.

## Estado actual (15-12-2026)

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

### Decisiones
- **Versiones:** AGP 9.5.3 (Kotlin integrado, sin plugin `kotlin-android`), Kotlin 2.5.0, KSP 2.3.15, Compose BOM 2026.12.00, Room 2.8.5 (la 3.x está en alfa), ML Kit Document Scanner 16.0.0, JUnit 4.13.2 (solo pruebas).
- **compileSdk 37.2** (lo exigen core-ktx 1.19.1 y Compose), **targetSdk 36**, minSdk 26.
- **Sin PdfBox-Android por ahora:** última versión de enero de 2023, sin mantenimiento real. Se usa `PdfBuilder` propio.
- **Unir PDFs:** se decide en la etapa 5, **sin duplicar las imágenes en disco**.
- **Permisos:** ML Kit (`datatransport`, telemetría) agrega `INTERNET` y `ACCESS_NETWORK_STATE`; se quitan con `tools:node="remove"` en el manifest.
- Commits directos a `master`, solo después de probar en el teléfono.

### Pendiente / riesgos conocidos
- **Etapa 6:** el nombre por defecto lleva ":"; limpiarlo al exportar (anotado en `DocumentNames.kt`).
- Si la app se cierra durante el guardado, se cancela (sin basura, pero se pierde ese escaneo). Si pasa en la práctica: WorkManager.
- Si Android mata el proceso con el diálogo de nombre abierto, se pierden las páginas pendientes.
- Ícono genérico hasta la etapa 7.

### Próximo paso
**Etapa 3:** abrir, compartir, renombrar y borrar con confirmación.
