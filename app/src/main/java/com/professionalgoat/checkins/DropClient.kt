package com.professionalgoat.checkins

import com.professionalgoat.data.Settings
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** A sentence fit to show. */
open class DropException(message: String) : Exception(message)

/** The plugin on the site is older than the chat and the eye. */
class PortalTooOld : DropException("The portal on the site needs updating before the chat can be used.")

/** Talks to the Goat Drop plugin on the paired site. Blocking: call off the main thread. */
class DropClient(private val site: String) {

    /** Where the page lives: the long slug for the link, the short door for typing. */
    data class Place(val slug: String, val door: String)

    /**
     * Pairs this phone. [code] is the setup code from the plugin's settings
     * screen; [previous] (channel to take-secret) re-keys an existing pairing
     * instead, which is how a link is reset without the code.
     */
    fun register(channel: String, take: String, code: String? = null, previous: Pair<String, String>? = null): Place {
        val body = JSONObject().put("channel", channel).put("take_hash", Drop.sha256Hex(take))
        if (code != null) body.put("code", code.trim().lowercase())
        if (previous != null) body.put("old_channel", previous.first).put("old_take", previous.second)
        val (status, json) = post("/register", body)
        return when {
            status == 200 && json?.optBoolean("ok") == true -> {
                val slug = json.optString("slug")
                val door = json.optString("door")
                if (slug.isBlank()) throw DropException("The site answered without a page address.")
                if (door.isBlank()) throw DropException("The Goat Drop plugin on the site is an older version. Upload the new goat-drop.zip and try again.")
                Place(slug, door)
            }
            status == 403 -> throw DropException(if (code != null) "That setup code isn't right. It changes after each pairing: check the plugin's settings screen." else "The site no longer recognises this phone. Pair again with a setup code.")
            status == 429 -> throw DropException("Too many tries. Wait ten minutes and try again.")
            status == 404 -> throw DropException("Goat Drop isn't answering on that site. Is the plugin installed and activated?")
            else -> throw DropException("The site answered $status. Is the Goat Drop plugin installed and activated?")
        }
    }

    /** What a collection brings back: the drops, and an update to the plugin that is waiting for this phone's say. */
    class Taken(val drops: List<Pair<String, String>>, val update: PortalUpdate?)

    /** Whatever is waiting, as (iv, ciphertext) pairs. The site deletes them as it hands them over. */
    fun take(channel: String, take: String): List<Pair<String, String>> = collect(channel, take).drops

    fun collect(channel: String, take: String): Taken {
        val (status, json) = post("/c/$channel/take", JSONObject().put("take", take))
        if (status != 200 || json?.optBoolean("ok") != true) throw DropException("take failed: $status")
        val drops = json.optJSONArray("drops")
        val list = if (drops == null) emptyList() else (0 until drops.length()).mapNotNull { i ->
            val o = drops.optJSONObject(i) ?: return@mapNotNull null
            val iv = o.optString("iv"); val ct = o.optString("ct")
            if (iv.isBlank() || ct.isBlank()) null else iv to ct
        }
        return Taken(list, PortalUpdate.from(json.optJSONObject("update")))
    }

    /** Where the plugin stands: its version, an update waiting for approval, one already approved. */
    /** [looked] is the site's own sentence about when it last looked for a release and what came of it. */
    class UpdateStatus(val current: String, val waiting: PortalUpdate?, val approved: String?, val looked: String = "")

    /** Asks what is waiting. With [look] the site checks for a new release first (unless it did in the last minute). */
    fun updateStatus(channel: String, take: String, look: Boolean): UpdateStatus {
        val (status, json) = post("/c/$channel/update", JSONObject().put("take", take).put("look", look))
        return when {
            status == 200 && json?.optBoolean("ok") == true ->
                UpdateStatus(json.optString("current"), PortalUpdate.from(json.optJSONObject("waiting")), json.optString("approved").takeIf { it.isNotBlank() && it != "null" }, json.optString("looked").take(400))
            status == 404 -> throw DropException("The plugin on the site is too old to update this way. Upload the new goat-drop.zip once.")
            status == 403 -> throw DropException("The site no longer recognises this phone. Pair again with a setup code.")
            status == 429 -> throw DropException("Too many tries. Wait ten minutes and try again.")
            else -> throw DropException("The site answered $status.")
        }
    }

    /**
     * This phone's say on [update]: approve it for installing, or dismiss it.
     * The version and fingerprint shown are sent back, so the say can only
     * land on the file that was shown.
     */
    fun decide(channel: String, take: String, update: PortalUpdate, approve: Boolean) {
        val body = JSONObject().put("take", take).put("version", update.version).put("sha256", update.sha256).put("approve", approve)
        val (status, json) = post("/c/$channel/update/decide", body)
        when {
            status == 200 && json?.optBoolean("ok") == true -> Unit
            status == 409 -> throw DropException("The update on the site is no longer the one shown here. Nothing was approved. Check again.")
            status == 403 -> throw DropException("The site no longer recognises this phone. Pair again with a setup code.")
            status == 429 -> throw DropException("Too many tries. Wait ten minutes and try again.")
            else -> throw DropException("The site answered $status. Nothing was approved.")
        }
    }

    // ------------------------------------------------------------------ the chat

    /** Something waiting for this phone: a sealed message or a file's label, and how many pieces follow. */
    class TalkItem(val id: String, val iv: String, val ct: String, val pieces: Int)

    /** [there]: seconds since the page on the computer last asked, or null if it never has. */
    class Talked(val there: Int?, val items: List<TalkItem>)

    /**
     * "I am here." Lets go of [got] on the site and hears what is waiting. With [quiet] the phone
     * is not counted as here, which is how a check in the background leaves the computer's eye shut.
     */
    fun talk(channel: String, take: String, got: List<String> = emptyList(), quiet: Boolean = false): Talked {
        val body = JSONObject().put("take", take)
        if (got.isNotEmpty()) body.put("got", org.json.JSONArray(got))
        if (quiet) body.put("quiet", true)
        val (status, json) = post("/c/$channel/talk", body)
        if (status == 404) throw PortalTooOld()
        talkFailed(status, json)
        val there = if (json!!.isNull("there")) null else json.optInt("there", -1).takeIf { it >= 0 }
        val arr = json.optJSONArray("items")
        val items = if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id"); val iv = o.optString("iv"); val ct = o.optString("ct")
            if (id.isBlank() || iv.isBlank() || ct.isBlank()) null else TalkItem(id, iv, ct, o.optInt("n", 0))
        }
        return Talked(there, items)
    }

    /** A message, or a file's label with [pieces] to follow. */
    fun put(channel: String, take: String, id: String, iv: String, ct: String, pieces: Int) {
        val (status, json) = post("/c/$channel/talk/put", JSONObject().put("take", take).put("id", id).put("iv", iv).put("ct", ct).put("n", pieces), slow = true)
        if (status == 404) throw PortalTooOld()
        talkFailed(status, json)
    }

    fun putPiece(channel: String, take: String, id: String, i: Int, iv: String, ct: String) {
        val (status, json) = post("/c/$channel/talk/put", JSONObject().put("take", take).put("id", id).put("i", i).put("iv", iv).put("ct", ct), slow = true)
        talkFailed(status, json)
    }

    fun piece(channel: String, take: String, id: String, i: Int): Pair<String, String> {
        val (status, json) = post("/c/$channel/talk/get", JSONObject().put("take", take).put("id", id).put("i", i), slow = true)
        if (status == 404) throw DropException("That file is no longer waiting on the site.")
        talkFailed(status, json)
        return json!!.optString("iv") to json.optString("ct")
    }

    private fun talkFailed(status: Int, json: JSONObject?) {
        if (status == 200 && json?.optBoolean("ok") == true) return
        throw DropException(
            when {
                status == 403 -> "The site no longer recognises this phone. Pair again with a setup code."
                status == 429 && json?.optString("error") == "queue_full" -> "The site is holding as much as it will until the computer collects. Open the chat on the computer, then try again."
                status == 429 -> "Too many requests for the moment. Try again in a few minutes."
                status == 413 -> "That is too large to send."
                status == 507 -> "The site has no room to hold that."
                else -> "The site answered $status."
            },
        )
    }

    private fun post(route: String, body: JSONObject, slow: Boolean = false): Pair<Int, JSONObject?> {
        val conn = try {
            URL(Drop.apiUrl(site, route)).openConnection() as HttpURLConnection
        } catch (_: Exception) {
            throw DropException("That doesn't look like a site address.")
        }
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 8000
            conn.readTimeout = if (slow) 40000 else 12000
            conn.doOutput = true
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = conn.responseCode
            val text = (if (status in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            return status to try { JSONObject(text) } catch (_: Exception) { null }
        } catch (e: DropException) {
            throw e
        } catch (_: Exception) {
            throw DropException("Couldn't reach $site. Check the address and your connection.")
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * A release of the Goat Drop plugin that the site is holding and will not
 * install until this phone approves it. [sha256] is the fingerprint of the
 * exact file; [published] is when it was released (ISO-8601, may be blank).
 */
data class PortalUpdate(val version: String, val sha256: String, val published: String) {
    /** The fingerprint in groups of four, for reading against another copy of it. */
    val fingerprint: String get() = sha256.chunked(4).joinToString(" ")

    /** The first and last groups: enough to compare at a glance. */
    val shortFingerprint: String get() = if (sha256.length >= 16) sha256.take(8) + " … " + sha256.takeLast(8) else sha256

    fun store(): String = listOf(version, sha256, published).joinToString("\n")

    companion object {
        private val VERSION = Regex("^\\d+\\.\\d+\\.\\d+$")
        private val SHA = Regex("^[a-f0-9]{64}$")

        fun from(o: JSONObject?): PortalUpdate? = o?.let { of(it.optString("version"), it.optString("sha256"), it.optString("published")) }

        fun parse(stored: String): PortalUpdate? = stored.split('\n').let { if (it.size < 2) null else of(it[0], it[1], it.getOrElse(2) { "" }) }

        /** Null unless it is a version and a SHA-256: what is shown for approval is never free text from the site. */
        private fun of(version: String, sha: String, published: String): PortalUpdate? =
            if (VERSION.matches(version) && SHA.matches(sha)) PortalUpdate(version, sha, published.filter { it.isLetterOrDigit() || it in "-:.+" }.take(32)) else null
    }
}

/** Collecting what the other computer sent, and keeping it until it has been looked at. */
object DropInbox {

    /**
     * Fetches and decrypts anything waiting and adds it to what is already
     * held for review. Returns true when something new arrived. Never throws:
     * a site that is away is simply tried again later.
     */
    fun collect(settings: Settings): Boolean {
        if (!settings.dropPaired) return false
        return try {
            val taken = DropClient(settings.dropSite).collect(settings.dropChannel, settings.dropTake)
            // An update to the plugin that is waiting for this phone's say, or none.
            val waiting = taken.update?.store().orEmpty()
            if (settings.dropUpdate != waiting) settings.dropUpdate = waiting
            val texts = taken.drops.mapNotNull { (iv, ct) ->
                try { Drop.decrypt(settings.dropKey, settings.dropChannel, iv, ct) } catch (_: Exception) { null }
            }.filter { it.isNotBlank() }
            if (texts.isEmpty()) return false
            // The page marks a note about a case on its first line; everything else is a hire list.
            val (notes, lists) = texts.partition { Drop.isNote(it) }
            if (lists.isNotEmpty()) settings.dropPending = (listOf(settings.dropPending) + lists).filter { it.isNotBlank() }.joinToString("\n")
            if (notes.isNotEmpty()) {
                settings.casePending = (listOf(settings.casePending) + notes.map { Drop.noteText(it) }).filter { it.isNotBlank() }.joinToString("\n")
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Pairs with [siteInput] using a setup code, or re-keys the current
     * pairing when [code] is null. A fresh passphrase is drawn from [words]
     * each time, and the key and channel are what it derives to, so the
     * passphrase typed at the site's door and the link both reach this phone.
     *
     * The site's door is part of the derivation and is only learned by
     * registering, so a first pairing registers twice: once to learn the door,
     * then again (as this phone) under the channel the passphrase gives.
     */
    fun pair(settings: Settings, siteInput: String, code: String?, words: List<String>) {
        val site = Drop.normalizeSite(siteInput) ?: throw DropException("Enter the site's address, like llluminarium.com.")
        val client = DropClient(site)
        var previous = if (code == null && settings.dropPaired) settings.dropChannel to settings.dropTake else null
        if (code == null && previous == null) throw DropException("Enter the setup code from the plugin's settings screen.")

        var door = settings.dropDoor
        if (previous == null || door.isBlank()) {
            val channel = Drop.newToken(Drop.CHANNEL_BYTES)
            val take = Drop.newToken(Drop.TAKE_BYTES)
            door = client.register(channel, take, code, previous).door
            previous = channel to take
        }
        val passphrase = Drop.newPassphrase(words)
        val derived = Drop.derive(passphrase, door)
        val take = Drop.newToken(Drop.TAKE_BYTES)
        val place = client.register(derived.channel, take, null, previous)
        if (place.door != door) throw DropException("The site's address changed while pairing. Try again.")
        settings.setDrop(site, place.slug, place.door, derived.channel, derived.key, take, passphrase)
    }

    fun words(context: android.content.Context): List<String> =
        context.assets.open("drop-words.txt").bufferedReader().useLines { lines -> lines.map { it.trim() }.filter { it.isNotEmpty() }.toList() }

    fun link(settings: Settings): String = Drop.pageLink(settings.dropSite, settings.dropSlug, settings.dropChannel, settings.dropKey)
}
