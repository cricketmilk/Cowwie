package com.echoroom

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Speaks to the plugin's control address. Call off the main thread. */
object Control {
    const val STATUS = "status"
    const val SAVE = "save"
    const val LAUNCH = "launch"
    const val VANISH = "vanish"
    const val WIPE = "wipe"

    fun call(p: Pairing, action: String, details: Details? = null, hours: Double? = null): RoomStatus {
        val body = Room.request(p.key, action, details, hours)
        // The second address is for sites without pretty permalinks.
        for (url in listOf(p.site + "api/echo/control", p.site + "?echo-room=control")) {
            val (code, text) = post(url, body)
            if (code == 200) return Room.parseStatus(text)
            if (code in 300..399) throw IOException("The site has moved. Pair again from Settings > Echo Room.")
            if (code != 404) throw IOException("The site answered $code.")
        }
        // The plugin answers a wrong key exactly as the site answers any unknown address.
        throw IOException("The site does not know this phone. Is the plugin active? Pair again from Settings > Echo Room.")
    }

    private fun post(url: String, body: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.instanceFollowRedirects = false
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Accept", "application/json")
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            // With a key it does not know the plugin stands aside, and on the second address the
            // site then answers with its front page: anything that is not JSON counts as "not found".
            if (code == 200 && c.contentType?.startsWith("application/json") != true) return 404 to ""
            val text = if (code == 200) c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) } else ""
            return code to text
        } finally {
            c.disconnect()
        }
    }
}
