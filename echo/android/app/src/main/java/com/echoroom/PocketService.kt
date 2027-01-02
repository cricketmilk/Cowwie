package com.echoroom

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/** What the host screen shows about this phone being the room. */
data class HostStatus(
    val running: Boolean = false,
    val hotspot: String? = null,      // this phone's address on its own hotspot, when that is on
    val wifi: String? = null,         // its address on the Wi-Fi it has joined (your main phone's), if any
    val rooted: Boolean? = null,      // null: not tried yet
    val here: Int = 0,
    val said: Int = 0,
    val problem: String = "",
    val detail: String = "",         // what was found, in plain words, for working out why guests are not taken to the room
)

/**
 * This phone as the room. One object for the whole app: the service keeps it alive, the screen
 * reads it. PORT is where the room listens; with root, guests' port 80 is sent there too.
 */
object Pocket {
    const val PORT = 8040
    private const val DNS_PORT = 5353
    @Volatile var status = HostStatus(); private set
    @Volatile var room: PocketRoom? = null; private set
    private var server: PocketServer? = null
    private var dns: PocketDns? = null
    private var rules: Pair<String, String>? = null   // interface and address the firewall rules are set for
    private var seen: Pair<String, String>? = null    // the hotspot as last looked at, so root is asked once per change
    private var watcher: Thread? = null

    /** The key the other phone holds. Made once and kept. */
    fun key(store: Store): String = store.pocketKey() ?: ByteArray(24).also { SecureRandom().nextBytes(it) }
        .joinToString("") { "%02x".format(it) }.also(store::savePocketKey)

    /** The line the other phone scans or pastes to become this room's remote. */
    fun pairLink(store: Store, address: String) = "echoroom://pair?u=" + java.net.URLEncoder.encode("http://$address:$PORT/", "UTF-8") + "&k=" + key(store)

    private fun addresses(): Pair<Pair<String, String>?, String?> {
        var hot: Pair<String, String>? = null
        var wifi: String? = null
        for (n in runCatching { NetworkInterface.getNetworkInterfaces().toList() }.getOrDefault(emptyList())) {
            if (!runCatching { n.isUp && !n.isLoopback }.getOrDefault(false)) continue
            val a = runCatching { n.inetAddresses.toList().firstOrNull { it is Inet4Address }?.hostAddress }.getOrNull() ?: continue
            // The hotspot's interface goes by several names; the phone's own Wi-Fi connection is wlan0.
            val name = n.name ?: continue
            val numbered = { stem: String -> name.startsWith(stem) && name.length > stem.length && name[stem.length].isDigit() }
            val hotspot = (numbered("wlan") && !name.startsWith("wlan0")) || numbered("ap") || numbered("swlan") || numbered("softap") ||
                name.startsWith("wlan0-ap") || numbered("wifi_br") || name.startsWith("ap_br_")
            if (hotspot) hot = hot ?: (name to a)
            else if (n.name == "wlan0") wifi = a
        }
        return hot to wifi
    }

    private fun su(script: String): Boolean = runCatching {
        // Output is thrown away rather than read, so a root prompt that never answers cannot hold this up.
        val p = ProcessBuilder("su", "-c", script).redirectErrorStream(true).redirectOutput(java.io.File("/dev/null")).start()
        runCatching { p.outputStream.close() }
        if (p.waitFor(15, TimeUnit.SECONDS)) p.exitValue() == 0 else { p.destroyForcibly(); false }
    }.getOrDefault(false)

    /** Guests' name lookups and web requests come to the room, and nothing of theirs gets out to the internet. */
    private fun ruleScript(flag: String, i: String) = listOf(
        "iptables -t nat $flag PREROUTING -i $i -p udp --dport 53 -j REDIRECT --to-ports $DNS_PORT",
        "iptables -t nat $flag PREROUTING -i $i -p tcp --dport 80 -j REDIRECT --to-ports $PORT",
        "iptables $flag INPUT -i $i -p tcp --dport $PORT -j ACCEPT",
        "iptables $flag INPUT -i $i -p udp --dport $DNS_PORT -j ACCEPT",
        "iptables $flag FORWARD -i $i -j DROP",
        "ip6tables $flag FORWARD -i $i -j DROP",
    )

    private fun unrule() { rules?.let { su(ruleScript("-D", it.first).joinToString("; ") + "; true") }; rules = null }

    private fun look() {
        val (hot, wifi) = addresses()
        var rooted = status.rooted
        if (hot != seen) {
            seen = hot
            unrule()
            if (hot != null) {
                rooted = su(ruleScript("-I", hot.first).take(5).joinToString(" && ") + "; " + ruleScript("-I", hot.first)[5] + "; true")
                if (rooted) rules = hot
                dns?.address = hot.second
            }
        }
        val (h, s) = room?.takeIf { it.live }?.counts() ?: (0 to 0)
        val su = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/debug_ramdisk/su", "/data/adb/ksu/bin/su", "/data/adb/ap/bin/su").any { runCatching { java.io.File(it).exists() }.getOrDefault(false) }
        val detail = if (hot == null) "" else "Hotspot ${hot.first} at ${hot.second}. Root: " + when {
            rooted == true -> "granted, guests are redirected."
            su -> "present but refused. Allow this app in the root manager, then restart the room."
            else -> "not available on this phone."
        }
        status = status.copy(running = true, hotspot = hot?.second, wifi = wifi, rooted = rooted, here = h, said = s, detail = detail, problem = aside)
    }

    /** Opens the room. Off the main thread: it opens network sockets. Any failure is shown, never thrown. */
    fun start(context: Context) {
        val app = context.applicationContext
        Thread({ open(app) }, "pocket-start").start()
    }

    @Synchronized private fun open(context: Context) {
        if (server != null) return
        val r: PocketRoom
        try {
            val store = Store(context)
            r = PocketRoom(key(store)).apply { apply(store.details()); launch(0.0) }
            val page = context.assets.open("room.html").use { it.readBytes().toString(Charsets.UTF_8) }
            server = PocketServer(PORT, r, page)
            dns = runCatching { PocketDns(DNS_PORT, "0.0.0.0") }.getOrNull()
        } catch (e: Throwable) {
            runCatching { server?.stop() }; server = null
            // Said in full, with where it happened, so that a report of it is enough to find the fault.
            val where = e.stackTrace.take(4).joinToString(" < ") { "${it.fileName}:${it.lineNumber}" }
            status = HostStatus(problem = "The room could not start. ${e.javaClass.simpleName}: ${e.message} [$where]")
            return
        }
        room = r
        status = HostStatus(running = true, problem = aside)
        watcher = Thread({
            while (!Thread.currentThread().isInterrupted) {
                try { look() } catch (e: Throwable) { status = status.copy(running = true, problem = "Hotspot check failed: ${e.message ?: e.javaClass.simpleName}") }
                try { Thread.sleep(4000) } catch (e: InterruptedException) { break }
            }
        }, "pocket-watch").apply { isDaemon = true; start() }
    }

    @Volatile private var aside = ""
    /** Something the host should know that does not stop the room. */
    fun note(why: String) { aside = why; status = status.copy(problem = why) }

    @Synchronized fun stop() {
        watcher?.interrupt(); watcher = null
        server?.stop(); server = null
        dns?.stop(); dns = null
        room?.vanish(); room = null
        seen = null
        Thread { unrule() }.start()
        aside = ""
        status = HostStatus()
    }
}

/** Keeps the room running while the app is off the screen, and says so in the notification shade. */
class PocketService : Service() {
    private var awake: PowerManager.WakeLock? = null
    private var kept = false   // true once the system has agreed to keep the room running in the background

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("room", "Hosted room", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, PocketService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, "room").setSmallIcon(R.drawable.ic_tile).setContentTitle("Hosting a room")
            .setContentText("Tap to open. Stopping ends the room.").setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build()).build()
        Pocket.start(this)   // already started by the screen; this covers the system bringing the service back
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, note)
        } catch (e: Throwable) {
            // The phone refused to keep the room in the background. Say so and do not start it.
            // The room itself is running. Say that it will only last while the app stays open.
            Pocket.note("The room is running, but this phone would not let it continue in the background (${e.message ?: e.javaClass.simpleName}). Keep the app open.")
            kept = false
            stopSelf(); return START_NOT_STICKY
        }
        runCatching { awake = awake ?: getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "speqifreqi:room").apply { acquire() } }
        kept = true
        return START_STICKY
    }

    override fun onDestroy() {
        if (kept) Pocket.stop()
        awake?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    companion object {
        const val STOP = "com.echoroom.STOP"
        fun start(context: Context) {
            try { context.startForegroundService(Intent(context, PocketService::class.java)) }
            catch (e: Throwable) { Pocket.note("The room is running, but only while the app stays open (${e.message ?: e.javaClass.simpleName}).") }
        }
        fun stop(context: Context) { runCatching { context.stopService(Intent(context, PocketService::class.java)) }; Pocket.stop() }
    }
}
