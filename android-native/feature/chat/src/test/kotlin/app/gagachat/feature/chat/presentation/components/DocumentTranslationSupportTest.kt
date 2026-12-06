package app.gagachat.feature.chat.presentation.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The document-translation entry point is only offered for PDFs, because that is
 * the only format the on-device renderer can read. These tests pin that contract
 * so the UI never promises translation for a format it cannot open.
 */
class DocumentTranslationSupportTest {

    @Test
    fun acceptsPdfRegardlessOfCase() {
        assertTrue(isTranslatableDocument("report.pdf"))
        assertTrue(isTranslatableDocument("REPORT.PDF"))
        assertTrue(isTranslatableDocument("Quarterly Report.Pdf"))
    }

    @Test
    fun rejectsOtherFormats() {
        assertFalse(isTranslatableDocument("notes.docx"))
        assertFalse(isTranslatableDocument("sheet.xlsx"))
        assertFalse(isTranslatableDocument("photo.jpg"))
        assertFalse(isTranslatableDocument("archive.zip"))
    }

    @Test
    fun rejectsMissingOrEmptyNames() {
        assertFalse(isTranslatableDocument(null))
        assertFalse(isTranslatableDocument(""))
        assertFalse(isTranslatableDocument("pdf"))
    }

    @Test
    fun rejectsLookalikeExtensions() {
        assertFalse(isTranslatableDocument("report.pdf.exe"))
        assertFalse(isTranslatableDocument("report.pdfx"))
    }
}
