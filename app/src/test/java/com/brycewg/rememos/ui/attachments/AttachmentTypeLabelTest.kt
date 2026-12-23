package com.brycewg.rememos.ui.attachments

import org.junit.Assert.assertEquals
import org.junit.Test

class AttachmentTypeLabelTest {
    @Test
    fun pdfMimeBecomesPdf() {
        assertEquals("PDF", attachmentTypeLabel("report.pdf", "application/pdf"))
        assertEquals("PDF", attachmentTypeLabel("report", "application/pdf"))
    }

    @Test
    fun otherTypesUseUppercaseExtension() {
        assertEquals("DOCX", attachmentTypeLabel("notes.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        assertEquals("ZIP", attachmentTypeLabel("archive.tar.zip", "application/octet-stream"))
        assertEquals("TXT", attachmentTypeLabel("readme.txt", ""))
    }

    @Test
    fun missingExtensionFallsBackToMimeSubtype() {
        assertEquals("JSON", attachmentTypeLabel("payload", "application/json"))
        assertEquals("PLAIN", attachmentTypeLabel("payload", "text/plain"))
        assertEquals("", attachmentTypeLabel("payload", ""))
    }
}
