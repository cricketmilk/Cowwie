package com.professionalgoat.checkins

import android.content.Context
import android.net.Uri
import java.io.ByteArrayInputStream

/** Reads a new-hire list out of a file someone picked or shared: .xlsx, .csv, .tsv or plain text. */
object ListSource {

    private const val MAX_BYTES = 20 * 1024 * 1024

    /** The file as text [HireImport] can read. Throws with a sentence fit to show when it cannot. */
    fun read(context: Context, uri: Uri): String {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_BYTES) throw IllegalArgumentException("That file is too large to be a hire list")
            }
            out.toByteArray()
        } ?: throw IllegalArgumentException("Couldn't open that file")
        return decode(bytes)
    }

    internal fun decode(bytes: ByteArray): String {
        fun b(i: Int) = bytes.getOrNull(i)?.toInt()?.and(0xFF) ?: -1
        return when {
            b(0) == 'P'.code && b(1) == 'K'.code -> XlsxReader.toTsv(ByteArrayInputStream(bytes))
            b(0) == 0xD0 && b(1) == 0xCF ->
                throw IllegalArgumentException("That is an old-style .xls workbook. Save it as .xlsx, or copy the rows and paste them here.")
            b(0) == 0xFF && b(1) == 0xFE -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            b(0) == 0xFE && b(1) == 0xFF -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            b(0) == 0xEF && b(1) == 0xBB && b(2) == 0xBF -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            else -> String(bytes, Charsets.UTF_8)
        }
    }
}
