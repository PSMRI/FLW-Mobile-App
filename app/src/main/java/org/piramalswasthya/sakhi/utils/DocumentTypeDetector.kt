package org.piramalswasthya.sakhi.utils

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

data class DocumentType(val extension: String, val mimeType: String)

/** Finds a file's type from its content, for files that arrive without a name or type. */
object DocumentTypeDetector {

    private val JPEG = DocumentType("jpg", "image/jpeg")
    private val PNG = DocumentType("png", "image/png")
    private val WEBP = DocumentType("webp", "image/webp")
    private val GIF = DocumentType("gif", "image/gif")
    private val PDF = DocumentType("pdf", "application/pdf")
    private val DOCX = DocumentType(
        "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    )
    private val XLSX = DocumentType(
        "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    )

    /** Null when the type is not one the app can show or open. */
    fun detect(bytes: ByteArray): DocumentType? = when {
        bytes.hasAt(0, 0xFF, 0xD8, 0xFF) -> JPEG
        bytes.hasAt(0, 0x89, 0x50, 0x4E, 0x47) -> PNG
        bytes.hasAt(0, 0x25, 0x50, 0x44, 0x46) -> PDF
        bytes.hasAt(0, 0x47, 0x49, 0x46, 0x38) -> GIF
        bytes.hasAt(0, 0x52, 0x49, 0x46, 0x46) && bytes.hasAt(8, 0x57, 0x45, 0x42, 0x50) -> WEBP
        bytes.hasAt(0, 0x50, 0x4B, 0x03, 0x04) -> officeType(bytes)
        else -> null
    }

    private fun officeType(bytes: ByteArray): DocumentType? = try {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            generateSequence { zip.nextEntry }.firstNotNullOfOrNull {
                when {
                    it.name.startsWith("word/") -> DOCX
                    it.name.startsWith("xl/") -> XLSX
                    else -> null
                }
            }
        }
    } catch (e: Exception) {
        null
    }

    private fun ByteArray.hasAt(offset: Int, vararg expected: Int): Boolean =
        size >= offset + expected.size &&
            expected.indices.all { this[offset + it] == expected[it].toByte() }
}
