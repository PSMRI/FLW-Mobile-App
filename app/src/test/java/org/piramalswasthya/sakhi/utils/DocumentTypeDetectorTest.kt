package org.piramalswasthya.sakhi.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentTypeDetectorTest {

    private fun bytes(vararg values: Int) = values.map { it.toByte() }.toByteArray()

    private fun zip(entry: String) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use {
            it.putNextEntry(ZipEntry("[Content_Types].xml")); it.closeEntry()
            it.putNextEntry(ZipEntry(entry)); it.closeEntry()
        }
    }.toByteArray()

    private fun extension(bytes: ByteArray) = DocumentTypeDetector.detect(bytes)?.extension

    @Test
    fun `finds the type from the content`() {
        assertEquals("jpg", extension(bytes(0xFF, 0xD8, 0xFF, 0xE0)))
        assertEquals("png", extension(bytes(0x89, 0x50, 0x4E, 0x47)))
        assertEquals("gif", extension("GIF89a".toByteArray()))
        assertEquals("webp", extension("RIFF0000WEBP".toByteArray()))
        assertEquals("pdf", extension("%PDF-1.7".toByteArray()))
        assertEquals("docx", extension(zip("word/document.xml")))
        assertEquals("xlsx", extension(zip("xl/workbook.xml")))
    }

    @Test
    fun `unknown content has no type`() {
        assertNull(extension(ByteArray(0)))
        assertNull(extension("hello".toByteArray()))
        assertNull(extension(zip("other/file.txt")))
    }

    @Test
    fun `only the saksham builds are Utprerona`() {
        listOf("saksham", "sakshamStag", "sakshamUat").forEach { assertTrue(isUtpreronaBuild(it)) }
        listOf("niramay", "xushrukha", "mitanin", "mitaninUat").forEach { assertFalse(isUtpreronaBuild(it)) }
    }
}
