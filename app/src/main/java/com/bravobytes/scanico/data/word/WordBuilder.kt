package com.bravobytes.scanico.data.word

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Escribe un .docx (un zip con XML adentro) con lo mínimo que piden Word y Google Docs:
 * párrafos de texto en hojas A4. Cada hoja del documento empieza en una página nueva.
 */
object WordBuilder {
    const val MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

    /** [pages]: los párrafos de cada hoja. Una hoja sin texto queda como página en blanco. */
    fun write(pages: List<List<String>>, output: OutputStream) {
        require(pages.isNotEmpty()) { "El documento no tiene páginas" }
        val zip = ZipOutputStream(output)
        fun entry(name: String, xml: String) {
            zip.putNextEntry(ZipEntry(name))
            zip.write((HEADER + xml).toByteArray())
            zip.closeEntry()
        }
        entry("[Content_Types].xml", CONTENT_TYPES)
        entry("_rels/.rels", relationship("officeDocument", "word/document.xml"))
        entry("word/_rels/document.xml.rels", relationship("styles", "styles.xml"))
        entry("word/styles.xml", STYLES)
        entry("word/document.xml", document(pages))
        zip.finish()
        zip.flush()
    }

    private fun document(pages: List<List<String>>) = buildString {
        append("<w:document $NAMESPACE><w:body>")
        pages.forEachIndexed { index, paragraphs ->
            paragraphs.ifEmpty { listOf("") }.forEachIndexed { i, text ->
                append("<w:p>")
                if (index > 0 && i == 0) append("<w:pPr><w:pageBreakBefore/></w:pPr>")
                append("<w:r>")
                text.split('\t').forEachIndexed { part, piece ->
                    if (part > 0) append("<w:tab/>")
                    append("<w:t xml:space=\"preserve\">").append(escape(piece)).append("</w:t>")
                }
                append("</w:r></w:p>")
            }
        }
        // A4 con márgenes de 2,5 cm, en veinteavos de punto.
        append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>")
        append("<w:pgMar w:top=\"1417\" w:right=\"1417\" w:bottom=\"1417\" w:left=\"1417\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/>")
        append("</w:sectPr></w:body></w:document>")
    }

    private fun escape(text: String) = buildString {
        for (c in text) when {
            c == '&' -> append("&amp;")
            c == '<' -> append("&lt;")
            c == '>' -> append("&gt;")
            c < ' ' -> Unit // XML no admite caracteres de control
            else -> append(c)
        }
    }

    private const val HEADER = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
    private const val NAMESPACE = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\""

    private fun relationship(type: String, target: String) =
        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/$type\" " +
            "Target=\"$target\"/></Relationships>"

    private const val CONTENT_TYPES =
        "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Override PartName=\"/word/document.xml\" ContentType=\"$MIME.main+xml\"/>" +
            "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>" +
            "</Types>"

    /** Calibri 11 y 6 puntos entre párrafos; idioma español para el corrector. */
    private const val STYLES =
        "<w:styles $NAMESPACE><w:docDefaults>" +
            "<w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Calibri\" w:hAnsi=\"Calibri\" w:eastAsia=\"Calibri\" w:cs=\"Calibri\"/>" +
            "<w:sz w:val=\"22\"/><w:lang w:val=\"es-CL\"/></w:rPr></w:rPrDefault>" +
            "<w:pPrDefault><w:pPr><w:spacing w:after=\"120\"/></w:pPr></w:pPrDefault>" +
            "</w:docDefaults></w:styles>"
}
