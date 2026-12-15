# scanico — Plan del proyecto

App Android gratuita para **digitalizar documentos**: escanear hojas, dejarlas limpias y rectas como un PDF digital, con texto que se puede buscar y copiar, y poder unir documentos. Todo ocurre en el teléfono: sin cuentas, sin servidores, sin analítica ni anuncios.

La meta es ofrecer gratis lo que otras apps cobran: **limpieza de imagen, OCR (texto copiable) y unir PDFs**. Esas tres cosas son la prioridad de la 1.0.

## Principios

1. **Simple primero.** Solo se agrega una capa, librería o módulo cuando hay un problema real que lo pida.
2. **Tecnología estable y con licencia permisiva.** Componentes oficiales de Google/AndroidX y librerías Apache 2.0 o equivalentes. Nada AGPL (por ejemplo, iText).
3. **Los datos de la usuaria son sagrados.** Nada se borra sin confirmación, un documento nunca queda a medio guardar y ningún cambio de versión pierde datos.
4. **Cada etapa termina en algo que funciona en el teléfono**, con su commit.

## Stack

| Área                  | Elección                                                                  | Por qué                                                                                                                    |
| --------------------- | ------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------- |
| Lenguaje              | Kotlin                                                                    | Oficial para Android                                                                                                       |
| UI                    | Jetpack Compose + Material 3                                              | Estándar actual                                                                                                            |
| Navegación            | Navigation Compose (rutas tipadas)                                        | Oficial                                                                                                                    |
| Estado                | ViewModel + `StateFlow`                                                   | Sobrevive a rotaciones                                                                                                     |
| Asincronía            | Coroutines + Flow                                                         | Oficial                                                                                                                    |
| Escáner               | ML Kit Document Scanner, modo `SCANNER_MODE_FULL`                         | Recorte, perspectiva, escala de grises y limpieza con ML (aclara el fondo y quita sombras); permite importar desde galería |
| OCR                   | ML Kit Text Recognition, versión **incluida en la app** (alfabeto latino) | Funciona sin internet y entrega texto con la posición de cada palabra                                                      |
| Armado y unión de PDF | PdfBox-Android (Apache 2.0)                                               | Permite poner texto invisible sobre la imagen y unir PDFs sin perder esa capa                                              |
| Base de datos         | Room (con KSP)                                                            | Oficial, con migraciones                                                                                                   |
| Miniaturas            | `PdfRenderer` (incluido en Android) + Coil                                | Sin librerías de terceros                                                                                                  |
| Archivos              | Almacenamiento privado + `FileProvider` + selector del sistema (SAF)      | Sin permisos de almacenamiento                                                                                             |
| Dependencias          | Inyección manual con `AppContainer`                                       | Suficiente para pocas pantallas                                                                                            |
| Build                 | Gradle Kotlin DSL + Version Catalog                                       | Versiones en un solo lugar                                                                                                 |

**Versiones:** las últimas estables al crear el proyecto. `minSdk 26`. `targetSdk` el que exija Google Play.

**Por verificar antes de integrar (no está confirmado):** versión y mantenimiento actual de PdfBox-Android, su peso en el APK, reglas de R8 que necesite, y que el texto invisible quede bien posicionado. Si alguna falla, se evalúa otra librería con licencia permisiva.

**Sin permisos peligrosos:** el escáner maneja la cámara por su cuenta.

## Cómo se arma un documento (decisión clave)

El PDF que entrega ML Kit contiene solo imágenes. Para que tenga texto copiable, **scanico arma el PDF por su cuenta**:

1. El escáner devuelve las páginas como **JPEG** (ya recortadas, enderezadas y limpias).
2. El OCR lee cada página y entrega palabras con su posición.
3. PdfBox-Android crea el PDF: la imagen de cada página con el texto **invisible** encima, en su lugar exacto.
4. Se guarda de forma atómica: se escribe en un archivo temporal y, solo si todo salió bien, se renombra y se inserta la fila en la base.

Así el PDF se ve como una hoja digital y, al abrirlo en el PC (Chrome, Adobe, Edge), se puede buscar con Ctrl+F y seleccionar o copiar texto.

**Si el OCR falla o se cancela,** el documento se guarda igual, sin capa de texto, y queda marcado (`hasText = false`) para poder reintentarlo.

**Unir** dos o más documentos se hace con PdfBox-Android sobre los PDF ya armados, así se conserva la capa de texto. **No se reconvierte a imagen.**

## Arquitectura

Un solo módulo `app`, MVVM con flujo de datos unidireccional:

```
app/src/main/java/.../scanico/
├── ScanicoApp.kt            Application: crea el AppContainer
├── MainActivity.kt          Host de Compose y navegación
├── AppContainer.kt          Crea base de datos, repositorio y procesadores (una vez)
│
├── ui/
│   ├── theme/
│   ├── navigation/          Rutas tipadas y NavHost
│   ├── documents/           Lista, búsqueda, selección múltiple, botón escanear
│   ├── merge/               Elegir orden y nombre al unir
│   └── components/          Diálogos (nombre, renombrar, confirmar borrado, progreso)
│
└── data/
    ├── DocumentRepository.kt   Único punto de acceso a datos para la UI
    ├── db/                     Room: ScanicoDatabase, DocumentEntity, DocumentDao
    ├── files/                  DocumentFiles: rutas, copiar, borrar, miniaturas
    ├── scanner/                Configuración del escáner de ML Kit
    ├── ocr/                    TextRecognizer: imagen → palabras con posición
    └── pdf/                    PdfBuilder (imágenes + texto → PDF) y PdfMerger
```

**Reglas:**

- La UI solo habla con ViewModels; los ViewModels solo con `DocumentRepository`.
- `ocr/` y `pdf/` son envoltorios finos: si una librería cambia, se reemplaza sin tocar la UI.
- Room guarda metadatos. Los PDF y miniaturas van en disco (`filesDir/documents/`, `filesDir/thumbnails/`).
- En la base se guardan rutas **relativas**, no absolutas.
- Todo trabajo pesado (OCR, armado, unión) corre fuera del hilo principal, con progreso visible.
- Textos visibles en `strings.xml` desde el inicio (español primero).

## Modelo de datos

`DocumentEntity` (tabla `documents`):

| Campo                     | Tipo          | Nota                                                   |
| ------------------------- | ------------- | ------------------------------------------------------ |
| `id`                      | String (UUID) | También nombre del archivo: `{id}.pdf`                 |
| `name`                    | String        | Visible y editable; puede repetirse                    |
| `createdAt` / `updatedAt` | Long          | Epoch en milisegundos                                  |
| `pageCount`               | Int           |                                                        |
| `sizeBytes`               | Long          |                                                        |
| `hasText`                 | Boolean       | Si el PDF tiene capa de texto                          |
| `textContent`             | String        | Texto reconocido, para buscar dentro de los documentos |

Base versión 1 con `exportSchema = true` y esquemas guardados en el repo (`app/schemas/`). **Nunca** usar `fallbackToDestructiveMigration`. Para buscar, se empieza con `LIKE`; si con muchos documentos se vuelve lento, se pasa a FTS con una migración.

## Funciones de la versión 1.0

**Digitalizar (prioridad)**

1. **Escanear** varias páginas con el escáner en modo completo (aspecto de hoja digital: recta, fondo aclarado, sin sombras), o importar desde la galería.
2. **OCR automático** al guardar: el PDF queda con texto buscable y copiable.
3. **Unir documentos:** seleccionar 2 o más en la lista, elegir el orden y el nombre. El original se conserva hasta que ella decida borrarlo.
4. **Agregar páginas** a un documento existente (escanear más y anexarlas).

**Gestión** 5. **Lista** por fecha, con miniatura, nombre, fecha y número de páginas. 6. **Buscar** por nombre y por texto dentro de los documentos. 7. **Abrir** en el visor PDF del teléfono, **compartir**, **renombrar**, **exportar** a la carpeta que elija, **borrar** con confirmación. 8. **Estado vacío** con explicación y botón para escanear.

**Errores con mensaje claro:** escaneo cancelado (solo volver), dispositivo sin soporte o sin Google Play Services, sin espacio, no hay app para abrir PDF, archivo faltante, OCR que falló (se guarda sin texto).

## Calidad de imagen

El filtro del escáner (modo `FULL`) es la primera opción. Si en pruebas con hojas reales (poca luz, hojas arrugadas, papel de color) el resultado no queda suficientemente "digital", se evalúa un filtro propio, por ejemplo binarización adaptativa o aclarado de fondo. Eso se decide **después de probarlo**, no antes.

Calidad JPEG y resolución se fijan en un valor equilibrado (nitidez para OCR, peso razonable) y se prueban con 10 páginas para controlar el tamaño del PDF.

## Fuera de la 1.0

Comprimir con niveles, carpetas o etiquetas, visor propio, reordenar o girar páginas dentro de un documento, papelera, bloqueo con huella, cifrado, OCR de otros alfabetos o de escritura a mano, idioma inglés, iOS.

## Privacidad y respaldo

- Todo el procesamiento, incluido el OCR, ocurre en el dispositivo. La app no declara el permiso `INTERNET`; se revisa el manifest final para confirmarlo.
- El escáner de ML Kit depende de Google Play Services, que puede descargar su módulo la primera vez.
- Respaldo automático de Android: **excluir** documentos, miniaturas y base con `dataExtractionRules`.
- Formulario de seguridad de datos de Play: no se recopilan ni comparten datos.

## Etapas

Cada etapa se prueba en el teléfono físico y termina en un commit.

| #   | Etapa                                                                                            | Listo cuando…                                                           |
| --- | ------------------------------------------------------------------------------------------------ | ----------------------------------------------------------------------- |
| 0   | Proyecto base: Compose, Version Catalog, tema, `AppContainer`, git                               | La app abre una pantalla vacía en el teléfono                           |
| 1   | Escanear y guardar: escáner en JPEG, `PdfBuilder` (sin OCR aún), Room, diálogo de nombre         | Escaneo hojas y el PDF queda guardado aunque cierre la app              |
| 2   | Lista con miniaturas y estado vacío                                                              | Veo mis documentos al abrir la app                                      |
| 3   | Acciones: abrir, compartir, renombrar, borrar con confirmación                                   | Todas funcionan desde la lista                                          |
| 4   | **OCR:** texto invisible en el PDF, `hasText`, búsqueda por texto                                | Abro el PDF en el PC, busco una palabra con Ctrl+F y puedo copiar texto |
| 5   | **Unir y agregar páginas**                                                                       | Uno 2 documentos y el resultado conserva el texto copiable              |
| 6   | Exportar y búsqueda por nombre                                                                   | Guardo una copia en Descargas                                           |
| 7   | Pulido: errores claros, ícono, calidad de imagen con hojas reales, pruebas                       | Probado en mi teléfono y en el de ella sin fallos                       |
| 8   | Publicación: build release con R8, firma, prueba interna en Play, ficha y política de privacidad | Ella la instala desde Play                                              |

**Importante:** ella debe instalarla **desde la prueba interna de Play**, no con un APK suelto. Si cambia la firma, tendría que desinstalar y perdería sus documentos.

## Pruebas

- **Prueba de aceptación del OCR (etapa 4):** abrir el PDF en Chrome del PC; Ctrl+F encuentra una palabra del documento; seleccionar y copiar un párrafo da texto legible, con tildes y eñes correctas.
- **Unión (etapa 5):** el PDF unido tiene todas las páginas en el orden elegido y el texto sigue copiable.
- **Unitarias:** nombres válidos y nombre por defecto; `DocumentFiles`; guardado atómico (si falla a medias, no queda fila ni archivo suelto).
- **Room:** prueba de migración desde que exista la versión 2.
- **Manual en cada etapa:** escanear, cerrar la app y volver a abrir; rotar; modo oscuro.
- **Antes de publicar:** probar la build **release** (R8 y PdfBox pueden fallar solo ahí) y un documento de 20 páginas para medir tiempo y memoria del OCR.

## Cuándo crecer

| Señal                                                      | Qué agregar                              |
| ---------------------------------------------------------- | ---------------------------------------- |
| El OCR de documentos largos se corta si ella cierra la app | WorkManager con notificación de progreso |
| Más de 4–5 pantallas o ViewModels con muchas dependencias  | Hilt en vez de `AppContainer`            |
| Lógica repetida entre ViewModels                           | Capa `domain` con casos de uso           |
| Búsqueda lenta con muchos documentos                       | FTS en Room                              |
| Build lenta o equipo de varias personas                    | Dividir en módulos Gradle                |

## Reglas para trabajar con Claude Code

- Una etapa a la vez; no adelantar funciones de etapas siguientes.
- Antes de agregar una dependencia, explicar por qué y revisar su licencia y su mantenimiento.
- Explicar en pocas líneas cada archivo nuevo y las decisiones importantes.
- No hacer commit sin que yo lo haya probado en el teléfono.
