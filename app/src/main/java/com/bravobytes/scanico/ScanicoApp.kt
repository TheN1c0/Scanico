package com.bravobytes.scanico

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.bravobytes.scanico.data.pdf.PdfThumbnail

class ScanicoApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    /** Coil sabe dibujar miniaturas de PDF; no se agrega ningún módulo de red. */
    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context)
        .components {
            add(PdfThumbnail.Key())
            add(PdfThumbnail.Fetch.Factory())
        }
        .build()
}
