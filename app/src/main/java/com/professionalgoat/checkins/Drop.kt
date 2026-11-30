package com.professionalgoat.checkins

import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The phone's half of the paste page (the Goat Drop WordPress plugin, in
 * `wordpress/goat-drop`). A list pasted on another computer is encrypted in
 * that browser with a key that exists only in the page's link and here; the
 * site between them holds text it cannot read. This file is the format both
 * sides agree on: the link, the route addresses, and the cipher.
 *
 * AES-256-GCM, 12-byte nonce, 128-bit tag, the channel id as associated data
 * so a ciphertext cannot be replayed onto another channel. Everything on the
 * wire is base64url without padding.
 */
object Drop {

    const val CHANNEL_BYTES = 16
    const val KEY_BYTES = 32
    const val TAKE_BYTES = 32

    private val random = SecureRandom()
    private val enc = Base64.getUrlEncoder().withoutPadding()
    private val dec = Base64.getUrlDecoder()

    fun newToken(bytes: Int): String = enc.encodeToString(ByteArray(bytes).also { random.nextBytes(it) })

    fun sha256Hex(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /**
     * "llluminarium.com" as typed → "https://llluminarium.com". Always https:
     * the key never crosses the wire, but the take-secret does. Plain http is
     * accepted only for this machine, which is how the tests reach a local site.
     */
    fun normalizeSite(input: String): String? {
        var s = input.trim().trimEnd('/')
        if (s.isEmpty() || s.any { it.isWhitespace() }) return null
        if (!s.contains("://")) s = "https://$s"
        val uri = try { URI(s) } catch (_: Exception) { return null }
        val host = uri.host ?: return null
        val local = host == "127.0.0.1" || host == "localhost"
        if (uri.scheme != "https" && !(uri.scheme == "http" && local)) return null
        if (!local && !host.contains('.')) return null
        if (uri.rawQuery != null || uri.rawFragment != null || uri.userInfo != null) return null
        val port = if (uri.port > 0) ":${uri.port}" else ""
        return "${uri.scheme}://${host.lowercase()}$port${uri.rawPath.orEmpty().trimEnd('/')}"
    }

    /** The link to bookmark on the other computer. What follows # is never sent to the site. */
    fun pageLink(site: String, slug: String, channel: String, key: String): String = "$site/?goat-drop=$slug#$channel.$key"

    /** `?rest_route=` works whatever the site's permalink settings are. */
    fun apiUrl(site: String, route: String): String = "$site/?rest_route=/goat-drop/v1$route"

    /** Throws when the key is wrong or a single bit was altered. */
    fun decrypt(key: String, channel: String, iv: String, ct: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(dec.decode(key), "AES"), GCMParameterSpec(128, dec.decode(iv)))
        cipher.updateAAD(channel.toByteArray(Charsets.UTF_8))
        return String(cipher.doFinal(dec.decode(ct)), Charsets.UTF_8)
    }

    /** What the page does in the browser. Here for the tests, and for nothing else. */
    internal fun encrypt(key: String, channel: String, text: String): Pair<String, String> {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(dec.decode(key), "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(channel.toByteArray(Charsets.UTF_8))
        return enc.encodeToString(iv) to enc.encodeToString(cipher.doFinal(text.toByteArray(Charsets.UTF_8)))
    }
}
