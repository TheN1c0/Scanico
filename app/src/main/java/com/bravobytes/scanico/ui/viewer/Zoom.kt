package com.bravobytes.scanico.ui.viewer

/**
 * Acercamiento de una hoja: [scale] (1 = hoja completa) y cuánto se corrió su centro, en píxeles.
 * Las posiciones se miden desde el centro de la pantalla.
 */
data class Zoom(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f) {

    /**
     * Acerca por [change] dejando quieto el punto entre los dedos ([centerX], [centerY]) y corre la
     * hoja según el arrastre. Nunca deja ver más allá del borde de la vista ([width] x [height]).
     */
    fun transform(
        centerX: Float, centerY: Float,
        panX: Float, panY: Float,
        change: Float,
        width: Int, height: Int,
    ): Zoom {
        val newScale = (scale * change).coerceIn(1f, MAX)
        val factor = newScale / scale
        val limitX = width * (newScale - 1f) / 2f
        val limitY = height * (newScale - 1f) / 2f
        return Zoom(
            scale = newScale,
            x = (centerX - (centerX - x) * factor + panX).coerceIn(-limitX, limitX),
            y = (centerY - (centerY - y) * factor + panY).coerceIn(-limitY, limitY),
        )
    }

    /** Doble toque: acerca donde se tocó, o vuelve a la hoja completa. */
    fun toggle(centerX: Float, centerY: Float, width: Int, height: Int): Zoom =
        if (scale > 1f) Zoom() else transform(centerX, centerY, 0f, 0f, DOUBLE_TAP, width, height)

    companion object {
        const val MAX = 5f
        const val DOUBLE_TAP = 2.5f
    }
}
