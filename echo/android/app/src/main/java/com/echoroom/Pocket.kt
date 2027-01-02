package com.echoroom

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.Executors
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The room itself, held in this phone's memory: the same decisions, line for line, as
 * echo_room_request() on the site and room() in pocket/server.js, plus the control address the
 * other phone speaks to. Nothing here touches Android, so it is tested as plain code.
 */
class PocketRoom(val key: String, private val now: () -> Long = System::currentTimeMillis) {
    private val words = listOf("CAT", "GHOST", "RAVEN", "GOAT", "FROG", "BUNNY", "SKULL", "MOTH", "SNAKE", "DRAGON", "OWL", "SPIDER")
    private val max = 40
    private val len = 200
    private val burst = 8
    private val burstWindow = 20_000L
    private val presence = 30_000L
    var gap = 3_000L

    private class Line(val id: Long, val t: Long, val h: String, val m: String)

    private var secret = fresh()
    private var last = 0L
    private var said = ArrayList<Line>()
    private val here = LinkedHashMap<String, Triple<Long, String, Int>>()   // who -> last seen, from which address, as which creature
    private val quiet = HashMap<String, Long>()                      // who -> when they last spoke
    private val rush = HashMap<String, ArrayList<Long>>()            // address -> when it spoke lately

    @Volatile var live = false; private set
    @Volatile var until = 0L; private set                            // seconds; 0 = until told
    @Volatile var details = Details(); private set

    private fun fresh() = ByteArray(16).also { SecureRandom().nextBytes(it) }
    private fun mac(s: String): ByteArray = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(secret, "HmacSHA256")); doFinal(s.toByteArray()) }
    private fun hex(b: ByteArray, n: Int) = b.joinToString("") { "%02x".format(it) }.take(n)
    /** The creature is the visitor's own choice where they made one; the number is always drawn for them. */
    private fun handle(who: String, pick: Int = -1): String = mac("handle:$who").let {
        (if (pick in words.indices) words[pick] else words[(it[0].toInt() and 0xff) % words.size]) + "_" + "%02d".format((it[1].toInt() and 0xff) % 100)
    }

    /**
     * Plain text only: no tags, no control or direction-flipping characters, one line, capped.
     * Written out by hand, with no patterns: Android's pattern engine and desktop Java's disagree
     * about what a valid pattern is, and a disagreement here once kept the room from starting.
     */
    private fun clean(s: Any?, limit: Int): String {
        if (s !is String || s.length > 4096) return ""
        val out = StringBuilder()
        var i = 0
        var marks = 0
        while (i < s.length) {
            val c = s[i]
            // A tag: "<", perhaps "/", a letter or "!", and on to the next ">" or the end.
            if (c == '<') {
                val j = if (i + 1 < s.length && s[i + 1] == '/') i + 2 else i + 1
                if (j < s.length && (s[j] in 'a'..'z' || s[j] in 'A'..'Z' || s[j] == '!')) {
                    val end = s.indexOf('>', j)
                    i = if (end < 0) s.length else end + 1
                    continue
                }
            }
            val type = Character.getType(c).toByte()
            val mark = type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK || type == Character.COMBINING_SPACING_MARK
            marks = if (mark) marks + 1 else 0
            val space = type == Character.CONTROL || c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069' || Character.isWhitespace(c) || Character.isSpaceChar(c)
            when {
                space -> if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
                mark && marks > 3 -> {}   // no more than three marks stacked on one letter
                else -> out.append(c)
            }
            i++
        }
        val t = out.toString().trim()
        return t.substring(0, t.offsetByCodePoints(0, minOf(limit, t.codePointCount(0, t.length)))).trim()
    }

    /** The time is up: the room takes itself down. */
    private fun expire() { if (live && until > 0 && now() / 1000 >= until) vanish() }

    @Synchronized fun launch(hours: Double) { wipe(); live = true; until = if (hours > 0) now() / 1000 + (hours * 3600).toLong() else 0 }
    @Synchronized fun vanish() { live = false; until = 0; wipe() }
    /** Every message, every name and the secret the names were made from. */
    @Synchronized fun wipe() { secret = fresh(); last = 0; said = ArrayList(); here.clear(); quiet.clear(); rush.clear(); away.clear() }

    // Phones whose owner answered "no" at the door: nothing answers them for ten minutes.
    private val away = HashMap<String, Long>()
    @Synchronized fun turnAway(ip: String) { if (away.size > 2000) away.clear(); away[ip] = System.currentTimeMillis() + 600_000 }
    @Synchronized fun turnedAway(ip: String): Boolean = (away[ip] ?: 0) > System.currentTimeMillis()
    @Synchronized fun apply(d: Details) {
        details = Details(d.slug, clean(d.tag, 24).uppercase().ifEmpty { "SPEQI FREQI" }, clean(d.note, 120), d.ttlMinutes.coerceIn(5, 1440), d.open)
    }

    @Synchronized fun counts(): Pair<Int, Int> {
        val t = now()
        return here.values.count { it.first >= t - presence } to said.count { it.t > t - details.ttlMinutes * 60_000L }
    }

    private fun status(problem: String): String {
        val (h, s) = if (live) counts() else 0 to 0
        return JSONObject().put("ok", true).put("live", live).put("pocket", true).put("slug", details.slug).put("tag", details.tag)
            .put("note", details.note).put("ttl", details.ttlMinutes).put("open", details.open).put("until", until)
            .put("now", now() / 1000).put("here", h).put("said", s).put("url", "").put("problem", problem).toString()
    }

    /** POST {"key","do",...}: what the other phone sends. Null for anyone without the key, who is then told "not found". */
    @Synchronized fun control(raw: String): String? {
        val o = (if (raw.length <= 4096) runCatching { JSONObject(raw) }.getOrNull() else null) ?: return null
        val k = o.opt("key") as? String ?: return null
        if (!java.security.MessageDigest.isEqual(k.toByteArray(), key.toByteArray())) return null
        expire()
        val what = o.optString("do", "status")
        var bad = ""
        if (what == "save" || what == "launch") {
            var slug = details.slug
            if (o.has("slug")) {
                val s = o.optString("slug").trim(' ', '\t', '\n', '/').lowercase()
                if (s.length in 1..32 && s[0] != '-' && s.all { it in 'a'..'z' || it in '0'..'9' || it == '-' } && s != "api") slug = s
                else bad = "The address was not changed: use letters, digits and hyphens only."
            }
            apply(Details(slug, if (o.has("tag")) o.optString("tag") else details.tag, if (o.has("note")) o.optString("note") else details.note,
                if (o.has("ttl")) o.optInt("ttl", details.ttlMinutes) else details.ttlMinutes, if (o.has("open")) o.optBoolean("open", true) else details.open))
        }
        when {
            what == "launch" && bad.isEmpty() -> launch(o.optDouble("hours", 0.0).coerceIn(0.0, 72.0))
            what == "vanish" -> vanish()
            what == "wipe" -> wipe()
        }
        return status(bad)
    }

    private fun err(code: Int, what: String) = code to JSONObject().put("error", what).toString()

    /** GET or POST /api/echo. Returns the status and the JSON to send. */
    @Synchronized fun request(method: String, query: Map<String, String>, raw: String, ctype: String?, ip: String): Pair<Int, String> {
        val post = method == "POST"
        if (!post && method != "GET") return err(405, "method")
        var tok: String? = null
        var text = ""
        var chosen: Any? = null
        if (post) {
            if (ctype == null || !ctype.startsWith("application/json", ignoreCase = true)) return err(415, "type")
            if (raw.length > 4096) return err(413, "size")
            val body = runCatching { JSONObject(raw) }.getOrNull() ?: return err(400, "json")
            tok = body.opt("s") as? String
            chosen = body.opt("a")
            text = clean(body.opt("m"), len)
            if (text.isEmpty()) return err(400, "empty")
            if (!details.open) return err(403, "closed")
        } else { tok = query["s"]; chosen = query["a"] }
        if (tok == null || tok.length != 32 || !tok.all { it in 'a'..'f' || it in '0'..'9' }) tok = ""
        val since = query["since"]?.takeIf { !post && it.length in 1..15 && it.all(Char::isDigit) }?.toLongOrNull() ?: 0L

        val t = now()
        val ttl = details.ttlMinutes * 60_000L
        val iph = "i" + hex(mac("ip:$ip"), 16)
        val who = if (tok.isNotEmpty()) "s" + hex(mac("tok:$tok"), 16) else iph
        // Which of the twelve creatures they chose, counted from 0; failing that, who they chose to be before.
        var pick = when (chosen) { is Int -> chosen; is String -> if (chosen.length in 1..2 && chosen.all { it in '0'..'9' }) chosen.toInt() else -1; else -> -1 }
        if (pick !in words.indices) pick = here[who]?.third ?: -1
        val you = handle(who, pick)

        said = ArrayList(said.filter { it.t > t - ttl })
        here.entries.removeAll { it.value.first < t - presence }
        val fromIp = here.values.count { it.second == iph }
        quiet.entries.removeAll { it.value < t - gap }
        rush.entries.removeAll { e -> e.value.removeAll { it <= t - burstWindow }; e.value.isEmpty() }
        if (here.containsKey(who) || (here.size < 500 && fromIp < 60)) here[who] = Triple(t, iph, pick)

        if (post) {
            var wait = quiet[who]?.let { it + gap - t } ?: 0L
            val stamps = rush[iph] ?: ArrayList()
            if (stamps.size >= burst) wait = maxOf(wait, stamps[0] + burstWindow - t)
            if (wait > 0) return 429 to JSONObject().put("error", "slow").put("wait", wait).toString()
            val id = maxOf(t, last + 1)
            last = id
            said.add(Line(id, t, you, text))
            said = ArrayList(said.takeLast(max))
            quiet[who] = t
            stamps.add(t)
            rush[iph] = stamps
            return 200 to JSONObject().put("ok", true).put("id", id).toString()
        }
        val lines = JSONArray()
        for (m in said) if (m.id > since) lines.put(JSONObject().put("id", m.id).put("t", m.t).put("h", m.h).put("m", m.m))
        return 200 to JSONObject().put("now", t).put("ttl", ttl).put("open", details.open).put("here", here.size).put("you", you)
            .put("tag", details.tag).put("note", details.note).put("who", JSONArray(here.entries.take(24).map { handle(it.key, it.value.third) })).put("messages", lines).toString()
    }

    /** Called by the server before every request, so a room past its time is gone before it is asked for. */
    @Synchronized fun tick() = expire()
}

/**
 * A very small web server for the room: the page at every address (so that whatever a phone asks
 * for first, on joining, is the room), the API, and the control address. While the room is not
 * live everything but the control address is "not found".
 */
class PocketServer(val port: Int, private val room: PocketRoom, private val page: String) {
    private val listener = ServerSocket(port)
    private val pool = Executors.newCachedThreadPool()
    private val quiet = "Cache-Control: no-store, max-age=0\r\nX-Robots-Tag: noindex, nofollow, noarchive\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\n"

    init {
        Thread({
            while (!listener.isClosed) {
                val s = try { listener.accept() } catch (e: Exception) { break }
                pool.execute { try { s.use(::serve) } catch (e: Exception) { /* a guest hung up: nothing to do */ } }
            }
        }, "pocket-server").apply { isDaemon = true }.start()
    }

    fun stop() { runCatching { listener.close() }; pool.shutdownNow() }

    private fun send(s: Socket, status: Int, type: String, body: ByteArray, extra: String = "", head: Boolean = false) {
        val line = when (status) { 200 -> "OK"; 302 -> "Found"; 404 -> "Not Found"; else -> "Error" }
        s.getOutputStream().apply {
            write("HTTP/1.1 $status $line\r\n${quiet}Content-Type: $type\r\nContent-Length: ${body.size}\r\nConnection: close\r\n$extra\r\n".toByteArray())
            if (!head) write(body)
            flush()
        }
    }

    private fun serve(s: Socket) {
        s.soTimeout = 10_000
        val input = s.getInputStream()
        // The request's first lines, up to the empty one.
        val buf = ByteArrayOutputStream()
        var run = 0
        while (run < 4) {
            val b = input.read()
            if (b < 0 || buf.size() > 16_384) return
            buf.write(b)
            run = if ((run % 2 == 0 && b == 13) || (run % 2 == 1 && b == 10)) run + 1 else if (b == 13) 1 else 0
        }
        val lines = buf.toString("ISO-8859-1").split("\r\n")
        val first = lines[0].split(' ')
        if (first.size < 2) return
        val method = first[0]
        val headers = lines.drop(1).mapNotNull { val i = it.indexOf(':'); if (i < 1) null else it.substring(0, i).trim().lowercase() to it.substring(i + 1).trim() }.toMap()
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        val over = length > 8192
        val raw = if (over || length <= 0) "" else {
            val body = ByteArray(length)
            var got = 0
            while (got < length) { val n = input.read(body, got, length - got); if (n < 0) break; got += n }
            String(body, 0, got, Charsets.UTF_8)
        }
        val path = first[1].substringBefore('?')
        val query = first[1].substringAfter('?', "").split('&').mapNotNull {
            val i = it.indexOf('='); if (i < 1) null else it.substring(0, i) to runCatching { URLDecoder.decode(it.substring(i + 1), "UTF-8") }.getOrDefault("")
        }.toMap()
        val json = "application/json; charset=utf-8"
        room.tick()

        if (path == "/api/echo/control") {
            val answer = if (method == "POST" && !over) room.control(raw) else null
            return if (answer != null) send(s, 200, json, answer.toByteArray()) else send(s, 404, "text/plain", ByteArray(0))
        }
        if (!room.live) return send(s, 404, "text/plain", ByteArray(0))
        // Someone who said "no" at the door is left alone: no page, no chat, no sign-in prompt.
        val from = s.inetAddress
        val guest = from.hostAddress ?: ""
        if (!from.isLoopbackAddress && room.turnedAway(guest)) return send(s, 404, "text/plain", ByteArray(0))
        if (path == "/api/echo/bye") {
            if (method != "POST") return send(s, 404, "text/plain", ByteArray(0))
            if (!from.isLoopbackAddress) room.turnAway(guest)
            return send(s, 200, json, "{}".toByteArray())
        }
        // A phone asking for some other site is checking whether it is online: send it to the room.
        val host = (headers["host"] ?: "").substringBeforeLast(':').lowercase()
        val mine = s.localAddress.hostAddress ?: ""
        val numbers = { t: String -> t.isNotEmpty() && t.all { it in '0'..'9' || it == '.' } }
        val ours = host == "localhost" || numbers(host) || (host.endsWith(".local") && host.length > 6 && host.dropLast(6).all { it in 'a'..'z' || it in '0'..'9' || it == '-' })
        if (host.isNotEmpty() && !ours && numbers(mine)) {
            return send(s, 302, "text/plain", ByteArray(0), "Location: http://$mine${if (port == 80) "" else ":$port"}/\r\n")
        }
        if (path == "/api/echo") {
            val (status, body) = if (over) 413 to "{\"error\":\"size\"}" else room.request(method, query, raw, headers["content-type"], s.inetAddress.hostAddress ?: "")
            return send(s, status, json, body.toByteArray())
        }
        val nonce = Base64.getEncoder().encodeToString(ByteArray(18).also { SecureRandom().nextBytes(it) })
        val html = page.replaceFirst("<style>", "<style nonce=\"$nonce\">").replaceFirst("<script>", "<script nonce=\"$nonce\">")
        send(s, 200, "text/html; charset=utf-8", html.toByteArray(), "X-Frame-Options: DENY\r\nContent-Security-Policy: default-src 'none'; script-src 'nonce-$nonce'; " +
            "style-src 'nonce-$nonce'; img-src data:; font-src data:; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'\r\n", method == "HEAD")
    }
}

/**
 * The network's name service, when this phone is the network: every name a guest's phone asks
 * for is answered with this phone's own address. That is what opens the room unasked.
 */
class PocketDns(port: Int, @Volatile var address: String) {
    private val socket = DatagramSocket(port)

    init {
        Thread({
            val buf = ByteArray(1500)
            while (!socket.isClosed) {
                try {
                    val p = DatagramPacket(buf, buf.size)
                    socket.receive(p)
                    answer(buf.copyOf(p.length), address)?.let { socket.send(DatagramPacket(it, it.size, p.address, p.port)) }
                } catch (e: Exception) { if (socket.isClosed) break }
            }
        }, "pocket-dns").apply { isDaemon = true }.start()
    }

    fun stop() = socket.close()

    companion object {
        fun answer(q: ByteArray, address: String): ByteArray? {
            if (q.size < 17 || (q[2].toInt() and 0x80) != 0) return null          // too short, or itself an answer
            if (q[4].toInt() != 0 || q[5].toInt() != 1) return null               // one question, as every phone sends
            var end = 12
            while (end < q.size && q[end].toInt() != 0) end += (q[end].toInt() and 0xff) + 1   // walk the name's labels
            end += 5                                                               // its closing zero, type and class
            if (end > q.size) return null
            val isA = q[end - 4].toInt() == 0 && q[end - 3].toInt() == 1 && q[end - 2].toInt() == 0 && q[end - 1].toInt() == 1
            val out = ByteArrayOutputStream()
            out.write(byteArrayOf(q[0], q[1], (0x84 or (q[2].toInt() and 1)).toByte(), 0, 0, 1, 0, if (isA) 1 else 0, 0, 0, 0, 0))
            out.write(q, 12, end - 12)
            // The asked name again (by pointer), an address, kept for no time at all.
            if (isA) out.write(byteArrayOf(0xc0.toByte(), 0x0c, 0, 1, 0, 1, 0, 0, 0, 0, 0, 4) + InetAddress.getByName(address).address)
            return out.toByteArray()
        }
    }
}
