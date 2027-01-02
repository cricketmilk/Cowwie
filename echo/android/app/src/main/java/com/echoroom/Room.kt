package com.echoroom

import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

/** The site and the key from the plugin's Settings > Speqi Freqi screen. */
data class Pairing(val site: String, val key: String)

/** What you can change about the room. */
data class Details(
    val slug: String = "04",
    val tag: String = "SPEQI FREQI",
    val note: String = "",
    val ttlMinutes: Int = 45,
    val open: Boolean = true,
)

/** What the site says about the room right now. */
data class RoomStatus(
    val live: Boolean,
    val details: Details,
    val until: Long,
    val here: Int,
    val said: Int,
    val url: String,
    val problem: String,
    val pocket: Boolean = false,   // the room is another phone, not a website
)

object Room {
    /**
     * Reads a pairing link, `echoroom://pair?u=<site>&k=<key>`, however it arrives: tapped,
     * scanned, or pasted with stray spaces. Null if it is anything else.
     */
    fun parsePairing(text: String?): Pairing? {
        val t = text?.trim() ?: return null
        if (!t.startsWith("echoroom://pair?", ignoreCase = true)) return null
        val q = t.substringAfter('?').split('&').mapNotNull {
            val i = it.indexOf('=')
            if (i < 1) null else it.substring(0, i) to runCatching { URLDecoder.decode(it.substring(i + 1), "UTF-8") }.getOrDefault("")
        }.toMap()
        val key = q["k"] ?: return null
        var site = q["u"] ?: return null
        if (key.length != 48 || !key.all { it in 'a'..'f' || it in '0'..'9' }) return null
        val uri = runCatching { URI(site) }.getOrNull() ?: return null
        if (uri.scheme !in setOf("https", "http") || uri.host.isNullOrEmpty() || uri.query != null || uri.fragment != null) return null
        if (!site.endsWith("/")) site += "/"
        return Pairing(site, key)
    }

    /** The room's address as people type it, which is also the hotspot's name: `example.com/04`. */
    fun address(site: String, slug: String): String =
        site.substringAfter("://").trimEnd('/') + "/" + slug.trim().trim('/')

    /** A Wi-Fi name holds 32 bytes at most. */
    fun ssidBytes(name: String): Int = name.toByteArray(Charsets.UTF_8).size

    fun parseStatus(json: String): RoomStatus {
        val o = JSONObject(json)
        return RoomStatus(
            live = o.optBoolean("live"),
            details = Details(
                slug = o.optString("slug", "04"),
                tag = o.optString("tag", "SPEQI FREQI"),
                note = o.optString("note", ""),
                ttlMinutes = o.optInt("ttl", 45),
                open = o.optBoolean("open", true),
            ),
            until = o.optLong("until", 0),
            here = o.optInt("here", 0),
            said = o.optInt("said", 0),
            url = o.optString("url", ""),
            problem = o.optString("problem", ""),
            pocket = o.optBoolean("pocket", false),
        )
    }

    fun request(key: String, action: String, details: Details?, hours: Double?): String {
        val o = JSONObject().put("key", key).put("do", action)
        if (details != null) {
            o.put("slug", details.slug.trim()).put("tag", details.tag.trim()).put("note", details.note.trim())
                .put("ttl", details.ttlMinutes).put("open", details.open)
        }
        if (hours != null) o.put("hours", hours)
        return o.toString()
    }
}
