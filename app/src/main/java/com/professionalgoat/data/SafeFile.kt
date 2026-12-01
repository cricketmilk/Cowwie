package com.professionalgoat.data

import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate

/**
 * A small file that is hard to lose. Everything the app remembers (the
 * roster, follow-ups, who gets each list) lives in files like this, so the
 * rules are strict:
 *
 * - A write goes to a temporary file, is forced to disk, and is then renamed
 *   over the real one: a crash or a dead battery mid-write leaves the old
 *   version, never half of a new one.
 * - The version being replaced is kept as `.prev`, and the first write of each
 *   day keeps the day's starting version as a dated snapshot ([keepDays] of
 *   them) under `backups/`.
 * - A file that will not parse is never overwritten and never read as "empty":
 *   it is moved aside as `.corrupt-…` and the newest good copy is used instead.
 * - What is written is sealed with the phone's own key ([Vault]), so the files
 *   and their snapshots are unreadable off this phone.
 */
class SafeFile(
    private val file: File,
    private val keepDays: Int = 14,
    private val today: () -> LocalDate = { LocalDate.now() },
) {
    private val dir: File get() = File(file.parentFile, "backups")
    private val prev: File get() = File(dir, file.name + ".prev")
    private val tmp: File get() = File(file.parentFile, file.name + ".tmp")

    /** Dated snapshots, newest first. */
    private fun snapshots(): List<File> =
        dir.listFiles { f -> f.name.startsWith(file.name + ".") && f.name.removePrefix(file.name + ".").matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }
            ?.sortedByDescending { it.name }.orEmpty()

    /**
     * What the file holds, through [parse]; null only when there is nothing
     * anywhere. [parse] should throw on anything it cannot make sense of.
     */
    fun <T> load(parse: (String) -> T): T? {
        if (file.exists()) {
            try {
                return parse(Vault.open(file.readText()))
            } catch (_: Exception) {
                // Keep the evidence, and keep it out of the way of the next write.
                file.renameTo(File(file.parentFile, "${file.name}.corrupt-${System.currentTimeMillis()}"))
            }
        }
        // Newest first: an interrupted write's temp file, the previous version, then the dated snapshots.
        for (candidate in listOf(tmp, prev) + snapshots()) {
            if (!candidate.exists()) continue
            try {
                val text = candidate.readText()
                val value = parse(Vault.open(text))
                commit(text) // as it was stored: sealed stays sealed
                return value
            } catch (_: Exception) {
            }
        }
        return null
    }

    fun write(text: String) {
        try {
            dir.mkdirs()
            if (file.exists()) {
                val snapshot = File(dir, "${file.name}.${today()}")
                if (!snapshot.exists()) file.copyTo(snapshot)
                file.copyTo(prev, overwrite = true)
                snapshots().drop(keepDays).forEach { it.delete() }
            }
            // Copies kept from before there was a key are sealed too: nothing is left lying in the clear.
            for (old in listOf(prev) + snapshots()) {
                if (!old.exists()) continue
                val text = old.readText()
                if (!Vault.isSealed(text)) Vault.seal(text).takeIf { it != text }?.let { old.writeText(it) }
            }
        } catch (_: Exception) {
            // A backup that cannot be made must not stop the save itself.
        }
        // Sealed with the phone's own key (see Vault); plain only when the phone has none.
        commit(Vault.seal(text))
    }

    /** Temp file, forced to disk, renamed into place. */
    private fun commit(text: String) {
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            try { out.fd.sync() } catch (_: Exception) { }
        }
        if (!tmp.renameTo(file)) {
            file.writeText(text)
            tmp.delete()
        }
    }

    /** What the file holds, opened, for a backup; null when there is none or it cannot be read. */
    fun raw(): String? = try { if (file.exists()) Vault.open(file.readText()) else null } catch (_: Exception) { null }
}
