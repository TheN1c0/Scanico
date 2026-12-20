package com.bravobytes.scanico.data.word

import com.bravobytes.scanico.data.pdf.LayerLine
import kotlin.math.abs

/**
 * El OCR entrega renglones sueltos. Aquí se juntan en párrafos, para que en Word el texto fluya
 * al editarlo. Es una aproximación por posición: ante la duda, el renglón queda aparte.
 */
object Paragraphs {
    private class Paragraph(var last: LayerLine) {
        val text = StringBuilder(last.text)
        var wrapped = false
    }

    /** Párrafos de una hoja. Dos textos en la misma fila ("Total" y "$12.990") quedan separados por una tabulación. */
    fun from(lines: List<LayerLine>): List<String> {
        val paragraphs = mutableListOf<Paragraph>()
        for (line in lines.filter { it.text.isNotBlank() }) {
            val current = paragraphs.lastOrNull()
            if (current != null && continues(current.last, line, lines)) {
                current.text.appendWrapped(line.text)
                current.last = line
                current.wrapped = true
            } else {
                paragraphs += Paragraph(line)
            }
        }
        // En una boleta el OCR suele leer primero todos los conceptos y después todos los montos: se
        // devuelve cada monto a su fila. Solo renglones sueltos, para no mezclar columnas de texto.
        val rows = mutableListOf<Paragraph>()
        for (paragraph in paragraphs) {
            val row = if (paragraph.wrapped) null else rows.lastOrNull { !it.wrapped && sameRow(it.last, paragraph.last) }
            if (row == null) {
                rows += paragraph
            } else {
                row.text.append('\t').append(paragraph.text)
                row.last = paragraph.last
            }
        }
        return rows.map { it.text.toString() }
    }

    private fun sameRow(a: LayerLine, b: LayerLine) =
        abs(a.baseline - b.baseline) < 0.5f * minOf(a.size, b.size) && b.left >= a.right

    /** [next] sigue el párrafo de [last] si está justo debajo, alineado, y [last] llegaba al borde de su columna. */
    private fun continues(last: LayerLine, next: LayerLine, all: List<LayerLine>): Boolean {
        val size = maxOf(last.size, next.size)
        if (minOf(last.size, next.size) < 0.65f * size) return false // título y texto
        if (last.baseline - next.baseline !in 0f..1.9f * size) return false
        if (abs(last.left - next.left) > 3f * size) return false // deja pasar la sangría
        val column = all.filter { abs(it.left - next.left) <= 3f * size }
        val left = column.minOf { it.left }
        val right = column.maxOf { it.right }
        return last.right - left >= 0.85f * (right - left) && last.text.length >= MIN_WRAPPED
    }

    /** Un renglón más corto que esto casi siempre es un dato suelto (lista, boleta), no un párrafo cortado. */
    private const val MIN_WRAPPED = 25

    private fun StringBuilder.appendWrapped(text: String) {
        val splitWord = length >= 2 && last() == '-' && this[length - 2].isLetter() && text.first().isLowerCase()
        if (splitWord) setLength(length - 1) else append(' ')
        append(text)
    }
}
