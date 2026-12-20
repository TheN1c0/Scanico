package com.bravobytes.scanico.data.word

import com.bravobytes.scanico.data.pdf.LayerLine
import org.junit.Assert.assertEquals
import org.junit.Test

class ParagraphsTest {
    private fun line(text: String, y: Float, left: Float = 50f, right: Float = 500f, size: Float = 12f) =
        LayerLine(text, left, right, y, size)

    @Test
    fun joinsWrappedLinesAndSplitWords() {
        val result = Paragraphs.from(
            listOf(
                line("Estimada señora: le escribo para confir-", 700f),
                line("mar la reunión del próximo lunes en la", 685f, right = 495f),
                line("oficina.", 670f, right = 90f),
                line("Otro párrafo que empieza después.", 655f, right = 300f),
            ),
        )
        assertEquals(
            listOf(
                "Estimada señora: le escribo para confirmar la reunión del próximo lunes en la oficina.",
                "Otro párrafo que empieza después.",
            ),
            result,
        )
    }

    @Test
    fun keepsTitlesGapsAndShortItemsApart() {
        val lines = listOf(
            line("Contrato de arriendo de la casa", 760f, size = 24f),
            line("Primer párrafo que llega hasta el borde.", 735f),
            line("Segundo párrafo, separado por un espacio.", 700f),
            line("Pan", 600f, right = 70f, size = 10f),
            line("Leche", 588f, right = 80f, size = 10f),
        )
        assertEquals(lines.map { it.text }, Paragraphs.from(lines))
    }

    @Test
    fun sameRowIsSeparatedByATab() {
        val lines = listOf(line("Total", 300f, right = 90f), line("$12.990", 301f, left = 400f, right = 460f))
        assertEquals(listOf("Total\t$12.990"), Paragraphs.from(lines))
    }

    @Test
    fun amountsReadAfterAllTheItemsReturnToTheirRow() {
        val lines = listOf(
            line("Arriendo", 300f, right = 110f), line("Garantía", 280f, right = 110f),
            line("$450.000", 300f, left = 400f, right = 460f), line("$90.000", 281f, left = 405f, right = 460f),
        )
        assertEquals(listOf("Arriendo\t$450.000", "Garantía\t$90.000"), Paragraphs.from(lines))
    }

    @Test
    fun textColumnsAreNotMixed() {
        val left = listOf(line("Primera columna con texto corrido", 300f, right = 250f), line("que sigue en otro renglón.", 286f, right = 200f))
        val right = listOf(line("Segunda columna con texto corrido", 300f, left = 300f), line("que también sigue abajo.", 286f, left = 300f, right = 450f))
        assertEquals(
            listOf(
                "Primera columna con texto corrido que sigue en otro renglón.",
                "Segunda columna con texto corrido que también sigue abajo.",
            ),
            Paragraphs.from(left + right),
        )
    }
}
