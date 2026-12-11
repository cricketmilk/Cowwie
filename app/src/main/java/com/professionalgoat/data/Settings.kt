package com.professionalgoat.data

import android.content.Context
import org.json.JSONArray

/**
 * Tiny persistent settings store: the optional AI key, and the pairing with
 * the desk (Ifreglen). The preferences file keeps its original name so an
 * install over the old Cowwie build keeps its settings.
 */
class Settings(context: Context) {

    private val prefs = context.getSharedPreferences("cowwie", Context.MODE_PRIVATE)

    // ---------------------------------------------------------------- AI digest

    var apiKey: String
        get() = prefs.getString(KEY_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_API_KEY, value.trim()).apply()

    var model: String
        get() = prefs.getString(KEY_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL
        set(value) = prefs.edit().putString(KEY_MODEL, value.trim().ifBlank { DEFAULT_MODEL }).apply()

    // ---------------------------------------------------------------- check-ins

    /** Signs the check-in emails and reports. */
    var senderName: String
        get() = prefs.getString(KEY_SENDER_NAME, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SENDER_NAME, value.trim()).apply()

    /** The line under the name, and the reports' header: the hospital or the department. */
    var senderOrg: String
        get() = prefs.getString(KEY_SENDER_ORG, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SENDER_ORG, value.trim()).apply()

    /** The salt the backup passphrase is stretched with. Not a secret; it travels in every backup file. */
    val backupSalt: ByteArray?
        get() = try { prefs.getString(KEY_BACKUP_SALT, null)?.let { java.util.Base64.getDecoder().decode(it) } } catch (_: Exception) { null }

    /**
     * The key made from the backup passphrase, kept so a backup can be
     * written after every change without asking for the passphrase each
     * time. Stored sealed with the phone's own key; the passphrase itself is
     * never stored.
     */
    val backupKey: ByteArray?
        get() = try {
            prefs.getString(KEY_BACKUP_KEY, null)?.let { java.util.Base64.getDecoder().decode(Vault.open(it)) }
        } catch (_: Exception) {
            null
        }

    fun setBackupKey(key: ByteArray, salt: ByteArray) {
        val b64 = java.util.Base64.getEncoder()
        prefs.edit()
            .putString(KEY_BACKUP_KEY, Vault.seal(b64.encodeToString(key)))
            .putString(KEY_BACKUP_SALT, b64.encodeToString(salt))
            .apply()
    }

    /**
     * The header row of the last hire list that had one, so rows copied later
     * from the same sheet without their header are read the same way.
     */
    var hireHeader: List<String>?
        get() = try {
            prefs.getString(KEY_HIRE_HEADER, null)?.let { text -> JSONArray(text).let { a -> (0 until a.length()).map { a.getString(it) } } }
        } catch (_: Exception) {
            null
        }
        set(value) = prefs.edit().putString(KEY_HIRE_HEADER, value?.let { JSONArray(it).toString() }).apply()

    /**
     * What each column of the hire list holds, as set by hand in the column
     * picker: obeyed for any later paste with the same number of columns.
     */
    var hireColumns: List<String>?
        get() = try {
            prefs.getString(KEY_HIRE_COLUMNS, null)?.let { text -> JSONArray(text).let { a -> (0 until a.length()).map { a.getString(it) } } }
        } catch (_: Exception) {
            null
        }
        set(value) = prefs.edit().putString(KEY_HIRE_COLUMNS, value?.let { JSONArray(it).toString() }).apply()

    /**
     * Where check-in emails are drafted to. Mail from this phone cannot go to
     * managers directly: it goes to the work inbox and is forwarded from there.
     */
    var workEmail: String
        get() = prefs.getString(KEY_WORK_EMAIL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_WORK_EMAIL, value.trim()).apply()

    // ---------------------------------------------------------------- paste page

    /** The site running the Goat Drop plugin, e.g. `https://llluminarium.com`. */
    val dropSite: String get() = prefs.getString(KEY_DROP_SITE, "") ?: ""
    val dropSlug: String get() = prefs.getString(KEY_DROP_SLUG, "") ?: ""
    /** The short address on the site that asks for the passphrase. */
    val dropDoor: String get() = prefs.getString(KEY_DROP_DOOR, "") ?: ""
    /** The words to type there. The key and channel are derived from them. */
    val dropPassphrase: String get() = prefs.getString(KEY_DROP_PASS, "") ?: ""
    val dropChannel: String get() = prefs.getString(KEY_DROP_CHANNEL, "") ?: ""
    /** The AES key. It exists here and in the bookmarked link, nowhere else. */
    val dropKey: String get() = prefs.getString(KEY_DROP_KEY, "") ?: ""
    /** Proves to the site that this phone may collect. */
    val dropTake: String get() = prefs.getString(KEY_DROP_TAKE, "") ?: ""

    val dropPaired: Boolean
        get() = dropSite.isNotBlank() && dropSlug.isNotBlank() && dropChannel.isNotBlank() && dropKey.isNotBlank() && dropTake.isNotBlank()

    fun setDrop(site: String, slug: String, door: String, channel: String, key: String, take: String, passphrase: String) {
        prefs.edit()
            .putString(KEY_DROP_SITE, site).putString(KEY_DROP_SLUG, slug).putString(KEY_DROP_DOOR, door)
            .putString(KEY_DROP_CHANNEL, channel).putString(KEY_DROP_KEY, key).putString(KEY_DROP_TAKE, take)
            .putString(KEY_DROP_PASS, passphrase)
            .apply()
    }

    fun clearDrop() {
        prefs.edit()
            .remove(KEY_DROP_SITE).remove(KEY_DROP_SLUG).remove(KEY_DROP_DOOR).remove(KEY_DROP_CHANNEL)
            .remove(KEY_DROP_KEY).remove(KEY_DROP_TAKE).remove(KEY_DROP_PASS)
            .apply()
    }

    /** Lists collected from the paste page and not yet reviewed. The site has already deleted them. */
    var dropPending: String
        get() = prefs.getString(KEY_DROP_PENDING, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DROP_PENDING, value).apply()

    /** An update to the plugin that the site is holding for this phone's approval, as [com.professionalgoat.checkins.PortalUpdate.store] writes it. */
    var dropUpdate: String
        get() = prefs.getString(KEY_DROP_UPDATE, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DROP_UPDATE, value).apply()

    /**
     * Notes about cases sent from the paste page and not yet filed, one to a
     * line. Sealed with the phone's key like everything else about cases.
     */
    var casePending: String
        get() = try { Vault.open(prefs.getString(KEY_CASE_PENDING, "") ?: "") } catch (_: Exception) { "" }
        set(value) = prefs.edit().putString(KEY_CASE_PENDING, if (value.isEmpty()) "" else Vault.seal(value)).apply()

    /** The version of a portal update this phone has already posted a notification about. */
    var dropUpdateNotified: String
        get() = prefs.getString(KEY_DROP_UPDATE_NOTIFIED, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DROP_UPDATE_NOTIFIED, value).apply()

    /** The key the chat's files are encrypted with on this phone, itself sealed. */
    var talkKey: String
        get() = try { Vault.open(prefs.getString(KEY_TALK_KEY, "") ?: "") } catch (_: Exception) { "" }
        set(value) = prefs.edit().putString(KEY_TALK_KEY, if (value.isEmpty()) "" else Vault.seal(value)).apply()

    /** Lines that arrived from the computer and have not been looked at. */
    var talkUnread: Int
        get() = prefs.getInt(KEY_TALK_UNREAD, 0)
        set(value) = prefs.edit().putInt(KEY_TALK_UNREAD, value).apply()

    /** Whether Android's notification permission has been asked for once. */
    var askedNotify: Boolean
        get() = prefs.getBoolean(KEY_ASKED_NOTIFY, false)
        set(value) = prefs.edit().putBoolean(KEY_ASKED_NOTIFY, value).apply()

    // ---------------------------------------------------------------- desk link

    /** Base URL that answered last, e.g. `http://192.168.0.12:8793`. */
    var deskApi: String
        get() = prefs.getString(KEY_DESK_API, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DESK_API, value.trim().trimEnd('/')).apply()

    /** The desk's other addresses from the pairing link, tried when the first is silent. */
    var deskAlts: List<String>
        get() = try {
            val arr = JSONArray(prefs.getString(KEY_DESK_ALTS, "[]"))
            (0 until arr.length()).map { arr.getString(it) }.filter { it.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
        set(value) = prefs.edit().putString(KEY_DESK_ALTS, JSONArray(value).toString()).apply()

    var deskToken: String
        get() = prefs.getString(KEY_DESK_TOKEN, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DESK_TOKEN, value.trim()).apply()

    val deskLinked: Boolean get() = deskApi.isNotBlank() && deskToken.isNotBlank()

    /** Every address the desk is known by, the last responder first. */
    val deskEndpoints: List<String>
        get() = (listOf(deskApi) + deskAlts).filter { it.isNotBlank() }.distinct()

    /**
     * Bumped on every pairing change. A request that started under an older
     * pairing and failed must not back off: the failure was against the old
     * address, and the new one has not been tried yet.
     */
    val pairingGen: Int get() = prefs.getInt(KEY_PAIR_GEN, 0)

    fun pair(api: String, alts: List<String>, token: String) {
        prefs.edit()
            .putString(KEY_DESK_API, api.trim().trimEnd('/'))
            .putString(KEY_DESK_ALTS, JSONArray(alts).toString())
            .putString(KEY_DESK_TOKEN, token.trim())
            .putInt(KEY_PAIR_GEN, pairingGen + 1)
            .apply()
    }

    fun unpair() {
        prefs.edit()
            .remove(KEY_DESK_API).remove(KEY_DESK_ALTS).remove(KEY_DESK_TOKEN)
            .putInt(KEY_PAIR_GEN, pairingGen + 1)
            .apply()
    }

    /** The notification bridge. On unless switched off: granting notification access is the opt-in. */
    var bridgeEnabled: Boolean
        get() = prefs.getBoolean(KEY_BRIDGE, true)
        set(value) = prefs.edit().putBoolean(KEY_BRIDGE, value).apply()

    /** Newest brief already shown, so the dashboard asks only for what is new. */
    var lastBriefAt: Long
        get() = prefs.getLong(KEY_LAST_BRIEF, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_BRIEF, value).apply()

    // Bridge diagnostics, flags and timestamps only: never a message's words.
    var lastCommsPostAt: Long
        get() = prefs.getLong(KEY_COMMS_POST, 0L)
        set(value) = prefs.edit().putLong(KEY_COMMS_POST, value).apply()

    var lastCommsError: String
        get() = prefs.getString(KEY_COMMS_ERR, "") ?: ""
        set(value) = prefs.edit().putString(KEY_COMMS_ERR, value.take(200)).apply()

    fun bump(key: String, by: Int = 1) {
        prefs.edit().putInt(key, prefs.getInt(key, 0) + by).apply()
    }

    fun count(key: String): Int = prefs.getInt(key, 0)

    companion object {
        private const val KEY_API_KEY = "api_key"
        private const val KEY_MODEL = "model"
        private const val KEY_SENDER_NAME = "sender_name"
        private const val KEY_DROP_SITE = "drop_site"
        private const val KEY_DROP_SLUG = "drop_slug"
        private const val KEY_DROP_DOOR = "drop_door"
        private const val KEY_DROP_PASS = "drop_passphrase"
        private const val KEY_DROP_CHANNEL = "drop_channel"
        private const val KEY_DROP_KEY = "drop_key"
        private const val KEY_DROP_TAKE = "drop_take"
        private const val KEY_DROP_PENDING = "drop_pending"
        private const val KEY_DROP_UPDATE = "drop_update"
        private const val KEY_DROP_UPDATE_NOTIFIED = "drop_update_notified"
        private const val KEY_TALK_KEY = "talk_key"
        private const val KEY_TALK_UNREAD = "talk_unread"
        private const val KEY_ASKED_NOTIFY = "asked_notify"
        private const val KEY_CASE_PENDING = "case_pending"
        private const val KEY_BACKUP_KEY = "backup_key"
        private const val KEY_BACKUP_SALT = "backup_salt"
        private const val KEY_HIRE_HEADER = "hire_header"
        private const val KEY_HIRE_COLUMNS = "hire_columns"
        private const val KEY_WORK_EMAIL = "work_email"
        private const val KEY_SENDER_ORG = "sender_org"
        private const val KEY_DESK_API = "desk_api"
        private const val KEY_DESK_ALTS = "desk_alts"
        private const val KEY_DESK_TOKEN = "desk_token"
        private const val KEY_PAIR_GEN = "desk_gen"
        private const val KEY_BRIDGE = "bridge_enabled"
        private const val KEY_LAST_BRIEF = "last_brief_at"
        private const val KEY_COMMS_POST = "comms_post_at"
        private const val KEY_COMMS_ERR = "comms_error"
        const val COUNT_SENT = "comms_sent"
        const val COUNT_REPLIES = "comms_replies"
        const val COUNT_DROPPED = "comms_dropped"
        const val DEFAULT_MODEL = "claude-opus-5"
    }
}
