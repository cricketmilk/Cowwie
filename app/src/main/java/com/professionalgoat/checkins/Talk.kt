package com.professionalgoat.checkins

import android.content.Context
import com.professionalgoat.data.Settings
import com.professionalgoat.data.Vault
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * One line of the conversation between this phone and the computer. A line is
 * text, or a file ([file] is its name and [size] its bytes). [state] is blank
 * once it is settled, "sending" while it leaves, "failed" when it did not.
 */
data class TalkLine(
    val id: String,
    val mine: Boolean,
    val text: String = "",
    val file: String = "",
    val type: String = "",
    val size: Long = 0,
    val at: Long = System.currentTimeMillis(),
    val state: String = "",
) {
    val isFile: Boolean get() = file.isNotEmpty()

    fun json(): JSONObject = JSONObject().put("id", id).put("mine", mine).put("text", text).put("file", file)
        .put("type", type).put("size", size).put("at", at).put("state", state)

    companion object {
        fun from(o: JSONObject): TalkLine = TalkLine(
            o.optString("id"), o.optBoolean("mine"), o.optString("text"), o.optString("file"),
            o.optString("type"), o.optLong("size"), o.optLong("at"), o.optString("state"),
        )

        /** A name that is safe as a file name anywhere: no path, nothing a file system refuses. */
        fun safeName(name: String): String =
            name.substringAfterLast('/').substringAfterLast('\\').map { if (it.code < 32 || it in "\\/:*?\"<>|") '_' else it }
                .joinToString("").trim().trim('.').take(120).ifBlank { "file" }
    }
}

/**
 * The conversation as this phone keeps it, in the app's private files: the
 * lines in one sealed file, and each file that was sent or received beside
 * them, encrypted with a key that is itself sealed by the [Vault]. The
 * computer keeps nothing; this is the only copy.
 */
class TalkStore(context: Context, private val settings: Settings) {
    private val dir = File(context.filesDir, "talk")
    private val log = File(dir, "lines")

    fun lines(): List<TalkLine> = synchronized(LOCK) {
        try {
            if (!log.isFile) return emptyList()
            val arr = JSONArray(Vault.open(log.readText()))
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(TalkLine::from) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun write(lines: List<TalkLine>) {
        dir.mkdirs()
        val tmp = File(dir, "lines.tmp")
        tmp.writeText(Vault.seal(JSONArray(lines.map { it.json() }).toString()))
        if (!tmp.renameTo(log)) { log.delete(); tmp.renameTo(log) }
    }

    fun add(line: TalkLine) = synchronized(LOCK) { write(lines().filterNot { it.id == line.id } + line) }

    fun setState(id: String, state: String) = synchronized(LOCK) { write(lines().map { if (it.id == id) it.copy(state = state) else it }) }

    fun has(id: String): Boolean = lines().any { it.id == id }

    fun putFile(id: String, bytes: ByteArray) {
        dir.mkdirs()
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key(), "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(id.toByteArray(Charsets.UTF_8))
        File(dir, name(id)).writeBytes(iv + cipher.doFinal(bytes))
    }

    /** The file's bytes, or null when it is not here (cleared, or never finished arriving). */
    fun file(id: String): ByteArray? = try {
        val all = File(dir, name(id)).readBytes()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key(), "AES"), GCMParameterSpec(128, all, 0, 12))
        cipher.updateAAD(id.toByteArray(Charsets.UTF_8))
        cipher.doFinal(all, 12, all.size - 12)
    } catch (_: Exception) {
        null
    }

    /** Forgets the conversation and every file in it. */
    fun clear() = synchronized(LOCK) { dir.listFiles()?.forEach { it.delete() }; Unit }

    private fun name(id: String) = "f-" + Drop.sha256Hex(id).take(32)

    private fun key(): ByteArray {
        var k = settings.talkKey
        if (k.isBlank()) { k = Drop.newToken(32); settings.talkKey = k }
        return java.util.Base64.getUrlDecoder().decode(k)
    }

    private companion object { val LOCK = Any() }
}

/** The phone's side of the chat: asking the site, taking what waits, sending. Blocking; never on the main thread. */
object TalkLink {

    /** [there]: seconds since the computer's page last asked (null: never, or unknown). [old]: the plugin predates the chat. */
    class Round(val there: Int?, val arrived: Int, val old: Boolean = false, val reached: Boolean = true)

    /** The computer counts as connected when its page asked within this many seconds. */
    const val HERE_SECONDS = 12

    /**
     * One round with the site. Everything waiting is fetched, opened and kept, and only then is
     * the site told to let go of it, so nothing is lost if this is interrupted. Never throws.
     */
    @Synchronized
    fun sync(settings: Settings, store: TalkStore, quiet: Boolean = false): Round {
        if (!settings.dropPaired) return Round(null, 0, reached = false)
        val client = DropClient(settings.dropSite)
        val channel = settings.dropChannel; val take = settings.dropTake; val key = settings.dropKey
        return try {
            val first = client.talk(channel, take, quiet = quiet)
            if (first.items.isEmpty()) return Round(first.there, 0)
            val got = mutableListOf<String>()
            var arrived = 0
            for (item in first.items) {
                if (store.has(item.id)) { got += item.id; continue }
                val label = try {
                    JSONObject(String(Drop.unseal(key, channel, item.iv, item.ct), Charsets.UTF_8))
                } catch (_: Exception) {
                    got += item.id; continue // not sealed with this key: nothing this phone can read
                }
                if (label.optString("k") == "file") {
                    val out = java.io.ByteArrayOutputStream()
                    try {
                        for (i in 0 until item.pieces) {
                            val (iv, ct) = client.piece(channel, take, item.id, i)
                            out.write(Drop.unseal(key, Drop.pieceAad(channel, item.id, i), iv, ct))
                        }
                    } catch (_: Exception) {
                        continue // try again next round; it is still on the site
                    }
                    if (out.size() > Drop.MAX_FILE + Drop.PIECE) { got += item.id; continue }
                    store.putFile(item.id, out.toByteArray())
                    store.add(TalkLine(item.id, mine = false, file = TalkLine.safeName(label.optString("name")), type = label.optString("type").take(100), size = out.size().toLong()))
                } else {
                    store.add(TalkLine(item.id, mine = false, text = label.optString("text")))
                }
                got += item.id; arrived++
            }
            val there = if (got.isEmpty()) first.there else try { client.talk(channel, take, got, quiet).there } catch (_: Exception) { first.there }
            if (arrived > 0) settings.talkUnread += arrived
            Round(there, arrived)
        } catch (_: PortalTooOld) {
            Round(null, 0, old = true)
        } catch (_: Exception) {
            Round(null, 0, reached = false)
        }
    }

    /** Sends [text]. The line is kept whether or not it went; its state says which. Throws what went wrong. */
    fun sendText(settings: Settings, store: TalkStore, text: String, id: String = Drop.newToken(16)) {
        store.add(TalkLine(id, mine = true, text = text, state = "sending"))
        try {
            val (iv, ct) = Drop.seal(settings.dropKey, settings.dropChannel, JSONObject().put("k", "text").put("text", text).toString().toByteArray(Charsets.UTF_8))
            DropClient(settings.dropSite).put(settings.dropChannel, settings.dropTake, id, iv, ct, 0)
            store.setState(id, "")
        } catch (e: Exception) {
            store.setState(id, "failed"); throw e
        }
    }

    /** Sends a file in pieces; [progress] hears how many of how many have gone. */
    fun sendFile(settings: Settings, store: TalkStore, name: String, type: String, bytes: ByteArray, progress: (Int, Int) -> Unit = { _, _ -> }) {
        if (bytes.isEmpty()) throw DropException("That file is empty.")
        if (bytes.size > Drop.MAX_FILE) throw DropException("That file is over 10 MB, which is the most that can be sent.")
        val id = Drop.newToken(16)
        val safe = TalkLine.safeName(name)
        val channel = settings.dropChannel; val take = settings.dropTake; val key = settings.dropKey
        val pieces = (bytes.size + Drop.PIECE - 1) / Drop.PIECE
        store.putFile(id, bytes)
        store.add(TalkLine(id, mine = true, file = safe, type = type, size = bytes.size.toLong(), state = "sending"))
        try {
            val client = DropClient(settings.dropSite)
            val label = JSONObject().put("k", "file").put("name", safe).put("type", type).put("size", bytes.size)
            val (iv, ct) = Drop.seal(key, channel, label.toString().toByteArray(Charsets.UTF_8))
            client.put(channel, take, id, iv, ct, pieces)
            for (i in 0 until pieces) {
                val part = bytes.copyOfRange(i * Drop.PIECE, minOf(bytes.size, (i + 1) * Drop.PIECE))
                val (piv, pct) = Drop.seal(key, Drop.pieceAad(channel, id, i), part)
                client.putPiece(channel, take, id, i, piv, pct)
                progress(i + 1, pieces)
            }
            store.setState(id, "")
        } catch (e: Exception) {
            store.setState(id, "failed"); throw e
        }
    }
}
